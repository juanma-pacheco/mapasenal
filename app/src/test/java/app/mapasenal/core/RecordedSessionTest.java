package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.Arrays;

import org.junit.BeforeClass;
import org.junit.Ignore;
import org.junit.Test;

/**
 * Procesado de dos mediciones reales hechas con un Galaxy A16 5G en una sola planta
 * (anonimizadas, ver RecordedSession): una centrada en red móvil 4G/5G y otra en Wi-Fi.
 * Los valores esperados de las estadísticas son los del informe.txt que exportó la app.
 */
public class RecordedSessionTest {
    private static RecordedSession mobile, wifi;
    private static MapResult mobileMap, wifiMap;

    @BeforeClass
    public static void load() throws IOException {
        mobile = RecordedSession.load("real_mobile");
        wifi = RecordedSession.load("real_wifi");
        mobileMap = mobile.build();
        wifiMap = wifi.build();
    }

    @Test
    public void loadsEverySample() {
        assertEquals(121, mobile.samples.size());
        assertEquals(294, wifi.samples.size());
        assertEquals(392, mobile.path.length / 3);
        assertEquals(1143, wifi.path.length / 3);
    }

    @Test
    public void mobileStatsMatchAppReport() {
        assertStats(mobileMap, Metric.LTE_RSRP, 121, -105, -116, -95, 0.38f);
        assertStats(mobileMap, Metric.LTE_RSRQ, 121, -9, -14, -7, 0f);
        assertStats(mobileMap, Metric.LTE_SINR, 121, 11, 5, 17, 0f);
        assertStats(mobileMap, Metric.NR_RSRP, 87, -110, -119, -93, 0.74f);
        assertStats(mobileMap, Metric.NR_SINR, 87, 4, -3, 9, 0.36f);
        assertFalse(mobileMap.hasData(Metric.WIFI_RSSI));
    }

    @Test
    public void wifiStatsMatchAppReport() {
        assertStats(wifiMap, Metric.WIFI_RSSI, 294, -47, -63, -27, 0f);
        assertStats(wifiMap, Metric.LTE_RSRP, 294, -99, -109, -92, 0.11f);
        assertFalse(wifiMap.hasData(Metric.NR_RSRP));
    }

    @Test
    public void floorIsAtChestHeightBelowCamera() {
        for (RecordedSession s : new RecordedSession[]{mobile, wifi}) {
            MapResult r = s == mobile ? mobileMap : wifiMap;
            float camToFloor = medianCameraY(s) - r.floorY;
            assertTrue("cámara a " + camToFloor + " m del suelo", camToFloor > 1.1f && camToFloor < 1.6f);
        }
    }

    @Test
    public void mobileSessionCeilingIsPlausible() {
        float h = mobileMap.ceilingY - mobileMap.floorY;
        assertTrue("techo a " + h + " m", h > 2.3f && h < 3.2f);
    }

    @Test
    public void heatmapMatchesMeasurementsWhereTheyWereTaken() {
        assertHeatNearSamples(mobile, mobileMap, Metric.LTE_RSRP, 2.0);
        assertHeatNearSamples(mobile, mobileMap, Metric.NR_RSRP, 3.0);
        assertHeatNearSamples(wifi, wifiMap, Metric.WIFI_RSSI, 2.0);
    }

    /**
     * Problema conocido: en estas dos mediciones no sale ninguna pared. El seguimiento AR da
     * saltos de 1-2 m durante el recorrido (en la de Wi-Fi también ~0,9 m en vertical), así que
     * las paredes vistas antes y después del salto no coinciden, y la parte alta de las paredes
     * apenas se ve con el móvil a la altura del pecho.
     */
    @Ignore("Problema conocido: saltos del seguimiento AR, ver comentario")
    @Test
    public void detectsWallsInRealSessions() {
        assertTrue(mobileMap.wallLength > 5f);
        assertTrue(wifiMap.wallLength > 5f);
    }

    private static void assertStats(MapResult r, Metric m, int count, float median, float min, float max, float fracBad) {
        MetricStats s = r.stats[m.ordinal()];
        assertEquals(m + " count", count, s.count);
        assertEquals(m + " median", median, s.median, 0.01f);
        assertEquals(m + " min", min, s.min, 0.01f);
        assertEquals(m + " max", max, s.max, 0.01f);
        assertEquals(m + " fracBad", fracBad, s.fracBad, 0.01f);
    }

    private static void assertHeatNearSamples(RecordedSession s, MapResult r, Metric m, double maxMeanError) {
        double sum = 0;
        int n = 0;
        for (Sample sm : s.samples) {
            float v = sm.get(m);
            if (Float.isNaN(v)) continue;
            int cx = (int) ((sm.x - r.originX) / r.cell), cz = (int) ((sm.z - r.originZ) / r.cell);
            float h = r.heat[m.ordinal()][cz * r.width + cx];
            assertFalse(m + ": sin mapa de calor donde hay medida", Float.isNaN(h));
            sum += Math.abs(h - v);
            n++;
        }
        double mae = sum / n;
        assertTrue(m + ": error medio " + mae + " dB", mae < maxMeanError);
    }

    private static float medianCameraY(RecordedSession s) {
        float[] y = new float[s.path.length / 3];
        for (int i = 0; i < y.length; i++) y[i] = s.path[i * 3 + 1];
        Arrays.sort(y);
        return y[y.length / 2];
    }
}
