import app.mapasenal.core.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * Banco de pruebas sin Android: genera una vivienda sintética (paredes, puertas,
 * muebles, router), simula lo que verían la cámara de profundidad y los sensores
 * de señal, ejecuta MapBuilder y comprueba/pinta el resultado.
 */
public class SyntheticTest {
    static final Random rnd = new Random(42);
    static final double ROT = Math.toRadians(20); // la casa no está alineada con el mundo AR
    static final double TX = -3.0, TZ = 2.0;
    static final double FLOOR = -1.4; // el AR empieza con la cámara a ~1.4 m del suelo
    static final double CEIL = 2.5;

    // Paredes (planta local, metros): x1,z1,x2,z2, exterior?
    static final double[][] WALLS = {
            {0, 0, 8, 0, 1}, {8, 0, 8, 6, 1}, {8, 6, 0, 6, 1}, {0, 6, 0, 0, 1},
            {4, 0, 4, 1.0, 0}, {4, 1.8, 4, 4.2, 0}, {4, 5.0, 4, 6, 0},
            {4, 3, 5, 3, 0}, {5.8, 3, 8, 3, 0},
    };
    // Huecos de puerta (para dinteles): x1,z1,x2,z2
    static final double[][] DOORS = {{4, 1.0, 4, 1.8}, {4, 4.2, 4, 5.0}, {5, 3, 5.8, 3}};
    // Muebles: cx, cz, largo(x), ancho(z), alto, tipo(0=bloque,1=mesa)
    static final double[][] FURN = {
            {1.5, 1.0, 2.0, 0.9, 0.80, 0},   // sofá
            {2.0, 4.0, 1.2, 0.8, 0.75, 1},   // mesa
            {6.0, 1.5, 2.0, 1.5, 0.50, 0},   // cama
            {7.65, 5.0, 0.6, 1.0, 1.90, 0},  // armario (alto, pegado a pared)
    };
    static final double[] ROUTER = {1.0, 5.5};

    static double KEEP = Double.parseDouble(System.getProperty("keep", "0.7"));
    static double NOISE = Double.parseDouble(System.getProperty("noise", "0.015"));
    static VoxelCloud cloud = new VoxelCloud(0.05f);

    static void addLocal(double x, double h, double z) {
        if (rnd.nextDouble() > KEEP) return; // huecos de la profundidad
        for (int rep = 0; rep < 2; rep++) {
            double nx = x + rnd.nextGaussian() * NOISE, nz = z + rnd.nextGaussian() * NOISE;
            double nh = h + rnd.nextGaussian() * NOISE;
            double wx = nx * Math.cos(ROT) - nz * Math.sin(ROT) + TX;
            double wz = nx * Math.sin(ROT) + nz * Math.cos(ROT) + TZ;
            cloud.addPoint((float) wx, (float) (FLOOR + nh), (float) wz, 1);
        }
    }

    static double[] toWorld(double x, double z) {
        return new double[]{x * Math.cos(ROT) - z * Math.sin(ROT) + TX, x * Math.sin(ROT) + z * Math.cos(ROT) + TZ};
    }

