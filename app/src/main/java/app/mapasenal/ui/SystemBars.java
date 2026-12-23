package app.mapasenal.ui;

import android.graphics.Insets;
import android.os.Build;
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
     * borde, el contenido empieza en lo alto de la pantalla, debajo de la barra de estado y de la
     * barra de título; el margen superior que da Android ya incluye las dos. Se consume para que
     * las vistas de dentro (el visor web) no lo vuelvan a aplicar.
     */
    static void padBelowTitleBar(View root) {
        if (Build.VERSION.SDK_INT < 35) return;
        int l = root.getPaddingLeft(), t = root.getPaddingTop(), r = root.getPaddingRight(), b = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            root.setPadding(l + bars.left, t + bars.top, r + bars.right, b + bars.bottom);
            return WindowInsets.CONSUMED;
        });
        root.requestApplyInsets();
    }
}
