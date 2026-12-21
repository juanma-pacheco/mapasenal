package app.mapasenal.capture;

import android.media.Image;
import android.os.SystemClock;
import android.util.Log;

import com.google.ar.core.Camera;
import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Frame;
import com.google.ar.core.Plane;
import com.google.ar.core.PointCloud;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import app.mapasenal.core.AnchoredCapture;
import app.mapasenal.core.ColorCloud;
import app.mapasenal.core.VoxelCloud;

/**
 * Convierte lo que ve la cámara en puntos 3D del mundo y los acumula en vóxeles.
 *
 * Fuentes:
 *  - Profundidad "raw" de ARCore (estimada a partir del movimiento de la cámara, sin LiDAR),
 *    filtrada por confianza. Es la fuente principal para paredes y muebles.
 *  - Puntos de seguimiento (feature points), útiles si el móvil no tiene Depth API.
 *  - Planos verticales y horizontales detectados, que se añaden al terminar.
 *
 * Los puntos se guardan relativos al anclaje más cercano a la cámara (ver AnchoredCapture), para
 * que las correcciones que ARCore hace de su mapa se apliquen también a lo ya capturado.
 *
 * Se llama desde el hilo de OpenGL.
 */
public final class DepthCollector {
    private static final String TAG = "DepthCollector";

    private final AnchoredCapture store;
    private long lastDepthTs = -1;
    private long lastCloudTs = -1;
    private long lastDepthProc = 0;
    private final float[] m = new float[16];

    /**
     * Distancia máxima de profundidad aceptada (m). El error de la profundidad por cámara crece
     * con el cuadrado de la distancia; más lejos las paredes salen como abanicos de puntos.
     */
    public float maxRange = 3.5f;
    public float minRange = 0.25f;
    /**
     * Confianza mínima (0-255) de cada píxel de profundidad. Medido en un Galaxy A16 (profundidad
     * de 160x90): la mediana de confianza es 4 y por encima de 15 el ruido ya no baja (unos 10 cm
     * en el suelo); con 160 se descartaba el 99 % de los píxeles sin ganar precisión.
     */
    public int minConfidence = 15;
    /** Se toma 1 de cada `stride` píxeles en cada eje (y nunca más de unos 15.000 por imagen). */
    public int stride = 1;
    /** Diferencia máxima (ns) entre la imagen de profundidad y el fotograma cuya pose se usa. */
    private static final long POSE_MATCH_NS = 10_000_000L;
    /** Intervalo mínimo entre imágenes de profundidad procesadas (ms). */
    public long depthIntervalMs = 200;

    public volatile int depthFrames;
    public volatile int depthPoints;

    // Lo hecho en el último fotograma, para el registro de depuración
    /** Puntos de seguimiento del fotograma, o -1 si no había nube nueva. */
    public int lastFeatureCount = -1;
    /** Puntos de profundidad aceptados en el fotograma, o -1 si no se procesó profundidad. */
    public int lastDepthAdded = -1;
    /** Antigüedad de la imagen de profundidad procesada respecto al fotograma (ns). */
    public long lastDepthLagNs;
    /** Si se encontró la pose de la cámara del instante de la imagen de profundidad. */
    public boolean lastDepthPoseMatched;

    /**
     * Poses recientes de la cámara por marca de tiempo. La imagen de profundidad puede ser de un
     * fotograma anterior: proyectarla con la pose actual la desplaza si el móvil se mueve.
     */
    private static final int HISTORY = 64;
    private final long[] historyTs = new long[HISTORY];
    private final float[][] historyPose = new float[HISTORY][16];
    private int historyNext;

    public DepthCollector(AnchoredCapture store) {
        this.store = store;
    }

    /** @param anchor anclaje al que atar lo que se ve en este fotograma, o -1 si no hay. */
    public void onFrame(Frame frame, Camera camera, boolean useDepth, int anchor) {
        lastFeatureCount = -1;
        lastDepthAdded = -1;
        if (camera.getTrackingState() != TrackingState.TRACKING) return;
        int slot = historyNext;
        historyNext = (historyNext + 1) % HISTORY;
        historyTs[slot] = frame.getTimestamp();
        camera.getPose().toMatrix(historyPose[slot], 0);
        long now = SystemClock.elapsedRealtime();
        if (useDepth && now - lastDepthProc >= depthIntervalMs) {
            lastDepthProc = now;
            processDepth(frame, camera, anchor);
        }
        processPointCloud(frame, anchor);
    }

