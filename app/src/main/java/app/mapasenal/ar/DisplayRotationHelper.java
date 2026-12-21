package app.mapasenal.ar;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.WindowManager;

import com.google.ar.core.Session;

/** Avisa a ARCore del tamaño y la rotación de la pantalla. */
public final class DisplayRotationHelper implements DisplayManager.DisplayListener {
    private boolean viewportChanged;
    private int viewportWidth;
    private int viewportHeight;
    private final Display display;
    private final DisplayManager displayManager;

    @SuppressWarnings("deprecation")
    public DisplayRotationHelper(Context context) {
        displayManager = context.getSystemService(DisplayManager.class);
        WindowManager wm = context.getSystemService(WindowManager.class);
        display = wm.getDefaultDisplay();
    }

    public void onResume() {
        displayManager.registerDisplayListener(this, null);
    }

    public void onPause() {
        displayManager.unregisterDisplayListener(this);
    }

    public void onSurfaceChanged(int width, int height) {
        viewportWidth = width;
        viewportHeight = height;
        viewportChanged = true;
    }

    public void updateSessionIfNeeded(Session session) {
        if (viewportChanged) {
            session.setDisplayGeometry(display.getRotation(), viewportWidth, viewportHeight);
            viewportChanged = false;
        }
    }

    @Override
    public void onDisplayAdded(int displayId) {
    }

    @Override
    public void onDisplayRemoved(int displayId) {
    }

    @Override
    public void onDisplayChanged(int displayId) {
        viewportChanged = true;
    }
}
