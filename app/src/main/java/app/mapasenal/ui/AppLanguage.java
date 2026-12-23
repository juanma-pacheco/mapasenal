package app.mapasenal.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.LocaleList;

import java.util.Locale;

import app.mapasenal.core.Lang;

/**
 * Idioma de la app: el del teléfono (inglés si no es español) o el que se elija en el menú.
 * Cada pantalla aplica la elección en attachBaseContext.
 */
public final class AppLanguage {
    public static final String SYSTEM = "system", ES = "es", EN = "en";
    private static final String PREFS = "settings", KEY = "language";

    private AppLanguage() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** SYSTEM, ES o EN. */
    public static String get(Context c) {
        String v = prefs(c).getString(KEY, SYSTEM);
        return ES.equals(v) || EN.equals(v) ? v : SYSTEM;
    }

    public static void set(Context c, String v) {
        prefs(c).edit().putString(KEY, v).apply();
    }

    /** Contexto con el idioma elegido; con SYSTEM se deja el del teléfono. */
    public static Context wrap(Context base) {
        String v = get(base);
        if (SYSTEM.equals(v)) return base;
        Locale l = Locale.forLanguageTag(ES.equals(v) ? "es-ES" : "en-GB");
        Configuration conf = new Configuration(base.getResources().getConfiguration());
        conf.setLocales(new LocaleList(l));
        return base.createConfigurationContext(conf);
    }

    /** Idioma de los textos del núcleo (informe) según los recursos con los que se pinta la pantalla. */
    public static Lang core(Context c) {
        return Lang.of(c.getResources().getConfiguration().getLocales().get(0));
    }

    /** Nombre del idioma del teléfono en su propio idioma ("español", "English"...). */
    public static String systemLanguageName() {
        Locale l = Resources.getSystem().getConfiguration().getLocales().get(0);
        String n = l.getDisplayLanguage(l);
        return n.isEmpty() ? l.toLanguageTag() : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }
}
