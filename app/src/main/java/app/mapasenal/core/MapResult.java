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

    public boolean hasData(Metric m) {
        MetricStats s = stats[m.ordinal()];
        return s != null && s.count > 0;
    }

    public float worldX(float gx) {
        return originX + gx * cell;
    }

    public float worldZ(float gz) {
        return originZ + gz * cell;
    }
}
