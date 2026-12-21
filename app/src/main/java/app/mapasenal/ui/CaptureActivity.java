package app.mapasenal.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.ar.core.Anchor;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Camera;
import com.google.ar.core.CameraConfig;
import com.google.ar.core.Config;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingFailureReason;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException;
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException;
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import app.mapasenal.R;
import app.mapasenal.ar.BackgroundRenderer;
import app.mapasenal.ar.DisplayRotationHelper;
import app.mapasenal.capture.DebugRecorder;
import app.mapasenal.capture.DepthCollector;
import app.mapasenal.capture.HeadingSensor;
import app.mapasenal.capture.SessionStore;
import app.mapasenal.capture.Viewer3D;
import app.mapasenal.capture.SignalSampler;
import app.mapasenal.core.Format;
import app.mapasenal.core.AnchoredCapture;
import app.mapasenal.core.Cloud3D;
import app.mapasenal.core.FrameJumpDetector;
import app.mapasenal.core.VoxelCloud;

/** Pantalla de medición: cámara AR, captura de profundidad y registro de señal. */
public class CaptureActivity extends Activity implements GLSurfaceView.Renderer {
    private static final String TAG = "Capture";

    private GLSurfaceView surface;
    private TextView info;
    private Button stopButton;
    private MiniMapView miniMap;

    private Session session;
    private boolean installRequested;
    private final BackgroundRenderer background = new BackgroundRenderer();
    private DisplayRotationHelper rotationHelper;
    private boolean textureSet;

    /** Puntos, recorrido y medidas relativos a anclajes de ARCore (ver AnchoredCapture). */
    private final AnchoredCapture store = new AnchoredCapture(0.05f);
    /** Anclajes de ARCore, en el mismo orden que en store. Sólo desde el hilo de OpenGL. */
    private final List<Anchor> anchors = new ArrayList<>();
    private final float[] poseTmp = new float[16];
    private volatile AnchoredCapture.Ref currentRef;
    private volatile int voxelCount;
    private DepthCollector depth;
    private SignalSampler sampler;
    /** Registro de depuración que va con la medición (ver DebugRecorder). */
    private DebugRecorder recorder;
    private boolean recorderHandedOff;
    /** Giroscopio, para notar cuándo ARCore cambia de mapa y gira su sistema de referencia. */
    private HeadingSensor heading;
    private final FrameJumpDetector jumpDetector = new FrameJumpDetector();
    private final float[] camTmp = new float[16];
    private int mapJumps;
    /** Puntos de seguimiento del último fotograma que los trajo, y desde cuándo hay pocos. */
    private int lastFeatures = -1;
    private long fewFeaturesSince = -1;
    private boolean depthSupported;

    private volatile boolean tracking;
    private volatile float px, py, pz;
    private volatile String trackingMessage = "Iniciando cámara…";
    private final Object pathLock = new Object();
    private final List<AnchoredCapture.Ref> pathRefs = new ArrayList<>();
    private float lastPathX = Float.NaN, lastPathZ;
    private long lastPathTime;
    private float pathDistance;

