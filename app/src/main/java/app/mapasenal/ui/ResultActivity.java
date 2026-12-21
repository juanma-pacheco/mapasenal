package app.mapasenal.ui;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.mapasenal.R;
import app.mapasenal.capture.SessionStore;
import app.mapasenal.capture.Viewer3D;
import app.mapasenal.core.Format;
import app.mapasenal.core.MapBuilder;
import app.mapasenal.core.MapReport;
import app.mapasenal.core.MapResult;
import app.mapasenal.core.Metric;

/** Procesa una medición y muestra el plano con el mapa de calor. */
public class ResultActivity extends Activity {
    public static final String EXTRA_DIR = "dir";
    private static final String TAG = "Result";

    private File dir;
    private SessionStore.Loaded data;
    private MapResult result;
    private final List<Metric> metrics = new ArrayList<>();

    private TextView status;
    private Spinner spinner;
    private ZoomImageView image;
    private TextView summary;
    private Button saveButton, exportButton, view3dButton;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dir = new File(getIntent().getStringExtra(EXTRA_DIR));
        setTitle("Medición " + Format.sessionLabel(dir.getName()));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        status.setText("Cargando…");
        root.addView(status);

        spinner = new Spinner(this);
        spinner.setVisibility(View.GONE);
        root.addView(spinner);

