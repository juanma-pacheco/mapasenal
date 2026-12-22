package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Medición real de una casa y su patio hecha con la versión 1.7: el patio tiene una zona unos
 * 80 cm más baja a la que se baja por escalones. Hubo tres saltos de mapa y al final ARCore
 * se relocalizó en el salón. Anonimizada: solo posiciones relativas, señal y vóxeles.
 */
public class RealPatioSessionTest {
    private static RecordedSession patio;
    private static MapResult map;

    @BeforeClass
    public static void load() throws Exception {
        patio = RecordedSession.load("real_patio");
        map = patio.build();
    }

    @Test
    public void loadsEverySample() {
        assertEquals(288, patio.samples.size());
    }

    @Test
    public void statsMatchAppReport() {
        MetricStats s = map.stats[Metric.WIFI_RSSI.ordinal()];
        assertEquals(-51, s.median, 0.01);
        assertEquals(-75, s.min, 0.01);
        assertEquals(-34, s.max, 0.01);
    }

    @Test
    public void findsTheLowerPartOfThePatio() {
        assertTrue("niveles " + map.floorLevels, map.floorLevels > 0.6f && map.floorLevels < 1.3f);
    }

    @Test
    public void floorOfBothLevelsIsFree() {
        int free = 0, obj = 0;
        for (byte t : map.type) {
            if (t == MapResult.FREE) free++;
            if (t == MapResult.OBJECT) obj++;
        }
        // Con un suelo único, el de la casa contaba como mueble
        assertTrue("suelo libre " + free + " objetos " + obj, free > 0.4 * (free + obj));
    }

    @Test
    public void mostOfThePathIsOnFreeFloor() {
        float[] p = patio.path;
        int onFree = 0, known = 0;
        for (int i = 0; i < p.length; i += 3) {
            int cx = (int) Math.floor((p[i] - map.originX) / map.cell);
            int cz = (int) Math.floor((p[i + 2] - map.originZ) / map.cell);
            if (cx < 0 || cz < 0 || cx >= map.width || cz >= map.height) continue;
            byte t = map.type[cz * map.width + cx];
            if (t == MapResult.UNKNOWN) continue;
            known++;
            if (t == MapResult.FREE) onFree++;
        }
        assertTrue("recorrido sobre suelo libre " + onFree + "/" + known, onFree > 0.75 * known);
    }

    @Test
    public void ceilingIsAboveTheHouseFloor() {
        float h = map.ceilingY - map.floorY;
        assertTrue("techo " + h, h > 2.2f && h < 2.9f);
    }
}
