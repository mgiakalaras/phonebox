package net.oxog.phonebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small drawing helpers and custom views (no image assets: everything is drawn, so it is sharp at any density). */
final class Views {
    private Views() {}

    static final int BG = 0xFF0B0F14;
    static final int CARD = 0xFF151B23;
    static final int TRACK = 0xFF232C38;
    static final int TEXT = 0xFFE6EDF3;
    static final int MUTED = 0xFF8B98A9;
    static final int CPU = 0xFF38BDF8;
    static final int GPU = 0xFFA78BFA;
    static final int RAM = 0xFF34D399;
    static final int NET_DOWN = 0xFFFBBF24;
    static final int NET_UP = 0xFFF472B6;
    static final int OK = 0xFF22C55E;
    static final int BAD = 0xFFEF4444;
    static final int WARM = 0xFFF59E0B;

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static TextView text(Context c, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return t;
    }

    /** A rounded card with a small upper-case title. */
    static LinearLayout card(Context c, String title) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(rounded(c, CARD, 14));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        if (title != null) {
            TextView t = text(c, 12, MUTED, true);
            t.setText(title);
            l.addView(t);
        }
        return l;
    }

    static LinearLayout.LayoutParams weight(float w, boolean horizontal, int gapPx) {
        LinearLayout.LayoutParams lp = horizontal
            ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, w)
            : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, w);
        if (horizontal) lp.rightMargin = gapPx; else lp.bottomMargin = gapPx;
        return lp;
    }

    static View spacer(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1f));
        return v;
    }

    /** A horizontal bar: track plus a filled part (0..1). */
    static final class Meter extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value;

        Meter(Context c, int color) {
            super(c);
            track.setColor(TRACK);
            fill.setColor(color);
        }

        void set(double v) {
            float nv = (float) Fmt.clamp01(v);
            if (Math.abs(nv - value) > 0.001f) { value = nv; invalidate(); }
        }

        void setColor(int color) { if (fill.getColor() != color) { fill.setColor(color); invalidate(); } }

        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), resolveSize(dp(getContext(), 8), h));
        }

        @Override protected void onDraw(Canvas canvas) {
            float rad = getHeight() / 2f;
            r.set(0, 0, getWidth(), getHeight());
            canvas.drawRoundRect(r, rad, rad, track);
            if (value > 0) {
                r.set(0, 0, Math.max(getHeight(), getWidth() * value), getHeight());
                canvas.drawRoundRect(r, rad, rad, fill);
            }
        }
    }

    /** A small line chart of the last values (one or two series). Fixed 0..max, or auto-scaled when max <= 0. */
    static final class Spark extends View {
        private static final int N = 60;
        private final float[] a = new float[N], b = new float[N];
        private int count;
        private boolean twoSeries;
        private final double max;
        private final Paint pa = new Paint(Paint.ANTI_ALIAS_FLAG), pb = new Paint(Paint.ANTI_ALIAS_FLAG), fillA = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Spark(Context c, int colorA, int colorB, double max) {
            super(c);
            this.max = max;
            float sw = dp(c, 2);
            pa.setStyle(Paint.Style.STROKE); pa.setStrokeWidth(sw); pa.setColor(colorA); pa.setStrokeJoin(Paint.Join.ROUND);
            pb.setStyle(Paint.Style.STROKE); pb.setStrokeWidth(sw); pb.setColor(colorB); pb.setStrokeJoin(Paint.Join.ROUND);
            fillA.setStyle(Paint.Style.FILL); fillA.setColor((colorA & 0x00FFFFFF) | 0x33000000);
        }

        void push(double va) { push(va, Double.NaN); }

        void push(double va, double vb) {
            System.arraycopy(a, 1, a, 0, N - 1);
            System.arraycopy(b, 1, b, 0, N - 1);
            a[N - 1] = (float) (Double.isNaN(va) ? 0 : va);
            b[N - 1] = (float) (Double.isNaN(vb) ? 0 : vb);
            if (!Double.isNaN(vb)) twoSeries = true;
            if (count < N) count++;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (count < 2) return;
            float top = 0;
            if (max > 0) top = (float) max;
            else for (int i = N - count; i < N; i++) top = Math.max(top, Math.max(a[i], twoSeries ? b[i] : 0));
            if (top <= 0) top = 1;
            float w = getWidth(), h = getHeight(), pad = pa.getStrokeWidth();
            float step = w / (N - 1);
            // filled area under the first series
            path.reset();
            path.moveTo((N - count) * step, h);
            for (int i = N - count; i < N; i++) path.lineTo(i * step, h - pad - (h - 2 * pad) * Math.min(1f, a[i] / top));
            path.lineTo(w, h);
            path.close();
            canvas.drawPath(path, fillA);
            line(canvas, a, top, step, h, pad, pa);
            if (twoSeries) line(canvas, b, top, step, h, pad, pb);
        }

        private void line(Canvas canvas, float[] v, float top, float step, float h, float pad, Paint p) {
            path.reset();
            for (int i = N - count; i < N; i++) {
                float x = i * step, y = h - pad - (h - 2 * pad) * Math.min(1f, v[i] / top);
                if (i == N - count) path.moveTo(x, y); else path.lineTo(x, y);
            }
            canvas.drawPath(path, p);
        }
    }

    /** A round media button with a drawn symbol. */
    static final class MediaButton extends View {
        static final int PREV = 0, PLAY = 1, PAUSE = 2, NEXT = 3;
        private int kind;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path p = new Path();

        MediaButton(Context c, int kind, boolean primary) {
            super(c);
            this.kind = kind;
            bg.setColor(primary ? TEXT : TRACK);
            fg.setColor(primary ? BG : TEXT);
            setClickable(true);
            setContentDescription(kind == PREV ? "Previous" : kind == NEXT ? "Next" : "Play or pause");
        }

        void setKind(int k) { if (k != kind) { kind = k; invalidate(); } }

        @Override protected void onMeasure(int w, int h) {
            int size = dp(getContext(), 56);
            setMeasuredDimension(resolveSize(size, w), resolveSize(size, h));
        }

        @Override public void setPressed(boolean pressed) {
            super.setPressed(pressed);
            setAlpha(pressed ? 0.6f : 1f);
        }

        @Override protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight()), cx = getWidth() / 2f, cy = getHeight() / 2f, u = s / 10f;
            canvas.drawCircle(cx, cy, s / 2f, bg);
            p.reset();
            switch (kind) {
                case PLAY:
                    p.moveTo(cx - 1.5f * u, cy - 2.2f * u); p.lineTo(cx + 2.3f * u, cy); p.lineTo(cx - 1.5f * u, cy + 2.2f * u); p.close();
                    canvas.drawPath(p, fg);
                    break;
                case PAUSE:
                    canvas.drawRect(cx - 1.8f * u, cy - 2f * u, cx - 0.6f * u, cy + 2f * u, fg);
                    canvas.drawRect(cx + 0.6f * u, cy - 2f * u, cx + 1.8f * u, cy + 2f * u, fg);
                    break;
                case NEXT:
                    p.moveTo(cx - 2f * u, cy - 1.8f * u); p.lineTo(cx + 0.8f * u, cy); p.lineTo(cx - 2f * u, cy + 1.8f * u); p.close();
                    canvas.drawPath(p, fg);
                    canvas.drawRect(cx + 0.9f * u, cy - 1.8f * u, cx + 1.8f * u, cy + 1.8f * u, fg);
                    break;
                default: // PREV
                    p.moveTo(cx + 2f * u, cy - 1.8f * u); p.lineTo(cx - 0.8f * u, cy); p.lineTo(cx + 2f * u, cy + 1.8f * u); p.close();
                    canvas.drawPath(p, fg);
                    canvas.drawRect(cx - 1.8f * u, cy - 1.8f * u, cx - 0.9f * u, cy + 1.8f * u, fg);
                    break;
            }
        }
    }

    /** A dot that shows the connection state. */
    static final class Dot extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Dot(Context c) { super(c); p.setColor(MUTED); }

        void setColor(int color) { if (p.getColor() != color) { p.setColor(color); invalidate(); } }

        @Override protected void onMeasure(int w, int h) {
            int s = dp(getContext(), 10);
            setMeasuredDimension(s, s);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) / 2f, p);
        }
    }

    static LinearLayout row(Context c, int gravity) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(gravity == 0 ? Gravity.CENTER_VERTICAL : gravity);
        return l;
    }

    static int alpha(int color, float a) { return Color.argb(Math.round(255 * a), Color.red(color), Color.green(color), Color.blue(color)); }
}