    private volatile boolean stopRequested;
    private volatile boolean stopped;
    private long startTime;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private boolean miniBusy;
    private long lastMini;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        surface = new GLSurfaceView(this);
        surface.setPreserveEGLContextOnPause(true);
        surface.setEGLContextClientVersion(2);
        surface.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        surface.setRenderer(this);
        surface.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(surface, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        info = new TextView(this);
        info.setTextColor(Color.WHITE);
        info.setBackgroundColor(Color.argb(150, 0, 0, 0));
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        int pad = dp(10);
        info.setPadding(pad, pad + dp(24), pad, pad);
        root.addView(info, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        miniMap = new MiniMapView(this);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(150), dp(150), Gravity.BOTTOM | Gravity.START);
        mlp.setMargins(dp(12), 0, 0, dp(90));
        root.addView(miniMap, mlp);

        stopButton = new Button(this);
        stopButton.setText(R.string.capture_finish);
        stopButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        stopButton.setOnClickListener(v -> {
            stopButton.setEnabled(false);
            stopButton.setText(R.string.capture_saving);
            stopRequested = true;
        });
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        blp.setMargins(0, 0, 0, dp(24));
        root.addView(stopButton, blp);
        // Apartar el texto y los controles de las barras del sistema (Android 15+).
        SystemBars.observe(root, bars -> {
            info.setPadding(pad + bars.left, pad + Math.max(dp(24), bars.top), pad + bars.right, pad);
            mlp.setMargins(dp(12) + bars.left, 0, 0, dp(90) + bars.bottom);
            miniMap.setLayoutParams(mlp);
            blp.setMargins(0, 0, 0, dp(24) + bars.bottom);
            stopButton.setLayoutParams(blp);
        });
        setContentView(root);

        rotationHelper = new DisplayRotationHelper(this);
        depth = new DepthCollector(store);
        sampler = new SignalSampler(this, () -> tracking ? currentRef : null);
        startTime = SystemClock.elapsedRealtime();
        heading = new HeadingSensor(this);
        recorder = new DebugRecorder(this, SessionStore.newDebugDir(this));
        recorder.put("gyroHeading", heading.available());
        recordStaticInfo();
    }