    public static void main(String[] args) throws Exception {
        // --- Paredes: dos caras (interiores sólo la cara de dentro) ---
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

        // --- Recorrido y medidas ---
        double[][] wp = {{2.5, 2.5}, {1.0, 3.0}, {1.2, 5.2}, {3.5, 4.6}, {4.0, 4.6}, {6.5, 4.5}, {5.4, 3.6},
                {5.4, 3.0}, {5.4, 2.6}, {7.2, 2.6}, {4.5, 1.4}, {4.0, 1.4}, {3.0, 1.9}, {2.5, 2.5}};
        List<float[]> pathPts = new ArrayList<>();
        List<Sample> samples = new ArrayList<>();
        double acc = 0;
        long t = 0;
        for (int i = 1; i < wp.length; i++) {
            double len = Math.hypot(wp[i][0] - wp[i - 1][0], wp[i][1] - wp[i - 1][1]);
            for (double s = 0; s < len; s += 0.05) {
                double x = wp[i - 1][0] + (wp[i][0] - wp[i - 1][0]) * s / len;
                double z = wp[i - 1][1] + (wp[i][1] - wp[i - 1][1]) * s / len;
                double[] w = toWorld(x, z);
                float y = (float) (FLOOR + 1.4 + rnd.nextGaussian() * 0.04);
                pathPts.add(new float[]{(float) w[0], y, (float) w[1]});
                acc += 0.05;
                t += 100;
                if (acc >= 0.2) {
                    acc = 0;
                    float[] v = Sample.emptyValues();
                    v[Metric.WIFI_RSSI.ordinal()] = (float) wifi(x, z);
                    v[Metric.LTE_RSRP.ordinal()] = (float) (-112 + 3 * Math.sin(x) + rnd.nextGaussian() * 1.5);
                    v[Metric.LTE_SINR.ordinal()] = (float) (1 + 2 * Math.cos(z) + rnd.nextGaussian());
                    samples.add(new Sample(t, (float) w[0], y, (float) w[1], v));
                }
            }
        }
        float[] path = new float[pathPts.size() * 3];
        for (int i = 0; i < pathPts.size(); i++) System.arraycopy(pathPts.get(i), 0, path, i * 3, 3);

        System.out.println("Vóxeles: " + cloud.size() + ", recorrido: " + pathPts.size() + " puntos, medidas: " + samples.size());
        long t0 = System.nanoTime();
        MapResult r = MapBuilder.build(cloud, samples, path, Float.NaN, null, s -> System.out.println("  · " + s));
        System.out.printf(Locale.ROOT, "Procesado en %.2f s, rejilla %d×%d%n", (System.nanoTime() - t0) / 1e9, r.width, r.height);
        System.out.printf(Locale.ROOT, "Suelo detectado y=%.3f (real %.3f), techo %.3f (real %.3f)%n",
                r.floorY, FLOOR, r.ceilingY, FLOOR + CEIL);
        System.out.printf(Locale.ROOT, "Orientación dominante: %.1f° (real %.1f° mod 90)%n",
                Math.toDegrees(r.dominantAngle) % 90, Math.toDegrees(ROT) % 90);
        System.out.println("Tramos de pared:");
        for (WallSegment w : r.walls) {
            double ang = Math.toDegrees(Math.atan2(w.z2 - w.z1, w.x2 - w.x1));
            System.out.printf(Locale.ROOT, "   %.2f m a %.1f°%n", w.length(), ((ang % 180) + 180) % 180);
        }
        System.out.println();
        System.out.println(MapReport.text(r));
        checkObjects(r);
        checkWifi(r);

        render(r, Metric.WIFI_RSSI, "tools/test_wifi.png");
        render(r, Metric.LTE_RSRP, "tools/test_lte.png");
    }

    static boolean insideFurniture(double x, double z) {
        for (double[] f : FURN)
            if (Math.abs(x - f[0]) < f[2] / 2 && Math.abs(z - f[1]) < f[3] / 2 && f[5] == 0) return true;
        return false;
    }

    static double wifi(double x, double z) {
        double d = Math.max(0.5, Math.hypot(x - ROUTER[0], z - ROUTER[1]));
        int walls = 0;
        for (double[] w : WALLS)
            if (Line2D.linesIntersect(ROUTER[0], ROUTER[1], x, z, w[0], w[1], w[2], w[3])) walls++;
        return -32 - 10 * 2.6 * Math.log10(d) - 6 * walls + rnd.nextGaussian() * 2;
    }

    /** Compara los objetos detectados con los muebles reales. */
    static void checkObjects(MapResult r) {
        String[] names = {"sofá", "mesa", "cama", "armario"};
        System.out.println("Comprobación de muebles (real -> detectado):");
        for (int i = 0; i < FURN.length; i++) {
            double[] f = FURN[i];
            double[] c = toWorld(f[0], f[1]);
            DetectedObject best = null;
            double bd = 1e9;
            for (DetectedObject o : r.objects) {
                double d = Math.hypot(o.cx - c[0], o.cz - c[1]);
                if (d < bd) {
                    bd = d;
                    best = o;
                }
            }
            double L = Math.max(f[2], f[3]), Wd = Math.min(f[2], f[3]);
            if (best == null || bd > 0.6) {
                System.out.printf(Locale.ROOT, "   %-8s %.2f×%.2f h%.2f -> NO DETECTADO%n", names[i], L, Wd, f[4]);
            } else {
                System.out.printf(Locale.ROOT, "   %-8s %.2f×%.2f h%.2f -> #%d %.2f×%.2f h%.2f base %.2f (centro a %.2f m)%n",
                        names[i], L, Wd, f[4], best.id, best.length, best.width, best.height, best.bottom, bd);
            }
        }
    }

