package app.mapasenal.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Vivienda sintética para probar el procesado sin Android: paredes, puertas, muebles y router.
 * Simula lo que verían la cámara de profundidad y los sensores de señal en un recorrido.
 * La usan los tests de MapBuilder y el banco de pruebas tools/SyntheticTest.
 */
public final class SyntheticHouse {
    /** La casa no está alineada con el mundo AR. */
    public static final double ROT = Math.toRadians(20);
    public static final double TX = -3.0, TZ = 2.0;
    /** El AR empieza con la cámara a ~1.4 m del suelo. */
    public static final double FLOOR = -1.4;
    public static final double CEIL = 2.5;

    /** Paredes (planta local, metros): x1, z1, x2, z2, exterior (1) o interior (0). */
    public static final double[][] WALLS = {
            {0, 0, 8, 0, 1}, {8, 0, 8, 6, 1}, {8, 6, 0, 6, 1}, {0, 6, 0, 0, 1},
            {4, 0, 4, 1.0, 0}, {4, 1.8, 4, 4.2, 0}, {4, 5.0, 4, 6, 0},
            {4, 3, 5, 3, 0}, {5.8, 3, 8, 3, 0},
    };
    /** Huecos de puerta (para dinteles): x1, z1, x2, z2. */
    public static final double[][] DOORS = {{4, 1.0, 4, 1.8}, {4, 4.2, 4, 5.0}, {5, 3, 5.8, 3}};
    /** Muebles: cx, cz, largo (x), ancho (z), alto, tipo (0 = bloque, 1 = mesa). */
    public static final double[][] FURN = {
            {1.5, 1.0, 2.0, 0.9, 0.80, 0},   // sofá
            {2.0, 4.0, 1.2, 0.8, 0.75, 1},   // mesa
            {6.0, 1.5, 2.0, 1.5, 0.50, 0},   // cama
            {7.65, 5.0, 0.6, 1.0, 1.90, 0},  // armario (alto, pegado a pared)
    };
    public static final String[] FURN_NAMES = {"sofá", "mesa", "cama", "armario"};
    public static final double[] ROUTER = {1.0, 5.5};

    /** Recorrido en planta local. */
    private static final double[][] WAYPOINTS = {{2.5, 2.5}, {1.0, 3.0}, {1.2, 5.2}, {3.5, 4.6}, {4.0, 4.6},
            {6.5, 4.5}, {5.4, 3.6}, {5.4, 3.0}, {5.4, 2.6}, {7.2, 2.6}, {4.5, 1.4}, {4.0, 1.4}, {3.0, 1.9},
            {2.5, 2.5}};

    public final VoxelCloud cloud = new VoxelCloud(0.05f);
    public final List<Sample> samples = new ArrayList<>();
    public float[] path;

    private final Random rnd;
    /** Fracción de puntos que la profundidad llega a ver (el resto son huecos). */
    private final double keep;
    /** Ruido gaussiano de la profundidad (m). */
    private final double noise;

    private SyntheticHouse(long seed, double keep, double noise) {
        this.rnd = new Random(seed);
        this.keep = keep;
        this.noise = noise;
    }

    public static SyntheticHouse generate(long seed, double keep, double noise) {
        SyntheticHouse h = new SyntheticHouse(seed, keep, noise);
        h.scanGeometry();
        h.walk();
        return h;
    }

    public MapResult build() {
        return MapBuilder.build(cloud, samples, path, Float.NaN, null, null);
    }

    /** Planta local -> mundo AR (x, z). */
    public static double[] toWorld(double x, double z) {
        return new double[]{x * Math.cos(ROT) - z * Math.sin(ROT) + TX, x * Math.sin(ROT) + z * Math.cos(ROT) + TZ};
    }

    /** RSSI Wi-Fi sin ruido en un punto de la planta local: pérdida por distancia y 6 dB por pared. */
    public static double wifiTruth(double x, double z) {
        double d = Math.max(0.5, Math.hypot(x - ROUTER[0], z - ROUTER[1]));
        double v = -32 - 10 * 2.6 * Math.log10(d);
        for (double[] w : WALLS)
            if (segmentsIntersect(ROUTER[0], ROUTER[1], x, z, w[0], w[1], w[2], w[3])) v -= 6;
        return v;
    }

    /** Si los segmentos AB y CD se cortan o se tocan (java.awt no está en los tests de Android). */
    static boolean segmentsIntersect(double ax, double az, double bx, double bz,
                                     double cx, double cz, double dx, double dz) {
        double d1 = cross(cx, cz, dx, dz, ax, az), d2 = cross(cx, cz, dx, dz, bx, bz);
        double d3 = cross(ax, az, bx, bz, cx, cz), d4 = cross(ax, az, bx, bz, dx, dz);
        if (((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))) return true;
        return (d1 == 0 && onSegment(cx, cz, dx, dz, ax, az)) || (d2 == 0 && onSegment(cx, cz, dx, dz, bx, bz))
                || (d3 == 0 && onSegment(ax, az, bx, bz, cx, cz)) || (d4 == 0 && onSegment(ax, az, bx, bz, dx, dz));
    }

    private static double cross(double ax, double az, double bx, double bz, double px, double pz) {
        return (bx - ax) * (pz - az) - (bz - az) * (px - ax);
    }

    private static boolean onSegment(double ax, double az, double bx, double bz, double px, double pz) {
        return Math.min(ax, bx) <= px && px <= Math.max(ax, bx) && Math.min(az, bz) <= pz && pz <= Math.max(az, bz);
    }

