package app.mapasenal.core;

import java.util.Arrays;

/**
 * Nube de puntos con color para ver el lugar en 3D. Agrupa los puntos en cubos pequeños y guarda
 * de cada uno la posición media y el color medio de lo que cayó dentro, así que la memoria crece
 * con el tamaño del sitio y no con el tiempo de grabación, y los puntos no quedan en rejilla.
 * Es segura para usarse desde varios hilos.
 */
public final class ColorCloud {
    public final float voxel;
    /** Clave del cubo -> posición en los arrays + 1 (0 = no existe). */
    private final LongIntMap index;
    private float[] sx, sy, sz;
    private int[] sr, sg, sb, n;
    private int size;

    public ColorCloud(float voxel, int expected) {
        this.voxel = voxel;
        this.index = new LongIntMap(expected);
        int cap = Math.max(16, expected);
        sx = new float[cap];
        sy = new float[cap];
        sz = new float[cap];
        sr = new int[cap];
        sg = new int[cap];
        sb = new int[cap];
        n = new int[cap];
    }

    /** Añade un punto con su color (0-255 por canal). */
    public synchronized void add(float x, float y, float z, int r, int g, int b) {
        long k = VoxelCloud.encode((int) Math.floor(x / voxel), (int) Math.floor(y / voxel), (int) Math.floor(z / voxel));
        int slot = index.get(k) - 1;
        if (slot < 0) {
            if (size == n.length) grow();
            slot = size++;
            index.add(k, slot + 1);
        }
        sx[slot] += x;
        sy[slot] += y;
        sz[slot] += z;
        sr[slot] += r;
        sg[slot] += g;
        sb[slot] += b;
        n[slot]++;
    }

    private void grow() {
        int cap = n.length * 2;
        sx = Arrays.copyOf(sx, cap);
        sy = Arrays.copyOf(sy, cap);
        sz = Arrays.copyOf(sz, cap);
        sr = Arrays.copyOf(sr, cap);
        sg = Arrays.copyOf(sg, cap);
        sb = Arrays.copyOf(sb, cap);
        n = Arrays.copyOf(n, cap);
    }

    public synchronized int size() {
        return size;
    }

    public interface Visitor {
        /** Posición media y color medio (0-255) de un cubo, y cuántos puntos cayeron en él. */
        void visit(float x, float y, float z, int r, int g, int b, int count);
    }

    public synchronized void forEach(Visitor v) {
        for (int i = 0; i < size; i++) {
            int c = n[i];
            v.visit(sx[i] / c, sy[i] / c, sz[i] / c, sr[i] / c, sg[i] / c, sb[i] / c, c);
        }
    }
}
