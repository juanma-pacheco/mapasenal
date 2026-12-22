package app.mapasenal.core;

import java.util.Arrays;

/**
 * Altura del suelo por zonas, para viviendas con varios niveles (escalones, un patio más bajo)
 * y para la deriva vertical del seguimiento. En cada baldosa de la rejilla el suelo se busca
 * cerca de donde debería estar según la altura a la que se llevaba el móvil al pasar por ahí.
 */
public final class LocalFloor {
    /** Baldosas con menos puntos del recorrido que esto no dan la altura de la cámara (agacharse un momento). */
    static final int MIN_PATH_POINTS = 5;
    /** Cuánto puede separarse el suelo visto de lo esperado por la altura de la cámara. */
    static final float SEARCH = 0.3f;
    /** Margen alrededor del recorrido: algo más que el alcance de la profundidad. */
    static final float MARGIN = 4f;

    public final float x0, z0, tile;
    public final int width, height;
    /** Altura del suelo en el centro de cada baldosa (fila z, columna x). */
    public final float[] floor;
    /** Altura típica de la cámara sobre el suelo. */
    public final float cameraHeight;

    /** Suelos de las baldosas por las que pasó el recorrido. */
    private final float[] walkedFloors;

    private LocalFloor(float x0, float z0, float tile, int w, int h, float[] floor, float cameraHeight,
                       float[] walkedFloors) {
        this.walkedFloors = walkedFloors;
        this.x0 = x0;
        this.z0 = z0;
        this.tile = tile;
        this.width = w;
        this.height = h;
        this.floor = floor;
        this.cameraHeight = cameraHeight;
    }

    /**
     * Devuelve null si no hay recorrido o no se encuentra el suelo; entonces se usa un suelo
     * único para toda la medición.
     */
    public static LocalFloor estimate(float[] vx, float[] vy, float[] vz, int n, float[] path,
                                      float tile, float voxel) {
        int np = path.length / 3;
        if (np < MIN_PATH_POINTS || n == 0) return null;
        // La rejilla cubre el recorrido más el alcance de la profundidad; lo de fuera usa el borde
        float minX = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < np; i++) {
            minX = Math.min(minX, path[i * 3]);
            maxX = Math.max(maxX, path[i * 3]);
            minZ = Math.min(minZ, path[i * 3 + 2]);
            maxZ = Math.max(maxZ, path[i * 3 + 2]);
        }
        minX -= MARGIN;
        minZ -= MARGIN;
        maxX += MARGIN;
        maxZ += MARGIN;
        int w = (int) Math.floor((maxX - minX) / tile) + 1;
        int h = (int) Math.floor((maxZ - minZ) / tile) + 1;
        if ((long) w * h > 1_000_000) return null;
        int N = w * h;

        // 1) Altura de la cámara en cada baldosa: mediana de los puntos del recorrido
        int[] pc = new int[N];
        for (int i = 0; i < np; i++) pc[cell(path[i * 3], path[i * 3 + 2], minX, minZ, tile, w, h)]++;
        int[] start = new int[N + 1];
        for (int c = 0; c < N; c++) start[c + 1] = start[c] + pc[c];
        float[] ys = new float[np];
        int[] fill = Arrays.copyOf(start, N);
        for (int i = 0; i < np; i++) ys[fill[cell(path[i * 3], path[i * 3 + 2], minX, minZ, tile, w, h)]++] = path[i * 3 + 1];
        float[] cam = new float[N];
        Arrays.fill(cam, Float.NaN);
        boolean any = false;
        for (int c = 0; c < N; c++) {
            if (pc[c] < MIN_PATH_POINTS) continue;
            cam[c] = MapBuilder.median(Arrays.copyOfRange(ys, start[c], start[c + 1]), pc[c]);
            any = true;
        }
        if (!any) return null;
        boolean[] walked = new boolean[N];
        for (int c = 0; c < N; c++) walked[c] = !Float.isNaN(cam[c]);
        spread(cam, w, h);

        // 2) Altura de la cámara sobre el suelo, con todos los puntos referidos a su baldosa
        float[] rel = new float[n];
        for (int k = 0; k < n; k++) rel[k] = vy[k] - cam[cell(vx[k], vz[k], minX, minZ, tile, w, h)];
        float floorRel = MapBuilder.findPeak(rel, n, -2.4f, -0.2f, voxel, 0.35f, 30, false);
        if (Float.isNaN(floorRel)) return null;

