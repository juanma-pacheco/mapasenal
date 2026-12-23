package app.mapasenal.ui;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
import app.mapasenal.core.Tech;

/** Procesa una medición y muestra el plano con el mapa de calor. */
public class ResultActivity extends BaseActivity {
    public static final String EXTRA_DIR = "dir";
    private static final String TAG = "Result";

    private File dir;
    private SessionStore.Loaded data;
    private MapResult result;
    /** Lo que se ve: tecnología (null = solo el plano) y métrica dentro de ella. */
    private Tech selTech;
    private Metric selMetric;

    private TextView status;
    private LinearLayout techRow, quantityRow;
    private TextView missingNote;
    private ZoomImageView image;
    private TextView summary;
    private Button saveButton, exportButton, view3dButton;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dir = new File(getIntent().getStringExtra(EXTRA_DIR));
        setTitle(getString(R.string.result_title, Format.sessionLabel(dir.getName())));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(8);
        root.setPadding(pad, pad, pad, pad);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        status.setText(R.string.result_loading);
        root.addView(status);

        techRow = new LinearLayout(this);
        techRow.setOrientation(LinearLayout.HORIZONTAL);
        techRow.setPadding(0, dp(6), 0, 0);
        techRow.setVisibility(View.GONE);
        root.addView(techRow);

        quantityRow = new LinearLayout(this);
        quantityRow.setOrientation(LinearLayout.HORIZONTAL);
        quantityRow.setGravity(Gravity.CENTER_HORIZONTAL);
        quantityRow.setPadding(0, dp(4), 0, 0);
        quantityRow.setVisibility(View.GONE);
        root.addView(quantityRow);

        missingNote = new TextView(this);
        missingNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        missingNote.setGravity(Gravity.CENTER_HORIZONTAL);
        missingNote.setAlpha(0.6f);
        missingNote.setVisibility(View.GONE);
        root.addView(missingNote);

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
        saveButton.setText(R.string.result_save_images);
        saveButton.setEnabled(false);
        saveButton.setOnClickListener(v -> saveImages());
        exportButton = new Button(this);
        exportButton.setText(R.string.result_export);
        exportButton.setEnabled(false);
        exportButton.setOnClickListener(v -> exportZip());
        buttons.addView(saveButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        buttons.addView(exportButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(buttons);
        SystemBars.padBelowTitleBar(root);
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
                    s -> ui.post(() -> status.setText(getString(stageText(s)) + "…")));
            String text = MapReport.text(result, AppLanguage.core(this)) + cellSummary() + deviceSummary();
            try (OutputStream os = new FileOutputStream(new File(dir, "informe.txt"))) {
                os.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            ui.post(() -> showResult(text));
        } catch (Throwable t) {
            Log.e(TAG, "Error procesando", t);
            ui.post(() -> status.setText(getString(R.string.result_error, t.getMessage())));
        }
    }

