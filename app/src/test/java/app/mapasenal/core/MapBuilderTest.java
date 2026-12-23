package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.Random;

import org.junit.BeforeClass;
import org.junit.Test;

/** Procesado completo sobre la vivienda sintética: plano, muebles y mapa de calor. */
public class MapBuilderTest {
    private static SyntheticHouse house;
    private static MapResult r;

    @BeforeClass
    public static void buildHouse() {
        house = SyntheticHouse.generate(42, 0.7, 0.015);
        r = house.build();
    }

    @Test
    public void detectsFloorAndCeiling() {
        assertEquals(SyntheticHouse.FLOOR, r.floorY, 0.05);
        assertEquals(SyntheticHouse.FLOOR + SyntheticHouse.CEIL, r.ceilingY, 0.05);
    }

    @Test
    public void findsDominantWallOrientation() {
        double got = ((Math.toDegrees(r.dominantAngle) % 90) + 90) % 90;
        double want = Math.toDegrees(SyntheticHouse.ROT) % 90;
        assertEquals(want, got, 1.0);
    }

    @Test
    public void reconstructsWalls() {
        double real = 0;
        for (double[] w : SyntheticHouse.WALLS) real += Math.hypot(w[2] - w[0], w[3] - w[1]);
        double found = 0;
        for (WallSegment w : r.walls) found += w.length();
        assertEquals(real, found, 1.5);
    }

    @Test
    public void detectsEveryPieceOfFurniture() {
        for (int i = 0; i < SyntheticHouse.FURN.length; i++) {
            double[] f = SyntheticHouse.FURN[i];
            String name = SyntheticHouse.FURN_NAMES[i];
            double[] c = SyntheticHouse.toWorld(f[0], f[1]);
            DetectedObject o = nearestObject(c[0], c[1]);
            assertNotNull(name + " no detectado", o);
            assertEquals(name + ": centro", 0, Math.hypot(o.cx - c[0], o.cz - c[1]), 0.3);
            assertEquals(name + ": largo", Math.max(f[2], f[3]), o.length, 0.15);
            assertEquals(name + ": ancho", Math.min(f[2], f[3]), o.width, 0.15);
            assertEquals(name + ": alto", f[4], o.height, 0.1);
            assertEquals(name + ": hueco debajo", f[5] == 1, o.isElevated());
        }
    }

    @Test
    public void interpolatesWifiCloseToTruth() {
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
            double d = v - SyntheticHouse.wifiTruth(x, z);
            se += d * d;
            n++;
        }
        assertTrue("pocos puntos con dato: " + n, n > 200);
        double rmse = Math.sqrt(se / n);
        assertTrue("error medio Wi-Fi " + rmse + " dB", rmse < 5.0);
    }

    @Test
    public void computesStatsOnlyForReportedMetrics() {
        assertTrue(r.hasData(Metric.WIFI_RSSI));
        assertTrue(r.hasData(Metric.LTE_RSRP));
        assertFalse(r.hasData(Metric.NR_RSRP));
        assertEquals(house.samples.size(), r.stats[Metric.WIFI_RSSI.ordinal()].count);
    }

    @Test
    public void reportMentionsEachObject() {
        for (Lang lang : Lang.values()) {
            String text = MapReport.text(r, lang);
            assertFalse(text.isEmpty());
            for (DetectedObject o : r.objects) assertTrue(text.contains(o.describe(lang)));
        }
    }

    @Test
    public void toleratesEmptyInput() {
        MapResult empty = MapBuilder.build(new VoxelCloud(0.05f), Collections.emptyList(), null, Float.NaN, null, null);
        assertNotNull(empty);
        assertTrue(empty.walls.isEmpty());
        assertTrue(empty.objects.isEmpty());
    }

    private static DetectedObject nearestObject(double x, double z) {
        DetectedObject best = null;
        double bd = 0.6;
        for (DetectedObject o : r.objects) {
            double d = Math.hypot(o.cx - x, o.cz - z);
            if (d < bd) {
                bd = d;
                best = o;
            }
        }
        return best;
    }
}
