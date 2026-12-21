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
 * Banco de pruebas sin Android: genera la vivienda sintética de SyntheticHouse, ejecuta
 * MapBuilder, imprime cómo se compara con la realidad y pinta los mapas en PNG.
 * Las comprobaciones automáticas están en los tests JUnit (app/src/test).
 */
public class SyntheticTest {
    static double KEEP = Double.parseDouble(System.getProperty("keep", "0.7"));
    static double NOISE = Double.parseDouble(System.getProperty("noise", "0.015"));

    public static void main(String[] args) throws Exception {
        SyntheticHouse house = SyntheticHouse.generate(42, KEEP, NOISE);
        VoxelCloud cloud = house.cloud;
        List<Sample> samples = house.samples;
        float[] path = house.path;
        int pathPoints = path.length / 3;

        System.out.println("Vóxeles: " + cloud.size() + ", recorrido: " + pathPoints + " puntos, medidas: " + samples.size());
        long t0 = System.nanoTime();
        MapResult r = MapBuilder.build(cloud, samples, path, Float.NaN, null, s -> System.out.println("  · " + s));
        System.out.printf(Locale.ROOT, "Procesado en %.2f s, rejilla %d×%d%n", (System.nanoTime() - t0) / 1e9, r.width, r.height);
        System.out.printf(Locale.ROOT, "Suelo detectado y=%.3f (real %.3f), techo %.3f (real %.3f)%n",
                r.floorY, SyntheticHouse.FLOOR, r.ceilingY, SyntheticHouse.FLOOR + SyntheticHouse.CEIL);
        System.out.printf(Locale.ROOT, "Orientación dominante: %.1f° (real %.1f° mod 90)%n",
                Math.toDegrees(r.dominantAngle) % 90, Math.toDegrees(SyntheticHouse.ROT) % 90);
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

    /** Compara los objetos detectados con los muebles reales. */
    static void checkObjects(MapResult r) {
        String[] names = SyntheticHouse.FURN_NAMES;
        double[][] FURN = SyntheticHouse.FURN;
        System.out.println("Comprobación de muebles (real -> detectado):");
        for (int i = 0; i < FURN.length; i++) {
            double[] f = FURN[i];
            double[] c = SyntheticHouse.toWorld(f[0], f[1]);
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
        Random rnd = new Random(7);
        double se = 0;
        int n = 0;
        for (int k = 0; k < 400; k++) {
            double x = 0.3 + rnd.nextDouble() * 7.4, z = 0.3 + rnd.nextDouble() * 5.4;
            double[] w = SyntheticHouse.toWorld(x, z);
            int cx = (int) ((w[0] - r.originX) / r.cell), cz = (int) ((w[1] - r.originZ) / r.cell);
            if (cx < 0 || cz < 0 || cx >= r.width || cz >= r.height) continue;
            float v = r.heat[Metric.WIFI_RSSI.ordinal()][cz * r.width + cx];
            if (Float.isNaN(v)) continue;
            double truth = SyntheticHouse.wifiTruth(x, z);
            se += (v - truth) * (v - truth);
            n++;
        }
        System.out.printf(Locale.ROOT, "Wi-Fi interpolado: error medio %.1f dB en %d puntos al azar con dato%n", Math.sqrt(se / n), n);
    }

    static void render(MapResult r, Metric m, String file) throws Exception {
        float ppm = 60f;
        int margin = 30, legend = 90;
        int[] crop = MapRaster.contentBounds(r, m);
        int cw = crop[2] - crop[0], ch = crop[3] - crop[1];
        float offX = r.originX + crop[0] * r.cell, offZ = r.originZ + crop[1] * r.cell;
        int mw = Math.round(cw * r.cell * ppm), mh = Math.round(ch * r.cell * ppm);
        BufferedImage img = new BufferedImage(mw + 2 * margin, mh + 2 * margin + legend, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.translate(margin, margin);
        BufferedImage base = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_ARGB);
        base.setRGB(0, 0, r.width, r.height, MapRaster.base(r), 0, r.width);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(base, 0, 0, mw, mh, crop[0], crop[1], crop[2], crop[3], null);
        BufferedImage heat = new BufferedImage(r.width, r.height, BufferedImage.TYPE_INT_ARGB);
        heat.setRGB(0, 0, r.width, r.height, MapRaster.heat(r, m, 200), 0, r.width);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(heat, 0, 0, mw, mh, crop[0], crop[1], crop[2], crop[3], null);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(Math.max(3f, 0.08f * ppm), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (WallSegment w : r.walls)
            g.draw(new Line2D.Float((w.x1 - offX) * ppm, (w.z1 - offZ) * ppm, (w.x2 - offX) * ppm, (w.z2 - offZ) * ppm));
        g.setStroke(new BasicStroke(2f));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        for (DetectedObject o : r.objects) {
            AffineTransform old = g.getTransform();
            g.translate((o.cx - offX) * ppm, (o.cz - offZ) * ppm);
            g.rotate(o.angle);
            Rectangle2D.Float rect = new Rectangle2D.Float(-o.length / 2 * ppm, -o.width / 2 * ppm, o.length * ppm, o.width * ppm);
            g.setColor(new Color(40, 70, 160, 60));
            g.fill(rect);
            g.setColor(new Color(40, 70, 160));
            g.draw(rect);
            g.setTransform(old);
            g.drawString(String.valueOf(o.id), (o.cx - offX) * ppm - 4, (o.cz - offZ) * ppm + 5);
        }
        Path2D.Float p = new Path2D.Float();
        for (int i = 0; i < r.pathXZ.length / 2; i++) {
            float x = (r.pathXZ[i * 2] - offX) * ppm, y = (r.pathXZ[i * 2 + 1] - offZ) * ppm;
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