        image = new ZoomImageView(this);
        image.setBackgroundColor(0xFFFFFFFF);
        root.addView(image, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 3f));

        ScrollView sv = new ScrollView(this);
        summary = new TextView(this);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        summary.setTextIsSelectable(true);
        summary.setPadding(0, pad, 0, pad);
        sv.addView(summary);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 2f));

        view3dButton = new Button(this);
        view3dButton.setText(R.string.result_view_3d);
        view3dButton.setEnabled(false);
        view3dButton.setOnClickListener(v -> open3d());
        root.addView(view3dButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        saveButton = new Button(this);
        saveButton.setText("Guardar imágenes");
        saveButton.setEnabled(false);
        saveButton.setOnClickListener(v -> saveImages());
        exportButton = new Button(this);
        exportButton.setText("Exportar datos");
        exportButton.setEnabled(false);
        exportButton.setOnClickListener(v -> exportZip());
        buttons.addView(saveButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        buttons.addView(exportButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(buttons);
        SystemBars.padBelowContent(root);
        setContentView(root);

        worker.execute(this::process);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }

    private void process() {
        try {
            data = SessionStore.load(dir);
            result = MapBuilder.build(data.cloud, data.samples, data.path, data.floorHint, null,
                    s -> ui.post(() -> status.setText(s + "…")));
            String text = MapReport.text(result) + cellSummary() + deviceSummary();
            try (OutputStream os = new FileOutputStream(new File(dir, "informe.txt"))) {
                os.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            ui.post(() -> showResult(text));
        } catch (Throwable t) {
            Log.e(TAG, "Error procesando", t);
            ui.post(() -> status.setText("Error al procesar: " + t.getMessage()));
        }
    }

    private String cellSummary() {
        Map<String, Integer> lte = new HashMap<>(), nr = new HashMap<>();
        for (JSONObject ex : data.extras) {
            if (ex == null) continue;
            JSONObject l = ex.optJSONObject("lte");
            if (l != null) {
                String k = String.format(Locale.ROOT, "PCI %d · EARFCN %d%s · CI %d · TAC %d",
                        l.optInt("pci"), l.optInt("earfcn"),
                        l.has("band") ? " (B" + l.optInt("band") + ")" : "",
                        l.optLong("ci"), l.optInt("tac"));
                lte.merge(k, 1, Integer::sum);
            }
            JSONObject n = ex.optJSONObject("nr");
            if (n != null) {
                String k = String.format(Locale.ROOT, "PCI %d · NR-ARFCN %d%s",
                        n.optInt("pci"), n.optInt("nrarfcn"), n.has("band") ? " (n" + n.optInt("band") + ")" : "");
                nr.merge(k, 1, Integer::sum);
            }
        }
        StringBuilder sb = new StringBuilder();
        if (!lte.isEmpty()) {
            sb.append("\nCeldas 4G usadas (nº de medidas):\n");
            lte.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                    .forEach(e -> sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n'));
        }
        if (!nr.isEmpty()) {
            sb.append("\nCeldas 5G vistas:\n");
            nr.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(4)
                    .forEach(e -> sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n'));
        }
        return sb.toString();
    }

    private String deviceSummary() {
        JSONObject m = data.meta;
        if (m == null) return "";
        return Format.of("\nMóvil: %s (Android %s), operador %s, profundidad %s, duración %d s\n",
                m.optString("device"), m.optString("android"), m.optString("operator"),
                m.optBoolean("depth") ? "sí" : "no", m.optLong("durationS"));
    }

    /** Títulos de sección en negrita y el porcentaje de medidas malas en ámbar o rojo. */
    private static CharSequence styled(String text) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        int start = 0;
        for (String line : text.split("\n", -1)) {
            if (MapReport.isHeading(line)) {
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, start + line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            int[] bad = MapReport.badShare(line);
            if (bad != null && bad[2] > 0) {
                int color = bad[2] >= 25 ? Color.rgb(200, 40, 30) : Color.rgb(205, 120, 0);
                sb.setSpan(new ForegroundColorSpan(color), start + bad[0], start + bad[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), start + bad[0], start + bad[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            start += line.length() + 1;
        }
        return sb;
    }

    private void showResult(String text) {
        summary.setText(styled(text));
        metrics.clear();
        List<String> labels = new ArrayList<>();
        for (Metric m : Metric.values()) {
            if (result.hasData(m)) {
                metrics.add(m);
                labels.add(m.label);
            }
        }
        labels.add("Solo plano");
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(ad);
        spinner.setVisibility(View.VISIBLE);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                render(position < metrics.size() ? metrics.get(position) : null);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        if (data.samples.isEmpty()) {
            status.setText("Sin medidas de señal (¿se perdió el seguimiento?). Se muestra solo el plano.");
        } else {
            status.setText("Pellizca para ampliar · doble toque para encajar");
        }
        saveButton.setEnabled(true);
        exportButton.setEnabled(true);
        view3dButton.setEnabled(true);
    }

    /** Abre la vista 3D (la crea antes si es una medición antigua sin ella). */
    private void open3d() {
        view3dButton.setEnabled(false);
        view3dButton.setText(R.string.result_view_3d_preparing);
        worker.execute(() -> {
            try {
                File f = Viewer3D.ensure(this, dir);
                ui.post(() -> {
                    Intent i = new Intent(this, ViewerActivity.class);
                    i.putExtra(ViewerActivity.EXTRA_FILE, f.getAbsolutePath());
                    i.putExtra(ViewerActivity.EXTRA_TITLE, Viewer3D.title(dir));
                    startActivity(i);
                });
            } catch (Throwable t) {
                Log.e(TAG, "Vista 3D", t);
                ui.post(() -> Toast.makeText(this, getString(R.string.result_view_3d_error, String.valueOf(t.getMessage())), Toast.LENGTH_LONG).show());
            }
            ui.post(() -> {
                view3dButton.setText(R.string.result_view_3d);
                view3dButton.setEnabled(true);
            });
        });
    }

    private void render(Metric m) {
        worker.execute(() -> {
            try {
                Bitmap b = MapRenderer.render(result, m);
                String name = "mapa_" + (m == null ? "plano" : m.name().toLowerCase(Locale.ROOT)) + ".png";
                try (OutputStream os = new FileOutputStream(new File(dir, name))) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, os);
                }
                ui.post(() -> image.setImageBitmap(b));
            } catch (Throwable t) {
                Log.e(TAG, "Error dibujando", t);
            }
        });
    }

    /** Guarda los mapas de todas las métricas en Imágenes/MapaSenal. */
    private void saveImages() {
        saveButton.setEnabled(false);
        worker.execute(() -> {
            int n = 0;
            try {
                List<Metric> all = new ArrayList<>(metrics);
                all.add(null);
                for (Metric m : all) {
                    Bitmap b = MapRenderer.render(result, m);
                    String name = "MapaSenal_" + dir.getName() + "_" + (m == null ? "plano" : m.name().toLowerCase(Locale.ROOT)) + ".png";
                    Uri uri = insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, "image/png",
                            Environment.DIRECTORY_PICTURES + "/MapaSenal");
                    try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                        b.compress(Bitmap.CompressFormat.PNG, 100, os);
                    }
                    publish(uri);
                    b.recycle();
                    n++;
                }
                final int fn = n;
                ui.post(() -> Toast.makeText(this, fn + " imágenes guardadas en Imágenes/MapaSenal", Toast.LENGTH_LONG).show());
            } catch (Throwable t) {
                Log.e(TAG, "Error guardando imágenes", t);
                ui.post(() -> Toast.makeText(this, "Error: " + t.getMessage(), Toast.LENGTH_LONG).show());
            }
            ui.post(() -> saveButton.setEnabled(true));
        });
    }

    /** Comprime toda la medición en un zip en Descargas/MapaSenal y abre el menú de compartir. */
    private void exportZip() {
        exportButton.setEnabled(false);
        worker.execute(() -> {
            try {
                String name = "MapaSenal_" + dir.getName() + ".zip";
                Uri uri = insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, name, "application/zip",
                        Environment.DIRECTORY_DOWNLOADS + "/MapaSenal");
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    SessionStore.zip(dir, os);
                }
                publish(uri);
                ui.post(() -> {
                    Toast.makeText(this, "Guardado en Descargas/MapaSenal", Toast.LENGTH_LONG).show();
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("application/zip");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(send, "Compartir medición"));
                });
            } catch (Throwable t) {
                Log.e(TAG, "Error exportando", t);
                ui.post(() -> Toast.makeText(this, "Error: " + t.getMessage(), Toast.LENGTH_LONG).show());
            }
            ui.post(() -> exportButton.setEnabled(true));
        });
    }

    private Uri insert(Uri collection, String name, String mime, String relPath) {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(collection, cv);
        if (uri == null) throw new IllegalStateException("No se pudo crear " + name);
        return uri;
    }

    private void publish(Uri uri) {
        ContentResolver cr = getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(uri, cv, null, null);
    }
}
