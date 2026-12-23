package app.mapasenal.ui;

import android.app.Activity;
import android.content.Context;

/** Pantalla con el idioma elegido en la app. */
public abstract class BaseActivity extends Activity {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.wrap(base));
    }
}
