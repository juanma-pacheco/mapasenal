package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MetricTest {
    @Test
    public void normalizeMapsWorstToZeroAndBestToOne() {
        for (Metric m : Metric.values()) {
            assertEquals(m.name(), 0f, m.normalize(m.worst), 1e-6f);
            assertEquals(m.name(), 1f, m.normalize(m.best), 1e-6f);
            assertEquals(m.name(), 0.5f, m.normalize((m.worst + m.best) / 2), 1e-6f);
        }
    }

    @Test
    public void normalizeClampsOutOfRangeValues() {
        assertEquals(0f, Metric.WIFI_RSSI.normalize(-120f), 0f);
        assertEquals(1f, Metric.WIFI_RSSI.normalize(-10f), 0f);
    }

    @Test
    public void badThresholdLiesWithinScale() {
        for (Metric m : Metric.values()) {
            assertTrue(m.name(), m.badBelow > m.worst && m.badBelow < m.best);
        }
    }
}
