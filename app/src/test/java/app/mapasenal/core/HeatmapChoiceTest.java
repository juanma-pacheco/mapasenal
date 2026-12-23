package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Qué tecnologías (Wi-Fi, 4G, 5G) se pueden elegir en el selector del mapa de calor. */
public class HeatmapChoiceTest {
    private static MapResult withCounts(int wifi, int lte, int nr) {
        List<Sample> s = new ArrayList<>();
        int n = Math.max(wifi, Math.max(lte, nr));
        for (int i = 0; i < n; i++) {
            float[] v = Sample.emptyValues();
            if (i < wifi) v[Metric.WIFI_RSSI.ordinal()] = -50;
            if (i < lte) {
                v[Metric.LTE_RSRP.ordinal()] = -95;
                v[Metric.LTE_SINR.ordinal()] = 5;
            }
            if (i < nr) v[Metric.NR_RSRP.ordinal()] = -90;
            s.add(new Sample(i, 0, 0, 0, v));
        }
        MapResult r = new MapResult();
        r.samples = s;
        for (Metric m : Metric.values()) r.stats[m.ordinal()] = MetricStats.of(m, s);
        return r;
    }

    @Test
    public void everyMetricBelongsToItsTechnology() {
        assertEquals(Collections.singletonList(Metric.WIFI_RSSI), Tech.WIFI.metrics());
        assertEquals(Arrays.asList(Metric.LTE_RSRP, Metric.LTE_RSRQ, Metric.LTE_SINR), Tech.LTE.metrics());
        assertEquals(Arrays.asList(Metric.NR_RSRP, Metric.NR_SINR), Tech.NR.metrics());
        assertEquals("4G RSRP", Metric.LTE_RSRP.label);
        assertEquals("5G SS-SINR", Metric.NR_SINR.label);
    }

    @Test
    public void onlyTechnologiesWithMeasurementsCanBeChosen() {
        MapResult r = withCounts(40, 40, 0);
        assertTrue(r.canMap(Tech.WIFI));
        assertTrue(r.canMap(Tech.LTE));
        assertFalse(r.canMap(Tech.NR));
        // RSRQ no se midió: no se ofrece
        assertEquals(Arrays.asList(Metric.LTE_RSRP, Metric.LTE_SINR), r.mapMetrics(Tech.LTE));
    }

    @Test
    public void aHandfulOfSamplesIsNotEnoughForAMap() {
        MapResult r = withCounts(40, 40, MapResult.MIN_MAP_SAMPLES - 1);
        assertTrue(r.hasData(Metric.NR_RSRP));
        assertFalse(r.canMap(Tech.NR));
        assertTrue(withCounts(40, 40, MapResult.MIN_MAP_SAMPLES).canMap(Tech.NR));
    }

    @Test
    public void opensWithWifiThenMobile() {
        assertEquals(Metric.WIFI_RSSI, withCounts(40, 40, 40).defaultMetric());
        assertEquals(Metric.LTE_RSRP, withCounts(0, 40, 40).defaultMetric());
        assertEquals(Metric.NR_RSRP, withCounts(0, 0, 40).defaultMetric());
        assertNull(withCounts(0, 0, 0).defaultMetric());
    }

    @Test
    public void realMobileSessionOffers4gAnd5gButNotWifi() throws Exception {
        MapResult r = RecordedSession.load("real_mobile").build();
        assertFalse(r.canMap(Tech.WIFI));
        assertTrue(r.canMap(Tech.LTE));
        assertTrue(r.canMap(Tech.NR));
        assertEquals(Metric.LTE_RSRP, r.defaultMetric());
    }
}
