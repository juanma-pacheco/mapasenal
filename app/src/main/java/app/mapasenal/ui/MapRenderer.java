package app.mapasenal.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Locale;

import app.mapasenal.R;
import app.mapasenal.core.Colormap;
import app.mapasenal.core.DetectedObject;
import app.mapasenal.core.MapRaster;
import app.mapasenal.core.MapResult;
import app.mapasenal.core.Metric;
import app.mapasenal.core.Sample;
import app.mapasenal.core.WallSegment;

/** Dibuja el plano (y, si se indica, el mapa de calor de una métrica) en un Bitmap. */
public final class MapRenderer {
    private MapRenderer() {
    }

    public static Bitmap render(Context ctx, MapResult r, Metric m) {
        // Sólo la zona con contenido: el resto de la rejilla está vacío.
        int[] crop = MapRaster.contentBounds(r, m);
        int cw = crop[2] - crop[0], ch = crop[3] - crop[1];
        float offX = r.originX + crop[0] * r.cell, offZ = r.originZ + crop[1] * r.cell;
        float spanM = Math.max(cw, ch) * r.cell;
        float ppm = Math.max(25f, Math.min(100f, 2600f / Math.max(1f, spanM)));
        int mw = Math.max(1, Math.round(cw * r.cell * ppm));
        int mh = Math.max(1, Math.round(ch * r.cell * ppm));
        // Tamaños de texto y trazos proporcionales a la imagen: en pantalla se ve encajada, así
        // que en una imagen grande un texto fijo quedaría diminuto.
        int width = Math.max(mw + 100, 900);
        float u = Math.max(1f, width / 1000f);
        int margin = Math.round(50 * u), legendH = Math.round(190 * u);
        width = Math.max(mw + 2 * margin, 900);
        Bitmap out = Bitmap.createBitmap(width, mh + 2 * margin + legendH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Color.WHITE);

        c.save();
        c.translate(margin, margin);
        RectF dst = new RectF(0, 0, mw, mh);
        Rect src = new Rect(crop[0], crop[1], crop[2], crop[3]);

        Bitmap base = Bitmap.createBitmap(MapRaster.base(r), r.width, r.height, Bitmap.Config.ARGB_8888);
        Paint nearest = new Paint();
        nearest.setFilterBitmap(false);
        c.drawBitmap(base, src, dst, nearest);
        base.recycle();

        if (m != null) {
            Bitmap heat = Bitmap.createBitmap(MapRaster.heat(r, m, 205), r.width, r.height, Bitmap.Config.ARGB_8888);
            Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(heat, src, dst, smooth);
            heat.recycle();
        }

        // Recorrido
        Paint pathP = new Paint(Paint.ANTI_ALIAS_FLAG);
        pathP.setStyle(Paint.Style.STROKE);
        pathP.setStrokeWidth(3f * u);
        pathP.setColor(Color.argb(150, 50, 50, 50));
        Path path = new Path();
        int np = r.pathXZ.length / 2;
        for (int i = 0; i < np; i++) {
            float x = (r.pathXZ[i * 2] - offX) * ppm, y = (r.pathXZ[i * 2 + 1] - offZ) * ppm;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        c.drawPath(path, pathP);
        if (np > 0) {
            Paint start = new Paint(Paint.ANTI_ALIAS_FLAG);
            start.setColor(Color.rgb(30, 90, 200));
            c.drawCircle((r.pathXZ[0] - offX) * ppm, (r.pathXZ[1] - offZ) * ppm, 9f * u, start);
        }

        // Puntos de medida
        if (m != null) {
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(1.5f * u);
            ring.setColor(Color.argb(200, 30, 30, 30));
            for (Sample s : r.samples) {
                float v = s.get(m);
                if (Float.isNaN(v)) continue;
                float x = (s.x - offX) * ppm, y = (s.z - offZ) * ppm;
                dot.setColor(Colormap.argb(m, v, 255));
                c.drawCircle(x, y, 5f * u, dot);
                c.drawCircle(x, y, 5f * u, ring);
            }
        }

        // Paredes
        Paint wall = new Paint(Paint.ANTI_ALIAS_FLAG);
        wall.setStyle(Paint.Style.STROKE);
        wall.setStrokeCap(Paint.Cap.ROUND);
        wall.setStrokeWidth(Math.max(5f, 0.09f * ppm));
        wall.setColor(Color.rgb(20, 20, 20));
        for (WallSegment w : r.walls) {
            c.drawLine((w.x1 - offX) * ppm, (w.z1 - offZ) * ppm,
                    (w.x2 - offX) * ppm, (w.z2 - offZ) * ppm, wall);
        }

        // Objetos
        Paint objFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        objFill.setColor(Color.argb(55, 40, 70, 160));
        Paint objStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        objStroke.setStyle(Paint.Style.STROKE);
        objStroke.setStrokeWidth(3f * u);
        objStroke.setColor(Color.rgb(40, 70, 160));
        Paint objDashed = new Paint(objStroke);
        objDashed.setPathEffect(new DashPathEffect(new float[]{12f * u, 8f * u}, 0));
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(Color.rgb(25, 45, 120));
        label.setTextSize(26f * u);
        label.setFakeBoldText(true);
        label.setTextAlign(Paint.Align.CENTER);
        for (DetectedObject o : r.objects) {
            float x = (o.cx - offX) * ppm, y = (o.cz - offZ) * ppm;
            c.save();
            c.translate(x, y);
            c.rotate((float) Math.toDegrees(o.angle));
            RectF rr = new RectF(-o.length / 2 * ppm, -o.width / 2 * ppm, o.length / 2 * ppm, o.width / 2 * ppm);
            c.drawRect(rr, objFill);
            c.drawRect(rr, o.isElevated() ? objDashed : objStroke);
            c.restore();
            c.drawText(String.valueOf(o.id), x, y + 9f * u, label);
        }
        c.restore();

        // Leyenda
        float ly = margin + mh + 40 * u;
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.rgb(30, 30, 30));
        text.setTextSize(26f * u);
        if (m != null) {
            float barW = Math.min(600f * u, out.getWidth() - 2f * margin);
            Paint grad = new Paint();
            grad.setShader(new LinearGradient(margin, 0, margin + barW, 0,
                    Colormap.stopColors(), Colormap.stopPositions(), Shader.TileMode.CLAMP));
            c.drawRect(margin, ly, margin + barW, ly + 30 * u, grad);
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(String.format(Locale.ROOT, "%s (%s)", m.label, m.unit), margin, ly - 10 * u, text);
            c.drawText(String.format(Locale.ROOT, "%.0f", m.worst), margin, ly + 62 * u, text);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText(String.format(Locale.ROOT, "%.0f", m.best), margin + barW, ly + 62 * u, text);
            float tx = margin + m.normalize(m.badBelow) * barW;
            Paint tick = new Paint();
            tick.setColor(Color.BLACK);
            tick.setStrokeWidth(3f * u);
            c.drawLine(tx, ly - 4 * u, tx, ly + 34 * u, tick);
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(ctx.getString(R.string.map_threshold, m.badBelow), tx, ly + 62 * u, text);
        }
        float sy = ly + 110 * u;
        Paint scale = new Paint();
        scale.setColor(Color.BLACK);
        c.drawRect(margin, sy, margin + ppm, sy + 6 * u, scale);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText("1 m", margin + ppm + 12 * u, sy + 10 * u, text);
        c.drawText(ctx.getString(R.string.map_legend), margin + ppm + 90 * u, sy + 10 * u, text);
        return out;
    }
}
