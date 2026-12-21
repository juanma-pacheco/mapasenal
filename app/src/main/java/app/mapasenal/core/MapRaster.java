package app.mapasenal.core;

/** Convierte el resultado en imágenes ARGB de 1 píxel por celda, listas para escalar. */
public final class MapRaster {
    /**
     * Fuera de la vivienda (o si no se han visto paredes que la cierren) el calor se pinta sólo
     * hasta esta distancia (m) de una medida real.
     */
    public static final float OUTSIDE_REACH = 1.0f;
    /** Margen (m) alrededor del contenido al recortar la imagen. */
    public static final float CROP_MARGIN = 0.5f;

    private MapRaster() {
    }

    /** Plano base: suelo visto en gris claro, objetos en gris medio, paredes en gris oscuro. */
    public static int[] base(MapResult r) {
        int[] px = new int[r.width * r.height];
        for (int i = 0; i < px.length; i++) {
            switch (r.type[i]) {
                case MapResult.FREE:
                    px[i] = 0xFFF1F1F1;
                    break;
                case MapResult.OBJECT:
                    px[i] = 0xFFD5D5D5;
                    break;
                case MapResult.WALL:
                    px[i] = 0xFF8A8A8A;
                    break;
                default:
                    px[i] = 0x00000000;
            }
        }
        return px;
    }

    /**
     * Capa de calor de una métrica. La opacidad baja con la distancia a la medida más
     * cercana, para que se vea dónde el valor es medido y dónde es estimado.
     */
    public static int[] heat(MapResult r, Metric m, int maxAlpha) {
        float[] h = r.heat[m.ordinal()];
        int[] px = new int[r.width * r.height];
        for (int i = 0; i < px.length; i++) {
            float v = h[i];
            if (!heatVisible(r, i, v)) continue;
            float d = r.nearest[i] / r.maxInterpDist;
            float a = 1f - 0.65f * Math.min(1f, d);
            px[i] = Colormap.argb(m, v, Math.round(maxAlpha * a));
        }
        return px;
    }

    static boolean heatVisible(MapResult r, int i, float v) {
        if (Float.isNaN(v)) return false;
        boolean out = r.outside != null && r.outside[i];
        return !out || r.nearest[i] <= OUTSIDE_REACH;
    }

    /**
     * Rectángulo de celdas {x0, z0, x1, z1} (x1, z1 exclusivos) con lo importante del mapa: plano
     * visto a menos de maxInterpDist de alguna medida, calor de la métrica (si m no es null),
     * recorrido, paredes y objetos, con un margen alrededor.
     */
    public static int[] contentBounds(MapResult r, Metric m) {
        int W = r.width, H = r.height;
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        float[] heat = m != null && r.heat != null ? r.heat[m.ordinal()] : null;
        boolean noSignal = r.nearest == null || r.samples.isEmpty();
        for (int z = 0; z < H; z++) {
            for (int x = 0; x < W; x++) {
                int i = z * W + x;
                // Plano visto sólo si está cerca de alguna medida: manchas sueltas lejanas
                // (reflejos, ventanas) no deben agrandar la imagen.
                boolean seen = r.type[i] != MapResult.UNKNOWN && (noSignal || r.nearest[i] <= r.maxInterpDist);
                boolean drawn = seen || (heat != null && heatVisible(r, i, heat[i]));
                if (drawn) include(b, x, z);
            }
        }
        for (int k = 0; k + 1 < r.pathXZ.length; k += 2) includeWorld(b, r, r.pathXZ[k], r.pathXZ[k + 1]);
        for (WallSegment w : r.walls) {
            includeWorld(b, r, w.x1, w.z1);
            includeWorld(b, r, w.x2, w.z2);
        }
        for (DetectedObject o : r.objects) {
            float half = o.length / 2;
            includeWorld(b, r, o.cx - half, o.cz - half);
            includeWorld(b, r, o.cx + half, o.cz + half);
        }
        if (b[0] > b[2]) return new int[]{0, 0, W, H};
        int margin = Math.round(CROP_MARGIN / r.cell);
        return new int[]{
                Math.max(0, b[0] - margin), Math.max(0, b[1] - margin),
                Math.min(W, b[2] + 1 + margin), Math.min(H, b[3] + 1 + margin)};
    }

    private static void includeWorld(int[] b, MapResult r, float wx, float wz) {
        include(b, (int) Math.floor((wx - r.originX) / r.cell), (int) Math.floor((wz - r.originZ) / r.cell));
    }

    private static void include(int[] b, int x, int z) {
        b[0] = Math.min(b[0], x);
        b[1] = Math.min(b[1], z);
        b[2] = Math.max(b[2], x);
        b[3] = Math.max(b[3], z);
    }
}
