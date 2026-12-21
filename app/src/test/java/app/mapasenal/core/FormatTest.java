package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FormatTest {
    @Test
    public void usesDecimalComma() {
        assertEquals("2,8 m²", Format.of("%.1f m²", 2.8f));
        assertEquals("-105 dBm", Format.of("%.0f dBm", -105f));
    }

    @Test
    public void sessionLabelIsReadableDateAndTime() {
        assertEquals("21/12/2026 11:05", Format.sessionLabel("2026-12-21_11-05-16"));
    }

    @Test
    public void unknownFolderNamesAreKept() {
        assertEquals("mi medición", Format.sessionLabel("mi_medición"));
    }

    @Test
    public void reportUsesDecimalComma() {
        DetectedObject o = new DetectedObject();
        o.id = 1;
        o.length = 0.96f;
        o.width = 0.69f;
        o.height = 1.27f;
        assertEquals("1: 0,96 × 0,69 m, alto 1,27 m", o.describe());
        MapResult r = SyntheticHouse.generate(42, 0.7, 0.015).build();
        assertTrue(MapReport.text(r).contains(Format.of("Altura del techo: %.2f m", r.ceilingY - r.floorY)));
        assertTrue(MapReport.text(r).contains(","));
    }
}
