package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.Test;

/** Limpieza del plano: grosor del suelo, paredes duplicadas, puertas y cajas cruzadas por el recorrido. */
public class MapCleanupTest {

    @Test
    public void floorThicknessFollowsTheDepthNoise() {
        Random rnd = new Random(3);
        for (double sigma : new double[]{0.02, 0.05, 0.07}) {
            int n = 20000;
            float[] ys = new float[n];
            int[] counts = new int[n];
            for (int i = 0; i < n; i++) {
                // Vóxeles de 5 cm como los de la app, con su ruido gaussiano
                double y = -1.5 + rnd.nextGaussian() * sigma;
                ys[i] = (float) ((Math.floor(y / 0.05) + 0.5) * 0.05);
                counts[i] = 1;
            }
            float top = MapBuilder.floorThickness(ys, counts, n, -1.5f, 0.05f);
            double expected = Math.max(0.06, Math.min(0.20, 2 * sigma));
            assertEquals("sigma " + sigma, expected, top, 0.025);
        }
    }

    @Test
    public void floorThicknessWithoutDataKeepsTheOldCut() {
        assertEquals(0.06f, MapBuilder.floorThickness(new float[0], new int[0], 0, -1.5f, 0.05f), 1e-6);
    }

    @Test
    public void twoFacesOfAThickWallBecomeOne() {
        List<WallSegment> w = new ArrayList<>();
        w.add(new WallSegment(0, 0, 4, 0));
        w.add(new WallSegment(0.5f, 0.2f, 4.5f, 0.2f));
        MapBuilder.mergeParallel(w, 0.3f);
        assertEquals(1, w.size());
        WallSegment m = w.get(0);
        assertEquals(0.1, (m.z1 + m.z2) / 2, 0.01);
        assertEquals(4.5, m.length(), 0.01);
    }

    @Test
    public void separateOrPerpendicularWallsAreKept() {
        List<WallSegment> w = new ArrayList<>();
        w.add(new WallSegment(0, 0, 4, 0));
        w.add(new WallSegment(0, 0.6f, 4, 0.6f));   // pasillo de 60 cm
        w.add(new WallSegment(4, 0, 4, 3));          // esquina
        w.add(new WallSegment(5, 0.1f, 7, 0.1f));    // misma recta pero lejos
        MapBuilder.mergeParallel(w, 0.3f);
        assertEquals(4, w.size());
    }

    @Test
    public void aWallIsCutWhereThePersonWalkedThroughIt() {
        List<WallSegment> w = new ArrayList<>();
        w.add(new WallSegment(0, 0, 4, 0));
        float[] path = {1.5f, 1.4f, -1f, 1.5f, 1.4f, 1f};  // cruza en x = 1,5
        MapBuilder.splitAtPath(w, path, 0.4f, 0.3f);
        assertEquals(2, w.size());
        assertEquals(1.1, w.get(0).length(), 0.01);
        assertEquals(2.1, w.get(1).length(), 0.01);
        assertEquals(1.9, w.get(1).x1, 0.01);
    }

    @Test
    public void aPathAlongsideAWallDoesNotCutIt() {
        List<WallSegment> w = new ArrayList<>();
        w.add(new WallSegment(0, 0, 4, 0));
        float[] path = {0, 1.4f, 0.5f, 4, 1.4f, 0.5f};
        MapBuilder.splitAtPath(w, path, 0.4f, 0.3f);
        assertEquals(1, w.size());
        assertEquals(4, w.get(0).length(), 1e-4);
    }

    @Test
    public void aPathNearTheEndLeavesNoTinyPiece() {
        List<WallSegment> w = new ArrayList<>();
        w.add(new WallSegment(0, 0, 3, 0));
        float[] path = {0.2f, 1.4f, -1f, 0.2f, 1.4f, 1f};
        MapBuilder.splitAtPath(w, path, 0.4f, 0.3f);
        assertEquals(1, w.size());
        assertEquals(0.6, w.get(0).x1, 0.01);
    }

