package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.BeforeClass;
import org.junit.Ignore;
import org.junit.Test;

/**
 * Procesado de tres mediciones reales hechas con un Galaxy A16 5G en una sola planta
 * (anonimizadas, ver RecordedSession): una centrada en red móvil 4G/5G y dos en Wi-Fi, la
 * segunda con caminos de ida y vuelta. Las tres se grabaron antes de guardar los datos
 * relativos a anclajes, así que tienen la deriva del seguimiento sin corregir.
 * Los valores esperados de las estadísticas son los del informe.txt que exportó la app.
 */
public class RecordedSessionTest {
    private static RecordedSession mobile, wifi, wifi2;
    private static MapResult mobileMap, wifiMap, wifi2Map;

    @BeforeClass
    public static void load() throws Exception {
        mobile = RecordedSession.load("real_mobile");
        wifi = RecordedSession.load("real_wifi");
        wifi2 = RecordedSession.load("real_wifi_2");
        mobileMap = mobile.build();
        wifiMap = wifi.build();
        wifi2Map = wifi2.build();
    }

    @Test
    public void loadsEverySample() {
        assertEquals(121, mobile.samples.size());
        assertEquals(294, wifi.samples.size());
        assertEquals(392, mobile.path.length / 3);
        assertEquals(1143, wifi.path.length / 3);
        assertEquals(145, wifi2.samples.size());
        assertEquals(533, wifi2.path.length / 3);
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
        assertStats(wifi2Map, Metric.WIFI_RSSI, 145, -54, -61, -40, 0f);
        assertStats(wifi2Map, Metric.LTE_RSRP, 145, -97, -102, -94, 0f);
    }

    @Test
    public void floorIsAtChestHeightBelowCamera() {
        for (RecordedSession s : new RecordedSession[]{mobile, wifi, wifi2}) {
            MapResult r = s == mobile ? mobileMap : s == wifi ? wifiMap : wifi2Map;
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
        assertHeatNearSamples(wifi2, wifi2Map, Metric.WIFI_RSSI, 2.0);
    }

    /**
     * Problema conocido: en estas mediciones no sale ninguna pared. Se grabaron guardando todo en
     * coordenadas del mundo, así que la deriva y los saltos del seguimiento AR (de hasta 1-2 m)
     * no están corregidos y las paredes vistas en momentos distintos no coinciden. Además la
     * profundidad lejana (hasta 4,5 m entonces) dibuja las paredes como abanicos de puntos en vez
     * de líneas.
     */
    @Ignore("Problema conocido: saltos del seguimiento AR, ver comentario")
    @Test
    public void detectsWallsInRealSessions() {
        assertTrue(mobileMap.wallLength > 5f);
        assertTrue(wifiMap.wallLength > 5f);
        assertTrue(wifi2Map.wallLength > 5f);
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
