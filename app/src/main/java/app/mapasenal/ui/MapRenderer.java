package app.mapasenal.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Locale;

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

    public static Bitmap render(MapResult r, Metric m) {
        float spanM = Math.max(r.width, r.height) * r.cell;
        float ppm = Math.max(25f, Math.min(100f, 2600f / Math.max(1f, spanM)));
        int mw = Math.max(1, Math.round(r.width * r.cell * ppm));
        int mh = Math.max(1, Math.round(r.height * r.cell * ppm));
        int margin = 50, legendH = 190;
        Bitmap out = Bitmap.createBitmap(Math.max(mw + 2 * margin, 700), mh + 2 * margin + legendH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Color.WHITE);

        c.save();
        c.translate(margin, margin);
        RectF dst = new RectF(0, 0, mw, mh);

        Bitmap base = Bitmap.createBitmap(MapRaster.base(r), r.width, r.height, Bitmap.Config.ARGB_8888);
        Paint nearest = new Paint();
        nearest.setFilterBitmap(false);
        c.drawBitmap(base, null, dst, nearest);
        base.recycle();

        if (m != null) {
            Bitmap heat = Bitmap.createBitmap(MapRaster.heat(r, m, 205), r.width, r.height, Bitmap.Config.ARGB_8888);
            Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(heat, null, dst, smooth);
            heat.recycle();
        }

        // Recorrido
        Paint pathP = new Paint(Paint.ANTI_ALIAS_FLAG);
        pathP.setStyle(Paint.Style.STROKE);
        pathP.setStrokeWidth(3f);
        pathP.setColor(Color.argb(150, 50, 50, 50));
        Path path = new Path();
        int np = r.pathXZ.length / 2;
        for (int i = 0; i < np; i++) {
            float x = (r.pathXZ[i * 2] - r.originX) * ppm, y = (r.pathXZ[i * 2 + 1] - r.originZ) * ppm;
            if (i == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        c.drawPath(path, pathP);
        if (np > 0) {
            Paint start = new Paint(Paint.ANTI_ALIAS_FLAG);
            start.setColor(Color.rgb(30, 90, 200));
            c.drawCircle((r.pathXZ[0] - r.originX) * ppm, (r.pathXZ[1] - r.originZ) * ppm, 9f, start);
        }

        // Puntos de medida
        if (m != null) {
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(1.5f);
            ring.setColor(Color.argb(200, 30, 30, 30));
            for (Sample s : r.samples) {
                float v = s.get(m);
                if (Float.isNaN(v)) continue;
                float x = (s.x - r.originX) * ppm, y = (s.z - r.originZ) * ppm;
                dot.setColor(Colormap.argb(m, v, 255));
                c.drawCircle(x, y, 5f, dot);
                c.drawCircle(x, y, 5f, ring);
            }
        }

        // Paredes
        Paint wall = new Paint(Paint.ANTI_ALIAS_FLAG);
        wall.setStyle(Paint.Style.STROKE);
        wall.setStrokeCap(Paint.Cap.ROUND);
        wall.setStrokeWidth(Math.max(5f, 0.09f * ppm));
        wall.setColor(Color.rgb(20, 20, 20));
        for (WallSegment w : r.walls) {
            c.drawLine((w.x1 - r.originX) * ppm, (w.z1 - r.originZ) * ppm,
                    (w.x2 - r.originX) * ppm, (w.z2 - r.originZ) * ppm, wall);
        }

        // Objetos
        Paint objFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        objFill.setColor(Color.argb(55, 40, 70, 160));
        Paint objStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        objStroke.setStyle(Paint.Style.STROKE);
        objStroke.setStrokeWidth(3f);
        objStroke.setColor(Color.rgb(40, 70, 160));
        Paint objDashed = new Paint(objStroke);
        objDashed.setPathEffect(new DashPathEffect(new float[]{12f, 8f}, 0));
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(Color.rgb(25, 45, 120));
        label.setTextSize(26f);
        label.setFakeBoldText(true);
        label.setTextAlign(Paint.Align.CENTER);
        for (DetectedObject o : r.objects) {
            float x = (o.cx - r.originX) * ppm, y = (o.cz - r.originZ) * ppm;
            c.save();
            c.translate(x, y);
            c.rotate((float) Math.toDegrees(o.angle));
            RectF rr = new RectF(-o.length / 2 * ppm, -o.width / 2 * ppm, o.length / 2 * ppm, o.width / 2 * ppm);
            c.drawRect(rr, objFill);
            c.drawRect(rr, o.isElevated() ? objDashed : objStroke);
            c.restore();
            c.drawText(String.valueOf(o.id), x, y + 9f, label);
        }
        c.restore();

        // Leyenda
        float ly = margin + mh + 40;
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.rgb(30, 30, 30));
        text.setTextSize(26f);
        if (m != null) {
            float barW = Math.min(600f, out.getWidth() - 2f * margin);
            Paint grad = new Paint();
            grad.setShader(new LinearGradient(margin, 0, margin + barW, 0,
                    Colormap.stopColors(), Colormap.stopPositions(), Shader.TileMode.CLAMP));
            c.drawRect(margin, ly, margin + barW, ly + 30, grad);
            text.setTextAlign(Paint.Align.LEFT);
            c.drawText(String.format(Locale.ROOT, "%s (%s)", m.label, m.unit), margin, ly - 10, text);
            c.drawText(String.format(Locale.ROOT, "%.0f", m.worst), margin, ly + 62, text);
            text.setTextAlign(Paint.Align.RIGHT);
            c.drawText(String.format(Locale.ROOT, "%.0f", m.best), margin + barW, ly + 62, text);
            float tx = margin + m.normalize(m.badBelow) * barW;
            Paint tick = new Paint();
            tick.setColor(Color.BLACK);
            tick.setStrokeWidth(3f);
            c.drawLine(tx, ly - 4, tx, ly + 34, tick);
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(String.format(Locale.ROOT, "%.0f umbral", m.badBelow), tx, ly + 62, text);
        }
        float sy = ly + 110;
        Paint scale = new Paint();
        scale.setColor(Color.BLACK);
        c.drawRect(margin, sy, margin + ppm, sy + 6, scale);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText("1 m", margin + ppm + 12, sy + 10, text);
        c.drawText("● inicio   — recorrido   ▭ objeto   ┅ mesa/estante", margin + ppm + 90, sy + 10, text);
        return out;
    }
}
