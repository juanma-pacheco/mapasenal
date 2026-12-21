package app.mapasenal.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** ImageView con zoom de pellizco, arrastre y doble toque para encajar. */
@SuppressLint("AppCompatCustomView")
public class ZoomImageView extends ImageView {
    private static final float MAX_ZOOM = 8f;

    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final RectF rect = new RectF();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private int lastW = -1, lastH = -1;

    public ZoomImageView(Context ctx) {
        super(ctx);
        setScaleType(ScaleType.MATRIX);
        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float s = currentScale(), f = d.getScaleFactor();
                float target = Math.max(fitScale(), Math.min(fitScale() * MAX_ZOOM, s * f));
                matrix.postScale(target / s, target / s, d.getFocusX(), d.getFocusY());
                clamp();
                return true;
            }
        });
        gestureDetector = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                matrix.postTranslate(-dx, -dy);
                clamp();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                fit();
                return true;
            }
        });
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        boolean sameSize = bm != null && bm.getWidth() == lastW && bm.getHeight() == lastH;
        super.setImageBitmap(bm);
        if (bm != null) {
            lastW = bm.getWidth();
            lastH = bm.getHeight();
        }
        if (!sameSize) post(this::fit);
        else setImageMatrix(matrix);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fit();
    }

    private float fitScale() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0 || getHeight() == 0) return 1f;
        return Math.min(getWidth() / (float) d.getIntrinsicWidth(), getHeight() / (float) d.getIntrinsicHeight());
    }

    private float currentScale() {
        matrix.getValues(values);
        return values[Matrix.MSCALE_X];
    }

    /** Sin huecos al arrastrar: si la imagen cabe, centrada; si no, sin despegarse de los bordes. */
    private void clamp() {
        Drawable d = getDrawable();
        if (d != null) {
            rect.set(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
            matrix.mapRect(rect);
            matrix.postTranslate(correction(rect.left, rect.right, getWidth()), correction(rect.top, rect.bottom, getHeight()));
        }
        setImageMatrix(matrix);
    }

    private static float correction(float lo, float hi, float view) {
        float size = hi - lo;
        if (size <= view) return (view - size) / 2f - lo;
        if (lo > 0) return -lo;
        if (hi < view) return view - hi;
        return 0f;
    }

    public void fit() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0 || getHeight() == 0) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        float s = fitScale();
        matrix.reset();
        matrix.postScale(s, s);
        matrix.postTranslate((getWidth() - dw * s) / 2f, (getHeight() - dh * s) / 2f);
        setImageMatrix(matrix);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        return true;
    }
}
