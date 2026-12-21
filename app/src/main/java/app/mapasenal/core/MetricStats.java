package app.mapasenal.core;

import java.util.Arrays;
import java.util.List;

/** Estadísticos de una métrica sobre las medidas reales (no interpoladas). */
public final class MetricStats {
    public int count;
    public float min, max, median, mean;
    /** Fracción de medidas por debajo del umbral "malo" de la métrica. */
    public float fracBad;

    public static MetricStats of(Metric m, List<Sample> samples) {
        float[] vals = new float[samples.size()];
        int n = 0;
        for (Sample s : samples) {
            float v = s.get(m);
            if (!Float.isNaN(v)) vals[n++] = v;
        }
        MetricStats st = new MetricStats();
        st.count = n;
        if (n == 0) return st;
        vals = Arrays.copyOf(vals, n);
        Arrays.sort(vals);
        st.min = vals[0];
        st.max = vals[n - 1];
        st.median = (n % 2 == 1) ? vals[n / 2] : 0.5f * (vals[n / 2 - 1] + vals[n / 2]);
        double sum = 0;
        int bad = 0;
        for (float v : vals) {
            sum += v;
            if (v < m.badBelow) bad++;
        }
        st.mean = (float) (sum / n);
        st.fracBad = bad / (float) n;
        return st;
    }
}
