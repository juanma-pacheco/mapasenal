package app.mapasenal.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;

import org.junit.Test;

public class FrameJumpDetectorTest {
    private static final long FRAME_NS = 33_333_333L;

    /** Pose de cámara con rumbo yaw (rad, creciendo a la derecha) en (x, y, z). */
    private static float[] camera(double yaw, float x, float y, float z) {
        float c = (float) Math.cos(-yaw), s = (float) Math.sin(-yaw);
        float[] m = AnchoredCapture.translation(x, y, z);
        m[0] = c;
        m[2] = -s;
        m[8] = s;
        m[10] = c;
        return m;
    }

    /** Sistema de ARCore tras un cambio de mapa: girado y desplazado respecto al real. */
    private static final float[] REBASE = FrameJumpDetector.yawThenMove((float) Math.toRadians(-60), 0, 0, 0, 2f, 0.1f, -1f);

    private interface Walk {
        /** {x, z, yaw} reales en el instante t (s). */
        double[] at(double t);
    }

    private static final Walk WALK = t -> new double[]{0.6 * t, 0.2 * Math.sin(t), 0.3 * Math.sin(0.5 * t)};

    /**
     * Simula una caminata. A partir de jumpAt (s) ARCore da las poses en el sistema REBASE.
     * Devuelve la transformación del salto detectado (o null) y comprueba que no hay otros.
     */
    private static float[] simulate(double jumpAt, double gapS, boolean withGyro) {
        FrameJumpDetector d = new FrameJumpDetector();
        float[] found = null;
        long ts = 0;
        for (double t = 0; t < 6; ) {
            double[] p = WALK.at(t);
            float[] cam = camera(p[2], (float) p[0], 1.4f, (float) p[1]);
            if (t >= jumpAt) cam = AnchoredCapture.multiply(REBASE, cam);
            float[] j = d.onFrame(ts, cam, withGyro ? p[2] + 1.0 : Double.NaN);
            if (j != null) {
                assertNull("sólo un salto", found);
                found = j;
            }
            double dt = (t < jumpAt && t + FRAME_NS / 1e9 >= jumpAt) ? Math.max(gapS, FRAME_NS / 1e9) : FRAME_NS / 1e9;
            t += dt;
            ts += (long) (dt * 1e9);
        }
        return found;
    }

    @Test
    public void noJumpWhileArcoreAgreesWithTheGyroscope() {
        assertNull(simulate(100, 0, true));
    }

    @Test
    public void detectsARotatedNewMapAndEstimatesTheChange() {
        float[] j = simulate(3.0, 0, true);
        assertNotNull(j);
        assertArrayEquals(REBASE, j, 0.02f);
    }

    @Test
    public void bridgesATrackingLossAssumingTheSameWalkingSpeed() {
        float[] j = simulate(3.0, 1.2, true);
        assertNotNull(j);
        // Un punto a 2 m de donde se perdió el seguimiento queda a pocos cm de su sitio
        float[] got = new float[3], want = new float[3];
        AnchoredCapture.transform(j, 3.0f, 0f, 1.0f, got);
        AnchoredCapture.transform(REBASE, 3.0f, 0f, 1.0f, want);
        assertArrayEquals(want, got, 0.1f);
    }

    @Test
    public void withoutGyroscopeOnlyImpossibleStepsCount() {
        float[] j = simulate(3.0, 0, false);
        assertNotNull("el salto de 2 m se ve aunque no haya giroscopio", j);
    }

    @Test
    public void afterAHeadingResetOnlyPositionIsCompared() {
        FrameJumpDetector d = new FrameJumpDetector();
        assertNull(d.onFrame(0, camera(0, 0, 1.4f, 0), 0.0));
        d.resetHeading();
        // El sensor vuelve con otro cero: no es un salto
        assertNull(d.onFrame(FRAME_NS, camera(0, 0.01f, 1.4f, 0), 2.0));
        assertNull(d.onFrame(2 * FRAME_NS, camera(0.01, 0.02f, 1.4f, 0), 2.01));
    }

    @Test
    public void wrapsAngles() {
        assertEquals(-Math.PI / 2, FrameJumpDetector.wrap(3 * Math.PI / 2), 1e-9);
        assertEquals(0.1, FrameJumpDetector.wrap(0.1 + 4 * Math.PI), 1e-9);
    }

    // ------------------------------ Medición real ---------------------------------------

