package app.mapasenal.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Construye el plano y los mapas de calor a partir de:
 *  - la nube de vóxeles (profundidad de la cámara + puntos de seguimiento + planos AR),
 *  - el recorrido de la cámara,
 *  - las medidas de señal con su posición.
 *
 * Pasos:
 *  1. Suelo y techo: histogramas de altura de los puntos.
 *  2. Rejilla en planta: para cada celda, qué alturas se han visto.
 *  3. Clasificación: pared (llega casi al techo y ocupa mucha altura), objeto
 *     (algo por encima del suelo que no es pared) o suelo libre.
 *  4. Paredes como segmentos rectos (Hough iterativo, alineado a la orientación dominante).
 *  5. Objetos como grupos conectados de celdas, con caja orientada, alto y altura de base.
 *  6. Mapa de calor: interpolación por distancia inversa usando una distancia que
 *     penaliza atravesar paredes, de modo que el valor de un cuarto no se "derrama"
 *     al de al lado sin coste.
 */
public final class MapBuilder {

    public static final class Params {
        public float cell = 0.10f;
        public int minVoxelHits = 2;
        public float wallMinTop = 1.6f;
        public float wallTopBelowCeiling = 0.5f;
        public float wallMinExtent = 1.0f;
        public float maxInterpDist = 3.0f;
        public float wallPenalty = 1.5f;
        public float anchorBin = 0.4f;
        public float pathMargin = 5.5f;
        public float maxMapSize = 60f;
        public float defaultRoomHeight = 2.5f;
        /** Grupos de celdas de objeto o suelo más pequeños que esto son ruido de la profundidad. */
        public int minSpeckCells = 6;
    }

    public interface Progress {
        void onProgress(String stage);
    }

    private MapBuilder() {
    }

    private static void report(Progress p, String s) {
        if (p != null) p.onProgress(s);
    }

