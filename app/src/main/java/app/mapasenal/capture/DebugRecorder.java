package app.mapasenal.capture;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.Image;
import android.os.Handler;
import android.os.HandlerThread;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

/**
 * Registro de depuración de una medición: lo que hace falta para reconstruir y analizar después,
 * fuera del móvil, qué vio la cámara, qué creyó ARCore y qué corrigió.
 *
 * Se guarda en la carpeta "debug" de la medición (y por tanto en el zip exportado):
 * <ul>
 *   <li>info.json: móvil, versión de ARCore, configuración de cámara, sensores, parámetros y
 *       relojes al empezar.</li>
 *   <li>frames.csv.gz: cada fotograma AR: estado del seguimiento, pose de la cámara (sin
 *       corregir, la del momento), pose del sensor, anclaje en uso, puntos de seguimiento y
 *       profundidad aceptada.</li>
 *   <li>anchors.csv.gz: creación de cada anclaje y cada cambio de su pose o estado (las
 *       correcciones de ARCore).</li>
 *   <li>sensors.csv.gz: acelerómetro, giroscopio, magnetómetro, vectores de rotación, gravedad,
 *       barómetro y luz ambiente.</li>
 *   <li>images/*.jpg + images.csv: una foto de la cámara por segundo con su pose e intrínsecos.</li>
 *   <li>depth.bin.gz + depth.csv: una imagen de profundidad "raw" con su confianza por segundo,
 *       con la pose e intrínsecos con los que se proyecta.</li>
 *   <li>planes.jsonl.gz: los planos detectados cada 2 s.</li>
 *   <li>points.csv.gz: los puntos de seguimiento (con su id) cada segundo.</li>
 *   <li>events.csv: pausas, anclajes fallidos, fin de la medición…</li>
 * </ul>
 * Los tiempos t_ns son SystemClock.elapsedRealtimeNanos (el mismo reloj que los sensores);
 * frame_ts e image_ts son las marcas de tiempo de ARCore y de la cámara. Las poses son
 * tx,ty,tz,qx,qy,qz,qw.
 *
 * Los métodos on* se llaman desde el hilo de OpenGL; la escritura va en un hilo propio para no
 * frenar la cámara. Si algo falla se deja de grabar sin afectar a la medición.
 */
public final class DebugRecorder implements SensorEventListener {
    private static final String TAG = "DebugRecorder";
    public static final int FORMAT_VERSION = 1;

    private static final long IMAGE_INTERVAL_NS = 1_000_000_000L;
    private static final long DEPTH_INTERVAL_NS = 1_000_000_000L;
    private static final long POINTS_INTERVAL_NS = 1_000_000_000L;
    private static final long PLANES_INTERVAL_NS = 2_000_000_000L;
    /** Movimiento de un anclaje (m) a partir del cual se apunta su pose nueva. */
    private static final float ANCHOR_MOVE = 0.005f;

    private static final int[] SENSOR_TYPES = {
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_GRAVITY,
            Sensor.TYPE_PRESSURE, Sensor.TYPE_LIGHT,
    };

    private final File dir;
    private final SensorManager sensorManager;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final JSONObject info = new JSONObject();
    private final long startNs = SystemClock.elapsedRealtimeNanos();
    private final long startWallMs = System.currentTimeMillis();
    private volatile boolean failed;
    private HandlerThread sensorThread;

    // Sólo en el hilo de escritura
    private final Map<String, Writer> writers = new HashMap<>();
    private DataOutputStream depthBin;

    // Sólo en el hilo de OpenGL
    private long lastFrameTs = -1, lastImageNs, lastDepthNs, lastPointsNs, lastPlanesNs, lastDepthTs = -1;
    private final List<float[]> anchorLogged = new ArrayList<>();
    private final List<TrackingState> anchorState = new ArrayList<>();
    private int frames, images, depths;
    private final float[] q = new float[4];
    private final java.util.Set<String> disabled = new java.util.HashSet<>();
    /** Si la sesión tiene profundidad activada (si no, no se pide). */
    public volatile boolean depthEnabled;

    public DebugRecorder(Context ctx, File dir) {
        this.dir = dir;
        this.sensorManager = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        put("format", FORMAT_VERSION);
        put("startElapsedRealtimeNs", startNs);
        put("startWallClockMs", startWallMs);
        JSONArray list = new JSONArray();
        if (sensorManager != null) {
            for (Sensor s : sensorManager.getSensorList(Sensor.TYPE_ALL)) {
                try {
                    list.put(new JSONObject()
                            .put("name", s.getName()).put("vendor", s.getVendor()).put("type", s.getStringType())
                            .put("range", s.getMaximumRange()).put("resolution", s.getResolution())
                            .put("minDelayUs", s.getMinDelay()));
                } catch (Exception ignored) {
                    // un sensor raro no impide el resto
                }
            }
        }
        put("sensors", list);
    }

