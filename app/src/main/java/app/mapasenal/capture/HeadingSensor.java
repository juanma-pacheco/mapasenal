package app.mapasenal.capture;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

/**
 * Rumbo de la cámara trasera según el giroscopio (vector de rotación "de juego": giroscopio y
 * acelerómetro, sin brújula, así que no le afectan los imanes ni los metales).
 *
 * El rumbo crece al girar a la derecha y no da saltos de 2π, para poder restar dos valores. Su
 * cero es arbitrario: sólo sirven las diferencias. Se puede consultar desde cualquier hilo.
 */
public final class HeadingSensor implements SensorEventListener {
    private static final int HISTORY = 256;

    private final SensorManager manager;
    private final Sensor sensor;
    private HandlerThread thread;

    private final long[] ts = new long[HISTORY];
    private final double[] heading = new double[HISTORY];
    private int count, next;
    private final float[] r = new float[9];

    public HeadingSensor(Context ctx) {
        manager = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        sensor = manager == null ? null : manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
    }

    public boolean available() {
        return sensor != null;
    }

    public void start() {
        if (sensor == null || thread != null) return;
        thread = new HandlerThread("heading");
        thread.start();
        manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, new Handler(thread.getLooper()));
    }

    public void stop() {
        if (thread == null) return;
        manager.unregisterListener(this);
        thread.quitSafely();
        thread = null;
        synchronized (this) {
            count = 0; // tras una pausa no se interpola sobre el hueco
        }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        SensorManager.getRotationMatrixFromVector(r, e.values);
        // La cámara trasera mira hacia -Z del móvil; r lleva del móvil al mundo (Z arriba)
        double h = Math.atan2(-r[2], -r[5]);
        synchronized (this) {
            if (count > 0) {
                double prev = heading[(next - 1 + HISTORY) % HISTORY];
                h = prev + wrap(h - prev);
            }
            ts[next] = e.timestamp;
            heading[next] = h;
            next = (next + 1) % HISTORY;
            if (count < HISTORY) count++;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
        // no se usa
    }

    /** Rumbo (rad) en el instante dado (ns, reloj de SystemClock.elapsedRealtimeNanos), o NaN. */
    public synchronized double headingAt(long t) {
        if (count == 0) return Double.NaN;
        int last = (next - 1 + HISTORY) % HISTORY;
        int oldest = (next - count + HISTORY) % HISTORY;
        if (t >= ts[last]) return t - ts[last] < 200_000_000L ? heading[last] : Double.NaN;
        if (t < ts[oldest]) return Double.NaN;
        for (int k = 1; k < count; k++) {
            int i = (last - k + HISTORY) % HISTORY;
            if (ts[i] <= t) {
                int j = (i + 1) % HISTORY;
                if (ts[j] <= ts[i]) return heading[i];
                double f = (t - ts[i]) / (double) (ts[j] - ts[i]);
                return heading[i] + f * (heading[j] - heading[i]);
            }
        }
        return Double.NaN;
    }

    private static double wrap(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }
}