    private void recordStaticInfo() {
        try {
            JSONObject dev = new JSONObject();
            dev.put("manufacturer", Build.MANUFACTURER);
            dev.put("model", Build.MODEL);
            dev.put("hardware", Build.HARDWARE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dev.put("soc", Build.SOC_MODEL);
            dev.put("android", Build.VERSION.RELEASE);
            dev.put("sdk", Build.VERSION.SDK_INT);
            recorder.put("device", dev);
            try {
                recorder.put("arcore", getPackageManager().getPackageInfo("com.google.ar.core", 0).versionName);
            } catch (Exception e) {
                recorder.put("arcore", "?");
            }
            JSONObject params = new JSONObject();
            params.put("depthMaxRange", depth.maxRange);
            params.put("depthMinRange", depth.minRange);
            params.put("depthMinConfidence", depth.minConfidence);
            params.put("depthStride", depth.stride);
            params.put("depthIntervalMs", depth.depthIntervalMs);
            params.put("anchorSpacing", AnchoredCapture.SPACING);
            params.put("maxAnchors", AnchoredCapture.MAX_ANCHORS);
            params.put("voxel", store.voxel);
            recorder.put("params", params);
        } catch (Exception e) {
            Log.w(TAG, "Datos de depuración", e);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Hace falta permiso de cámara", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (session == null) {
            try {
                switch (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                    case INSTALL_REQUESTED:
                        installRequested = true;
                        return;
                    case INSTALLED:
                        break;
                }
                session = new Session(this);
                configureSession();
            } catch (UnavailableArcoreNotInstalledException | UnavailableUserDeclinedInstallationException e) {
                fail("Instala o actualiza \"Servicios de Google Play para RA\" desde Play Store.");
                return;
            } catch (UnavailableDeviceNotCompatibleException e) {
                fail("Este móvil no es compatible con ARCore.");
                return;
            } catch (Exception e) {
                fail("No se pudo iniciar la realidad aumentada: " + e.getMessage());
                return;
            }
        }
        try {
            session.resume();
        } catch (CameraNotAvailableException e) {
            fail("La cámara no está disponible. Cierra otras apps que la usen.");
            session = null;
            return;
        }
        surface.onResume();
        rotationHelper.onResume();
        if (!stopped) {
            sampler.start();
            heading.start();
            recorder.startSensors();
            recorder.event("resume", "");
        }
        ui.post(uiTick);
    }

    private void configureSession() {
        Config cfg = new Config(session);
        cfg.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL);
        cfg.setFocusMode(Config.FocusMode.AUTO);
        cfg.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
        cfg.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
        depthSupported = session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY);
        cfg.setDepthMode(depthSupported ? Config.DepthMode.RAW_DEPTH_ONLY : Config.DepthMode.DISABLED);
        session.configure(cfg);
        recorder.depthEnabled = depthSupported;
        recorder.put("depthSupported", depthSupported);
        try {
            CameraConfig cc = session.getCameraConfig();
            JSONObject o = new JSONObject();
            o.put("imageSize", cc.getImageSize().toString());
            o.put("textureSize", cc.getTextureSize().toString());
            o.put("fpsRange", cc.getFpsRange().toString());
            o.put("depthSensorUsage", cc.getDepthSensorUsage().name());
            o.put("facing", cc.getFacingDirection().name());
            o.put("cameraId", cc.getCameraId());
            recorder.put("camera", o);
        } catch (Exception e) {
            Log.w(TAG, "Configuración de cámara", e);
        }
        if (!depthSupported) {
            Toast.makeText(this, "Este móvil no calcula profundidad: el plano será menos detallado.", Toast.LENGTH_LONG).show();
        }
    }

    private void fail(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        finish();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(uiTick);
        if (session != null) {
            rotationHelper.onPause();
            surface.onPause();
            session.pause();
        }
        sampler.stop();
        heading.stop();
        jumpDetector.resetHeading(); // sólo lo usa el hilo de OpenGL, que está parado
        recorder.stopSensors();
        recorder.event("pause", "");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (!recorderHandedOff) recorder.discard();
        worker.shutdown();
        if (session != null) {
            session.close();
            session = null;
        }
    }

    // ------------------------------- OpenGL -----------------------------------

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        background.createOnGlThread();
        textureSet = false;
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        rotationHelper.onSurfaceChanged(width, height);
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        Session s = session;
        if (s == null) return;
        if (!textureSet) {
            s.setCameraTextureName(background.getTextureId());
            textureSet = true;
        }
        rotationHelper.updateSessionIfNeeded(s);
        try {
            Frame frame = s.update();
            Camera cam = frame.getCamera();
            background.draw(frame);
            if (stopped) return;

            boolean tr = cam.getTrackingState() == TrackingState.TRACKING;
            int anchor = -1;
            if (tr) {
                updateAnchorPoses();
                Pose p = cam.getPose();
                px = p.tx();
                py = p.ty();
                pz = p.tz();
                checkMapJump(frame.getTimestamp(), p);
                if (store.needsAnchor(px, py, pz)) createAnchor(s, px, py, pz);
                anchor = store.nearest(px, py, pz, Float.MAX_VALUE);
                currentRef = store.ref(px, py, pz);
                tracking = true;
                addPathPoint(currentRef, px, pz);
                depth.onFrame(frame, cam, depthSupported, anchor);
                trackingMessage = fewFeatures() ? "Poca textura: apunta a muebles u objetos, no a paredes lisas de cerca" : "";
            } else {
                tracking = false;
                trackingMessage = reason(cam.getTrackingFailureReason());
            }
            recorder.onFrame(s, frame, cam, anchor, store.anchorCount(), depth);

            if (stopRequested && !stopped) {
                stopped = true;
                tracking = false;
                recorder.event("stop", "");
                // Todo a coordenadas del mundo con las poses finales (corregidas) de los anclajes
                updateAnchorPoses();
                VoxelCloud merged = store.merged();
                Cloud3D colored = store.mergedColors();
                float floorHint = depth.addPlanes(s, merged);
                float[] finalPath = worldPath();
                ui.post(() -> finishCapture(merged, colored, finalPath, floorHint));
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error en el fotograma", t);
        }
    }

    /** Copia las poses actuales de los anclajes (ARCore las corrige al reconocer sitios ya vistos). */
    private void updateAnchorPoses() {
        for (int i = 0; i < anchors.size(); i++) {
            Anchor a = anchors.get(i);
            TrackingState st = a.getTrackingState();
            Pose p = a.getPose();
            recorder.onAnchor(i, st, p);
            store.setTracking(i, st == TrackingState.TRACKING);
            if (st != TrackingState.TRACKING) continue;
            p.toMatrix(poseTmp, 0);
            store.setPose(i, poseTmp);
        }
    }

    /**
     * Si ARCore acaba de cambiar de mapa (su orientación salta sin que el giroscopio gire), recoloca
     * los anclajes que se han quedado en el mapa anterior. Cuando ARCore los reconozca de nuevo,
     * su pose sustituirá a esta estimación.
     */
    private void checkMapJump(long frameTs, Pose camPose) {
        camPose.toMatrix(camTmp, 0);
        float[] jump = jumpDetector.onFrame(frameTs, camTmp, heading.headingAt(frameTs));
        if (jump == null) return;
        int moved = store.applyToLost(jump);
        mapJumps++;
        recorder.event("map_jump", String.format(Locale.ROOT, "yaw_error_deg=%.1f step_m=%.2f gap_s=%.2f lost_anchors_moved=%d",
                Math.toDegrees(jumpDetector.lastYawError), jumpDetector.lastStep, jumpDetector.lastGap, moved));
    }

    /** Si lleva más de un segundo viendo muy pocos puntos de seguimiento (riesgo de perderse). */
    private boolean fewFeatures() {
        if (depth.lastFeatureCount >= 0) lastFeatures = depth.lastFeatureCount;
        long now = SystemClock.elapsedRealtime();
        if (lastFeatures < 0 || lastFeatures >= 30) {
            fewFeaturesSince = -1;
            return false;
        }
        if (fewFeaturesSince < 0) fewFeaturesSince = now;
        return now - fewFeaturesSince > 1000;
    }

    private void createAnchor(Session s, float x, float y, float z) {
        try {
            Anchor a = s.createAnchor(Pose.makeTranslation(x, y, z));
            a.getPose().toMatrix(poseTmp, 0);
            anchors.add(a);
            int index = store.addAnchor(poseTmp);
            recorder.onAnchor(index, a.getTrackingState(), a.getPose());
        } catch (Throwable t) {
            // Sin anclaje nuevo se usa el más cercano: peor ante correcciones, pero sigue midiendo
            Log.w(TAG, "No se pudo crear un anclaje", t);
            recorder.event("anchor_failed", String.valueOf(t));
        }
    }

    private void addPathPoint(AnchoredCapture.Ref ref, float x, float z) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastPathTime < 100) return;
        synchronized (pathLock) {
            if (!Float.isNaN(lastPathX)) {
                float d = (float) Math.hypot(x - lastPathX, z - lastPathZ);
                if (d < 0.05f) return;
                pathDistance += d;
            }
            lastPathX = x;
            lastPathZ = z;
            pathRefs.add(ref);
        }
        lastPathTime = now;
    }

    /** Recorrido en coordenadas del mundo con las poses actuales de los anclajes: x, y, z por punto. */
    private float[] worldPath() {
        List<AnchoredCapture.Ref> refs;
        synchronized (pathLock) {
            refs = new ArrayList<>(pathRefs);
        }
        float[] out = new float[refs.size() * 3];
        for (int i = 0; i < refs.size(); i++) System.arraycopy(store.world(refs.get(i)), 0, out, i * 3, 3);
        return out;
    }

    private static String reason(TrackingFailureReason r) {
        switch (r) {
            case INSUFFICIENT_LIGHT:
                return "Poca luz: enciende alguna luz";
            case EXCESSIVE_MOTION:
                return "Mueves el móvil muy rápido";
            case INSUFFICIENT_FEATURES:
                return "Apunta a zonas con más detalle (no a paredes lisas)";
            case CAMERA_UNAVAILABLE:
                return "Cámara no disponible";
            case BAD_STATE:
            case NONE:
            default:
                return "Buscando referencias: mueve el móvil despacio";
        }
    }

    // ------------------------------- Interfaz ---------------------------------

    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            updateInfo();
            long now = SystemClock.elapsedRealtime();
            if (!miniBusy && now - lastMini > 1500 && !stopped) {
                lastMini = now;
                miniBusy = true;
                final float camY = py;
                worker.execute(() -> {
                    Bitmap b = null;
                    try {
                        VoxelCloud merged = store.merged();
                        voxelCount = merged.size();
                        float[] pcopy = worldPath();
                        b = MiniMapView.build(merged, pcopy, pcopy.length, camY, 300);
                    } catch (Throwable t) {
                        Log.w(TAG, "Minimapa", t);
                    }
                    final Bitmap fb = b;
                    ui.post(() -> {
                        miniBusy = false;
                        if (fb != null) miniMap.setBitmap(fb);
                    });
                });
            }
            ui.postDelayed(this, 300);
        }
    };

    private void updateInfo() {
        StringBuilder sb = new StringBuilder();
        long secs = (SystemClock.elapsedRealtime() - startTime) / 1000;
        if (!trackingMessage.isEmpty()) sb.append("⚠ ").append(trackingMessage).append('\n');
        sb.append(Format.of("Tiempo %d:%02d · Recorrido %.1f m · Medidas %d%n",
                secs / 60, secs % 60, pathDistance, sampler.count()));
        sb.append(Format.of("Puntos 3D: %d %s%n", voxelCount,
                depthSupported ? "(profundidad activa)" : "(sin profundidad)"));
        sb.append("Wi-Fi: ").append(fmt(sampler.lastWifi, "dBm"))
                .append("   4G: ").append(fmt(sampler.lastLteRsrp, "dBm"))
                .append(" / SINR ").append(fmt(sampler.lastLteSinr, "dB"));
        if (!Float.isNaN(sampler.lastNrRsrp)) {
            sb.append("\n5G: ").append(fmt(sampler.lastNrRsrp, "dBm"))
                    .append(" / SINR ").append(fmt(sampler.lastNrSinr, "dB"));
        }
        String cell = sampler.lastCell;
        if (cell != null && !cell.isEmpty()) sb.append('\n').append(cell);
        sb.append("\nCamina despacio, apunta al suelo y a los muebles; no acerques la cámara a paredes lisas.");
        info.setText(sb.toString());
    }

    private static String fmt(float v, String unit) {
        return Float.isNaN(v) ? "—" : Format.of("%.0f %s", v, unit);
    }

    private void finishCapture(VoxelCloud cloud, Cloud3D colored, float[] pcopy, float floorHint) {
        sampler.stop();
        recorderHandedOff = true;
        final int plen = pcopy.length;
        final File dir = SessionStore.newSessionDir(this);
        worker.execute(() -> {
            try {
                JSONObject meta = new JSONObject();
                meta.put("device", Build.MANUFACTURER + " " + Build.MODEL);
                meta.put("android", Build.VERSION.RELEASE);
                meta.put("depth", depthSupported);
                meta.put("operator", sampler.operator());
                meta.put("durationS", (SystemClock.elapsedRealtime() - startTime) / 1000);
                meta.put("anchors", store.anchorCount());
                meta.put("mapJumps", mapJumps);
                meta.put("colorPoints", colored.size());
                SessionStore.save(dir, cloud, sampler.getSamples(store::world), sampler.getExtras(), pcopy, plen, floorHint, meta);
                try {
                    Viewer3D.write(this, dir, colored, pcopy);
                } catch (Exception e) {
                    Log.w(TAG, "No se pudo guardar la vista 3D", e); // la medición vale igual
                }
                if (!recorder.finishInto(dir)) Log.w(TAG, "No se pudo guardar el registro de depuración");
                ui.post(() -> {
                    Intent i = new Intent(this, ResultActivity.class);
                    i.putExtra(ResultActivity.EXTRA_DIR, dir.getAbsolutePath());
                    startActivity(i);
                    finish();
                });
            } catch (Exception e) {
                Log.e(TAG, "Error guardando", e);
                ui.post(() -> {
                    Toast.makeText(this, "Error al guardar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        });
    }
}