    public static MapResult build(VoxelCloud cloud, List<Sample> samples, float[] path,
                                  float floorHint, Params p, Progress prog) {
        if (p == null) p = new Params();
        if (samples == null) samples = Collections.emptyList();
        if (path == null) path = new float[0];

        MapResult r = new MapResult();
        r.samples = samples;
        r.cell = p.cell;
        r.maxInterpDist = p.maxInterpDist;

        // ---------- 1. Vóxeles fiables ----------
        report(prog, "Leyendo puntos 3D");
        final int total = cloud.size();
        final float[] vx = new float[total], vy = new float[total], vz = new float[total];
        final int[] nv = {0};
        final float vs = cloud.voxel;
        final int minHits = p.minVoxelHits;
        cloud.forEach((ix, iy, iz, c) -> {
            if (c >= minHits && nv[0] < total) {
                int k = nv[0]++;
                vx[k] = (ix + 0.5f) * vs;
                vy[k] = (iy + 0.5f) * vs;
                vz[k] = (iz + 0.5f) * vs;
            }
        });
        final int n = nv[0];

        // Altura típica de la cámara
        int nPath = path.length / 3;
        float[] camY = new float[nPath + samples.size()];
        int nc = 0;
        for (int i = 0; i < nPath; i++) camY[nc++] = path[i * 3 + 1];
        for (Sample s : samples) camY[nc++] = s.y;
        float camMed;
        if (nc > 0) camMed = median(camY, nc);
        else if (n > 0) camMed = median(vy, n) + 0.5f;
        else camMed = 0f;

        // ---------- 2. Suelo y techo ----------
        report(prog, "Buscando suelo y techo");
        float floorHist = findPeak(vy, n, camMed - 2.4f, camMed - 0.2f, vs, 0.35f, 30, false);
        boolean hintOk = !Float.isNaN(floorHint) && floorHint > camMed - 2.4f && floorHint < camMed - 0.2f;
        float floorY;
        if (hintOk && !Float.isNaN(floorHist)) floorY = Math.min(floorHint, floorHist);
        else if (hintOk) floorY = floorHint;
        else if (!Float.isNaN(floorHist)) floorY = floorHist;
        else floorY = camMed - 1.3f;
        float ceilHist = findPeak(vy, n, floorY + 1.9f, floorY + 3.6f, vs, 0.35f, 20, true);
        r.floorY = floorY;
        r.ceilingMeasured = !Float.isNaN(ceilHist);
        r.ceilingY = r.ceilingMeasured ? ceilHist : floorY + p.defaultRoomHeight;
        float ceilH = r.ceilingY - floorY;

        // ---------- 3. Límites de la rejilla ----------
        float pMinX = Float.POSITIVE_INFINITY, pMaxX = Float.NEGATIVE_INFINITY;
        float pMinZ = Float.POSITIVE_INFINITY, pMaxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < nPath; i++) {
            float x = path[i * 3], z = path[i * 3 + 2];
            pMinX = Math.min(pMinX, x);
            pMaxX = Math.max(pMaxX, x);
            pMinZ = Math.min(pMinZ, z);
            pMaxZ = Math.max(pMaxZ, z);
        }
        for (Sample s : samples) {
            pMinX = Math.min(pMinX, s.x);
            pMaxX = Math.max(pMaxX, s.x);
            pMinZ = Math.min(pMinZ, s.z);
            pMaxZ = Math.max(pMaxZ, s.z);
        }
        if (pMinX > pMaxX) { // sin recorrido: usar los puntos
            if (n == 0) {
                pMinX = pMinZ = -1f;
                pMaxX = pMaxZ = 1f;
            } else {
                float[] xs = Arrays.copyOf(vx, n), zs = Arrays.copyOf(vz, n);
                Arrays.sort(xs);
                Arrays.sort(zs);
                pMinX = xs[(int) (n * 0.02f)];
                pMaxX = xs[(int) (n * 0.98f)];
                pMinZ = zs[(int) (n * 0.02f)];
                pMaxZ = zs[(int) (n * 0.98f)];
            }
        }
        float bx0 = pMinX - p.pathMargin, bx1 = pMaxX + p.pathMargin;
        float bz0 = pMinZ - p.pathMargin, bz1 = pMaxZ + p.pathMargin;
        // Ajustar a donde realmente hay puntos
        float qMinX = Float.POSITIVE_INFINITY, qMaxX = Float.NEGATIVE_INFINITY;
        float qMinZ = Float.POSITIVE_INFINITY, qMaxZ = Float.NEGATIVE_INFINITY;
        for (int k = 0; k < n; k++) {
            float h = vy[k] - floorY;
            if (h < -0.15f || h > ceilH) continue;
            if (vx[k] < bx0 || vx[k] > bx1 || vz[k] < bz0 || vz[k] > bz1) continue;
            qMinX = Math.min(qMinX, vx[k]);
            qMaxX = Math.max(qMaxX, vx[k]);
            qMinZ = Math.min(qMinZ, vz[k]);
            qMaxZ = Math.max(qMaxZ, vz[k]);
        }
        if (qMinX <= qMaxX) {
            bx0 = Math.max(bx0, qMinX - 0.3f);
            bx1 = Math.min(bx1, qMaxX + 0.3f);
            bz0 = Math.max(bz0, qMinZ - 0.3f);
            bz1 = Math.min(bz1, qMaxZ + 0.3f);
        }
        bx0 = Math.min(bx0, pMinX - 0.5f);
        bx1 = Math.max(bx1, pMaxX + 0.5f);
        bz0 = Math.min(bz0, pMinZ - 0.5f);
        bz1 = Math.max(bz1, pMaxZ + 0.5f);
        if (bx1 - bx0 > p.maxMapSize) {
            float c = 0.5f * (pMinX + pMaxX);
            bx0 = c - p.maxMapSize / 2;
            bx1 = c + p.maxMapSize / 2;
        }
        if (bz1 - bz0 > p.maxMapSize) {
            float c = 0.5f * (pMinZ + pMaxZ);
            bz0 = c - p.maxMapSize / 2;
            bz1 = c + p.maxMapSize / 2;
        }
        final float cell = p.cell;
        final int W = Math.max(1, (int) Math.ceil((bx1 - bx0) / cell));
        final int H = Math.max(1, (int) Math.ceil((bz1 - bz0) / cell));
        r.originX = bx0;
        r.originZ = bz0;
        r.width = W;
        r.height = H;
        final int N = W * H;

        // ---------- 4. Qué alturas hay en cada celda ----------
        report(prog, "Clasificando paredes y objetos");
        float[] minH = new float[N], maxH = new float[N];
        Arrays.fill(minH, Float.NaN);
        Arrays.fill(maxH, Float.NaN);
        int[] cFloor = new int[N], cLow = new int[N], cMid = new int[N], cHigh = new int[N];
        float hiCut = ceilH - 0.12f;
        for (int k = 0; k < n; k++) {
            float h = vy[k] - floorY;
            if (h < -0.15f || h > hiCut) continue;
            int cx = (int) Math.floor((vx[k] - bx0) / cell);
            int cz = (int) Math.floor((vz[k] - bz0) / cell);
            if (cx < 0 || cz < 0 || cx >= W || cz >= H) continue;
            int i = cz * W + cx;
            if (h < 0.06f) {
                cFloor[i]++;
            } else {
                if (Float.isNaN(minH[i]) || h < minH[i]) minH[i] = h;
                if (Float.isNaN(maxH[i]) || h > maxH[i]) maxH[i] = h;
                if (h < 0.6f) cLow[i]++;
                else if (h < 1.4f) cMid[i]++;
                else cHigh[i]++;
            }
        }
        r.minH = minH;
        r.maxH = maxH;

