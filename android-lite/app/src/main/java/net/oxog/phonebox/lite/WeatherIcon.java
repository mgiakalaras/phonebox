package net.oxog.phonebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** A drawn weather picture (old Android fonts have no weather emoji). */
final class WeatherIcon extends View {
    static final int NONE = -1, CLEAR = 0, PARTLY = 1, CLOUD = 2, FOG = 3, RAIN = 4, SNOW = 5, STORM = 6;

    private int kind = NONE;
    private boolean day = true;
    private final Paint sun = new Paint(Paint.ANTI_ALIAS_FLAG), moon = new Paint(Paint.ANTI_ALIAS_FLAG),
        cloud = new Paint(Paint.ANTI_ALIAS_FLAG), drop = new Paint(Paint.ANTI_ALIAS_FLAG), bolt = new Paint(Paint.ANTI_ALIAS_FLAG), cut = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final android.graphics.Path crescent = new android.graphics.Path(), cutter = new android.graphics.Path();

    private final int sizeDp;

    WeatherIcon(Context c, int sizeDp) {
        super(c);
        this.sizeDp = sizeDp;
        Theme t = Views.T;
        sun.setColor(t.down);
        moon.setColor(t.text);
        cloud.setColor(Views.alpha(t.text, 0.85f));
        drop.setColor(t.cpu);
        drop.setStrokeCap(Paint.Cap.ROUND);
        bolt.setColor(t.down);
        bolt.setStrokeCap(Paint.Cap.ROUND);
        cut.setColor(t.card);
    }

    /** The crescent moon is cut with the colour behind the icon. */
    void behind(int color) { cut.setColor(color); invalidate(); }

    void set(int kind, boolean day) {
        if (kind != this.kind || day != this.day) { this.kind = kind; this.day = day; invalidate(); }
    }

    @Override protected void onMeasure(int w, int h) {
        int s = Views.dp(getContext(), sizeDp);
        setMeasuredDimension(resolveSize(s, w), resolveSize(s, h));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (kind == NONE) return;
        float s = Math.min(getWidth(), getHeight()), u = s / 20f;
        float ox = (getWidth() - s) / 2f, oy = (getHeight() - s) / 2f;
        canvas.save();
        canvas.translate(ox, oy);
        if (kind == CLEAR) {
            body(canvas, 10 * u, 10 * u, 5 * u, u);
        } else if (kind == PARTLY) {
            body(canvas, 7 * u, 7 * u, 4 * u, u);
            cloud(canvas, u, 11 * u);
        } else {
            cloud(canvas, u, kind == CLOUD || kind == FOG ? 10 * u : 8 * u);
            float base = 15 * u;
            if (kind == RAIN) {
                drop.setStrokeWidth(1.4f * u);
                for (int i = 0; i < 3; i++) canvas.drawLine((6 + 4 * i) * u, base, (5 + 4 * i) * u, base + 3 * u, drop);
            } else if (kind == SNOW) {
                for (int i = 0; i < 3; i++) canvas.drawCircle((6 + 4 * i) * u, base + 1.8f * u, 1.1f * u, cloud);
            } else if (kind == STORM) {
                bolt.setStrokeWidth(1.6f * u);
                canvas.drawLine(11 * u, base - u, 9 * u, base + 2 * u, bolt);
                canvas.drawLine(9 * u, base + 2 * u, 12 * u, base + 2 * u, bolt);
                canvas.drawLine(12 * u, base + 2 * u, 10 * u, base + 5 * u, bolt);
            } else if (kind == FOG) {
                cloud.setStrokeWidth(1.2f * u);
                canvas.drawLine(4 * u, 16 * u, 16 * u, 16 * u, cloud);
                canvas.drawLine(6 * u, 18.5f * u, 14 * u, 18.5f * u, cloud);
            }
        }
        canvas.restore();
    }

    /** The sun by day (with rays), a crescent moon by night. */
    private void body(Canvas c, float cx, float cy, float rad, float u) {
        if (day) {
            c.drawCircle(cx, cy, rad, sun);
            sun.setStrokeWidth(1.2f * u);
            sun.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 8; i++) {
                double a = Math.PI / 4 * i;
                float x1 = cx + (float) Math.cos(a) * (rad + 1.5f * u), y1 = cy + (float) Math.sin(a) * (rad + 1.5f * u);
                float x2 = cx + (float) Math.cos(a) * (rad + 3f * u), y2 = cy + (float) Math.sin(a) * (rad + 3f * u);
                c.drawLine(x1, y1, x2, y2, sun);
            }
        } else {
            // a crescent: the moon minus an offset circle (a real cut-out, so the background shows through)
            crescent.reset();
            crescent.addCircle(cx, cy, rad, android.graphics.Path.Direction.CW);
            cutter.reset();
            cutter.addCircle(cx + rad * 0.55f, cy - rad * 0.35f, rad * 0.85f, android.graphics.Path.Direction.CW);
            crescent.op(cutter, android.graphics.Path.Op.DIFFERENCE);
            c.drawPath(crescent, moon);
        }
    }

    private void cloud(Canvas c, float u, float top) {
        c.drawCircle(7 * u, top + 2.5f * u, 3 * u, cloud);
        c.drawCircle(11.5f * u, top + 1 * u, 4 * u, cloud);
        c.drawCircle(15 * u, top + 3 * u, 2.6f * u, cloud);
        r.set(4 * u, top + 2.5f * u, 17.6f * u, top + 5.6f * u);
        c.drawRoundRect(r, 1.5f * u, 1.5f * u, cloud);
    }
}
