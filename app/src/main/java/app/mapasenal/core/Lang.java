package app.mapasenal.core;

import java.util.Locale;

/**
 * Idioma de los textos que genera el núcleo (informe, objetos). La interfaz usa los recursos de
 * Android; esto cubre lo que se calcula fuera de ella y se guarda también en informe.txt.
 */
public enum Lang {
    ES(Locale.forLanguageTag("es-ES")),
    EN(Locale.UK);

    /** Formato de números: coma decimal en español, punto en inglés. */
    public final Locale locale;

    Lang(Locale locale) {
        this.locale = locale;
    }

    /** Español para cualquier variante de español; inglés para todo lo demás. */
    public static Lang of(Locale l) {
        return l != null && "es".equals(l.getLanguage()) ? ES : EN;
    }

    public String format(String fmt, Object... args) {
        return String.format(locale, fmt, args);
    }

    String areaLine() {
        return this == ES ? "Superficie recorrida y vista: %.1f m²\n" : "Area walked and seen: %.1f m²\n";
    }

    String pathLine() {
        return this == ES ? "Recorrido: %.1f m, %d medidas de señal\n" : "Path: %.1f m, %d signal samples\n";
    }

    String ceilingLine() {
        return this == ES ? "Altura del techo: %.2f m%s\n" : "Ceiling height: %.2f m%s\n";
    }

    String ceilingDefault() {
        return this == ES ? " (no medida, valor por defecto)" : " (not measured, default value)";
    }

    String wallsLine() {
        return this == ES ? "Paredes: %d tramos, %.1f m en total\n" : "Walls: %d segments, %.1f m in total\n";
    }

    /** Argumentos: etiqueta, mediana, unidad, mín, máx, % malo, umbral, unidad. */
    String metricLine() {
        return this == ES
                ? "%s: mediana %.0f %s (mín %.0f, máx %.0f), %.0f%% de medidas por debajo de %.0f %s\n"
                : "%s: median %.0f %s (min %.0f, max %.0f), %.0f%% of samples below %.0f %s\n";
    }

    String objectsHeading() {
        return this == ES ? "Objetos (largo × ancho, alto):" : "Objects (length × width, height):";
    }

    String object() {
        return this == ES ? "%d: %.2f × %.2f m, alto %.2f m%s" : "%d: %.2f × %.2f m, %.2f m high%s";
    }

    String objectElevated() {
        return this == ES ? ", superficie a %.2f m con hueco debajo (mesa/estante)"
                : ", top at %.2f m with open space below (table/shelf)";
    }
}
