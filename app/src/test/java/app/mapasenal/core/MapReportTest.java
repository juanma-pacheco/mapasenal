package app.mapasenal.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MapReportTest {
    @Test
    public void recognisesSectionHeadings() {
        assertTrue(MapReport.isHeading("Objetos (largo × ancho, alto):"));
        assertTrue(MapReport.isHeading("Celdas 4G usadas (nº de medidas):"));
        assertFalse(MapReport.isHeading("Wi-Fi RSSI: mediana -47 dBm (mín -63, máx -27), 0% de medidas por debajo de -67 dBm"));
        assertFalse(MapReport.isHeading("  1: 0,96 × 0,69 m, alto 1,27 m"));
    }

    @Test
    public void findsShareOfBadMeasurements() {
        String line = "4G RSRP: mediana -105 dBm (mín -116, máx -95), 38% de medidas por debajo de -105 dBm";
        int[] b = MapReport.badShare(line);
        assertArrayEquals(new int[]{line.indexOf("38%"), line.length(), 38}, b);
        assertNull(MapReport.badShare("Recorrido: 2,3 m, 35 medidas de señal"));
        String en = "4G RSRP: median -105 dBm (min -116, max -95), 38% of samples below -105 dBm";
        assertArrayEquals(new int[]{en.indexOf("38%"), en.length(), 38}, MapReport.badShare(en));
    }

    @Test
    public void everyMetricLineOfARealReportHasABadShare() throws Exception {
        MapResult r = RecordedSession.load("real_mobile").build();
        for (Lang lang : Lang.values()) {
            int metricLines = 0;
            for (String line : MapReport.text(r, lang).split("\n")) {
                if (line.contains("mediana") || line.contains("median")) {
                    metricLines++;
                    assertTrue(line, MapReport.badShare(line) != null);
                }
            }
            assertTrue(lang + ": " + metricLines, metricLines == 5);
        }
    }
}
