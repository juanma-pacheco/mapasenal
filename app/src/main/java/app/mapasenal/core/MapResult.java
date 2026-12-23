package app.mapasenal.core;

import java.util.ArrayList;
import java.util.List;

/** Resultado del procesado: plano en rejilla, paredes, objetos y mapas de calor. */
public final class MapResult {
    public static final byte UNKNOWN = 0, FREE = 1, WALL = 2, OBJECT = 3;

    /** Esquina superior izquierda de la rejilla en coordenadas del mundo (X, Z). */
    public float originX, originZ;
    public float cell;
    public int width, height;

    /** Tipo de cada celda (UNKNOWN/FREE/WALL/OBJECT), fila a fila (Z crece hacia abajo). */
    public byte[] type;
    /** Altura mínima/máxima de lo visto en cada celda sobre el suelo (m); NaN si nada. */
    public float[] minH, maxH;
    /** Celdas fuera de la vivienda (desconocidas y conectadas con el borde del mapa). */
    public boolean[] outside;

    /** heat[metric][celda]: valor interpolado; NaN donde no hay datos cerca. */
    public float[][] heat;
    /** Distancia (m, con penalización por paredes) a la medida más cercana. */
    public float[] nearest;
    public float maxInterpDist;

    public final List<WallSegment> walls = new ArrayList<>();
    public final List<DetectedObject> objects = new ArrayList<>();

    /** Recorrido en planta: pares x,z. */
    public float[] pathXZ = new float[0];
    public List<Sample> samples = new ArrayList<>();

    public float floorY, ceilingY;
    /** Altura sobre floorY hasta la que se considera suelo (ruido de la profundidad). */
    public float floorTop = 0.06f;
    /** Diferencia de altura entre las zonas de suelo (0 si se usó un suelo único). */
    public float floorLevels;
    public boolean ceilingMeasured;
    public float mappedArea, pathLength, wallLength;
    /** Orientación dominante de las paredes (normal, radianes, en coordenadas de rejilla) o NaN. */
    public double dominantAngle = Double.NaN;

    public MetricStats[] stats = new MetricStats[Metric.COUNT];

    /** Medidas reales que hacen falta para pintar el mapa de calor de una métrica. */
    public static final int MIN_MAP_SAMPLES = 5;

    public boolean hasData(Metric m) {
        MetricStats s = stats[m.ordinal()];
        return s != null && s.count > 0;
    }

    /** Si hay medidas suficientes de la métrica para pintar su mapa de calor. */
    public boolean canMap(Metric m) {
        MetricStats s = stats[m.ordinal()];
        return s != null && s.count >= MIN_MAP_SAMPLES;
    }

    /** Métricas de la tecnología con mapa de calor posible, la principal primero. */
    public List<Metric> mapMetrics(Tech t) {
        List<Metric> out = new ArrayList<>();
        for (Metric m : t.metrics()) if (canMap(m)) out.add(m);
        return out;
    }

    public boolean canMap(Tech t) {
        return !mapMetrics(t).isEmpty();
    }

    /** Lo que se muestra al abrir el resultado: Wi-Fi, si no 4G, si no 5G; null = solo el plano. */
    public Metric defaultMetric() {
        for (Tech t : Tech.values()) {
            List<Metric> ms = mapMetrics(t);
            if (!ms.isEmpty()) return ms.get(0);
        }
        return null;
    }

    public float worldX(float gx) {
        return originX + gx * cell;
    }

    public float worldZ(float gz) {
        return originZ + gz * cell;
    }
}
