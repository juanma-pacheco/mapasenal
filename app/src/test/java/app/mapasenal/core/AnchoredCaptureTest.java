package app.mapasenal.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class AnchoredCaptureTest {
    private static final float EPS = 1e-4f;

    /** Pose con giro alrededor del eje vertical (Y) y traslación. */
    private static float[] yawPose(double deg, float x, float y, float z) {
        float c = (float) Math.cos(Math.toRadians(deg)), s = (float) Math.sin(Math.toRadians(deg));
        float[] m = AnchoredCapture.translation(x, y, z);
        m[0] = c;
        m[2] = -s;
        m[8] = s;
        m[10] = c;
        return m;
    }

    @Test
    public void localAndWorldRoundTripWithRotation() {
        float[] pose = yawPose(30, 1f, 0.5f, -2f);
        float[] l = new float[3], w = new float[3];
        AnchoredCapture.toLocal(pose, 3f, 1f, 4f, l);
        AnchoredCapture.transform(pose, l[0], l[1], l[2], w);
        assertArrayEquals(new float[]{3f, 1f, 4f}, w, EPS);
    }

    @Test
    public void inverseTimesPoseIsIdentity() {
        float[] pose = yawPose(-75, 2f, 1f, 3f);
        assertArrayEquals(AnchoredCapture.translation(0, 0, 0),
                AnchoredCapture.multiply(AnchoredCapture.invertRigid(pose), pose), EPS);
    }

    @Test
    public void relativeMatrixMapsCameraPointsIntoAnchorFrame() {
        AnchoredCapture ac = new AnchoredCapture(0.05f);
        int a = ac.addAnchor(yawPose(40, 1f, 0f, 1f));
        float[] cam = yawPose(-20, 1.5f, 1.4f, 0.5f);
        float[] rel = ac.relative(a, cam);
        // Un punto 2 m delante de la cámara (-Z), visto desde la cámara y desde el mundo
        float[] viaAnchor = new float[3], world = new float[3], expected = new float[3];
        AnchoredCapture.transform(rel, 0f, 0f, -2f, viaAnchor);
        AnchoredCapture.transform(ac.pose(a), viaAnchor[0], viaAnchor[1], viaAnchor[2], world);
        AnchoredCapture.transform(cam, 0f, 0f, -2f, expected);
        assertArrayEquals(expected, world, EPS);
    }

    @Test
    public void correctingAnAnchorMovesEverythingAttachedToIt() {
        AnchoredCapture ac = new AnchoredCapture(0.05f);
        int a = ac.addAnchor(AnchoredCapture.translation(0, 0, 0));
        int b = ac.addAnchor(AnchoredCapture.translation(5, 0, 0));
        ac.addWorldPoint(a, 1.02f, 0.02f, 0.02f, 3);
        ac.addWorldPoint(b, 6.02f, 0.02f, 0.02f, 2);
        AnchoredCapture.Ref pathPoint = ac.ref(0.5f, 0f, 0f);
        assertEquals(a, pathPoint.anchor);

        // ARCore corrige su mapa: el anclaje a estaba 0,3 m desplazado
        ac.setPose(a, AnchoredCapture.translation(0.3f, 0f, 0f));

        assertArrayEquals(new float[]{0.8f, 0f, 0f}, ac.world(pathPoint), EPS);
        List<float[]> voxels = voxelCenters(ac.merged());
        assertEquals(2, voxels.size());
        assertTrue(containsNear(voxels, 1.35f, 0.025f, 0.025f)); // movido con a
        assertTrue(containsNear(voxels, 6.025f, 0.025f, 0.025f)); // b no cambia
    }

    @Test
    public void createsAnchorsEveryMetreUpToTheLimit() {
        AnchoredCapture ac = new AnchoredCapture(0.05f);
        assertTrue(ac.needsAnchor(0, 0, 0));
        ac.addAnchor(AnchoredCapture.translation(0, 0, 0));
        assertFalse(ac.needsAnchor(0.6f, 0, 0));
        assertTrue(ac.needsAnchor(1.2f, 0, 0));
        assertEquals(0, ac.nearest(0.6f, 0, 0, AnchoredCapture.SPACING));
        assertEquals(-1, ac.nearest(3f, 0, 0, AnchoredCapture.SPACING));
        for (int i = 1; i < AnchoredCapture.MAX_ANCHORS; i++) ac.addAnchor(AnchoredCapture.translation(i * 2f, 0, 0));
        assertFalse(ac.needsAnchor(-50f, 0, 0));
    }

    @Test
    public void withoutAnchorsPositionsStayInWorldCoordinates() {
        AnchoredCapture ac = new AnchoredCapture(0.05f);
        AnchoredCapture.Ref r = ac.ref(1f, 2f, 3f);
        assertEquals(-1, r.anchor);
        assertArrayEquals(new float[]{1f, 2f, 3f}, ac.world(r), 0f);
        ac.addWorldPoint(-1, 1.01f, 2.01f, 3.01f, 1);
        assertEquals(1, ac.merged().size());
    }

    @Test
    public void lostAnchorsGetNoNewDataAndFollowTheEstimatedJump() {
        AnchoredCapture ac = new AnchoredCapture(0.05f);
        int old = ac.addAnchor(AnchoredCapture.translation(0, 0, 0));
        ac.addWorldPoint(old, 0.52f, 0.02f, 0.02f, 1);
        ac.setTracking(old, false);
        // Ya no es candidato: hace falta un anclaje nuevo aunque esté al lado
        assertEquals(-1, ac.nearest(0.1f, 0, 0, AnchoredCapture.SPACING));
        assertTrue(ac.needsAnchor(0.1f, 0, 0));
        int fresh = ac.addAnchor(AnchoredCapture.translation(0.1f, 0, 0));
        assertEquals(fresh, ac.ref(0.2f, 0, 0).anchor);

        // El sistema nuevo está desplazado 3 m: sólo se mueve el anclaje perdido
        assertEquals(1, ac.applyToLost(AnchoredCapture.translation(3f, 0, 0)));
        assertArrayEquals(new float[]{3f, 0, 0}, Arrays.copyOfRange(ac.pose(old), 12, 15), EPS);
        assertArrayEquals(new float[]{0.1f, 0, 0}, Arrays.copyOfRange(ac.pose(fresh), 12, 15), EPS);
        assertTrue(containsNear(voxelCenters(ac.merged()), 3.525f, 0.025f, 0.025f));

        // Cuando ARCore lo reconoce, manda su pose
        ac.setTracking(old, true);
        ac.setPose(old, AnchoredCapture.translation(2.9f, 0, 0));
        assertEquals(old, ac.nearest(2.9f, 0, 0, AnchoredCapture.SPACING));
        assertEquals(0, ac.applyToLost(AnchoredCapture.translation(5f, 0, 0)));
    }

    private static List<float[]> voxelCenters(VoxelCloud c) {
        List<float[]> out = new ArrayList<>();
        c.forEach((ix, iy, iz, n) -> out.add(new float[]{(ix + 0.5f) * c.voxel, (iy + 0.5f) * c.voxel, (iz + 0.5f) * c.voxel}));
        return out;
    }

    private static boolean containsNear(List<float[]> pts, float x, float y, float z) {
        for (float[] p : pts) if (Math.abs(p[0] - x) < 0.03f && Math.abs(p[1] - y) < 0.03f && Math.abs(p[2] - z) < 0.03f) return true;
        return false;
    }
}
