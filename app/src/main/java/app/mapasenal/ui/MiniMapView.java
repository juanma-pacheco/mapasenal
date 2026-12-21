package app.mapasenal.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import app.mapasenal.core.VoxelCloud;

/**
 * Minimapa en vivo durante la captura: lo que ya se ha "visto" en gris, el recorrido
 * en azul y la posición actual en rojo. Sirve para saber qué zonas faltan.
 */
public class MiniMapView extends View {
    private Bitmap bitmap;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();

    public MiniMapView(Context ctx) {
        super(ctx);
        bg.setColor(Color.argb(190, 255, 255, 255));
    }

    public void setBitmap(Bitmap b) {
        Bitmap old = bitmap;
        bitmap = b;
        invalidate();
        if (old != null && old != b) old.recycle();
    }

    @Override
    protected void onDraw(Canvas c) {
        rect.set(0, 0, getWidth(), getHeight());
        c.drawRoundRect(rect, 18f, 18f, bg);
        if (bitmap != null && !bitmap.isRecycled()) {
            rect.inset(6f, 6f);
            c.drawBitmap(bitmap, null, rect, bmpPaint);
        }
    }

    /** Construye la imagen del minimapa (llamar fuera del hilo principal). */
    public static Bitmap build(VoxelCloud cloud, float[] path, int pathLen, float camY, int size) {
        int np = pathLen / 3;
        if (np == 0) return null;
        float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY;
        float z0 = Float.POSITIVE_INFINITY, z1 = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < np; i++) {
            x0 = Math.min(x0, path[i * 3]);
            x1 = Math.max(x1, path[i * 3]);
            z0 = Math.min(z0, path[i * 3 + 2]);
            z1 = Math.max(z1, path[i * 3 + 2]);
        }
        float pad = 2.5f;
        float span = Math.max(x1 - x0, z1 - z0) + 2 * pad;
        float cx = 0.5f * (x0 + x1), cz = 0.5f * (z0 + z1);
        final float ox = cx - span / 2, oz = cz - span / 2;
        final float sc = size / span;
        final int[] px = new int[size * size];
        final float vs = cloud.voxel;
        final float lo = camY - 1.6f, hi = camY + 0.8f;
        cloud.forEach((ix, iy, iz, cnt) -> {
            if (cnt < 2) return;
            float y = (iy + 0.5f) * vs;
            if (y < lo || y > hi) return;
            int u = (int) (((ix + 0.5f) * vs - ox) * sc);
            int w = (int) (((iz + 0.5f) * vs - oz) * sc);
            if (u < 0 || w < 0 || u >= size || w >= size) return;
            px[w * size + u] = 0xFF505050;
        });
        Bitmap b = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, size / 120f));
        p.setColor(Color.rgb(30, 100, 220));
        Path pp = new Path();
        for (int i = 0; i < np; i++) {
            float u = (path[i * 3] - ox) * sc, w = (path[i * 3 + 2] - oz) * sc;
            if (i == 0) pp.moveTo(u, w);
            else pp.lineTo(u, w);
        }
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(220, 40, 40));
        c.drawCircle((path[(np - 1) * 3] - ox) * sc, (path[(np - 1) * 3 + 2] - oz) * sc, size / 40f + 3f, p);
        return b;
    }
}
