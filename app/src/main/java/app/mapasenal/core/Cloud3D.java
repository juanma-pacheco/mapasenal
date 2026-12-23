package app.mapasenal.core;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Nube de puntos con color en coordenadas del mundo, lista para exportar: como PLY (formato
 * estándar que abren MeshLab, CloudCompare, Blender o visores web) y como página HTML con un
 * visor 3D que funciona sin conexión.
 */
public final class Cloud3D {
    /** x, y, z de cada punto (Y hacia arriba, metros). */
    public final float[] xyz;
    /** r, g, b de cada punto. */
    public final byte[] rgb;
    /** Cómo se colorearon los puntos, para el visor: "foto" o "altura". */
    public final String coloring;

    public Cloud3D(float[] xyz, byte[] rgb, String coloring) {
        if (xyz.length / 3 != rgb.length / 3) throw new IllegalArgumentException("tamaños distintos");
        this.xyz = xyz;
        this.rgb = rgb;
        this.coloring = coloring;
    }

    public int size() {
        return xyz.length / 3;
    }

    /** Desde una nube con color. */
    public static Cloud3D of(ColorCloud c) {
        int count = c.size();
        float[] xyz = new float[count * 3];
        byte[] rgb = new byte[count * 3];
        int[] i = {0};
        c.forEach((x, y, z, r, g, b, cnt) -> {
            int k = i[0]++;
            xyz[3 * k] = x;
            xyz[3 * k + 1] = y;
            xyz[3 * k + 2] = z;
            rgb[3 * k] = (byte) r;
            rgb[3 * k + 1] = (byte) g;
            rgb[3 * k + 2] = (byte) b;
        });
        return new Cloud3D(xyz, rgb, "foto");
    }

    /**
     * Desde los vóxeles de una medición antigua, que no guardaba color: se colorea por altura
     * (de azul en lo más bajo a teja arriba). Se omiten los vóxeles vistos una sola vez, casi
     * siempre ruido.
     */
    public static Cloud3D byHeight(VoxelCloud cloud) {
        int[] count = {0};
        float[] lo = {Float.MAX_VALUE}, hi = {-Float.MAX_VALUE};
        cloud.forEach((ix, iy, iz, c) -> {
            if (c < 2) return;
            count[0]++;
            lo[0] = Math.min(lo[0], iy);
            hi[0] = Math.max(hi[0], iy);
        });
        float[] xyz = new float[count[0] * 3];
        byte[] rgb = new byte[count[0] * 3];
        float v = cloud.voxel, h = v * 0.5f;
        float span = Math.max(1f, hi[0] - lo[0]);
        int[] i = {0};
        cloud.forEach((ix, iy, iz, c) -> {
            if (c < 2) return;
            int k = i[0]++;
            xyz[3 * k] = ix * v + h;
            xyz[3 * k + 1] = iy * v + h;
            xyz[3 * k + 2] = iz * v + h;
            int col = heightColor((iy - lo[0]) / span);
            rgb[3 * k] = (byte) (col >> 16);
            rgb[3 * k + 1] = (byte) (col >> 8);
            rgb[3 * k + 2] = (byte) col;
        });
        return new Cloud3D(xyz, rgb, "altura");
    }

    /** Azul en lo más bajo, verde azulado, crema y teja en lo más alto (no se confunde con la señal). */
    static int heightColor(float t) {
        int[][] stops = {{45, 75, 160}, {60, 160, 165}, {235, 220, 160}, {200, 105, 60}};
        t = Math.max(0f, Math.min(1f, t)) * (stops.length - 1);
        int i = Math.min(stops.length - 2, (int) t);
        float f = t - i;
        int r = Math.round(stops[i][0] + f * (stops[i + 1][0] - stops[i][0]));
        int g = Math.round(stops[i][1] + f * (stops[i + 1][1] - stops[i][1]));
        int b = Math.round(stops[i][2] + f * (stops[i + 1][2] - stops[i][2]));
        return (r << 16) | (g << 8) | b;
    }

    /** Como mucho max puntos, tomando uno de cada k repartidos por toda la nube. */
    public Cloud3D limit(int max) {
        int n = size();
        if (n <= max) return this;
        float[] x = new float[max * 3];
        byte[] c = new byte[max * 3];
        for (int i = 0; i < max; i++) {
            int src = (int) ((long) i * n / max);
            System.arraycopy(xyz, 3 * src, x, 3 * i, 3);
            System.arraycopy(rgb, 3 * src, c, 3 * i, 3);
        }
        return new Cloud3D(x, c, coloring);
    }

    /** PLY binario (little endian): x, y, z en float y r, g, b en uchar. */
    public void writePly(OutputStream os) throws IOException {
        String header = "ply\nformat binary_little_endian 1.0\ncomment Mapa de senal\nelement vertex " + size()
                + "\nproperty float x\nproperty float y\nproperty float z\n"
                + "property uchar red\nproperty uchar green\nproperty uchar blue\nend_header\n";
        os.write(header.getBytes(StandardCharsets.US_ASCII));
        ByteBuffer b = ByteBuffer.allocate(15 * 4096).order(ByteOrder.LITTLE_ENDIAN);
        for (int k = 0; k < size(); k++) {
            b.putFloat(xyz[3 * k]).putFloat(xyz[3 * k + 1]).putFloat(xyz[3 * k + 2])
                    .put(rgb[3 * k]).put(rgb[3 * k + 1]).put(rgb[3 * k + 2]);
            if (b.remaining() < 15) {
                os.write(b.array(), 0, b.position());
                b.clear();
            }
        }
        os.write(b.array(), 0, b.position());
    }

    /**
     * Página del visor 3D con los datos dentro.
     *
     * @param template plantilla (assets/vista_3d.html) con los marcadores __TITLE__, __POINTS__,
     *                 __COLORS__, __PATH__, __COLORING__ y __LANG__
     * @param path     recorrido x, y, z por punto (puede estar vacío)
     * @param lang     idioma de los textos del visor si la URL no lo indica
     */
    public String viewerHtml(String template, String title, float[] path, Lang lang) {
        return template
                .replace("__LANG__", lang == Lang.ES ? "es" : "en")
                .replace("__TITLE__", escape(title))
                .replace("__COLORING__", coloring)
                .replace("__POINTS__", base64(xyz))
                .replace("__COLORS__", Base64.getEncoder().encodeToString(rgb))
                .replace("__PATH__", base64(path));
    }

    private static String base64(float[] v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float f : v) b.putFloat(f);
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
