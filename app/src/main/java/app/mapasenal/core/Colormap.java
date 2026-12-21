package app.mapasenal.core;

/** Escala de color rojo (malo) -> amarillo -> verde (bueno). */
public final class Colormap {
    private static final float[] POS = {0f, 0.25f, 0.5f, 0.75f, 1f};
    private static final int[][] RGB = {
            {215, 48, 39},
            {252, 141, 89},
            {254, 224, 139},
            {145, 207, 96},
            {26, 152, 80}
    };

    private Colormap() {
    }

    public static int argb(float t, int alpha) {
        if (t <= 0f) return pack(alpha, RGB[0]);
        if (t >= 1f) return pack(alpha, RGB[RGB.length - 1]);
        for (int i = 1; i < POS.length; i++) {
            if (t <= POS[i]) {
                float f = (t - POS[i - 1]) / (POS[i] - POS[i - 1]);
                int r = Math.round(RGB[i - 1][0] + f * (RGB[i][0] - RGB[i - 1][0]));
                int g = Math.round(RGB[i - 1][1] + f * (RGB[i][1] - RGB[i - 1][1]));
                int b = Math.round(RGB[i - 1][2] + f * (RGB[i][2] - RGB[i - 1][2]));
                return (alpha << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return pack(alpha, RGB[RGB.length - 1]);
    }

    public static int argb(Metric m, float v, int alpha) {
        return argb(m.normalize(v), alpha);
    }

    private static int pack(int a, int[] c) {
        return (a << 24) | (c[0] << 16) | (c[1] << 8) | c[2];
    }

    public static float[] stopPositions() {
        return POS.clone();
    }

    public static int[] stopColors() {
        int[] out = new int[RGB.length];
        for (int i = 0; i < RGB.length; i++) out[i] = pack(255, RGB[i]);
        return out;
    }
}
