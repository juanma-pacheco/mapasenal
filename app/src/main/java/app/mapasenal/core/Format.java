package app.mapasenal.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Nombres de las mediciones tal como los ve el usuario. Los números se formatean con {@link Lang}. */
public final class Format {
    private static final Pattern SESSION = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})_(\\d{2})-(\\d{2})-\\d{2}");

    private Format() {
    }

    /** "2026-12-21_11-05-16" (nombre de la carpeta de una medición) -> "21/12/2026 11:05". */
    public static String sessionLabel(String dirName) {
        Matcher m = SESSION.matcher(dirName);
        if (!m.matches()) return dirName.replace('_', ' ');
        return m.group(3) + "/" + m.group(2) + "/" + m.group(1) + " " + m.group(4) + ":" + m.group(5);
    }
}
