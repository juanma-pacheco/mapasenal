package app.mapasenal.core;

/** Convierte el resultado en imágenes ARGB de 1 píxel por celda, listas para escalar. */
public final class MapRaster {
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
            if (Float.isNaN(v) || (r.outside != null && r.outside[i])) continue;
            float d = r.nearest[i] / r.maxInterpDist;
            float a = 1f - 0.65f * Math.min(1f, d);
            px[i] = Colormap.argb(m, v, Math.round(maxAlpha * a));
        }
        return px;
    }
}