    private void processDepth(Frame frame, Camera camera, int anchor) {
        Image depth = null, conf = null, photo = null;
        try {
            depth = frame.acquireRawDepthImage16Bits();
            conf = frame.acquireRawDepthConfidenceImage();
            if (depth.getTimestamp() == lastDepthTs) return;
            lastDepthTs = depth.getTimestamp();

            int w = depth.getWidth(), h = depth.getHeight();
            Image.Plane dp = depth.getPlanes()[0];
            ByteBuffer db = dp.getBuffer().order(ByteOrder.nativeOrder());
            int dRow = dp.getRowStride(), dPix = dp.getPixelStride();
            Image.Plane cp = conf.getPlanes()[0];
            ByteBuffer cb = cp.getBuffer();
            int cRow = cp.getRowStride(), cPix = cp.getPixelStride();
            int cw = conf.getWidth(), ch = conf.getHeight();

            // Intrínsecos de la cámara escalados a la resolución de la imagen de profundidad
            CameraIntrinsics intr = camera.getTextureIntrinsics();
            float[] f = intr.getFocalLength();
            float[] pp = intr.getPrincipalPoint();
            int[] dim = intr.getImageDimensions();
            float fx = f[0] * w / dim[0], fy = f[1] * h / dim[1];
            float cx = pp[0] * w / dim[0], cy = pp[1] * h / dim[1];

            // Pose de la cámara física (+X derecha, +Y arriba, -Z hacia donde mira) en el instante
            // de la imagen de profundidad. Con anclaje, la matriz lleva de la cámara a las
            // coordenadas del anclaje; sin él, al mundo.
            long dts = lastDepthTs;
            lastDepthLagNs = frame.getTimestamp() - dts;
            // La marca de la profundidad no coincide exactamente con la del fotograma (unos 2 ms
            // de diferencia): se toma el fotograma más cercano.
            int best = -1;
            long bestDiff = POSE_MATCH_NS;
            for (int i = 0; i < HISTORY; i++) {
                long diff = Math.abs(historyTs[i] - dts);
                if (historyTs[i] != 0 && diff <= bestDiff) {
                    bestDiff = diff;
                    best = i;
                }
            }
            lastDepthPoseMatched = best >= 0;
            if (lastDepthPoseMatched) System.arraycopy(historyPose[best], 0, m, 0, 16);
            else camera.getPose().toMatrix(m, 0);
            float[] mm = anchor >= 0 ? store.relative(anchor, m) : m;
            VoxelCloud target = anchor >= 0 ? store.cloud(anchor) : null;

            // Color de cada punto según la foto de este fotograma, para la vista 3D
            CameraColors colors = null;
            ColorCloud colorTarget = store.colors(anchor);
            try {
                photo = frame.acquireCameraImage();
                colors = new CameraColors(photo, camera.getImageIntrinsics(), camera.getPose());
            } catch (NotYetAvailableException e) {
                // sin foto este fotograma: los puntos van sin color
            }

            // Unas 15.000 lecturas por imagen como máximo, sea cual sea la resolución
            int st = Math.max(stride, (int) Math.ceil(Math.sqrt(w * (double) h / 15000.0)));
            int added = 0;
            for (int v = 0; v < h; v += st) {
                for (int u = 0; u < w; u += st) {
                    int d = db.getShort(v * dRow + u * dPix) & 0xFFFF;
                    if (d == 0) continue;
                    float z = d * 0.001f;
                    if (z < minRange || z > maxRange) continue;
                    int cu = u * cw / w, cv = v * ch / h;
                    int c = cb.get(cv * cRow + cu * cPix) & 0xFF;
                    if (c < minConfidence) continue;
                    float xc = (u - cx) / fx * z;
                    float yc = -(v - cy) / fy * z;
                    float zc = -z;
                    float wx = mm[0] * xc + mm[4] * yc + mm[8] * zc + mm[12];
                    float wy = mm[1] * xc + mm[5] * yc + mm[9] * zc + mm[13];
                    float wz = mm[2] * xc + mm[6] * yc + mm[10] * zc + mm[14];
                    if (target != null) target.addPoint(wx, wy, wz, 1);
                    else store.addWorldPoint(-1, wx, wy, wz, 1);
                    added++;
                    if (colors != null) {
                        // Posición en el mundo para buscar el color en la foto
                        float gx = m[0] * xc + m[4] * yc + m[8] * zc + m[12];
                        float gy = m[1] * xc + m[5] * yc + m[9] * zc + m[13];
                        float gz = m[2] * xc + m[6] * yc + m[10] * zc + m[14];
                        int rgb = colors.at(gx, gy, gz);
                        if (rgb >= 0) colorTarget.add(wx, wy, wz, rgb >> 16, (rgb >> 8) & 0xFF, rgb & 0xFF);
                    }
                }
            }
            depthFrames++;
            depthPoints += added;
            lastDepthAdded = added;
        } catch (NotYetAvailableException e) {
            // La profundidad tarda unos segundos en estar disponible al empezar
        } catch (Throwable t) {
            Log.w(TAG, "Profundidad no procesada", t);
        } finally {
            if (depth != null) depth.close();
            if (conf != null) conf.close();
            if (photo != null) photo.close();
        }
    }

