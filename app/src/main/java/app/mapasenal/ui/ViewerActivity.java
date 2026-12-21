package app.mapasenal.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;

import java.io.File;

/** Vista 3D de una medición: abre su vista_3d.html (visor WebGL sin conexión) en un WebView. */
public class ViewerActivity extends Activity {
    public static final String EXTRA_FILE = "file";
    public static final String EXTRA_TITLE = "title";

    private WebView web;

    // El visor es una página propia guardada en la carpeta de la medición, no contenido de la web
    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title != null) setTitle(title);
        File file = new File(getIntent().getStringExtra(EXTRA_FILE));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF1E1F22);
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(false);
        ws.setBlockNetworkLoads(true);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        SystemBars.padBelowContent(root);
        setContentView(root);
        web.loadUrl(Uri.fromFile(file).toString());
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
