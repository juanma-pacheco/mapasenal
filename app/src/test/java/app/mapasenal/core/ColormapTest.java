package app.mapasenal.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ColormapTest {
    private static final int RED = 0xFFD73027, GREEN = 0xFF1A9850, YELLOW = 0xFFFEE08B;

    @Test
    public void endsAreRedAndGreen() {
        assertEquals(RED, Colormap.argb(0f, 255));
        assertEquals(GREEN, Colormap.argb(1f, 255));
        assertEquals(YELLOW, Colormap.argb(0.5f, 255));
    }

    @Test
    public void clampsOutOfRange() {
        assertEquals(RED, Colormap.argb(-1f, 255));
        assertEquals(GREEN, Colormap.argb(2f, 255));
    }

    @Test
    public void keepsAlpha() {
        assertEquals(0x80, Colormap.argb(0.3f, 0x80) >>> 24);
        assertEquals(0x00D73027, Colormap.argb(0f, 0));
    }

    @Test
    public void interpolatesBetweenStops() {
        int c = Colormap.argb(0.125f, 255); // mitad entre rojo y naranja (252,141,89)
        assertEquals(234, (c >> 16) & 0xFF);
        assertEquals(95, (c >> 8) & 0xFF);
        assertEquals(64, c & 0xFF);
    }

    @Test
    public void metricScaleMapsBadToRed() {
        assertEquals(RED, Colormap.argb(Metric.WIFI_RSSI, -95f, 255));
        assertEquals(GREEN, Colormap.argb(Metric.WIFI_RSSI, -30f, 255));
    }

    @Test
    public void stopsAreConsistent() {
        assertEquals(Colormap.stopPositions().length, Colormap.stopColors().length);
        assertArrayEquals(new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}, Colormap.stopPositions(), 0f);
    }
}
