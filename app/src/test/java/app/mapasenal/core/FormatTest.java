package app.mapasenal.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FormatTest {
    @Test
    public void usesDecimalComma() {
        assertEquals("2,8 m²", Lang.ES.format("%.1f m²", 2.8f));
        assertEquals("-105 dBm", Lang.ES.format("%.0f dBm", -105f));
        assertEquals("2.8 m²", Lang.EN.format("%.1f m²", 2.8f));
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
        assertEquals("1: 0,96 × 0,69 m, alto 1,27 m", o.describe(Lang.ES));
        assertEquals("1: 0.96 × 0.69 m, 1.27 m high", o.describe(Lang.EN));
        MapResult r = SyntheticHouse.generate(42, 0.7, 0.015).build();
        assertTrue(MapReport.text(r, Lang.ES).contains(Lang.ES.format("Altura del techo: %.2f m", r.ceilingY - r.floorY)));
        assertTrue(MapReport.text(r, Lang.ES).contains(","));
        assertTrue(MapReport.text(r, Lang.EN).contains(Lang.EN.format("Ceiling height: %.2f m", r.ceilingY - r.floorY)));
    }

    @Test
    public void spanishForAnySpanishLocaleEnglishOtherwise() {
        assertEquals(Lang.ES, Lang.of(java.util.Locale.forLanguageTag("es-ES")));
        assertEquals(Lang.ES, Lang.of(java.util.Locale.forLanguageTag("es-MX")));
        assertEquals(Lang.EN, Lang.of(java.util.Locale.forLanguageTag("en-US")));
        assertEquals(Lang.EN, Lang.of(java.util.Locale.forLanguageTag("fr-FR")));
        assertEquals(Lang.EN, Lang.of(null));
    }
}
