package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Medición real de un piso con dormitorios llenos de muebles, hecha con la versión 1.6
 * (datos relativos a anclajes, profundidad con confianza baja). Anonimizada: solo
 * posiciones relativas, señal y vóxeles. El suelo sale con unos 7 cm de ruido.
 */
public class RealHomeSessionTest {
    private static RecordedSession home;
    private static MapResult map;

    @BeforeClass
    public static void load() throws Exception {
        home = RecordedSession.load("real_home");
        map = home.build();
    }

    @Test
    public void loadsEverySample() {
        assertEquals(177, home.samples.size());
        assertEquals(607, home.path.length / 3);
    }

    @Test
    public void statsMatchAppReport() {
        MetricStats s = map.stats[Metric.WIFI_RSSI.ordinal()];
        assertEquals(-58, s.median, 0.01);
        assertEquals(-65, s.min, 0.01);
        assertEquals(-46, s.max, 0.01);
    }

    @Test
    public void flatFloorUsesASingleLevel() {
        assertEquals(0, map.floorLevels, 1e-6);
    }

    @Test
    public void floorBandMatchesTheMeasuredNoise() {
        assertTrue("grosor del suelo " + map.floorTop, map.floorTop > 0.10f && map.floorTop < 0.18f);
    }

    @Test
    public void noisyFloorIsNotTakenForFurniture() {
        int free = 0, obj = 0;
        for (byte t : map.type) {
            if (t == MapResult.FREE) free++;
            if (t == MapResult.OBJECT) obj++;
        }
        // Antes del ajuste solo el 15 % de lo visto era suelo libre
        assertTrue("suelo libre " + free + " objetos " + obj, free > 0.3 * (free + obj));
    }

    @Test
    public void furnitureIsNotMergedIntoRoomSizedBoxes() {
        assertTrue(map.objects.size() >= 10);
        for (DetectedObject o : map.objects) {
            assertTrue("objeto " + o.id + " de " + o.length + " x " + o.width, o.length * o.width < 4.0f);
        }
    }

    @Test
    public void noWallBlocksWhereThePersonWalked() {
        float[] p = home.path;
        for (WallSegment w : map.walls) {
            for (int i = 3; i + 2 < p.length; i += 3) {
                assertTrue("pared cruzada por el recorrido",
                        !crosses(w, p[i - 3], p[i - 1], p[i], p[i + 2]));
            }
        }
    }

    @Test
    public void noDuplicatedParallelWalls() {
        for (int i = 0; i < map.walls.size(); i++) {
            for (int j = i + 1; j < map.walls.size(); j++) {
                assertTrue("paredes " + i + " y " + j + " duplicadas",
                        MapBuilder.mergeIfParallel(map.walls.get(i), map.walls.get(j), 0.2f) == null);
            }
        }
    }

    private static boolean crosses(WallSegment w, float ax, float az, float bx, float bz) {
        return side(w.x1, w.z1, w.x2, w.z2, ax, az) * side(w.x1, w.z1, w.x2, w.z2, bx, bz) < 0
                && side(ax, az, bx, bz, w.x1, w.z1) * side(ax, az, bx, bz, w.x2, w.z2) < 0;
    }

    private static double side(double x1, double z1, double x2, double z2, double px, double pz) {
        return (x2 - x1) * (pz - z1) - (z2 - z1) * (px - x1);
    }
}