        byte[] type = new byte[N];
        float wallTop = Math.max(p.wallMinTop, ceilH - p.wallTopBelowCeiling);
        for (int i = 0; i < N; i++) {
            int above = cLow[i] + cMid[i] + cHigh[i];
            if (cHigh[i] >= 2 && maxH[i] >= wallTop && maxH[i] - minH[i] >= p.wallMinExtent) {
                type[i] = MapResult.WALL;
            } else if (above >= 2 && maxH[i] >= 0.08f) {
                type[i] = MapResult.OBJECT;
            } else if (cFloor[i] >= 1) {
                type[i] = MapResult.FREE;
            }
        }
        // Paredes aisladas = ruido
        for (int z = 0; z < H; z++) {
            for (int x = 0; x < W; x++) {
                int i = z * W + x;
                if (type[i] != MapResult.WALL) continue;
                boolean nb = false;
                for (int dz = -1; dz <= 1 && !nb; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dz == 0) continue;
                        int xx = x + dx, zz = z + dz;
                        if (xx < 0 || zz < 0 || xx >= W || zz >= H) continue;
                        if (type[zz * W + xx] == MapResult.WALL) {
                            nb = true;
                            break;
                        }
                    }
                }
                if (!nb) type[i] = MapResult.OBJECT;
            }
        }
        // Por donde ha pasado la persona hay suelo libre
        for (int i = 0; i < nPath; i++) {
            int cx = (int) Math.floor((path[i * 3] - bx0) / cell);
            int cz = (int) Math.floor((path[i * 3 + 2] - bz0) / cell);
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = cx + dx, zz = cz + dz;
                    if (xx < 0 || zz < 0 || xx >= W || zz >= H) continue;
                    if (type[zz * W + xx] == MapResult.UNKNOWN) type[zz * W + xx] = MapResult.FREE;
                }
            }
        }
        // Motas sueltas = ruido (demasiado pequeñas para ser un objeto, ver extractObjects)
        removeSpecks(type, W, H, MapResult.OBJECT, p.minSpeckCells);
        removeSpecks(type, W, H, MapResult.FREE, p.minSpeckCells);
        r.type = type;
        r.outside = outsideMask(type, W, H);

        // ---------- 5. Paredes como segmentos ----------
        report(prog, "Trazando paredes");
        extractWalls(r);
        snapCorners(r.walls, 0.45f);

        // ---------- 6. Objetos ----------
        report(prog, "Midiendo objetos");
        extractObjects(r, vx, vy, vz, n, floorY, hiCut, cFloor, vs);

        // ---------- 7. Mapas de calor ----------
        report(prog, "Interpolando la señal");
        interpolate(r, samples, p);

        // ---------- 8. Resúmenes ----------
        int known = 0;
        for (byte t : type) if (t == MapResult.FREE || t == MapResult.OBJECT) known++;
        r.mappedArea = known * cell * cell;
        float pl = 0f;
        float[] pxz = new float[nPath * 2];
        for (int i = 0; i < nPath; i++) {
            pxz[i * 2] = path[i * 3];
            pxz[i * 2 + 1] = path[i * 3 + 2];
            if (i > 0) pl += (float) Math.hypot(path[i * 3] - path[i * 3 - 3], path[i * 3 + 2] - path[i * 3 - 1]);
        }
        r.pathXZ = pxz;
        r.pathLength = pl;
        float wl = 0f;
        for (WallSegment w : r.walls) wl += w.length();
        r.wallLength = wl;
        for (Metric m : Metric.values()) r.stats[m.ordinal()] = MetricStats.of(m, samples);
        report(prog, "Listo");
        return r;
    }

    // ------------------------------------------------------------------------------------

    /**
     * Histograma de alturas entre lo y hi. Devuelve el centro (refinado) del primer pico
     * con masa >= frac * máximo (el más bajo, o el más alto si highest).
     */
    static float findPeak(float[] ys, int n, float lo, float hi, float bin, float frac, int minMass, boolean highest) {
        if (hi <= lo || n == 0) return Float.NaN;
        int nb = (int) Math.ceil((hi - lo) / bin);
        int[] hist = new int[nb];
        for (int k = 0; k < n; k++) {
            float y = ys[k];
            if (y < lo || y >= hi) continue;
            int b = (int) ((y - lo) / bin);
            if (b >= 0 && b < nb) hist[b]++;
        }
        int max = 0;
        for (int h : hist) max = Math.max(max, h);
        if (max < minMass) return Float.NaN;
        int thr = Math.max(minMass, Math.round(frac * max));
        int chosen = -1;
        if (highest) {
            for (int b = nb - 1; b >= 0; b--) if (hist[b] >= thr) {
                chosen = b;
                break;
            }
        } else {
            for (int b = 0; b < nb; b++) if (hist[b] >= thr) {
                chosen = b;
                break;
            }
        }
        if (chosen < 0) return Float.NaN;
        // Afinar: subir al máximo local contiguo y promediar con vecinos
        while (chosen + 1 < nb && hist[chosen + 1] > hist[chosen] && !highest) chosen++;
        while (chosen - 1 >= 0 && hist[chosen - 1] > hist[chosen] && highest) chosen--;
        double sw = 0, s = 0;
        for (int b = Math.max(0, chosen - 1); b <= Math.min(nb - 1, chosen + 1); b++) {
            double c = lo + (b + 0.5) * bin;
            sw += hist[b];
            s += hist[b] * c;
        }
        return (float) (s / sw);
    }

    static float median(float[] a, int n) {
        float[] c = Arrays.copyOf(a, n);
        Arrays.sort(c);
        return c[n / 2];
    }

    private static double angleDiffMod90(double a, double b) {
        double d = (a - b) % (Math.PI / 2);
        if (d > Math.PI / 4) d -= Math.PI / 2;
        if (d <= -Math.PI / 4) d += Math.PI / 2;
        return d;
    }

    // ---------------------------------- Paredes ----------------------------------------

    private static void extractWalls(MapResult r) {
        final int W = r.width, H = r.height;
        int count = 0;
        for (byte t : r.type) if (t == MapResult.WALL) count++;
        if (count < 8) return;
        double[] xs = new double[count], ys = new double[count];
        int k = 0;
        for (int z = 0; z < H; z++) {
            for (int x = 0; x < W; x++) {
                if (r.type[z * W + x] == MapResult.WALL) {
                    xs[k] = x + 0.5;
                    ys[k] = z + 0.5;
                    k++;
                }
            }
        }
        boolean[] alive = new boolean[count];
        Arrays.fill(alive, true);
        final int NT = 180;
        double[] cs = new double[NT], sn = new double[NT];
        for (int t = 0; t < NT; t++) {
            double a = Math.PI * t / NT;
            cs[t] = Math.cos(a);
            sn[t] = Math.sin(a);
        }
        int D = (int) Math.ceil(Math.hypot(W, H)) + 2;
        int NR = 2 * D + 1;
        int[] acc = new int[NT * NR];
        final int minInliers = 8;
        final double tol = 1.5;
        double dominant = Double.NaN;
        int[] inl = new int[count];

        for (int iter = 0; iter < 80; iter++) {
            Arrays.fill(acc, 0);
            int remaining = 0;
            for (int i = 0; i < count; i++) {
                if (!alive[i]) continue;
                remaining++;
                for (int t = 0; t < NT; t++) {
                    int rr = (int) Math.round(xs[i] * cs[t] + ys[i] * sn[t]) + D;
                    acc[t * NR + rr]++;
                }
            }
            if (remaining < minInliers) break;
            int best = 0;
            for (int i = 1; i < acc.length; i++) if (acc[i] > acc[best]) best = i;
            if (acc[best] < minInliers) break;
            double theta = Math.PI * (best / NR) / NT;
            double rho = (best % NR) - D;

            // Inliers de la recta encontrada
            int ni = collectInliers(xs, ys, alive, count, theta, rho, tol, inl);
            if (ni < minInliers) { // no debería pasar; evita bucles
                for (int j = 0; j < ni; j++) alive[inl[j]] = false;
                continue;
            }
            // Ajuste fino: ángulo por PCA de los inliers
            double mx = 0, my = 0;
            for (int j = 0; j < ni; j++) {
                mx += xs[inl[j]];
                my += ys[inl[j]];
            }
            mx /= ni;
            my /= ni;
            double sxx = 0, syy = 0, sxy = 0;
            for (int j = 0; j < ni; j++) {
                double dx = xs[inl[j]] - mx, dy = ys[inl[j]] - my;
                sxx += dx * dx;
                syy += dy * dy;
                sxy += dx * dy;
            }
            double dirAng = 0.5 * Math.atan2(2 * sxy, sxx - syy); // dirección de la recta
            double th2 = dirAng + Math.PI / 2; // normal
            // Alinear con la orientación dominante (casas casi siempre en ángulo recto)
            if (Double.isNaN(dominant)) {
                if (ni >= 20) dominant = th2;
            } else {
                double d = angleDiffMod90(th2, dominant);
                if (Math.abs(d) <= Math.toRadians(8)) th2 -= d;
            }
            double rho2 = mx * Math.cos(th2) + my * Math.sin(th2);
            int[] inl2 = new int[count];
            int ni2 = collectInliers(xs, ys, alive, count, th2, rho2, tol, inl2);
            if (ni2 >= 0.6 * ni) {
                theta = th2;
                rho = rho2;
                inl = inl2;
                ni = ni2;
            }
            // Partir en tramos continuos a lo largo de la recta
            double ct = Math.cos(theta), st = Math.sin(theta);
            double[] s = new double[ni];
            for (int j = 0; j < ni; j++) s[j] = -xs[inl[j]] * st + ys[inl[j]] * ct;
            Arrays.sort(s);
            int start = 0;
            for (int j = 1; j <= ni; j++) {
                if (j == ni || s[j] - s[j - 1] > 4.0) {
                    double s0 = s[start], s1 = s[j - 1];
                    int cnt = j - start;
                    if (s1 - s0 >= 5.0 && cnt >= 5) {
                        double ax = rho * ct - s0 * st, ay = rho * st + s0 * ct;
                        double bx = rho * ct - s1 * st, by = rho * st + s1 * ct;
                        r.walls.add(new WallSegment(r.worldX((float) ax), r.worldZ((float) ay),
                                r.worldX((float) bx), r.worldZ((float) by)));
                    }
                    start = j;
                }
            }
            for (int j = 0; j < ni; j++) alive[inl[j]] = false;
        }
        r.dominantAngle = dominant;
    }

    /**
     * Prolonga o recorta los extremos de pared hasta la intersección con una pared
     * perpendicular cercana, para que las esquinas y uniones en T queden cerradas.
     */
    static void snapCorners(List<WallSegment> walls, float snap) {
        int n = walls.size();
        float[][] s = new float[n][];
        for (int i = 0; i < n; i++) {
            WallSegment w = walls.get(i);
            s[i] = new float[]{w.x1, w.z1, w.x2, w.z2};
        }
        for (int i = 0; i < n; i++) {
            for (int end = 0; end < 2; end++) {
                float ex = s[i][end * 2], ez = s[i][end * 2 + 1];
                float bestD = snap, bx = Float.NaN, bz = Float.NaN;
                for (int j = 0; j < n; j++) {
                    if (j == i) continue;
                    float[] a = s[i], b = s[j];
                    double dax = a[2] - a[0], daz = a[3] - a[1], dbx = b[2] - b[0], dbz = b[3] - b[1];
                    double la = Math.hypot(dax, daz), lb = Math.hypot(dbx, dbz);
                    if (la < 1e-6 || lb < 1e-6) continue;
                    double cross = dax * dbz - daz * dbx;
                    if (Math.abs(cross) / (la * lb) < 0.7) continue; // casi paralelas
                    double t = ((b[0] - a[0]) * dbz - (b[1] - a[1]) * dbx) / cross;
                    double px = a[0] + t * dax, pz = a[1] + t * daz;
                    double d = Math.hypot(px - ex, pz - ez);
                    if (d >= bestD) continue;
                    double tb = ((px - b[0]) * dbx + (pz - b[1]) * dbz) / lb;
                    if (tb < -snap || tb > lb + snap) continue;
                    bestD = (float) d;
                    bx = (float) px;
                    bz = (float) pz;
                }
                if (!Float.isNaN(bx)) {
                    s[i][end * 2] = bx;
                    s[i][end * 2 + 1] = bz;
                }
            }
        }
        walls.clear();
        for (float[] a : s) walls.add(new WallSegment(a[0], a[1], a[2], a[3]));
    }

    /** Celdas desconocidas conectadas con el borde: lo que queda fuera de la vivienda. */
    static boolean[] outsideMask(byte[] type, int W, int H) {
        boolean[] out = new boolean[W * H];
        int[] q = new int[W * H];
        int qt = 0;
        for (int x = 0; x < W; x++) {
            int a = x, b = (H - 1) * W + x;
            if (type[a] == MapResult.UNKNOWN && !out[a]) {
                out[a] = true;
                q[qt++] = a;
            }
            if (type[b] == MapResult.UNKNOWN && !out[b]) {
                out[b] = true;
                q[qt++] = b;
            }
        }
        for (int z = 0; z < H; z++) {
            int a = z * W, b = z * W + W - 1;
            if (type[a] == MapResult.UNKNOWN && !out[a]) {
                out[a] = true;
                q[qt++] = a;
            }
            if (type[b] == MapResult.UNKNOWN && !out[b]) {
                out[b] = true;
                q[qt++] = b;
            }
        }
        int qh = 0;
        int[] dxs = {1, -1, 0, 0}, dzs = {0, 0, 1, -1};
        while (qh < qt) {
            int u = q[qh++];
            int ux = u % W, uz = u / W;
            for (int k = 0; k < 4; k++) {
                int xx = ux + dxs[k], zz = uz + dzs[k];
                if (xx < 0 || zz < 0 || xx >= W || zz >= H) continue;
                int v = zz * W + xx;
                if (!out[v] && type[v] == MapResult.UNKNOWN) {
                    out[v] = true;
                    q[qt++] = v;
                }
            }
        }
        return out;
    }

    private static int collectInliers(double[] xs, double[] ys, boolean[] alive, int count,
                                      double theta, double rho, double tol, int[] out) {
        double c = Math.cos(theta), s = Math.sin(theta);
        int n = 0;
        for (int i = 0; i < count; i++) {
            if (!alive[i]) continue;
            if (Math.abs(xs[i] * c + ys[i] * s - rho) <= tol) out[n++] = i;
        }
        return n;
    }

    /** Pasa a desconocidos los grupos conectados (8 vecinos) de celdas kind con menos de minCells. */
    static void removeSpecks(byte[] type, int W, int H, byte kind, int minCells) {
        if (minCells <= 1) return;
        int N = W * H;
        boolean[] seen = new boolean[N];
        int[] queue = new int[N];
        for (int seed = 0; seed < N; seed++) {
            if (type[seed] != kind || seen[seed]) continue;
            int qh = 0, qt = 0;
            queue[qt++] = seed;
            seen[seed] = true;
            while (qh < qt) {
                int u = queue[qh++];
                int ux = u % W, uz = u / W;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = ux + dx, zz = uz + dz;
                        if (xx < 0 || zz < 0 || xx >= W || zz >= H) continue;
                        int v = zz * W + xx;
                        if (type[v] == kind && !seen[v]) {
                            seen[v] = true;
                            queue[qt++] = v;
                        }
                    }
                }
            }
            if (qt < minCells) {
                for (int j = 0; j < qt; j++) type[queue[j]] = MapResult.UNKNOWN;
            }
        }
    }

    // ---------------------------------- Objetos ----------------------------------------

    private static void extractObjects(MapResult r, float[] vx, float[] vy, float[] vz, int n,
                                       float floorY, float hiCut, int[] cFloor, float voxel) {
        final int W = r.width, H = r.height, N = W * H;
        final float cell = r.cell;

        // 1) Grupos de celdas "objeto" conectadas (8 vecinos)
        int[] label = new int[N];
        Arrays.fill(label, -1);
        int[] queue = new int[N];
        List<int[]> comps = new ArrayList<>();
        for (int seed = 0; seed < N; seed++) {
            if (r.type[seed] != MapResult.OBJECT || label[seed] >= 0) continue;
            int id = comps.size();
            int qh = 0, qt = 0;
            queue[qt++] = seed;
            label[seed] = id;
            while (qh < qt) {
                int u = queue[qh++];
                int ux = u % W, uz = u / W;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = ux + dx, zz = uz + dz;
                        if (xx < 0 || zz < 0 || xx >= W || zz >= H) continue;
                        int v = zz * W + xx;
                        if (r.type[v] == MapResult.OBJECT && label[v] < 0) {
                            label[v] = id;
                            queue[qt++] = v;
                        }
                    }
                }
            }
            comps.add(Arrays.copyOf(queue, qt));
        }
        int nComp = comps.size();
        if (nComp == 0) return;

        // 2) Repartir los puntos 3D entre los grupos (las medidas salen de los puntos,
        //    no de la rejilla, que redondea al alza)
        int[] pcount = new int[nComp];
        int[] pcomp = new int[n];
        for (int k = 0; k < n; k++) {
            pcomp[k] = -1;
            float h = vy[k] - floorY;
            if (h < 0.06f || h > hiCut) continue;
            int cx = (int) Math.floor((vx[k] - r.originX) / cell);
            int cz = (int) Math.floor((vz[k] - r.originZ) / cell);
            if (cx < 0 || cz < 0 || cx >= W || cz >= H) continue;
            int c = label[cz * W + cx];
            if (c >= 0) {
                pcomp[k] = c;
                pcount[c]++;
            }
        }
        int[] start = new int[nComp + 1];
        for (int c = 0; c < nComp; c++) start[c + 1] = start[c] + pcount[c];
        int[] fill = Arrays.copyOf(start, nComp);
        int[] order = new int[start[nComp]];
        for (int k = 0; k < n; k++) if (pcomp[k] >= 0) order[fill[pcomp[k]]++] = k;

        // 3) Medir cada grupo
        List<DetectedObject> found = new ArrayList<>();
        for (int c = 0; c < nComp; c++) {
            int[] cells = comps.get(c);
            int np = pcount[c];
            if (cells.length < 4 || np < 6) continue;

            float top = 0f, minAll = Float.POSITIVE_INFINITY;
            float[] mins = new float[cells.length];
            float[] elevMins = new float[cells.length];
            int nm = 0, ne = 0;
            for (int u : cells) {
                if (!Float.isNaN(r.maxH[u])) top = Math.max(top, r.maxH[u]);
                if (!Float.isNaN(r.minH[u])) {
                    mins[nm++] = r.minH[u];
                    minAll = Math.min(minAll, r.minH[u]);
                    if (r.minH[u] > 0.35f && cFloor[u] > 0) elevMins[ne++] = r.minH[u];
                }
            }
            if (nm == 0) continue;
            float medMin = median(mins, nm);
            if (medMin > 1.8f) continue; // dintel de puerta o estructura junto al techo
            boolean elevated = ne >= 0.4f * cells.length;

            // Orientación por componentes principales de los puntos
            double mx = 0, mz = 0;
            for (int j = start[c]; j < start[c + 1]; j++) {
                mx += vx[order[j]];
                mz += vz[order[j]];
            }
            mx /= np;
            mz /= np;
            double sxx = 0, szz = 0, sxz = 0;
            for (int j = start[c]; j < start[c + 1]; j++) {
                double dx = vx[order[j]] - mx, dz = vz[order[j]] - mz;
                sxx += dx * dx;
                szz += dz * dz;
                sxz += dx * dz;
            }
            double ang = 0.5 * Math.atan2(2 * sxz, sxx - szz);
            if (!Double.isNaN(r.dominantAngle)) {
                double d = angleDiffMod90(ang, r.dominantAngle);
                if (Math.abs(d) <= Math.toRadians(12)) ang -= d;
            }
            double ux = Math.cos(ang), uz = Math.sin(ang);
            float[] pu = new float[np], pv = new float[np];
            for (int j = 0; j < np; j++) {
                int k = order[start[c] + j];
                pu[j] = (float) (vx[k] * ux + vz[k] * uz);
                pv[j] = (float) (-vx[k] * uz + vz[k] * ux);
            }
            Arrays.sort(pu);
            Arrays.sort(pv);
            int lo = (int) Math.floor(0.02 * (np - 1)), hi = (int) Math.ceil(0.98 * (np - 1));
            double u0 = pu[lo], u1 = pu[hi], v0 = pv[lo], v1 = pv[hi];
            double len = u1 - u0, wid = v1 - v0;
            double cu = 0.5 * (u0 + u1), cv = 0.5 * (v0 + v1);
            if (wid > len) {
                double t = len;
                len = wid;
                wid = t;
                ang += Math.PI / 2;
            }
            DetectedObject o = new DetectedObject();
            o.cx = (float) (cu * ux - cv * uz);
            o.cz = (float) (cu * uz + cv * ux);
            o.length = (float) len;
            o.width = (float) wid;
            o.angle = (float) ang;
            o.height = top;
            o.elevated = elevated;
            o.bottom = elevated ? median(elevMins, ne) : Math.max(0f, minAll);
            o.area = cells.length * cell * cell;
            if (o.area < 0.06f || o.width < 0.12f || o.height < 0.10f) continue;
            found.add(o);
        }
        found.sort((a, b) -> Float.compare(b.area, a.area));
        int id = 1;
        for (DetectedObject o : found) {
            if (id > 60) break;
            o.id = id++;
            r.objects.add(o);
        }
    }

    // ------------------------------- Interpolación -------------------------------------

    private static void interpolate(MapResult r, List<Sample> samples, Params p) {
        final int W = r.width, H = r.height, N = W * H, M = Metric.COUNT;
        final float cell = r.cell;
        r.heat = new float[M][N];
        r.nearest = new float[N];
        Arrays.fill(r.nearest, Float.POSITIVE_INFINITY);
        for (float[] h : r.heat) Arrays.fill(h, Float.NaN);
        if (samples.isEmpty()) return;

        // Agrupar medidas cercanas (mediana por grupo) para que quedarse quieto
        // en un punto no pese más que el resto del recorrido.
        Map<Long, List<Sample>> bins = new HashMap<>();
        for (Sample s : samples) {
            long key = (((long) Math.floor(s.x / p.anchorBin)) << 32) ^ ((long) Math.floor(s.z / p.anchorBin) & 0xffffffffL);
            bins.computeIfAbsent(key, kk -> new ArrayList<>()).add(s);
        }
        float[][] num = new float[M][N], den = new float[M][N];
        float[] dist = new float[N];
        Arrays.fill(dist, Float.POSITIVE_INFINITY);
        int[] touched = new int[N];
        Heap heap = new Heap(1024);
        final float R = p.maxInterpDist / cell;
        final float pen = p.wallPenalty / cell;
        final float SQ2 = (float) Math.sqrt(2);
        float[] vals = new float[M];
        float[] tmp = new float[samples.size()];

        for (List<Sample> group : bins.values()) {
            double ax = 0, az = 0;
            for (Sample s : group) {
                ax += s.x;
                az += s.z;
            }
            ax /= group.size();
            az /= group.size();
            boolean any = false;
            for (int m = 0; m < M; m++) {
                int c = 0;
                for (Sample s : group) if (!Float.isNaN(s.v[m])) tmp[c++] = s.v[m];
                vals[m] = c == 0 ? Float.NaN : median(tmp, c);
                any |= c > 0;
            }
            if (!any) continue;
            int sx = (int) Math.floor((ax - r.originX) / cell);
            int sz = (int) Math.floor((az - r.originZ) / cell);
            if (sx < 0 || sz < 0 || sx >= W || sz >= H) continue;
            int src = sz * W + sx;

            int nt = 0;
            heap.clear();
            dist[src] = 0f;
            touched[nt++] = src;
            heap.push(src, 0f);
            while (!heap.isEmpty()) {
                float d = heap.topKey();
                int u = heap.pop();
                if (d > dist[u]) continue;
                float dm = d * cell;
                float w = 1f / ((dm + 0.25f) * (dm + 0.25f));
                for (int m = 0; m < M; m++) {
                    if (!Float.isNaN(vals[m])) {
                        num[m][u] += w * vals[m];
                        den[m][u] += w;
                    }
                }
                if (dm < r.nearest[u]) r.nearest[u] = dm;
                int ux = u % W, uz = u / W;
                boolean uWall = r.type[u] == MapResult.WALL;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dz == 0) continue;
                        int xx = ux + dx, zz = uz + dz;
                        if (xx < 0 || zz < 0 || xx >= W || zz >= H) continue;
                        int v = zz * W + xx;
                        float nd = d + ((dx != 0 && dz != 0) ? SQ2 : 1f);
                        if (!uWall && r.type[v] == MapResult.WALL) nd += pen;
                        if (nd > R || nd >= dist[v]) continue;
                        if (dist[v] == Float.POSITIVE_INFINITY) touched[nt++] = v;
                        dist[v] = nd;
                        heap.push(v, nd);
                    }
                }
            }
            for (int j = 0; j < nt; j++) dist[touched[j]] = Float.POSITIVE_INFINITY;
        }
        for (int m = 0; m < M; m++) {
            for (int i = 0; i < N; i++) {
                if (den[m][i] > 0f) r.heat[m][i] = num[m][i] / den[m][i];
            }
        }
    }

    /** Montículo binario mínimo de (celda, distancia) sin objetos por entrada. */
    private static final class Heap {
        int[] idx;
        float[] key;
        int size;

        Heap(int cap) {
            idx = new int[cap];
            key = new float[cap];
        }

        void clear() {
            size = 0;
        }

        boolean isEmpty() {
            return size == 0;
        }

        float topKey() {
            return key[0];
        }

        void push(int i, float k) {
            if (size == idx.length) {
                idx = Arrays.copyOf(idx, size * 2);
                key = Arrays.copyOf(key, size * 2);
            }
            int c = size++;
            while (c > 0) {
                int pnt = (c - 1) >> 1;
                if (key[pnt] <= k) break;
                idx[c] = idx[pnt];
                key[c] = key[pnt];
                c = pnt;
            }
            idx[c] = i;
            key[c] = k;
        }

        int pop() {
            int top = idx[0];
            int li = idx[--size];
            float lk = key[size];
            int c = 0;
            while (true) {
                int l = 2 * c + 1;
                if (l >= size) break;
                int rr = l + 1;
                int m = (rr < size && key[rr] < key[l]) ? rr : l;
                if (key[m] >= lk) break;
                idx[c] = idx[m];
                key[c] = key[m];
                c = m;
            }
            if (size > 0) {
                idx[c] = li;
                key[c] = lk;
            }
            return top;
        }
    }
}
