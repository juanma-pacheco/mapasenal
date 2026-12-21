package app.mapasenal.core;

import java.util.Arrays;

/** Una medida de señal tomada en una posición (coordenadas del mundo AR, Y hacia arriba). */
public final class Sample {
    public final long t;
    public final float x, y, z;
    /** Valores indexados por Metric.ordinal(); NaN si no hay dato. */
    public final float[] v;

    public Sample(long t, float x, float y, float z, float[] v) {
        this.t = t;
        this.x = x;
        this.y = y;
        this.z = z;
        this.v = v;
    }

    public float get(Metric m) {
        return v[m.ordinal()];
    }

    public static float[] emptyValues() {
        float[] a = new float[Metric.COUNT];
        Arrays.fill(a, Float.NaN);
        return a;
    }
}