    @Test
    public void boxesThePathCrossesAreDropped() {
        List<DetectedObject> objs = new ArrayList<>();
        objs.add(box(0, 0, 3, 2));    // el recorrido pasa por el centro
        objs.add(box(5, 0, 2, 1.5f)); // el recorrido roza una esquina
        objs.add(box(0, 5, 1, 1));    // lejos
        float[] path = new float[3 * 41];
        for (int i = 0; i <= 40; i++) {
            path[i * 3] = -2 + 0.25f * i;   // de x=-2 a x=8, en z=0 hasta x=4 y luego subiendo
            path[i * 3 + 1] = 1.4f;
            path[i * 3 + 2] = path[i * 3] < 4 ? 0 : -0.6f - 0.1f * (path[i * 3] - 4);
        }
        MapBuilder.dropObjectsOnPath(objs, path, 0.35f, 1.0f);
        assertEquals(2, objs.size());
        assertEquals(5, objs.get(0).cx, 1e-6);
        assertEquals(1, objs.get(0).id);
        assertEquals(2, objs.get(1).id);
    }

    /** Suelo de 6 x 6 m a y = 0, con el recorrido en el centro a 1,4 m. */
    private static VoxelCloud floorCloud() {
        VoxelCloud c = new VoxelCloud(0.05f);
        for (float x = 0; x < 6; x += 0.05f) {
            for (float z = 0; z < 6; z += 0.05f) c.addPoint(x, 0f, z, 5);
        }
        return c;
    }

    private static float[] squarePath() {
        float[] p = new float[3 * 200];
        for (int i = 0; i < 200; i++) {
            double a = 2 * Math.PI * i / 200;
            p[i * 3] = (float) (3 + 1.5 * Math.cos(a));
            p[i * 3 + 1] = 1.4f;
            p[i * 3 + 2] = (float) (3 + 1.5 * Math.sin(a));
        }
        return p;
    }

    @Test
    public void objectHeightIgnoresAFewStrayPointsNearTheCeiling() {
        VoxelCloud c = floorCloud();
        // Mueble de 1 x 0,6 m y 0,8 m de alto, visto por arriba y por los lados
        for (float x = 0.3f; x < 1.3f; x += 0.05f) {
            for (float z = 0.3f; z < 0.9f; z += 0.05f) c.addPoint(x, 0.8f, z, 5);
            for (float y = 0.1f; y < 0.8f; y += 0.05f) c.addPoint(x, y, 0.9f, 5);
        }
        // Tres puntos sueltos encima, cerca del techo
        c.addPoint(0.5f, 2.3f, 0.5f, 2);
        c.addPoint(0.8f, 2.35f, 0.6f, 2);
        c.addPoint(1.1f, 2.3f, 0.4f, 2);
        MapResult r = MapBuilder.build(c, new ArrayList<>(), squarePath(), 0f, null, null);
        DetectedObject o = null;
        for (DetectedObject d : r.objects) if (Math.hypot(d.cx - 0.8, d.cz - 0.6) < 0.4) o = d;
        assertTrue("mueble no detectado", o != null);
        assertEquals(0.8, o.height, 0.1);
    }

    @Test
    public void wallsUnderAHighCeilingAreFoundWithoutSeeingTheirTop() {
        VoxelCloud c = floorCloud();
        // Techo a 3,2 m; la pared solo se ve hasta 2,3 m
        for (float x = 0; x < 6; x += 0.05f) {
            for (float z = 0; z < 6; z += 0.05f) c.addPoint(x, 3.2f, z, 5);
            for (float y = 0.05f; y < 2.3f; y += 0.05f) c.addPoint(x, y, 5.5f, 5);
        }
        MapResult r = MapBuilder.build(c, new ArrayList<>(), squarePath(), 0f, null, null);
        assertEquals(3.2, r.ceilingY - r.floorY, 0.1);
        assertTrue("paredes " + r.walls.size(), r.walls.size() >= 1);
        WallSegment w = r.walls.get(0);
        assertEquals(5.5, (w.z1 + w.z2) / 2, 0.15);
        assertTrue(w.length() > 4.5f);
    }

    private static DetectedObject box(float cx, float cz, float len, float wid) {
        DetectedObject o = new DetectedObject();
        o.cx = cx;
        o.cz = cz;
        o.length = len;
        o.width = wid;
        o.angle = 0;
        o.area = len * wid;
        return o;
    }
}