    /** Añade un dato a info.json. */
    public void put(String key, Object value) {
        synchronized (info) {
            try {
                info.put(key, value);
            } catch (Exception ignored) {
                // clave nula o número no válido: se omite
            }
        }
    }

    // ------------------------------ Sensores -------------------------------------------

    public void startSensors() {
        if (sensorManager == null || sensorThread != null) return;
        sensorThread = new HandlerThread("debug-sensors");
        sensorThread.start();
        Handler h = new Handler(sensorThread.getLooper());
        for (int type : SENSOR_TYPES) {
            Sensor s = sensorManager.getDefaultSensor(type);
            if (s == null) continue;
            boolean slow = type == Sensor.TYPE_PRESSURE || type == Sensor.TYPE_LIGHT;
            sensorManager.registerListener(this, s,
                    slow ? SensorManager.SENSOR_DELAY_NORMAL : SensorManager.SENSOR_DELAY_GAME, h);
        }
        event("sensors_on", "");
    }

    public void stopSensors() {
        if (sensorManager == null || sensorThread == null) return;
        sensorManager.unregisterListener(this);
        sensorThread.quitSafely();
        sensorThread = null;
        event("sensors_off", "");
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        StringBuilder sb = new StringBuilder(96);
        sb.append(e.timestamp).append(',').append(shortName(e.sensor.getType())).append(',').append(e.accuracy);
        for (float v : e.values) sb.append(',').append(v);
        line("sensors.csv.gz", "t_ns,sensor,accuracy,values...", sb.toString());
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        event("sensor_accuracy", shortName(sensor.getType()) + "=" + accuracy);
    }

    private static String shortName(int type) {
        switch (type) {
            case Sensor.TYPE_ACCELEROMETER:
                return "acc";
            case Sensor.TYPE_GYROSCOPE:
                return "gyr";
            case Sensor.TYPE_MAGNETIC_FIELD:
                return "mag";
            case Sensor.TYPE_ROTATION_VECTOR:
                return "rot";
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
                return "grot";
            case Sensor.TYPE_GRAVITY:
                return "grav";
            case Sensor.TYPE_PRESSURE:
                return "pres";
            case Sensor.TYPE_LIGHT:
                return "light";
            default:
                return "t" + type;
        }
    }

    // ------------------------------ Fotogramas -----------------------------------------

