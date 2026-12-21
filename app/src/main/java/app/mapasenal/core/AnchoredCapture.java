package app.mapasenal.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Captura relativa a anclajes.
 *
 * El seguimiento AR acumula deriva y, cuando reconoce un sitio ya visto, corrige su sistema de
 * coordenadas de golpe. Si los puntos 3D, el recorrido y las medidas se guardan en coordenadas del
 * mundo en el momento de capturarlos, lo anterior a la corrección queda desplazado respecto a lo
 * posterior: las paredes salen duplicadas y los caminos de ida y vuelta no coinciden.
 *
 * Aquí todo se guarda relativo al anclaje más cercano (un sistema de referencia que ARCore
 * recoloca cuando corrige su mapa) y se pasa al mundo con la última pose conocida de cada anclaje.
 *
 * Sólo se usan los anclajes que ARCore está siguiendo. Si ARCore pierde la referencia y empieza
 * un mapa nuevo, los anclajes del anterior quedan en pausa con una pose que ya no vale en el
 * sistema nuevo: se recolocan con el salto estimado (ver FrameJumpDetector y applyToLost) hasta
 * que ARCore los reconozca de nuevo y dé su pose buena.
 *
 * Las poses son matrices 4x4 por columnas (como android.opengl.Matrix y Pose.toMatrix): de
 * coordenadas del anclaje a coordenadas del mundo. Es segura entre hilos.
 */
public final class AnchoredCapture {
    /** Distancia (m) a partir de la cual conviene un anclaje nuevo. */
    public static final float SPACING = 1.0f;
    /** Máximo de anclajes: cada uno cuesta algo de cálculo a ARCore. */
    public static final int MAX_ANCHORS = 200;

    /** Posición guardada relativa a un anclaje (o en el mundo si anchor &lt; 0). */
    public static final class Ref {
        public final int anchor;
        public final float x, y, z;

