package app.mapasenal.core;

/** Tramo de pared en planta, en metros (coordenadas del mundo X, Z). */
public final class WallSegment {
    public final float x1, z1, x2, z2;

    public WallSegment(float x1, float z1, float x2, float z2) {
        this.x1 = x1;
        this.z1 = z1;
        this.x2 = x2;
        this.z2 = z2;
    }

    public float length() {
        return (float) Math.hypot(x2 - x1, z2 - z1);
    }
}
