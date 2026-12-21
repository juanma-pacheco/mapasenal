package app.mapasenal.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resumen en texto del resultado. */
public final class MapReport {
    private static final Pattern BAD = Pattern.compile("(\\d+)% de medidas por debajo de [^\\n]*");

    private MapReport() {
    }

    /** Si la línea es el título de una sección del informe ("Objetos (...):", "Celdas 4G usadas ..."). */
    public static boolean isHeading(String line) {
        return line.endsWith(":") && !line.startsWith(" ");
    }

    /**
     * Posición {inicio, fin, porcentaje} del texto "N% de medidas por debajo de ..." en una línea de
     * métrica, o null si no lo tiene.
     */
    public static int[] badShare(String line) {
        Matcher m = BAD.matcher(line);
        if (!m.find()) return null;
        return new int[]{m.start(), m.end(), Integer.parseInt(m.group(1))};
    }

    public static String text(MapResult r) {
        StringBuilder sb = new StringBuilder();
        Locale L = Format.ES;
        sb.append(String.format(L, "Superficie recorrida y vista: %.1f m²\n", r.mappedArea));
        sb.append(String.format(L, "Recorrido: %.1f m, %d medidas de señal\n", r.pathLength, r.samples.size()));
        sb.append(String.format(L, "Altura del techo: %.2f m%s\n", r.ceilingY - r.floorY,
                r.ceilingMeasured ? "" : " (no medida, valor por defecto)"));
        sb.append(String.format(L, "Paredes: %d tramos, %.1f m en total\n", r.walls.size(), r.wallLength));
        sb.append('\n');
        for (Metric m : Metric.values()) {
            MetricStats s = r.stats[m.ordinal()];
            if (s == null || s.count == 0) continue;
            sb.append(String.format(L, "%s: mediana %.0f %s (mín %.0f, máx %.0f), %.0f%% de medidas por debajo de %.0f %s\n",
                    m.label, s.median, m.unit, s.min, s.max, 100f * s.fracBad, m.badBelow, m.unit));
        }
        if (!r.objects.isEmpty()) {
            sb.append("\nObjetos (largo × ancho, alto):\n");
            for (DetectedObject o : r.objects) sb.append("  ").append(o.describe()).append('\n');
        }
        return sb.toString();
    }
}