    /** Error del mapa de calor de Wi-Fi frente al modelo real en puntos no medidos. */
    static void checkWifi(MapResult r) {
        double se = 0;
        int n = 0;
        for (int k = 0; k < 400; k++) {
            double x = 0.3 + rnd.nextDouble() * 7.4, z = 0.3 + rnd.nextDouble() * 5.4;
            double[] w = toWorld(x, z);
            int cx = (int) ((w[0] - r.originX) / r.cell), cz = (int) ((w[1] - r.originZ) / r.cell);
            if (cx < 0 || cz < 0 || cx >= r.width || cz >= r.height) continue;
            float v = r.heat[Metric.WIFI_RSSI.ordinal()][cz * r.width + cx];
            if (Float.isNaN(v)) continue;
            double truth = -32 - 26 * Math.log10(Math.max(0.5, Math.hypot(x - ROUTER[0], z - ROUTER[1])));
            for (double[] wl : WALLS)
                if (Line2D.linesIntersect(ROUTER[0], ROUTER[1], x, z, wl[0], wl[1], wl[2], wl[3])) truth -= 6;
            se += (v - truth) * (v - truth);
            n++;
        }
        System.out.printf(Locale.ROOT, "Wi-Fi interpolado: error medio %.1f dB en %d puntos al azar con dato%n", Math.sqrt(se / n), n);
    }

    static void render(MapResult r, Metric m, String file) throws Exception {
        float ppm = 60f;
        int margin = 30, legend = 90;
        int mw = Math.round(r.width * r.cell * ppm), mh = Math.round(r.height * r.cell * ppm);
        BufferedImage img = new BufferedImage(mw + 2 * margin, mh + 2 * margin + legend, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.translate(margin, margin);
        BufferedImage base = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_ARGB);
        base.setRGB(0, 0, r.width, r.height, MapRaster.base(r), 0, r.width);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(base, 0, 0, mw, mh, null);
        BufferedImage heat = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_ARGB);
        heat.setRGB(0, 0, r.width, r.height, MapRaster.heat(r, m, 200), 0, r.width);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(heat, 0, 0, mw, mh, null);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(Math.max(3f, 0.08f * ppm), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (WallSegment w : r.walls)
            g.draw(new Line2D.Float((w.x1 - r.originX) * ppm, (w.z1 - r.originZ) * ppm, (w.x2 - r.originX) * ppm, (w.z2 - r.originZ) * ppm));
        g.setStroke(new BasicStroke(2f));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        for (DetectedObject o : r.objects) {
            AffineTransform old = g.getTransform();
            g.translate((o.cx - r.originX) * ppm, (o.cz - r.originZ) * ppm);
            g.rotate(o.angle);
            Rectangle2D.Float rect = new Rectangle2D.Float(-o.length / 2 * ppm, -o.width / 2 * ppm, o.length * ppm, o.width * ppm);
            g.setColor(new Color(40, 70, 160, 60));
            g.fill(rect);
            g.setColor(new Color(40, 70, 160));
            g.draw(rect);
            g.setTransform(old);
            g.drawString(String.valueOf(o.id), (o.cx - r.originX) * ppm - 4, (o.cz - r.originZ) * ppm + 5);
        }
        Path2D.Float p = new Path2D.Float();
        for (int i = 0; i < r.pathXZ.length / 2; i++) {
            float x = (r.pathXZ[i * 2] - r.originX) * ppm, y = (r.pathXZ[i * 2 + 1] - r.originZ) * ppm;
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        g.setColor(new Color(60, 60, 60, 150));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(p);
        // Leyenda
        g.translate(0, mh + 20);
        for (int i = 0; i < 300; i++) {
            g.setColor(new Color(Colormap.argb(i / 299f, 255), true));
            g.fillRect(i, 0, 1, 18);
        }
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        g.drawString(String.format(Locale.ROOT, "%.0f", m.worst), 0, 36);
        g.drawString(String.format(Locale.ROOT, "%.0f %s", m.best, m.unit), 260, 36);
        g.drawString(m.label, 320, 14);
        g.fillRect(0, 50, Math.round(ppm), 4);
        g.drawString("1 m", Math.round(ppm) + 6, 56);
        g.dispose();
        ImageIO.write(img, "png", new File(file));
        System.out.println("Imagen: " + file);
    }
}
