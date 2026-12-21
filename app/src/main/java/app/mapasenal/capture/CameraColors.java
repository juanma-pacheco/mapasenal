package app.mapasenal.capture;

import android.media.Image;

import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Pose;

import java.nio.ByteBuffer;

/**
 * Color de un punto 3D según la foto de la cámara (imagen YUV de ARCore) de un fotograma: se
 * proyecta el punto en la foto con la pose y los intrínsecos de ese fotograma. Sólo vale mientras
 * la imagen esté abierta.
 */
final class CameraColors {
    private final ByteBuffer yb, ub, vb;
    private final int yRow, yPix, uRow, uPix, vRow, vPix, w, h;
    private final float fx, fy, cx, cy;
    /** Del mundo a la cámara. */
    private final float[] inv = new float[16];

    CameraColors(Image img, CameraIntrinsics intr, Pose cameraPose) {
        Image.Plane[] p = img.getPlanes();
        yb = p[0].getBuffer();
        ub = p[1].getBuffer();
        vb = p[2].getBuffer();
        yRow = p[0].getRowStride();
        yPix = p[0].getPixelStride();
        uRow = p[1].getRowStride();
        uPix = p[1].getPixelStride();
        vRow = p[2].getRowStride();
        vPix = p[2].getPixelStride();
        w = img.getWidth();
        h = img.getHeight();
        float[] f = intr.getFocalLength(), c = intr.getPrincipalPoint();
        int[] dim = intr.getImageDimensions();
        float sx = w / (float) dim[0], sy = h / (float) dim[1];
        fx = f[0] * sx;
        fy = f[1] * sy;
        cx = c[0] * sx;
        cy = c[1] * sy;
        cameraPose.inverse().toMatrix(inv, 0);
    }

    /** Color 0xRRGGBB del punto del mundo (x, y, z), o -1 si no cae en la foto. */
    int at(float x, float y, float z) {
        float xc = inv[0] * x + inv[4] * y + inv[8] * z + inv[12];
        float yc = inv[1] * x + inv[5] * y + inv[9] * z + inv[13];
        float zc = inv[2] * x + inv[6] * y + inv[10] * z + inv[14];
        if (zc > -0.1f) return -1; // detrás de la cámara
        int u = (int) (fx * xc / -zc + cx);
        int v = (int) (cy - fy * yc / -zc);
        if (u < 0 || v < 0 || u >= w || v >= h) return -1;
        int lum = yb.get(v * yRow + u * yPix) & 0xFF;
        int cu = (ub.get((v / 2) * uRow + (u / 2) * uPix) & 0xFF) - 128;
        int cv = (vb.get((v / 2) * vRow + (u / 2) * vPix) & 0xFF) - 128;
        int r = clamp(Math.round(lum + 1.402f * cv));
        int g = clamp(Math.round(lum - 0.344f * cu - 0.714f * cv));
        int b = clamp(Math.round(lum + 1.772f * cu));
        return (r << 16) | (g << 8) | b;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }
}
