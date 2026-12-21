package app.mapasenal.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formato de los textos que ve el usuario (la app está en español: coma decimal). */
public final class Format {
    public static final Locale ES = Locale.forLanguageTag("es-ES");

    private static final Pattern SESSION = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})_(\\d{2})-(\\d{2})-\\d{2}");

    private Format() {
    }

    public static String of(String fmt, Object... args) {
        return String.format(ES, fmt, args);
    }

    /** "2026-12-21_11-05-16" (nombre de la carpeta de una medición) -> "21/12/2026 11:05". */
    public static String sessionLabel(String dirName) {
        Matcher m = SESSION.matcher(dirName);
        if (!m.matches()) return dirName.replace('_', ' ');
        return m.group(3) + "/" + m.group(2) + "/" + m.group(1) + " " + m.group(4) + ":" + m.group(5);
    }
}
