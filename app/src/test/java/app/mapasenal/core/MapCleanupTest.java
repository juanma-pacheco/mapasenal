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
