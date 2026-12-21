package app.mapasenal.core;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class MetricStatsTest {
    private static List<Sample> wifi(float... values) {
        List<Sample> out = new ArrayList<>();
        for (float v : values) {
            float[] vals = Sample.emptyValues();
            vals[Metric.WIFI_RSSI.ordinal()] = v;
            out.add(new Sample(0, 0, 0, 0, vals));
        }
        return out;
    }

    @Test
    public void oddCountUsesMiddleValue() {
        MetricStats s = MetricStats.of(Metric.WIFI_RSSI, wifi(-50, -70, -60));
        assertEquals(3, s.count);
        assertEquals(-70f, s.min, 0f);
        assertEquals(-50f, s.max, 0f);
        assertEquals(-60f, s.median, 0f);
        assertEquals(-60f, s.mean, 1e-4f);
    }

    @Test
    public void evenCountAveragesMiddleValues() {
        MetricStats s = MetricStats.of(Metric.WIFI_RSSI, wifi(-40, -50, -60, -80));
        assertEquals(-55f, s.median, 0f);
    }

    @Test
    public void countsShareBelowBadThreshold() {
        // Wi-Fi: malo por debajo de -67 dBm; -67 justo no cuenta.
        MetricStats s = MetricStats.of(Metric.WIFI_RSSI, wifi(-50, -67, -70, -80));
        assertEquals(0.5f, s.fracBad, 0f);
    }

    @Test
    public void ignoresMissingValues() {
        List<Sample> samples = wifi(-50, Float.NaN, -60);
        MetricStats s = MetricStats.of(Metric.WIFI_RSSI, samples);
        assertEquals(2, s.count);
        assertEquals(-55f, s.median, 0f);
        assertEquals(0, MetricStats.of(Metric.LTE_RSRP, samples).count);
    }

    @Test
    public void emptyInputGivesZeroCount() {
        assertEquals(0, MetricStats.of(Metric.WIFI_RSSI, Collections.emptyList()).count);
    }
}
