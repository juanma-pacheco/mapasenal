package app.mapasenal.capture;

import android.content.Context;

import org.json.JSONException;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

import app.mapasenal.R;
import app.mapasenal.core.Cloud3D;
import app.mapasenal.core.Format;
import app.mapasenal.core.Lang;
import app.mapasenal.ui.AppLanguage;

/**
 * Ficheros de la vista 3D de una medición: nube.ply (nube con color en formato estándar) y
 * vista_3d.html (visor 3D que funciona sin conexión, en la app o en cualquier navegador).
 */
public final class Viewer3D {
    public static final String PLY = "nube.ply";
    public static final String HTML = "vista_3d.html";
    private static final String TEMPLATE = "vista_3d.html";
    private static final int MAX_VIEWER_POINTS = 500_000;

    private Viewer3D() {
    }

    public static String title(Context c, File dir) {
        return c.getString(R.string.result_title, Format.sessionLabel(dir.getName()));
    }

    /** Idioma de la interfaz del visor ("es" o "en"): el de la app. */
    public static String lang(Context c) {
        return AppLanguage.core(c) == Lang.ES ? "es" : "en";
    }

    /** Escribe nube.ply y vista_3d.html en la carpeta de la medición. */
    public static void write(Context c, File dir, Cloud3D cloud, float[] path) throws IOException {
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(new File(dir, PLY)), 1 << 16)) {
            cloud.writePly(os);
        }
        writeHtml(c, dir, cloud, path);
    }

    private static void writeHtml(Context c, File dir, Cloud3D cloud, float[] path) throws IOException {
        // El visor carga todo en memoria: en sitios muy grandes se aligera (el PLY va completo)
        // El idioma que se guarda vale para abrir el fichero fuera de la app; dentro se pasa en la URL
        String html = cloud.limit(MAX_VIEWER_POINTS).viewerHtml(template(c), title(c, dir), path, AppLanguage.core(c));
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dir, HTML)), StandardCharsets.UTF_8)) {
            w.write(html);
        }
    }

    /**
     * Devuelve el visor de la medición, creándolo si no existe. Las mediciones anteriores a la
     * nube con color se muestran con sus vóxeles coloreados por altura.
     */
    public static File ensure(Context c, File dir) throws IOException, JSONException {
        File f = new File(dir, HTML);
        if (f.exists()) return f;
        SessionStore.Loaded data = SessionStore.load(dir);
        writeHtml(c, dir, Cloud3D.byHeight(data.cloud), data.path);
        return f;
    }

    private static String template(Context c) throws IOException {
        try (InputStream is = c.getAssets().open(TEMPLATE)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[1 << 14];
            int r;
            while ((r = is.read(b)) > 0) bo.write(b, 0, r);
            return bo.toString("UTF-8");
        }
    }
}