        // 3) En cada baldosa, el suelo visto cerca del esperado; si no se ve, el esperado
        int[] vcount = new int[N];
        int[] vcell = new int[n];
        for (int k = 0; k < n; k++) {
            vcell[k] = cell(vx[k], vz[k], minX, minZ, tile, w, h);
            vcount[vcell[k]]++;
        }
        int[] vstart = new int[N + 1];
        for (int c = 0; c < N; c++) vstart[c + 1] = vstart[c] + vcount[c];
        float[] vys = new float[n];
        int[] vfill = Arrays.copyOf(vstart, N);
        for (int k = 0; k < n; k++) vys[vfill[vcell[k]]++] = vy[k];
        float[] floor = new float[N];
        boolean[] seen = new boolean[N];
        for (int c = 0; c < N; c++) {
            float expected = cam[c] + floorRel;
            float[] tileYs = Arrays.copyOfRange(vys, vstart[c], vstart[c + 1]);
            float f = MapBuilder.findPeak(tileYs, tileYs.length, expected - SEARCH, expected + SEARCH,
                    voxel, 0.35f, 15, false);
            seen[c] = !Float.isNaN(f);
            floor[c] = seen[c] ? f : expected;
        }
        // Un suelo visto manda sobre el esperado de las baldosas vecinas sin suelo visto
        float[] out = Arrays.copyOf(floor, N);
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                int c = z * w + x;
                if (seen[c]) continue;
                float s = 0;
                int m = 0;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, zz = z + dz;
                        if (xx < 0 || zz < 0 || xx >= w || zz >= h || !seen[zz * w + xx]) continue;
                        s += floor[zz * w + xx];
                        m++;
                    }
                }
                if (m > 0) out[c] = s / m;
            }
        }
        int nw = 0;
        float[] wf = new float[N];
        for (int c = 0; c < N; c++) if (walked[c]) wf[nw++] = out[c];
        return new LocalFloor(minX, minZ, tile, w, h, out, -floorRel, Arrays.copyOf(wf, nw));
    }

    /** Suelo en (x, z), interpolado entre los centros de las baldosas. */
    public float at(float x, float z) {
        float gx = (x - x0) / tile - 0.5f, gz = (z - z0) / tile - 0.5f;
        int ix = (int) Math.floor(gx), iz = (int) Math.floor(gz);
        float fx = gx - ix, fz = gz - iz;
        float a = get(ix, iz), b = get(ix + 1, iz), c = get(ix, iz + 1), d = get(ix + 1, iz + 1);
        return (a * (1 - fx) + b * fx) * (1 - fz) + (c * (1 - fx) + d * fx) * fz;
    }

    /**
     * Suelo bajo un punto: de los suelos de su baldosa y de las 8 vecinas, el más alto que no
     * quede por encima del punto (con un margen de tol). Así, junto a un escalón, lo que está
     * abajo se mide desde el suelo de abajo y lo de arriba desde el de arriba, sin repartir el
     * escalón entre las dos baldosas como haría una interpolación.
     */
    public float under(float x, float y, float z, float tol) {
        int cx = (int) Math.floor((x - x0) / tile), cz = (int) Math.floor((z - z0) / tile);
        float best = Float.NEGATIVE_INFINITY, lowest = Float.POSITIVE_INFINITY;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                float f = get(cx + dx, cz + dz);
                lowest = Math.min(lowest, f);
                if (f <= y + tol && f > best) best = f;
            }
        }
        return best == Float.NEGATIVE_INFINITY ? lowest : best;
    }

    /** Mediana de los suelos por donde se caminó: sirve de altura de referencia del suelo. */
    public float reference() {
        return MapBuilder.median(walkedFloors, walkedFloors.length);
    }

    /** Diferencia entre el suelo más alto y el más bajo por donde se caminó (percentiles 5 y 95). */
    public float levelSpread() {
        float[] c = Arrays.copyOf(walkedFloors, walkedFloors.length);
        Arrays.sort(c);
        return c[(int) (0.95f * (c.length - 1))] - c[(int) (0.05f * (c.length - 1))];
    }

    private float get(int x, int z) {
        x = Math.max(0, Math.min(width - 1, x));
        z = Math.max(0, Math.min(height - 1, z));
        return floor[z * width + x];
    }

    private static int cell(float x, float z, float x0, float z0, float tile, int w, int h) {
        int cx = Math.max(0, Math.min(w - 1, (int) Math.floor((x - x0) / tile)));
        int cz = Math.max(0, Math.min(h - 1, (int) Math.floor((z - z0) / tile)));
        return cz * w + cx;
    }

    /** Rellena las baldosas sin dato con la media de las vecinas ya rellenas, por capas. */
    static void spread(float[] v, int w, int h) {
        int N = w * h;
        boolean changed = true;
        float[] next = new float[N];
        while (changed) {
            changed = false;
            System.arraycopy(v, 0, next, 0, N);
            for (int z = 0; z < h; z++) {
                for (int x = 0; x < w; x++) {
                    int c = z * w + x;
                    if (!Float.isNaN(v[c])) continue;
                    float s = 0;
                    int m = 0;
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int xx = x + dx, zz = z + dz;
                            if (xx < 0 || zz < 0 || xx >= w || zz >= h) continue;
                            float u = v[zz * w + xx];
                            if (!Float.isNaN(u)) {
                                s += u;
                                m++;
                            }
                        }
                    }
                    if (m > 0) {
                        next[c] = s / m;
                        changed = true;
                    }
                }
            }
            System.arraycopy(next, 0, v, 0, N);
        }
    }
}
