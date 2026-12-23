package app.mapasenal.ui;

import android.content.Context;
import android.graphics.Insets;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowInsets;

/**
 * Desde Android 15 (targetSdk 35) las apps se dibujan de borde a borde: la barra de estado y la
 * de navegación quedan encima del contenido. Esto avisa del espacio que ocupan para apartar de
 * ellas botones y textos. En versiones anteriores el sistema ya lo reserva y no hace nada.
 */
final class SystemBars {
    interface Listener {
        void onInsets(Insets bars);
    }

    private SystemBars() {
    }

    static void observe(View root, Listener listener) {
        if (Build.VERSION.SDK_INT < 35) return;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            listener.onInsets(insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()));
            return insets;
        });
        root.requestApplyInsets();
    }

    /**
     * Aparta el contenido de una pantalla con barra de título de las barras del sistema. De borde a
     * borde, el contenido empieza en lo alto de la pantalla, debajo de la barra de estado y también
     * de la barra de título (la de la plataforma no lo desplaza): arriba hace falta el hueco de las
     * dos, y abajo y a los lados el de la barra de navegación.
     */
    static void padBelowTitleBar(View root) {
        int l = root.getPaddingLeft(), t = root.getPaddingTop(), r = root.getPaddingRight(), b = root.getPaddingBottom();
        int titleBar = actionBarHeight(root.getContext());
        observe(root, bars -> root.setPadding(l + bars.left, t + bars.top + titleBar, r + bars.right, b + bars.bottom));
    }

    /** Alto de la barra de título del tema (?android:attr/actionBarSize). */
    private static int actionBarHeight(Context c) {
        TypedValue tv = new TypedValue();
        if (!c.getTheme().resolveAttribute(android.R.attr.actionBarSize, tv, true)) return 0;
        return TypedValue.complexToDimensionPixelSize(tv.data, c.getResources().getDisplayMetrics());
    }
}
