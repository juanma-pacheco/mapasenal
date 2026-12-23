package app.mapasenal.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resumen en texto del resultado. */
public final class MapReport {
    private static final Pattern BAD = Pattern.compile("(\\d+)% (?:de medidas por debajo de|of samples below) [^\\n]*");

    private MapReport() {
    }

    /** Si la línea es el título de una sección del informe ("Objetos (...):", "Celdas 4G usadas ..."). */
    public static boolean isHeading(String line) {
        return line.endsWith(":") && !line.startsWith(" ");
    }

    /**
     * Posición {inicio, fin, porcentaje} del texto "N% de medidas por debajo de ..." ("N% of samples
     * below ...") en una línea de métrica, o null si no lo tiene.
     */
    public static int[] badShare(String line) {
        Matcher m = BAD.matcher(line);
        if (!m.find()) return null;
        return new int[]{m.start(), m.end(), Integer.parseInt(m.group(1))};
    }

    public static String text(MapResult r, Lang L) {
        StringBuilder sb = new StringBuilder();
        sb.append(L.format(L.areaLine(), r.mappedArea));
        sb.append(L.format(L.pathLine(), r.pathLength, r.samples.size()));
        sb.append(L.format(L.ceilingLine(), r.ceilingY - r.floorY, r.ceilingMeasured ? "" : L.ceilingDefault()));
        sb.append(L.format(L.wallsLine(), r.walls.size(), r.wallLength));
        sb.append('\n');
        for (Metric m : Metric.values()) {
            MetricStats s = r.stats[m.ordinal()];
            if (s == null || s.count == 0) continue;
            sb.append(L.format(L.metricLine(),
                    m.label, s.median, m.unit, s.min, s.max, 100f * s.fracBad, m.badBelow, m.unit));
        }
        if (!r.objects.isEmpty()) {
            sb.append('\n').append(L.objectsHeading()).append('\n');
            for (DetectedObject o : r.objects) sb.append("  ").append(o.describe(L)).append('\n');
        }
        return sb.toString();
    }
}
