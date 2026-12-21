package app.mapasenal.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

public class MapRasterTest {
    @Test
    public void removesSmallSpecksButKeepsLargerGroups() {
        int W = 10, H = 4;
        byte O = MapResult.OBJECT, U = MapResult.UNKNOWN;
        byte[] type = new byte[W * H];
        type[0] = O;                                        // mota de 1 celda
        for (int x = 4; x < 7; x++) for (int z = 1; z < 3; z++) type[z * W + x] = O; // grupo de 6
        type[9] = MapResult.FREE;                           // otro tipo: no se toca con OBJECT
        MapBuilder.removeSpecks(type, W, H, O, 6);
        assertEquals(U, type[0]);
        assertEquals(O, type[W + 4]);
        assertEquals(MapResult.FREE, type[9]);
    }

    @Test
    public void heatIsShownOutsideOnlyNearMeasurements() {
        MapResult r = new MapResult();
        r.width = 3;
        r.height = 1;
        r.outside = new boolean[]{false, true, true};
        r.nearest = new float[]{5f, 0.5f, 2f};
        assertTrue(MapRaster.heatVisible(r, 0, -50f));  // dentro: siempre
        assertTrue(MapRaster.heatVisible(r, 1, -50f));  // fuera pero a 0,5 m de una medida
        assertTrue(!MapRaster.heatVisible(r, 2, -50f)); // fuera y lejos
        assertTrue(!MapRaster.heatVisible(r, 0, Float.NaN));
    }

    @Test
    public void farSpecksDoNotEnlargeCrop() {
        MapResult r = new MapResult();
        r.width = 40;
        r.height = 40;
        r.cell = 0.1f;
        r.maxInterpDist = 3f;
        r.type = new byte[40 * 40];
        r.nearest = new float[40 * 40];
        java.util.Arrays.fill(r.nearest, Float.POSITIVE_INFINITY);
        r.type[5 * 40 + 5] = MapResult.FREE;      // junto a la medida
        r.nearest[5 * 40 + 5] = 0f;
        r.type[38 * 40 + 38] = MapResult.OBJECT;  // mancha a más de 3 m de cualquier medida
        r.samples = Collections.singletonList(new Sample(0, 0.55f, 0f, 0.55f, Sample.emptyValues()));
        assertArrayEquals(new int[]{0, 0, 11, 11}, MapRaster.contentBounds(r, null));
    }

    @Test
    public void emptyResultKeepsWholeGrid() {
        MapResult r = MapBuilder.build(new VoxelCloud(0.05f), Collections.emptyList(), null, Float.NaN, null, null);
        assertArrayEquals(new int[]{0, 0, r.width, r.height}, MapRaster.contentBounds(r, null));
    }

    @Test
    public void cropContainsPathWallsAndObjects() {
        MapResult r = SyntheticHouse.generate(42, 0.7, 0.015).build();
        int[] b = MapRaster.contentBounds(r, Metric.WIFI_RSSI);
        assertTrue(b[0] >= 0 && b[1] >= 0 && b[2] <= r.width && b[3] <= r.height);
        for (int k = 0; k < r.pathXZ.length; k += 2) assertInside(r, b, r.pathXZ[k], r.pathXZ[k + 1]);
        for (WallSegment w : r.walls) {
            assertInside(r, b, w.x1, w.z1);
            assertInside(r, b, w.x2, w.z2);
        }
        for (DetectedObject o : r.objects) assertInside(r, b, o.cx, o.cz);
    }

    @Test
    public void cropDropsEmptyBorderOfRealSessions() throws Exception {
        for (String name : new String[]{"real_mobile", "real_wifi"}) {
            MapResult r = RecordedSession.load(name).build();
            int[] b = MapRaster.contentBounds(r, null);
            long cropped = (long) (b[2] - b[0]) * (b[3] - b[1]);
            assertTrue(name + ": el recorte no quita nada", cropped < 0.9 * r.width * r.height);
        }
    }

    private static void assertInside(MapResult r, int[] b, float wx, float wz) {
        int x = (int) Math.floor((wx - r.originX) / r.cell), z = (int) Math.floor((wz - r.originZ) / r.cell);
        assertTrue("(" + wx + ", " + wz + ") fuera del recorte",
                x >= b[0] && x < b[2] && z >= b[1] && z < b[3]);
    }
}
