package app.mapasenal.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Bundle;
import android.util.TypedValue;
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

import app.mapasenal.capture.SessionStore;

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
        intro.setText("Recorre la casa con el móvil delante, a la altura del pecho. "
                + "La cámara calcula la forma de las habitaciones y los muebles mientras "
                + "se registra la señal Wi-Fi y móvil. Al terminar verás el plano con el mapa de calor.\n\n"
                + "Consejos: buena luz, camina despacio, apunta a paredes, suelo y muebles, "
                + "e inclina el móvil arriba y abajo de vez en cuando. No salgas de la app durante la medición.");
        root.addView(intro);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setPadding(0, dp(10), 0, dp(10));
        root.addView(status);

        Button start = new Button(this);
        start.setText("Nueva medición");
        start.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        start.setOnClickListener(v -> startCapture());
        root.addView(start);

        TextView h = new TextView(this);
        h.setText("Mediciones guardadas (mantén pulsado para borrar):");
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
                    .setMessage("¿Borrar la medición " + d.getName() + "?")
                    .setPositiveButton("Borrar", (dlg, w) -> {
                        SessionStore.delete(d);
                        refresh();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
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
        for (File f : sessions) names.add(f.getName().replace('_', ' '));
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