    /**
     * Medición real (anonimizada: sólo poses, estados y rumbo del giroscopio) en la que ARCore
     * perdió la referencia frente a una pared lisa y siguió con mapas girados 59° y luego 78°.
     * A los 86 s reconoció el punto de partida y recolocó los anclajes de la primera mitad: esa
     * recolocación sirve de referencia para la estimación con el giroscopio.
     */
    @Test
    public void realMapResetIsEstimatedWithinAboutTwoMetres() throws IOException {
        List<double[]> frames = csv("frames.csv.gz");
        List<double[]> anchors = csv("anchors.csv.gz");
        double cutMs = 86_000;

        AnchoredCapture ac = new AnchoredCapture(0.05f);
        FrameJumpDetector d = new FrameJumpDetector();
        List<Double> jumps = new ArrayList<>();
        int ai = 0;
        for (double[] f : frames) {
            if (f[0] >= cutMs) break;
            for (; ai < anchors.size() && anchors.get(ai)[0] < f[0]; ai++) {
                double[] a = anchors.get(ai);
                int index = (int) a[1];
                float[] pose = pose(a, 3);
                if (index == ac.anchorCount()) {
                    ac.addAnchor(pose);
                } else {
                    ac.setTracking(index, a[2] == 1);
                    if (a[2] == 1) ac.setPose(index, pose);
                }
            }
            if (f[2] != 1) continue;
            float[] j = d.onFrame((long) (f[1] * 1e6), pose(f, 3), f[10]);
            if (j != null) {
                jumps.add(f[0] / 1000);
                ac.applyToLost(j);
            }
        }
        assertEquals("saltos detectados " + jumps, 2, jumps.size());
        assertEquals(49.7, jumps.get(0), 0.3);
        assertEquals(57.3, jumps.get(1), 0.3);

        // Pose final que dio ARCore a los anclajes 0-16 al reconocer el sitio
        double[] err = new double[17], stale = new double[17];
        for (int a = 0; a <= 16; a++) {
            double[] last = null, first = null;
            for (double[] e : anchors) {
                if ((int) e[1] != a) continue;
                if (first == null) first = e;
                last = e;
            }
            assertNotNull(last);
            float[] est = ac.pose(a);
            err[a] = Math.sqrt(sq(est[12] - last[3]) + sq(est[13] - last[4]) + sq(est[14] - last[5]));
            stale[a] = Math.sqrt(sq(first[3] - last[3]) + sq(first[4] - last[4]) + sq(first[5] - last[5]));
        }
        Arrays.sort(err);
        Arrays.sort(stale);
        assertTrue("sin recolocar estarían a más de 4,5 m: " + stale[0], stale[0] > 4.5);
        assertTrue("mediana " + err[8], err[8] < 2.0);
        assertTrue("máximo " + err[16], err[16] < 2.5);
    }

    private static double sq(double v) {
        return v * v;
    }

    /** Pose tx,ty,tz,qx,qy,qz,qw desde la columna from -> matriz 4x4 por columnas. */
    private static float[] pose(double[] r, int from) {
        double tx = r[from], ty = r[from + 1], tz = r[from + 2];
        double x = r[from + 3], y = r[from + 4], z = r[from + 5], w = r[from + 6];
        float[] m = new float[16];
        m[0] = (float) (1 - 2 * (y * y + z * z));
        m[1] = (float) (2 * (x * y + z * w));
        m[2] = (float) (2 * (x * z - y * w));
        m[4] = (float) (2 * (x * y - z * w));
        m[5] = (float) (1 - 2 * (x * x + z * z));
        m[6] = (float) (2 * (y * z + x * w));
        m[8] = (float) (2 * (x * z + y * w));
        m[9] = (float) (2 * (y * z - x * w));
        m[10] = (float) (1 - 2 * (x * x + y * y));
        m[12] = (float) tx;
        m[13] = (float) ty;
        m[14] = (float) tz;
        m[15] = 1;
        return m;
    }

    private static List<double[]> csv(String name) throws IOException {
        List<double[]> out = new ArrayList<>();
        try (InputStream is = FrameJumpDetectorTest.class.getResourceAsStream("/debug/real_map_reset/" + name)) {
            assertNotNull(name, is);
            BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(is), StandardCharsets.UTF_8));
            r.readLine();
            for (String line; (line = r.readLine()) != null; ) {
                if (line.isEmpty()) continue;
                String[] p = line.split(",");
                double[] v = new double[p.length];
                for (int i = 0; i < p.length; i++) v[i] = Double.parseDouble(p[i]);
                out.add(v);
            }
        }
        return out;
    }
}
