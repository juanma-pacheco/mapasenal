package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.Test;

/** Suelo por zonas: una casa con un patio 80 cm más bajo y un pasillo de un nivel a otro. */
public class LocalFloorTest {
    private static final float LOW = -0.8f;

    /** Suelo verdadero: 0 en la casa (x < 4), LOW en el patio (x > 6) y una rampa de escalones entre medias. */
    private static float floorAt(float x) {
        if (x < 4) return 0;
        if (x > 6) return LOW;
        return (float) (Math.floor((x - 4) / 0.4) * 0.4 / 2 * LOW);
    }

    private static VoxelCloud cloud(Random rnd) {
        VoxelCloud c = new VoxelCloud(0.05f);
        for (int i = 0; i < 60000; i++) {
            float x = rnd.nextFloat() * 10, z = rnd.nextFloat() * 4;
            c.addPoint(x, floorAt(x) + (float) rnd.nextGaussian() * 0.03f, z, 1);
        }
        // Un sofá en la casa y una mesa baja en el patio
        for (int i = 0; i < 8000; i++) {
            float x = 1 + rnd.nextFloat() * 2, z = 0.2f + rnd.nextFloat() * 0.8f;
            c.addPoint(x, 0.45f, z, 1);
            float px = 7 + rnd.nextFloat(), pz = 2.5f + rnd.nextFloat();
            c.addPoint(px, LOW + 0.5f, pz, 1);
        }
        return c;
    }

    private static float[] path(Random rnd) {
        List<float[]> pts = new ArrayList<>();
        for (int i = 0; i <= 400; i++) {
            float x = 0.5f + 9f * i / 400, z = 2f + (float) Math.sin(i / 30.0) * 0.8f;
            pts.add(new float[]{x, floorAt(x) + 1.4f + (float) rnd.nextGaussian() * 0.05f, z});
        }
        float[] p = new float[pts.size() * 3];
        for (int i = 0; i < pts.size(); i++) System.arraycopy(pts.get(i), 0, p, i * 3, 3);
        return p;
    }

    private static float[][] arrays(VoxelCloud c) {
        int n = c.size();
        float[][] a = new float[3][n];
        int[] k = {0};
        c.forEach((ix, iy, iz, cnt) -> {
            a[0][k[0]] = (ix + 0.5f) * c.voxel;
            a[1][k[0]] = (iy + 0.5f) * c.voxel;
            a[2][k[0]] = (iz + 0.5f) * c.voxel;
            k[0]++;
        });
        return a;
    }

    @Test
    public void findsBothLevels() {
        Random rnd = new Random(1);
        VoxelCloud c = cloud(rnd);
        float[][] a = arrays(c);
        LocalFloor lf = LocalFloor.estimate(a[0], a[1], a[2], c.size(), path(rnd), 1f, 0.05f);
        assertNotNull(lf);
        assertEquals(1.4, lf.cameraHeight, 0.08);
        assertEquals(0, lf.at(1.5f, 2f), 0.06);
        assertEquals(LOW, lf.at(8.5f, 2f), 0.06);
        assertEquals(-LOW, lf.levelSpread(), 0.1);
    }

    @Test
    public void mapSeesFloorOnBothLevelsAndTheFurniture() {
        Random rnd = new Random(2);
        VoxelCloud c = cloud(rnd);
        float[] p = path(rnd);
        MapResult r = MapBuilder.build(c, new ArrayList<>(), p, Float.NaN, null, null);
        assertTrue(r.floorLevels > 0.6f);
        assertEquals(MapResult.FREE, typeAt(r, 2.0f, 2.5f));   // casa
        assertEquals(MapResult.FREE, typeAt(r, 8.5f, 1.5f));   // patio
        assertEquals(MapResult.OBJECT, typeAt(r, 2.0f, 0.6f)); // sofá
        assertEquals(MapResult.OBJECT, typeAt(r, 7.5f, 3.0f)); // mesa del patio
    }

    @Test
    public void withoutPathThereIsNoLocalFloor() {
        Random rnd = new Random(3);
        VoxelCloud c = cloud(rnd);
        float[][] a = arrays(c);
        assertNull(LocalFloor.estimate(a[0], a[1], a[2], c.size(), new float[0], 1f, 0.05f));
    }

    @Test
    public void spreadFillsEmptyTilesFromTheirNeighbours() {
        float[] v = {1, Float.NaN, Float.NaN, Float.NaN, Float.NaN, 3};
        LocalFloor.spread(v, 3, 2);
        for (float x : v) assertTrue(!Float.isNaN(x) && x >= 1 && x <= 3);
        assertEquals(2, v[1], 1e-6);
    }

    private static byte typeAt(MapResult r, float x, float z) {
        int cx = (int) Math.floor((x - r.originX) / r.cell), cz = (int) Math.floor((z - r.originZ) / r.cell);
        return r.type[cz * r.width + cx];
    }
}