    /**
     * Un fotograma AR.
     *
     * @param anchor       anclaje en uso (-1 si ninguno)
     * @param anchorCount  anclajes creados hasta ahora
     * @param depth        lo que hizo DepthCollector en este fotograma
     */
    public void onFrame(Session session, Frame frame, Camera cam, int anchor, int anchorCount, DepthCollector depth) {
        if (failed) return;
        try {
            long ts = frame.getTimestamp();
            if (ts == lastFrameTs) return;
            lastFrameTs = ts;
            long now = SystemClock.elapsedRealtimeNanos();
            frames++;

            StringBuilder sb = new StringBuilder(256);
            sb.append(now).append(',').append(ts).append(',').append(cam.getTrackingState()).append(',')
                    .append(cam.getTrackingFailureReason()).append(',');
            pose(sb, cam.getPose());
            sb.append(',');
            pose(sb, frame.getAndroidSensorPose());
            sb.append(',').append(anchor).append(',').append(anchorCount).append(',')
                    .append(depth.lastFeatureCount).append(',').append(depth.lastDepthAdded).append(',')
                    .append(depth.lastDepthLagNs).append(',').append(depth.lastDepthPoseMatched ? 1 : 0);
            line("frames.csv.gz", "t_ns,frame_ts,tracking,failure,"
                    + "cam_tx,cam_ty,cam_tz,cam_qx,cam_qy,cam_qz,cam_qw,"
                    + "sensor_tx,sensor_ty,sensor_tz,sensor_qx,sensor_qy,sensor_qz,sensor_qw,"
                    + "anchor,anchors,features,depth_added,depth_lag_ns,depth_pose_matched", sb.toString());

            if (now - lastImageNs >= IMAGE_INTERVAL_NS) {
                lastImageNs = now;
                optional("images", () -> saveImage(frame, cam, now));
            }
            if (depthEnabled && now - lastDepthNs >= DEPTH_INTERVAL_NS) {
                optional("depth", () -> {
                    if (saveDepth(frame, cam, now)) lastDepthNs = now;
                });
            }
            if (now - lastPointsNs >= POINTS_INTERVAL_NS) {
                lastPointsNs = now;
                optional("points", () -> savePoints(frame, now));
            }
            if (now - lastPlanesNs >= PLANES_INTERVAL_NS) {
                lastPlanesNs = now;
                optional("planes", () -> savePlanes(session, now));
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Una parte opcional del registro: si falla se desactiva sólo esa parte. */
    private void optional(String kind, Runnable r) {
        if (disabled.contains(kind)) return;
        try {
            r.run();
        } catch (Throwable t) {
            disabled.add(kind);
            Log.w(TAG, "Registro de " + kind + " desactivado", t);
            event("disabled", kind + ": " + t);
        }
    }

    /** Anota la pose de un anclaje si es nuevo, ha cambiado de estado o se ha movido. */
    public void onAnchor(int index, TrackingState state, Pose pose) {
        if (failed) return;
        try {
            float[] t = pose.getTranslation();
            float[] r = pose.getRotationQuaternion();
            String kind;
            if (index >= anchorLogged.size()) {
                anchorLogged.add(new float[7]);
                anchorState.add(state);
                kind = "create";
            } else {
                float[] l = anchorLogged.get(index);
                float dx = t[0] - l[0], dy = t[1] - l[1], dz = t[2] - l[2];
                float dot = Math.abs(r[0] * l[3] + r[1] * l[4] + r[2] * l[5] + r[3] * l[6]);
                boolean moved = dx * dx + dy * dy + dz * dz > ANCHOR_MOVE * ANCHOR_MOVE || dot < 0.99999f;
                if (state != anchorState.get(index)) kind = "state";
                else if (moved) kind = "move";
                else return;
                anchorState.set(index, state);
            }
            float[] l = anchorLogged.get(index);
            System.arraycopy(t, 0, l, 0, 3);
            System.arraycopy(r, 0, l, 3, 4);
            StringBuilder sb = new StringBuilder(160);
            sb.append(SystemClock.elapsedRealtimeNanos()).append(',').append(lastFrameTs).append(',')
                    .append(index).append(',').append(kind).append(',').append(state).append(',');
            pose(sb, pose);
            line("anchors.csv.gz", "t_ns,frame_ts,anchor,event,tracking,tx,ty,tz,qx,qy,qz,qw", sb.toString());
        } catch (Throwable t) {
            fail(t);
        }
    }

    public void event(String what, String detail) {
        line("events.csv", "t_ns,event,detail",
                SystemClock.elapsedRealtimeNanos() + "," + what + "," + detail.replace(',', ';').replace('\n', ' '));
    }

    private void saveImage(Frame frame, Camera cam, long now) {
        Image img;
        try {
            img = frame.acquireCameraImage();
        } catch (NotYetAvailableException e) {
            return;
        }
        try {
            if (img.getFormat() != ImageFormat.YUV_420_888) return;
            int w = img.getWidth(), h = img.getHeight();
            byte[] nv21 = toNv21(img);
            long its = img.getTimestamp();
            String name = String.format(java.util.Locale.ROOT, "%06d.jpg", images++);
            StringBuilder sb = new StringBuilder(256);
            sb.append(now).append(',').append(frame.getTimestamp()).append(',').append(its).append(',')
                    .append(name).append(',').append(w).append(',').append(h).append(',');
            intrinsics(sb, cam.getImageIntrinsics());
            sb.append(',');
            pose(sb, cam.getPose());
            String meta = sb.toString();
            submit(() -> {
                File d = new File(dir, "images");
                //noinspection ResultOfMethodCallIgnored
                d.mkdirs();
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(new File(d, name)))) {
                    new YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(new Rect(0, 0, w, h), 70, os);
                }
                write("images.csv", "t_ns,frame_ts,image_ts,file,width,height,fx,fy,cx,cy,intr_w,intr_h,"
                        + "tx,ty,tz,qx,qy,qz,qw", meta);
            });
        } finally {
            img.close();
        }
    }

    /** YUV_420_888 (con cualquier stride) a NV21. */
    private static byte[] toNv21(Image img) {
        int w = img.getWidth(), h = img.getHeight();
        byte[] out = new byte[w * h + 2 * ((w + 1) / 2) * ((h + 1) / 2)];
        Image.Plane[] p = img.getPlanes();
        ByteBuffer y = p[0].getBuffer();
        int yRow = p[0].getRowStride(), yPix = p[0].getPixelStride();
        int i = 0;
        for (int r = 0; r < h; r++) {
            int base = r * yRow;
            if (yPix == 1) {
                y.position(base);
                y.get(out, i, w);
                i += w;
            } else {
                for (int c = 0; c < w; c++) out[i++] = y.get(base + c * yPix);
            }
        }
        ByteBuffer u = p[1].getBuffer(), v = p[2].getBuffer();
        int uRow = p[1].getRowStride(), uPix = p[1].getPixelStride();
        int vRow = p[2].getRowStride(), vPix = p[2].getPixelStride();
        for (int r = 0; r < h / 2; r++) {
            for (int c = 0; c < w / 2; c++) {
                out[i++] = v.get(r * vRow + c * vPix);
                out[i++] = u.get(r * uRow + c * uPix);
            }
        }
        return out;
    }

    private boolean saveDepth(Frame frame, Camera cam, long now) {
        Image depth = null, conf = null;
        try {
            depth = frame.acquireRawDepthImage16Bits();
            conf = frame.acquireRawDepthConfidenceImage();
            long dts = depth.getTimestamp();
            if (dts == lastDepthTs) return false;
            lastDepthTs = dts;
            int w = depth.getWidth(), h = depth.getHeight();
            int cw = conf.getWidth(), ch = conf.getHeight();
            short[] d = new short[w * h];
            Image.Plane dp = depth.getPlanes()[0];
            ByteBuffer db = dp.getBuffer().order(ByteOrder.nativeOrder());
            int dRow = dp.getRowStride(), dPix = dp.getPixelStride();
            for (int r = 0, i = 0; r < h; r++) for (int c = 0; c < w; c++) d[i++] = db.getShort(r * dRow + c * dPix);
            byte[] cf = new byte[cw * ch];
            Image.Plane cp = conf.getPlanes()[0];
            ByteBuffer cb = cp.getBuffer();
            int cRow = cp.getRowStride(), cPix = cp.getPixelStride();
            for (int r = 0, i = 0; r < ch; r++) for (int c = 0; c < cw; c++) cf[i++] = cb.get(r * cRow + c * cPix);

            int index = depths++;
            StringBuilder sb = new StringBuilder(256);
            sb.append(now).append(',').append(frame.getTimestamp()).append(',').append(dts).append(',')
                    .append(index).append(',').append(w).append(',').append(h).append(',')
                    .append(cw).append(',').append(ch).append(',');
            intrinsics(sb, cam.getTextureIntrinsics());
            sb.append(',');
            pose(sb, cam.getPose());
            String meta = sb.toString();
            submit(() -> {
                if (depthBin == null) {
                    depthBin = new DataOutputStream(new BufferedOutputStream(
                            new GZIPOutputStream(new FileOutputStream(new File(dir, "depth.bin.gz")), 1 << 16), 1 << 16));
                }
                // Registro: índice, w, h, w*h uint16 (mm, 0 = sin dato), cw, ch, cw*ch uint8 (confianza)
                depthBin.writeInt(index);
                depthBin.writeInt(w);
                depthBin.writeInt(h);
                for (short s : d) depthBin.writeShort(s);
                depthBin.writeInt(cw);
                depthBin.writeInt(ch);
                depthBin.write(cf);
                write("depth.csv", "t_ns,frame_ts,depth_ts,index,width,height,conf_width,conf_height,"
                        + "fx,fy,cx,cy,intr_w,intr_h,tx,ty,tz,qx,qy,qz,qw", meta);
            });
            return true;
        } catch (NotYetAvailableException e) {
            return false;
        } finally {
            if (depth != null) depth.close();
            if (conf != null) conf.close();
        }
    }

    private void savePoints(Frame frame, long now) {
        try (PointCloud pc = frame.acquirePointCloud()) {
            FloatBuffer b = pc.getPoints();
            IntBuffer ids = pc.getIds();
            StringBuilder sb = new StringBuilder(64 * Math.max(1, b.remaining() / 4));
            String pre = now + "," + pc.getTimestamp() + ",";
            boolean first = true;
            while (b.remaining() >= 4 && ids.hasRemaining()) {
                if (!first) sb.append('\n');
                first = false;
                sb.append(pre).append(ids.get()).append(',').append(b.get()).append(',').append(b.get()).append(',')
                        .append(b.get()).append(',').append(b.get());
            }
            if (!first) line("points.csv.gz", "t_ns,cloud_ts,id,x,y,z,confidence", sb.toString());
        }
    }

    private void savePlanes(Session session, long now) {
        JSONArray arr = new JSONArray();
        for (Plane p : session.getAllTrackables(Plane.class)) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", p.hashCode());
                o.put("type", p.getType().name());
                o.put("tracking", p.getTrackingState().name());
                Plane sub = p.getSubsumedBy();
                if (sub != null) o.put("subsumedBy", sub.hashCode());
                o.put("pose", poseArray(p.getCenterPose()));
                o.put("extentX", p.getExtentX());
                o.put("extentZ", p.getExtentZ());
                FloatBuffer poly = p.getPolygon();
                JSONArray pa = new JSONArray();
                while (poly.hasRemaining()) pa.put((double) poly.get());
                o.put("polygon", pa);
                arr.put(o);
            } catch (Exception ignored) {
                // un plano sin datos no impide el resto
            }
        }
        try {
            line("planes.jsonl.gz", null, new JSONObject().put("t_ns", now).put("frame_ts", lastFrameTs)
                    .put("planes", arr).toString());
        } catch (Exception e) {
            fail(e);
        }
    }

    // ------------------------------ Fin ------------------------------------------------

    /**
     * Cierra el registro y lo mueve a {@code sessionDir/debug}. Se llama fuera del hilo de
     * OpenGL. Devuelve false si no se pudo (la medición se guarda igual).
     */
    public boolean finishInto(File sessionDir) {
        stopSensors();
        put("frames", frames);
        put("images", images);
        put("depthImages", depths);
        put("durationS", (SystemClock.elapsedRealtimeNanos() - startNs) / 1e9);
        put("failed", failed);
        String json;
        synchronized (info) {
            try {
                json = info.toString(1);
            } catch (Exception e) {
                json = info.toString();
            }
        }
        final String infoJson = json;
        submit(() -> {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir, "info.json")), StandardCharsets.UTF_8)) {
                w.write(infoJson);
            }
            closeAll();
        });
        io.shutdown();
        try {
            if (!io.awaitTermination(20, TimeUnit.SECONDS)) Log.w(TAG, "El registro no terminó a tiempo");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return dir.renameTo(new File(sessionDir, "debug"));
    }

    /** Descarta el registro (medición cancelada). */
    public void discard() {
        stopSensors();
        failed = true;
        io.execute(() -> {
            try {
                closeAll();
            } catch (IOException ignored) {
                // se borra igual
            }
            SessionStore.deleteRecursively(dir);
        });
        io.shutdown();
    }

    // ------------------------------ Escritura ------------------------------------------

    private interface IoTask {
        void run() throws Exception;
    }

    private void submit(IoTask t) {
        if (failed) return;
        try {
            io.execute(() -> {
                if (failed) return;
                try {
                    t.run();
                } catch (Throwable e) {
                    fail(e);
                }
            });
        } catch (Exception ignored) {
            // ya cerrado
        }
    }

    private void line(String file, String header, String text) {
        submit(() -> write(file, header, text));
    }

    /** En el hilo de escritura. */
    private void write(String file, String header, String text) throws IOException {
        Writer w = writers.get(file);
        if (w == null) {
            OutputStream os = new FileOutputStream(new File(dir, file));
            if (file.endsWith(".gz")) os = new GZIPOutputStream(os, 1 << 16);
            w = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8), 1 << 16);
            writers.put(file, w);
            if (header != null) w.write(header + "\n");
        }
        w.write(text);
        w.write('\n');
    }

    private void closeAll() throws IOException {
        for (Writer w : writers.values()) w.close();
        writers.clear();
        if (depthBin != null) {
            depthBin.close();
            depthBin = null;
        }
    }

    private void fail(Throwable t) {
        if (!failed) Log.w(TAG, "Registro de depuración detenido", t);
        failed = true;
    }

    // ------------------------------ Formato --------------------------------------------

    private void pose(StringBuilder sb, Pose p) {
        float[] t = p.getTranslation();
        p.getRotationQuaternion(q, 0);
        sb.append(t[0]).append(',').append(t[1]).append(',').append(t[2]).append(',')
                .append(q[0]).append(',').append(q[1]).append(',').append(q[2]).append(',').append(q[3]);
    }

    private static JSONArray poseArray(Pose p) throws Exception {
        float[] t = p.getTranslation(), r = p.getRotationQuaternion();
        JSONArray a = new JSONArray();
        for (float v : t) a.put((double) v);
        for (float v : r) a.put((double) v);
        return a;
    }

    private static void intrinsics(StringBuilder sb, CameraIntrinsics in) {
        float[] f = in.getFocalLength(), c = in.getPrincipalPoint();
        int[] d = in.getImageDimensions();
        sb.append(f[0]).append(',').append(f[1]).append(',').append(c[0]).append(',').append(c[1]).append(',')
                .append(d[0]).append(',').append(d[1]);
    }
}
