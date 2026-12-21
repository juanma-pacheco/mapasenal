package app.mapasenal.core;

/**
 * Nube de puntos 3D comprimida en vóxeles (cubos de lado fijo). Cada vóxel guarda
 * cuántas veces la cámara ha visto una superficie dentro de él; así la memoria
 * no crece con el tiempo de grabación sino con el tamaño de la casa.
 * Es segura para usarse desde varios hilos.
 */
public final class VoxelCloud {
    private static final int OFF = 1 << 20;
    private static final long M21 = (1L << 21) - 1;

    public final float voxel;
    private final LongIntMap map;

    public VoxelCloud(float voxel) {
        this(voxel, 1 << 16);
    }

    /** @param expected número de vóxeles previsto (la tabla crece sola si hay más). */
    public VoxelCloud(float voxel, int expected) {
        this.voxel = voxel;
        this.map = new LongIntMap(expected);
    }

    static long encode(int ix, int iy, int iz) {
        return ((long) (ix + OFF) << 42) | ((long) (iy + OFF) << 21) | (long) (iz + OFF);
    }

    public synchronized void addPoint(float x, float y, float z, int weight) {
        int ix = (int) Math.floor(x / voxel);
        int iy = (int) Math.floor(y / voxel);
        int iz = (int) Math.floor(z / voxel);
        map.add(encode(ix, iy, iz), weight);
    }

    public synchronized void addVoxel(int ix, int iy, int iz, int count) {
        map.add(encode(ix, iy, iz), count);
    }

    public synchronized int size() {
        return map.size();
    }

    public interface Visitor {
        void visit(int ix, int iy, int iz, int count);
    }

    public synchronized void forEach(Visitor v) {
        map.forEach((k, c) -> v.visit(
                (int) ((k >>> 42) & M21) - OFF,
                (int) ((k >>> 21) & M21) - OFF,
                (int) (k & M21) - OFF,
                c));
    }
}
