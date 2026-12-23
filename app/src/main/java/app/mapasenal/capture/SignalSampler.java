package app.mapasenal.capture;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import app.mapasenal.R;
import app.mapasenal.core.AnchoredCapture;
import app.mapasenal.core.Metric;
import app.mapasenal.core.Sample;

/**
 * Lee cada medio segundo la señal Wi-Fi (RSSI) y la móvil (4G RSRP/RSRQ/SINR,
 * 5G SS-RSRP/SS-SINR), y la guarda junto con la posición actual del móvil.
 */
public final class SignalSampler {
    private static final String TAG = "SignalSampler";

    public interface PoseSource {
        /** Posición actual relativa a un anclaje si el seguimiento AR es válido, o null. */
        AnchoredCapture.Ref currentPosition();
    }

    /** Pasa una referencia a coordenadas del mundo (con la pose final de su anclaje). */
    public interface Resolver {
        float[] world(AnchoredCapture.Ref ref);
    }

    private static final class Pending {
        final long t;
        final float[] v;
        final AnchoredCapture.Ref ref;

        Pending(long t, float[] v, AnchoredCapture.Ref ref) {
            this.t = t;
            this.v = v;
            this.ref = ref;
        }
    }

    private final TelephonyManager tm;
    private final WifiManager wm;
    private final PoseSource poseSource;
    private HandlerThread thread;
    private Handler handler;
    private volatile boolean running;

    private final List<Pending> samples = new ArrayList<>();
    private final List<JSONObject> extras = new ArrayList<>();

    public long intervalMs = 500;
    private long lastCellRequest;

    // Último valor leído, para mostrarlo en pantalla
    public volatile float lastWifi = Float.NaN, lastLteRsrp = Float.NaN, lastLteSinr = Float.NaN;
    public volatile float lastNrRsrp = Float.NaN, lastNrSinr = Float.NaN;
    public volatile String lastCell = "";
    private volatile JSONObject servingLte, servingNr;
    private final String noLocationText;

    public SignalSampler(Context ctx, PoseSource poseSource) {
        Context app = ctx.getApplicationContext();
        this.tm = app.getSystemService(TelephonyManager.class);
        this.wm = app.getSystemService(WifiManager.class);
        this.poseSource = poseSource;
        this.noLocationText = ctx.getString(R.string.capture_no_location_cells);
    }

    public void start() {
        if (running) return;
        running = true;
        thread = new HandlerThread("muestreo-senal");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(tick);
    }