    private void processPointCloud(Frame frame, int anchor) {
        try (PointCloud pc = frame.acquirePointCloud()) {
            if (pc.getTimestamp() == lastCloudTs) return;
            lastCloudTs = pc.getTimestamp();
            FloatBuffer b = pc.getPoints();
            lastFeatureCount = b.remaining() / 4;
            while (b.remaining() >= 4) {
                float x = b.get(), y = b.get(), z = b.get(), c = b.get();
                if (c >= 0.3f) store.addWorldPoint(anchor, x, y, z, 1);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Nube de puntos no disponible", t);
        }
    }

    /**
     * Añade los planos detectados (en coordenadas del mundo actuales, ya corregidas): los
     * verticales como superficie de pared y el horizontal más bajo y grande como pista de la
     * altura del suelo.
     *
     * @return altura (Y) del suelo según los planos, o NaN.
     */
    public float addPlanes(Session session, VoxelCloud cloud) {
        float floorHint = Float.NaN;
        for (Plane pl : session.getAllTrackables(Plane.class)) {
            if (pl.getTrackingState() != TrackingState.TRACKING || pl.getSubsumedBy() != null) continue;
            Pose c = pl.getCenterPose();
            if (pl.getType() == Plane.Type.HORIZONTAL_UPWARD_FACING) {
                float area = pl.getExtentX() * pl.getExtentZ();
                if (area >= 0.5f && (Float.isNaN(floorHint) || c.ty() < floorHint)) floorHint = c.ty();
            } else if (pl.getType() == Plane.Type.VERTICAL) {
                FloatBuffer poly = pl.getPolygon();
                int np = poly.remaining() / 2;
                if (np < 3) continue;
                float[] px = new float[np], pz = new float[np];
                float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY;
                float z0 = Float.POSITIVE_INFINITY, z1 = Float.NEGATIVE_INFINITY;
                for (int i = 0; i < np; i++) {
                    px[i] = poly.get();
                    pz[i] = poly.get();
                    x0 = Math.min(x0, px[i]);
                    x1 = Math.max(x1, px[i]);
                    z0 = Math.min(z0, pz[i]);
                    z1 = Math.max(z1, pz[i]);
                }
                float[] local = new float[3], world = new float[3];
                for (float gx = x0; gx <= x1; gx += 0.05f) {
                    for (float gz = z0; gz <= z1; gz += 0.05f) {
                        if (!inside(px, pz, np, gx, gz)) continue;
                        local[0] = gx;
                        local[1] = 0f;
                        local[2] = gz;
                        c.transformPoint(local, 0, world, 0);
                        cloud.addPoint(world[0], world[1], world[2], 3);
                    }
                }
            }
        }
        return floorHint;
    }

    private static boolean inside(float[] xs, float[] zs, int n, float x, float z) {
        boolean in = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            if ((zs[i] > z) != (zs[j] > z)
                    && x < (xs[j] - xs[i]) * (z - zs[i]) / (zs[j] - zs[i]) + xs[i]) {
                in = !in;
            }
        }
        return in;
    }
}