        public Ref(int anchor, float x, float y, float z) {
            this.anchor = anchor;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public final float voxel;
    private final List<float[]> poses = new ArrayList<>();
    private final List<Boolean> tracking = new ArrayList<>();
    private final List<VoxelCloud> clouds = new ArrayList<>();
    /** Puntos que no se pudieron atar a un anclaje (coordenadas del mundo). */
    private final VoxelCloud loose;
    /** Lado (m) de los cubos de la nube con color para la vista 3D. */
    public static final float COLOR_VOXEL = 0.03f;
    private final List<ColorCloud> colors = new ArrayList<>();
    private final ColorCloud looseColors = new ColorCloud(COLOR_VOXEL, 1024);

    public AnchoredCapture(float voxel) {
        this.voxel = voxel;
        this.loose = new VoxelCloud(voxel, 1024);
    }

    public synchronized int anchorCount() {
        return poses.size();
    }

    /** Registra un anclaje nuevo con su pose actual y devuelve su índice. */
    public synchronized int addAnchor(float[] pose) {
        poses.add(pose.clone());
        tracking.add(Boolean.TRUE);
        clouds.add(new VoxelCloud(voxel, 1024));
        colors.add(new ColorCloud(COLOR_VOXEL, 1024));
        return poses.size() - 1;
    }

    /** Actualiza la pose de un anclaje (ARCore la cambia cuando corrige su mapa). */
    public synchronized void setPose(int anchor, float[] pose) {
        System.arraycopy(pose, 0, poses.get(anchor), 0, 16);
    }

    /** Marca si ARCore sigue el anclaje: sólo los seguidos reciben puntos nuevos. */
    public synchronized void setTracking(int anchor, boolean isTracking) {
        tracking.set(anchor, isTracking);
    }

    public synchronized boolean isTracking(int anchor) {
        return tracking.get(anchor);
    }

    /**
     * Aplica un cambio de sistema de referencia (de antes a después de un salto de ARCore) a los
     * anclajes que no se están siguiendo, cuya pose quedó en el sistema anterior.
     *
     * @return cuántos anclajes se han movido
     */
    public synchronized int applyToLost(float[] oldToNew) {
        int n = 0;
        for (int i = 0; i < poses.size(); i++) {
            if (tracking.get(i)) continue;
            poses.set(i, multiply(oldToNew, poses.get(i)));
            n++;
        }
        return n;
    }

    public synchronized float[] pose(int anchor) {
        return poses.get(anchor).clone();
    }

    /** Anclaje seguido más cercano a un punto del mundo a menos de maxDist, o -1. */
    public synchronized int nearest(float x, float y, float z, float maxDist) {
        int best = -1;
        float bd = maxDist * maxDist;
        for (int i = 0; i < poses.size(); i++) {
            if (!tracking.get(i)) continue;
            float[] m = poses.get(i);
            float dx = x - m[12], dy = y - m[13], dz = z - m[14];
            float d = dx * dx + dy * dy + dz * dz;
            if (d <= bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    /** Si hace falta un anclaje nuevo para una cámara en este punto. */
    public synchronized boolean needsAnchor(float x, float y, float z) {
        return poses.size() < MAX_ANCHORS && nearest(x, y, z, SPACING) < 0;
    }

    /** Posición del mundo -> referencia al anclaje seguido más cercano (sin límite de distancia). */
    public synchronized Ref ref(float x, float y, float z) {
        int a = nearest(x, y, z, Float.MAX_VALUE);
        if (a < 0) return new Ref(-1, x, y, z);
        float[] l = new float[3];
        toLocal(poses.get(a), x, y, z, l);
        return new Ref(a, l[0], l[1], l[2]);
    }

    /** Referencia -> posición del mundo con la pose actual de su anclaje. */
    public synchronized float[] world(Ref r) {
        float[] out = {r.x, r.y, r.z};
        if (r.anchor >= 0) transform(poses.get(r.anchor), r.x, r.y, r.z, out);
        return out;
    }

    /**
     * Matriz que lleva puntos de un sistema dado en el mundo (p. ej. la cámara) al del anclaje:
     * inversa(anclaje) · worldFrom.
     */
    public synchronized float[] relative(int anchor, float[] worldFrom) {
        return multiply(invertRigid(poses.get(anchor)), worldFrom);
    }

    /** Nube con color del anclaje (o la suelta si anchor &lt; 0), en sus coordenadas locales. */
    public synchronized ColorCloud colors(int anchor) {
        return anchor < 0 ? looseColors : colors.get(anchor);
    }

    /** Todos los puntos con color en coordenadas del mundo, con la pose actual de cada anclaje. */
    public synchronized Cloud3D mergedColors() {
        int total = looseColors.size();
        for (ColorCloud c : colors) total += c.size();
        float[] xyz = new float[total * 3];
        byte[] rgb = new byte[total * 3];
        int[] k = {0};
        float[] w = new float[3];
        for (int i = 0; i <= colors.size(); i++) {
            float[] m = i < colors.size() ? poses.get(i) : null;
            ColorCloud c = i < colors.size() ? colors.get(i) : looseColors;
            c.forEach((x, y, z, r, g, b, n) -> {
                if (m != null) transform(m, x, y, z, w);
                else {
                    w[0] = x;
                    w[1] = y;
                    w[2] = z;
                }
                int j = k[0]++;
                xyz[3 * j] = w[0];
                xyz[3 * j + 1] = w[1];
                xyz[3 * j + 2] = w[2];
                rgb[3 * j] = (byte) r;
                rgb[3 * j + 1] = (byte) g;
                rgb[3 * j + 2] = (byte) b;
            });
        }
        return new Cloud3D(xyz, rgb, "foto");
    }

    /** Nube del anclaje, en sus coordenadas locales. */
    public synchronized VoxelCloud cloud(int anchor) {
        return clouds.get(anchor);
    }

    /** Añade un punto dado en coordenadas del mundo actuales, atándolo al anclaje indicado. */
    public synchronized void addWorldPoint(int anchor, float x, float y, float z, int weight) {
        if (anchor < 0) {
            loose.addPoint(x, y, z, weight);
            return;
        }
        float[] l = new float[3];
        toLocal(poses.get(anchor), x, y, z, l);
        clouds.get(anchor).addPoint(l[0], l[1], l[2], weight);
    }

    /** Todos los puntos en coordenadas del mundo, con la pose actual de cada anclaje. */
    public synchronized VoxelCloud merged() {
        int total = loose.size();
        for (VoxelCloud c : clouds) total += c.size();
        VoxelCloud out = new VoxelCloud(voxel, Math.max(1024, total));
        float h = voxel * 0.5f;
        float[] w = new float[3];
        for (int i = 0; i < clouds.size(); i++) {
            float[] m = poses.get(i);
            float vs = clouds.get(i).voxel;
            clouds.get(i).forEach((ix, iy, iz, n) -> {
                transform(m, ix * vs + h, iy * vs + h, iz * vs + h, w);
                out.addPoint(w[0], w[1], w[2], n);
            });
        }
        loose.forEach((ix, iy, iz, n) -> out.addVoxel(ix, iy, iz, n));
        return out;
    }

    // ------------------------------ Matrices -------------------------------------------

    static void transform(float[] m, float x, float y, float z, float[] out) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
    }

    /** Mundo -> local para una pose rígida (rotación + traslación). */
    static void toLocal(float[] m, float x, float y, float z, float[] out) {
        float dx = x - m[12], dy = y - m[13], dz = z - m[14];
        out[0] = m[0] * dx + m[1] * dy + m[2] * dz;
        out[1] = m[4] * dx + m[5] * dy + m[6] * dz;
        out[2] = m[8] * dx + m[9] * dy + m[10] * dz;
    }

    static float[] invertRigid(float[] m) {
        float[] r = new float[16];
        // Rotación traspuesta
        r[0] = m[0];
        r[1] = m[4];
        r[2] = m[8];
        r[4] = m[1];
        r[5] = m[5];
        r[6] = m[9];
        r[8] = m[2];
        r[9] = m[6];
        r[10] = m[10];
        // -Rᵀ·t
        r[12] = -(r[0] * m[12] + r[4] * m[13] + r[8] * m[14]);
        r[13] = -(r[1] * m[12] + r[5] * m[13] + r[9] * m[14]);
        r[14] = -(r[2] * m[12] + r[6] * m[13] + r[10] * m[14]);
        r[15] = 1f;
        return r;
    }

    static float[] multiply(float[] a, float[] b) {
        float[] r = new float[16];
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float s = 0f;
                for (int k = 0; k < 4; k++) s += a[k * 4 + row] * b[col * 4 + k];
                r[col * 4 + row] = s;
            }
        }
        return r;
    }

    /** Pose que sólo traslada. */
    public static float[] translation(float x, float y, float z) {
        float[] m = new float[16];
        m[0] = m[5] = m[10] = m[15] = 1f;
        m[12] = x;
        m[13] = y;
        m[14] = z;
        return m;
    }
}
