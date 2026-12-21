package app.mapasenal.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.ar.core.ArCoreApk;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import app.mapasenal.R;
import app.mapasenal.capture.SessionStore;
import app.mapasenal.core.Format;

/** Pantalla de inicio: nueva medición y lista de mediciones guardadas. */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 1;

    private TextView status;
    private ListView list;
    private File[] sessions = new File[0];

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView intro = new TextView(this);
        intro.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        intro.setText(R.string.main_intro);
        root.addView(intro);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setPadding(0, dp(10), 0, dp(10));
        root.addView(status);

        // Botón relleno con el color de la app (colorAccent) y texto blanco.
        Button start = new Button(this, null, android.R.attr.buttonStyle, android.R.style.Widget_Material_Button_Colored);
        start.setText(R.string.main_new_measurement);
        start.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        start.setOnClickListener(v -> startCapture());
        root.addView(start);

        TextView h = new TextView(this);
        h.setText(R.string.main_saved_header);
        h.setPadding(0, dp(16), 0, dp(4));
        root.addView(h);

        list = new ListView(this);
        list.setOnItemClickListener((p, v, pos, id) -> {
            Intent i = new Intent(this, ResultActivity.class);
            i.putExtra(ResultActivity.EXTRA_DIR, sessions[pos].getAbsolutePath());
            startActivity(i);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            File d = sessions[pos];
            new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.main_delete_question, Format.sessionLabel(d.getName())))
                    .setPositiveButton(R.string.main_delete, (dlg, w) -> {
                        SessionStore.delete(d);
                        refresh();
                    })
                    .setNegativeButton(R.string.main_cancel, null)
                    .show();
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView empty = new TextView(this);
        empty.setText(R.string.main_no_measurements);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(pad, dp(32), pad, pad);
        empty.setAlpha(0.6f);
        root.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        list.setEmptyView(empty);
        SystemBars.padBelowContent(root);
        setContentView(root);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        sessions = SessionStore.list(this);
        List<String> names = new ArrayList<>();
        for (File f : sessions) names.add(Format.sessionLabel(f.getName()));
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));

        StringBuilder sb = new StringBuilder();
        ArCoreApk.Availability a = ArCoreApk.getInstance().checkAvailability(this);
        if (a.isSupported()) sb.append("✓ Realidad aumentada compatible");
        else if (a.isTransient()) sb.append("Comprobando compatibilidad de realidad aumentada…");
        else sb.append("✗ Este móvil no es compatible con ARCore");
        LocationManager lm = getSystemService(LocationManager.class);
        if (lm != null && !lm.isLocationEnabled()) {
            sb.append("\n⚠ Activa la ubicación del móvil: sin ella Android no deja leer las celdas 4G/5G.");
        }
        status.setText(sb);
        if (a.isTransient()) list.postDelayed(this::refresh, 300);
    }

    private void startCapture() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.CAMERA);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERMS);
            return;
        }
        startActivity(new Intent(this, CaptureActivity.class));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERMS) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Sin cámara no se puede medir", Toast.LENGTH_LONG).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Sin ubicación se medirá el Wi-Fi y la intensidad móvil, pero no qué celda usas", Toast.LENGTH_LONG).show();
        }
        startActivity(new Intent(this, CaptureActivity.class));
    }
}