    public void stop() {
        running = false;
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        thread = null;
        handler = null;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            try {
                sampleOnce();
            } catch (Throwable t) {
                Log.w(TAG, "Error leyendo la señal", t);
            }
            Handler h = handler;
            if (running && h != null) h.postDelayed(this, intervalMs);
        }
    };

    /** Medidas con su posición en el mundo calculada ahora, con las poses finales de los anclajes. */
    public synchronized List<Sample> getSamples(Resolver resolver) {
        List<Sample> out = new ArrayList<>(samples.size());
        for (Pending p : samples) {
            float[] w = resolver.world(p.ref);
            out.add(new Sample(p.t, w[0], w[1], w[2], p.v));
        }
        return out;
    }

    public synchronized List<JSONObject> getExtras() {
        return new ArrayList<>(extras);
    }

    public synchronized int count() {
        return samples.size();
    }

    public String operator() {
        try {
            return tm.getNetworkOperatorName() + " (" + tm.getNetworkOperator() + ")";
        } catch (Throwable t) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private void sampleOnce() throws Exception {
        float[] v = Sample.emptyValues();
        JSONObject ex = new JSONObject();

        // --- Wi-Fi ---
        try {
            WifiInfo wi = wm.getConnectionInfo();
            if (wi != null) {
                int rssi = wi.getRssi();
                if (rssi > -127 && rssi < 0 && wi.getFrequency() > 0) {
                    v[Metric.WIFI_RSSI.ordinal()] = rssi;
                    ex.put("wifiFreq", wi.getFrequency());
                    ex.put("wifiLink", wi.getLinkSpeed());
                    String b = wi.getBSSID();
                    if (b != null && !b.startsWith("02:00:00")) ex.put("bssid", b);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Wi-Fi", t);
        }

        // --- Red móvil: intensidad ---
        try {
            SignalStrength ss = tm.getSignalStrength();
            if (ss != null) {
                for (CellSignalStrength cs : ss.getCellSignalStrengths()) {
                    if (cs instanceof CellSignalStrengthLte) {
                        CellSignalStrengthLte l = (CellSignalStrengthLte) cs;
                        put(v, Metric.LTE_RSRP, l.getRsrp(), -141, -43);
                        put(v, Metric.LTE_RSRQ, l.getRsrq(), -35, 3);
                        put(v, Metric.LTE_SINR, l.getRssnr(), -20, 31);
                    } else if (cs instanceof CellSignalStrengthNr) {
                        CellSignalStrengthNr n = (CellSignalStrengthNr) cs;
                        put(v, Metric.NR_RSRP, n.getSsRsrp(), -157, -30);
                        put(v, Metric.NR_SINR, n.getSsSinr(), -24, 41);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Intensidad móvil", t);
        }

        // --- Red móvil: qué celda (cada 2 s, asíncrono) ---
        long now = System.currentTimeMillis();
        if (now - lastCellRequest > 2000) {
            lastCellRequest = now;
            requestCells();
        }
        JSONObject lte = servingLte, nr = servingNr;
        if (lte != null) ex.put("lte", lte);
        if (nr != null) ex.put("nr", nr);

        lastWifi = v[Metric.WIFI_RSSI.ordinal()];
        lastLteRsrp = v[Metric.LTE_RSRP.ordinal()];
        lastLteSinr = v[Metric.LTE_SINR.ordinal()];
        lastNrRsrp = v[Metric.NR_RSRP.ordinal()];
        lastNrSinr = v[Metric.NR_SINR.ordinal()];

        AnchoredCapture.Ref p = poseSource.currentPosition();
        if (p == null) return; // sin posición fiable no sirve la medida
        Pending s = new Pending(now, v, p);
        synchronized (this) {
            samples.add(s);
            extras.add(ex);
        }
    }

    private static void put(float[] v, Metric m, int value, int min, int max) {
        if (value == CellInfo.UNAVAILABLE || value < min || value > max) return;
        v[m.ordinal()] = value;
    }

    @SuppressLint("MissingPermission")
    private void requestCells() {
        Handler h = handler;
        if (h == null) return;
        Executor ex = h::post;
        try {
            tm.requestCellInfoUpdate(ex, new TelephonyManager.CellInfoCallback() {
                @Override
                public void onCellInfo(List<CellInfo> list) {
                    parseCells(list);
                }
            });
        } catch (SecurityException se) {
            lastCell = noLocationText;
        } catch (Throwable t) {
            Log.w(TAG, "Celdas", t);
        }
    }

    private void parseCells(List<CellInfo> list) {
        if (list == null) return;
        JSONObject lte = null, nr = null;
        try {
            for (CellInfo ci : list) {
                if (ci instanceof CellInfoLte && ci.isRegistered() && lte == null) {
                    CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
                    lte = new JSONObject();
                    lte.put("pci", id.getPci());
                    lte.put("earfcn", id.getEarfcn());
                    lte.put("ci", id.getCi());
                    lte.put("tac", id.getTac());
                    int bw = id.getBandwidth();
                    if (bw != CellInfo.UNAVAILABLE) lte.put("bwKhz", bw);
                    if (Build.VERSION.SDK_INT >= 30) {
                        int[] bands = id.getBands();
                        if (bands.length > 0) lte.put("band", bands[0]);
                    }
                } else if (ci instanceof CellInfoNr && nr == null) {
                    CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
                    nr = new JSONObject();
                    nr.put("pci", id.getPci());
                    nr.put("nrarfcn", id.getNrarfcn());
                    long nci = id.getNci();
                    if (nci != CellInfo.UNAVAILABLE_LONG) nr.put("nci", nci);
                    if (Build.VERSION.SDK_INT >= 30) {
                        int[] bands = id.getBands();
                        if (bands.length > 0) nr.put("band", bands[0]);
                    }
                    nr.put("registered", ci.isRegistered());
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Parseo de celdas", t);
        }
        servingLte = lte;
        servingNr = nr;
        StringBuilder sb = new StringBuilder();
        if (lte != null) {
            sb.append("4G PCI ").append(lte.optInt("pci"))
                    .append(" · EARFCN ").append(lte.optInt("earfcn"));
            if (lte.has("band")) sb.append(" · B").append(lte.optInt("band"));
            sb.append(" · CI ").append(lte.optLong("ci"));
        }
        if (nr != null) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("5G PCI ").append(nr.optInt("pci"));
            if (nr.has("band")) sb.append(" · n").append(nr.optInt("band"));
        }
        lastCell = sb.toString();
    }
}