    private static int stageText(MapBuilder.Stage s) {
        switch (s) {
            case READING:
                return R.string.stage_reading;
            case FLOOR:
                return R.string.stage_floor;
            case CLASSIFY:
                return R.string.stage_classify;
            case WALLS:
                return R.string.stage_walls;
            case OBJECTS:
                return R.string.stage_objects;
            case SIGNAL:
                return R.string.stage_signal;
            case DONE:
            default:
                return R.string.stage_done;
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
            sb.append('\n').append(getString(R.string.result_cells_lte)).append('\n');
            lte.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                    .forEach(e -> sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n'));
        }
        if (!nr.isEmpty()) {
            sb.append('\n').append(getString(R.string.result_cells_nr)).append('\n');
            nr.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(4)
                    .forEach(e -> sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n'));
        }
        return sb.toString();
    }

    private String deviceSummary() {
        JSONObject m = data.meta;
        if (m == null) return "";
        return '\n' + getString(R.string.result_device,
                m.optString("device"), m.optString("android"), m.optString("operator"),
                getString(m.optBoolean("depth") ? R.string.yes : R.string.no), m.optLong("durationS")) + '\n';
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
        selMetric = result.defaultMetric();
        selTech = selMetric == null ? null : selMetric.tech;
        List<String> missing = new ArrayList<>();
        for (Tech t : Tech.values()) if (!result.canMap(t)) missing.add(t.label);
        if (!missing.isEmpty() && missing.size() < Tech.values().length) {
            missingNote.setText(getString(R.string.result_no_data, String.join(", ", missing)));
            missingNote.setVisibility(View.VISIBLE);
        }
        techRow.setVisibility(View.VISIBLE);
        updateSelector();
        render(selMetric);
        if (data.samples.isEmpty()) {
            status.setText(R.string.result_no_samples);
        } else {
            status.setText(R.string.result_hint);
        }
        saveButton.setEnabled(true);
        exportButton.setEnabled(true);
        view3dButton.setEnabled(true);
    }

    /**
     * Selector del mapa de calor: Wi-Fi, 4G, 5G o solo el plano; las tecnologías sin medidas
     * salen desactivadas. Debajo, la magnitud (RSRP, RSRQ, SINR) si la tecnología tiene varias.
     */
    private void updateSelector() {
        techRow.removeAllViews();
        for (Tech t : Tech.values()) {
            List<Metric> ms = result.mapMetrics(t);
            addSegment(techRow, t.label, t == selTech, !ms.isEmpty(), true, () -> {
                selTech = t;
                selMetric = ms.get(0);
                updateSelector();
                render(selMetric);
            });
        }
        addSegment(techRow, getString(R.string.result_plan_only), selTech == null, true, true, () -> {
            selTech = null;
            selMetric = null;
            updateSelector();
            render(null);
        });

        quantityRow.removeAllViews();
        List<Metric> ms = selTech == null ? new ArrayList<>() : result.mapMetrics(selTech);
        if (ms.size() > 1) {
            for (Metric m : ms) {
                addSegment(quantityRow, m.quantity, m == selMetric, true, false, () -> {
                    selMetric = m;
                    updateSelector();
                    render(m);
                });
            }
            quantityRow.setVisibility(View.VISIBLE);
        } else {
            quantityRow.setVisibility(View.GONE);
        }
    }

    private void addSegment(LinearLayout row, String label, boolean selected, boolean enabled, boolean fill, Runnable onClick) {
        int green = 0xFF1A9850;
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, fill ? 15 : 13);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(12), dp(fill ? 9 : 5), dp(12), dp(fill ? 9 : 5));
        b.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(fill ? 8 : 14));
        if (selected) {
            bg.setColor(green);
            b.setTextColor(Color.WHITE);
            b.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            bg.setColor(Color.WHITE);
            bg.setStroke(dp(1), enabled ? green : 0xFFC8C8C8);
            b.setTextColor(enabled ? green : 0xFFB0B0B0);
        }
        b.setBackground(bg);
        b.setEnabled(enabled);
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = fill
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), 0, dp(3), 0);
        row.addView(b, lp);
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
                    i.putExtra(ViewerActivity.EXTRA_TITLE, Viewer3D.title(this, dir));
                    i.putExtra(ViewerActivity.EXTRA_LANG, Viewer3D.lang(this));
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
                Bitmap b = MapRenderer.render(this, result, m);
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
                List<Metric> all = new ArrayList<>();
                for (Tech t : Tech.values()) all.addAll(result.mapMetrics(t));
                all.add(null);
                for (Metric m : all) {
                    Bitmap b = MapRenderer.render(this, result, m);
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
                ui.post(() -> Toast.makeText(this, getString(R.string.result_images_saved, fn), Toast.LENGTH_LONG).show());
            } catch (Throwable t) {
                Log.e(TAG, "Error guardando imágenes", t);
                ui.post(() -> Toast.makeText(this, getString(R.string.result_error_generic, t.getMessage()), Toast.LENGTH_LONG).show());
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
                    Toast.makeText(this, R.string.result_export_saved, Toast.LENGTH_LONG).show();
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("application/zip");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(send, getString(R.string.result_share)));
                });
            } catch (Throwable t) {
                Log.e(TAG, "Error exportando", t);
                ui.post(() -> Toast.makeText(this, getString(R.string.result_error_generic, t.getMessage()), Toast.LENGTH_LONG).show());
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