    private void addLocal(double x, double h, double z) {
        if (rnd.nextDouble() > keep) return; // huecos de la profundidad
        for (int rep = 0; rep < 2; rep++) {
            double nx = x + rnd.nextGaussian() * noise, nz = z + rnd.nextGaussian() * noise;
            double nh = h + rnd.nextGaussian() * noise;
            double[] w = toWorld(nx, nz);
            cloud.addPoint((float) w[0], (float) (FLOOR + nh), (float) w[1], 1);
        }
    }

    private void scanGeometry() {
        // Paredes: dos caras (exteriores sólo la cara de dentro)
        for (double[] w : WALLS) {
            double len = Math.hypot(w[2] - w[0], w[3] - w[1]);
            double ux = (w[2] - w[0]) / len, uz = (w[3] - w[1]) / len;
            double nx = -uz, nz = ux;
            for (double s = 0; s <= len; s += 0.025) {
                for (double h = 0; h <= CEIL; h += 0.025) {
                    double px = w[0] + ux * s, pz = w[1] + uz * s;
                    if (w[4] == 1) {
                        // exterior: cara hacia dentro de la vivienda (centro 4,3)
                        double sgn = ((4 - px) * nx + (3 - pz) * nz) > 0 ? 1 : -1;
                        addLocal(px + sgn * nx * 0.05, h, pz + sgn * nz * 0.05);
                    } else {
                        addLocal(px + nx * 0.05, h, pz + nz * 0.05);
                        addLocal(px - nx * 0.05, h, pz - nz * 0.05);
                    }
                }
            }
        }
        // Dinteles sobre las puertas (2.03 -> techo)
        for (double[] d : DOORS) {
            double len = Math.hypot(d[2] - d[0], d[3] - d[1]);
            double ux = (d[2] - d[0]) / len, uz = (d[3] - d[1]) / len;
            for (double s = 0; s <= len; s += 0.025)
                for (double h = 2.03; h <= CEIL; h += 0.025) addLocal(d[0] + ux * s, h, d[1] + uz * s);
        }
        // Suelo y (parte del) techo
        for (double x = 0.05; x < 8; x += 0.05)
            for (double z = 0.05; z < 6; z += 0.05) {
                if (!insideFurniture(x, z)) addLocal(x, 0, z);
                if (rnd.nextDouble() < 0.4) addLocal(x, CEIL, z);
            }
        // Muebles
        for (double[] f : FURN) {
            double x0 = f[0] - f[2] / 2, x1 = f[0] + f[2] / 2, z0 = f[1] - f[3] / 2, z1 = f[1] + f[3] / 2, h = f[4];
            for (double x = x0; x <= x1; x += 0.025)
                for (double z = z0; z <= z1; z += 0.025) addLocal(x, h, z); // tapa
            if (f[5] == 0) { // laterales
                for (double hh = 0; hh <= h; hh += 0.025) {
                    for (double x = x0; x <= x1; x += 0.025) {
                        addLocal(x, hh, z0);
                        addLocal(x, hh, z1);
                    }
                    for (double z = z0; z <= z1; z += 0.025) {
                        addLocal(x0, hh, z);
                        addLocal(x1, hh, z);
                    }
                }
            } else { // mesa: canto del tablero + 4 patas
                for (double hh = h - 0.04; hh <= h; hh += 0.02)
                    for (double x = x0; x <= x1; x += 0.025) {
                        addLocal(x, hh, z0);
                        addLocal(x, hh, z1);
                    }
                double[][] legs = {{x0 + 0.05, z0 + 0.05}, {x1 - 0.05, z0 + 0.05}, {x0 + 0.05, z1 - 0.05}, {x1 - 0.05, z1 - 0.05}};
                for (double[] l : legs) for (double hh = 0; hh < h; hh += 0.025) addLocal(l[0], hh, l[1]);
            }
        }
    }

    private void walk() {
        List<float[]> pathPts = new ArrayList<>();
        double acc = 0;
        long t = 0;
        for (int i = 1; i < WAYPOINTS.length; i++) {
            double[] a = WAYPOINTS[i - 1], b = WAYPOINTS[i];
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
            for (double s = 0; s < len; s += 0.05) {
                double x = a[0] + (b[0] - a[0]) * s / len;
                double z = a[1] + (b[1] - a[1]) * s / len;
                double[] w = toWorld(x, z);
                float y = (float) (FLOOR + 1.4 + rnd.nextGaussian() * 0.04);
                pathPts.add(new float[]{(float) w[0], y, (float) w[1]});
                acc += 0.05;
                t += 100;
                if (acc >= 0.2) {
                    acc = 0;
                    float[] v = Sample.emptyValues();
                    v[Metric.WIFI_RSSI.ordinal()] = (float) (wifiTruth(x, z) + rnd.nextGaussian() * 2);
                    v[Metric.LTE_RSRP.ordinal()] = (float) (-112 + 3 * Math.sin(x) + rnd.nextGaussian() * 1.5);
                    v[Metric.LTE_SINR.ordinal()] = (float) (1 + 2 * Math.cos(z) + rnd.nextGaussian());
                    samples.add(new Sample(t, (float) w[0], y, (float) w[1], v));
                }
            }
        }
        path = new float[pathPts.size() * 3];
        for (int i = 0; i < pathPts.size(); i++) System.arraycopy(pathPts.get(i), 0, path, i * 3, 3);
    }

    private static boolean insideFurniture(double x, double z) {
        for (double[] f : FURN)
            if (Math.abs(x - f[0]) < f[2] / 2 && Math.abs(z - f[1]) < f[3] / 2 && f[5] == 0) return true;
        return false;
    }
}
