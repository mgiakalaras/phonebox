package net.oxog.phonebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * Drawing helpers and custom views (no image assets: everything is drawn, so it is sharp at any density and the
 * themes are only colours). Views take the current theme's colours when they are made; a theme change rebuilds them.
 */
final class Views {
    private Views() {}

    static Theme T = Theme.ALL[0];

    /** The size setting (Small / Normal / Large): scales every size on the panel. */
    static float SCALE = 0.88f;

    // the current theme's colours, for code that only needs a colour
    static int BG, CARD, TRACK, TEXT, MUTED, BAD;

    static { use(Theme.ALL[0]); }

    static void use(Theme t) {
        T = t;
        BG = t.bg; CARD = t.card; TRACK = t.track; TEXT = t.text; MUTED = t.muted; BAD = t.bad;
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v * SCALE, c.getResources().getDisplayMetrics()));
    }

    /** Unscaled dp, for things that must not shrink (touch targets in the pairing screen). */
    static int dpRaw(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static Typeface face(boolean bold) {
        return Typeface.create(T.mono ? "monospace" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    /**
     * Old Android has no bold monospace font and fakes it, which smears small text; monospace themes use bold only
     * for large text.
     */
    static boolean boldOk(float sp, boolean bold) { return bold && (!T.mono || sp * SCALE >= 20); }

    static TextView text(Context c, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        bold = boldOk(sp, bold);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * SCALE);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setTypeface(face(bold));
        return t;
    }

    /** A card label in the theme's style: "CPU", "// CPU", "> CPU"… */
    static String label(String s) { return T.labelPrefix + s.toUpperCase(Locale.US); }

    /** A card in the theme's shape, with an optional title. */
    static LinearLayout card(Context c, String title) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(new CardDrawable(c, T));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        if (title != null) {
            TextView t = text(c, 12, T.title, true);
            t.setText(label(title));
            l.addView(t);
        }
        return l;
    }

    static LinearLayout row(Context c, int gravity) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(gravity == 0 ? Gravity.CENTER_VERTICAL : gravity);
        return l;
    }

    static int alpha(int color, float a) { return Color.argb(Math.round(255 * a), Color.red(color), Color.green(color), Color.blue(color)); }

    /** The card background: rounded, square with HUD corner brackets (Tech), or with cut corners (Cyberpunk). */
    static final class CardDrawable extends Drawable {
        private final Theme t;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path p = new Path();
        private final float radius, bw, bracket;

        CardDrawable(Context c, Theme theme) {
            t = theme;
            fill.setColor((t.card & 0x00FFFFFF) | (t.cardAlpha << 24));
            radius = dp(c, t.radiusDp);
            bw = t.borderDp > 0 ? Math.max(1, dp(c, t.borderDp)) : 0;
            bracket = dp(c, 16);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(bw);
            stroke.setColor(t.border);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float h = bw / 2f;
            r.set(b.left + h, b.top + h, b.right - h, b.bottom - h);
            if (t.style == Theme.CHAMFER) {
                float k = radius;
                p.reset();
                p.moveTo(r.left, r.top);
                p.lineTo(r.right - k, r.top);
                p.lineTo(r.right, r.top + k);
                p.lineTo(r.right, r.bottom);
                p.lineTo(r.left + k, r.bottom);
                p.lineTo(r.left, r.bottom - k);
                p.close();
                canvas.drawPath(p, fill);
                if (bw > 0) {
                    stroke.setAlpha(110);
                    canvas.drawPath(p, stroke);
                    // a bright accent along the top edge and the cut corner
                    stroke.setAlpha(255);
                    p.reset();
                    p.moveTo(r.left, r.top);
                    p.lineTo(r.right - k, r.top);
                    p.lineTo(r.right, r.top + k);
                    canvas.drawPath(p, stroke);
                }
            } else if (t.style == Theme.BRACKETS) {
                canvas.drawRoundRect(r, radius, radius, fill);
                if (bw > 0) {
                    stroke.setAlpha(55);
                    canvas.drawRoundRect(r, radius, radius, stroke);
                    stroke.setAlpha(255);
                    float k = Math.min(bracket, Math.min(r.width(), r.height()) / 3f);
                    p.reset();
                    p.moveTo(r.left, r.top + k); p.lineTo(r.left, r.top); p.lineTo(r.left + k, r.top);
                    p.moveTo(r.right - k, r.top); p.lineTo(r.right, r.top); p.lineTo(r.right, r.top + k);
                    p.moveTo(r.right, r.bottom - k); p.lineTo(r.right, r.bottom); p.lineTo(r.right - k, r.bottom);
                    p.moveTo(r.left + k, r.bottom); p.lineTo(r.left, r.bottom); p.lineTo(r.left, r.bottom - k);
                    canvas.drawPath(p, stroke);
                }
            } else {
                canvas.drawRoundRect(r, radius, radius, fill);
                if (bw > 0) canvas.drawRoundRect(r, radius, radius, stroke);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A horizontal bar: track plus a filled part (0..1). */
    static final class Meter extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value;

        Meter(Context c, int color) {
            super(c);
            track.setColor(T.track);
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
            float rad = Math.min(getHeight() / 2f, dp(getContext(), T.radiusDp) / 2f);
            r.set(0, 0, getWidth(), getHeight());
            canvas.drawRoundRect(r, rad, rad, track);
            if (value > 0) {
                r.set(0, 0, Math.max(getHeight(), getWidth() * value), getHeight());
                canvas.drawRoundRect(r, rad, rad, fill);
            }
        }
    }

    /** A line chart of a {@link History} (kept by the activity, so it survives rotation and dashboard changes). */
    static final class Spark extends View {
        private final History h;
        private final double max, floor;
        private final Paint pa = new Paint(Paint.ANTI_ALIAS_FLAG), pb = new Paint(Paint.ANTI_ALIAS_FLAG), fillA = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        /** max > 0: fixed scale 0..max. max <= 0: scales to the data, but never below floor. */
        Spark(Context c, History history, int colorA, int colorB, double max, double floor) {
            super(c);
            h = history;
            this.max = max;
            this.floor = floor;
            float sw = dp(c, 2);
            pa.setStyle(Paint.Style.STROKE); pa.setStrokeWidth(sw); pa.setColor(colorA); pa.setStrokeJoin(Paint.Join.ROUND);
            pb.setStyle(Paint.Style.STROKE); pb.setStrokeWidth(sw); pb.setColor(colorB); pb.setStrokeJoin(Paint.Join.ROUND);
            fillA.setStyle(Paint.Style.FILL); fillA.setColor((colorA & 0x00FFFFFF) | 0x30000000);
        }

        @Override protected void onDraw(Canvas canvas) {
            int count = h.count();
            if (count < 2) return;
            float top = max > 0 ? (float) max : (float) Math.max(floor, h.max());
            if (top <= 0) top = 1;
            float w = getWidth(), ht = getHeight(), pad = pa.getStrokeWidth();
            int n = History.N;
            float step = w / (n - 1);
            int first = n - count;
            path.reset();
            path.moveTo(first * step, ht);
            for (int i = first; i < n; i++) path.lineTo(i * step, y(h.a(i), top, ht, pad));
            path.lineTo(w, ht);
            path.close();
            canvas.drawPath(path, fillA);
            path.reset();
            for (int i = first; i < n; i++) {
                float x = i * step, y = y(h.a(i), top, ht, pad);
                if (i == first) path.moveTo(x, y); else path.lineTo(x, y);
            }
            canvas.drawPath(path, pa);
            if (h.two()) {
                path.reset();
                for (int i = first; i < n; i++) {
                    float x = i * step, y = y(h.b(i), top, ht, pad);
                    if (i == first) path.moveTo(x, y); else path.lineTo(x, y);
                }
                canvas.drawPath(path, pb);
            }
        }

        private static float y(float v, float top, float ht, float pad) { return ht - pad - (ht - 2 * pad) * Math.min(1f, v / top); }
    }

    /** Rows of "C:  ▬▬▬▬▬▭▭  48%": the computer's disks, in one view. */
    static final class DiskBars extends View {
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG), pct = new Paint(Paint.ANTI_ALIAS_FLAG),
            track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private String[] names = new String[0];
        private float[] used = new float[0];
        private String[] extra = new String[0];
        private final int maxRows;
        private final float rowH, barH;

        DiskBars(Context c, float textSp, int maxRows) {
            super(c);
            this.maxRows = maxRows;
            float px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSp * SCALE, c.getResources().getDisplayMetrics());
            label.setTextSize(px); label.setColor(T.text); label.setTypeface(face(boldOk(textSp, true)));
            pct.setTextSize(px); pct.setColor(T.muted); pct.setTypeface(face(false)); pct.setTextAlign(Paint.Align.RIGHT);
            track.setColor(T.track);
            fill.setColor(T.ram);
            rowH = px * 1.9f;
            barH = Math.max(dp(c, 5), px * 0.45f);
        }

        void set(String[] n, float[] u, String[] details) {
            boolean grow = n.length != names.length;
            names = n; used = u; extra = details;
            if (grow) requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            int rows = Math.max(1, Math.min(maxRows, names.length));
            setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), resolveSize(Math.round(rows * rowH), h));
        }

        @Override protected void onDraw(Canvas canvas) {
            int rows = Math.min(names.length, Math.max(1, (int) (getHeight() / rowH)));
            rows = Math.min(rows, maxRows);
            float w = getWidth();
            float labelW = label.measureText("WW:") + dp(getContext(), 6);
            boolean details = extra.length > 0 && extra[0] != null;
            float pctW = pct.measureText(details ? "100%  0000 GB free" : "100%") + dp(getContext(), 8);
            for (int i = 0; i < rows; i++) {
                float cy = i * rowH + rowH / 2f;
                float base = cy + label.getTextSize() / 3f;
                canvas.drawText(names[i], 0, base, label);
                String right = Math.round(used[i] * 100) + "%";
                if (i < extra.length && extra[i] != null) right = right + "  " + extra[i];
                canvas.drawText(right, w, base, pct);
                float x0 = labelW, x1 = Math.max(x0 + 10, w - pctW);
                float rad = Math.min(barH / 2f, dp(getContext(), T.radiusDp) / 2f);
                r.set(x0, cy - barH / 2f, x1, cy + barH / 2f);
                canvas.drawRoundRect(r, rad, rad, track);
                fill.setColor(used[i] >= 0.9f ? T.bad : used[i] >= 0.75f ? T.warm : T.ram);
                r.set(x0, cy - barH / 2f, x0 + Math.max(barH, (x1 - x0) * used[i]), cy + barH / 2f);
                canvas.drawRoundRect(r, rad, rad, fill);
            }
        }
    }

    /** A media button with a drawn symbol, shaped like the theme (round, square or cut-corner). */
    static final class MediaButton extends View {
        static final int PREV = 0, PLAY = 1, PAUSE = 2, NEXT = 3;
        private int kind;
        private final int sizeDp;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path p = new Path();

        MediaButton(Context c, int kind, boolean primary, int sizeDp) {
            super(c);
            this.kind = kind;
            this.sizeDp = sizeDp;
            bg.setColor(primary ? T.button : T.track);
            fg.setColor(primary ? T.buttonText : T.text);
            setClickable(true);
            setContentDescription(kind == PREV ? "Previous" : kind == NEXT ? "Next" : "Play or pause");
        }

        void setKind(int k) { if (k != kind) { kind = k; invalidate(); } }

        @Override protected void onMeasure(int w, int h) {
            int size = dp(getContext(), sizeDp);
            setMeasuredDimension(resolveSize(size, w), resolveSize(size, h));
        }

        @Override public void setPressed(boolean pressed) {
            super.setPressed(pressed);
            setAlpha(pressed ? 0.6f : 1f);
        }

        @Override protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight()), cx = getWidth() / 2f, cy = getHeight() / 2f, u = s / 10f;
            if (T.style == Theme.CHAMFER) {
                float k = s * 0.22f, l = cx - s / 2f, t = cy - s / 2f;
                p.reset();
                p.moveTo(l, t); p.lineTo(l + s - k, t); p.lineTo(l + s, t + k); p.lineTo(l + s, t + s); p.lineTo(l + k, t + s); p.lineTo(l, t + s - k); p.close();
                canvas.drawPath(p, bg);
            } else if (T.radiusDp <= 3) {
                canvas.drawRect(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f, bg);
            } else {
                canvas.drawCircle(cx, cy, s / 2f, bg);
            }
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

        Dot(Context c) { super(c); p.setColor(T.muted); }

        void setColor(int color) { if (p.getColor() != color) { p.setColor(color); invalidate(); } }

        @Override protected void onMeasure(int w, int h) {
            int s = dp(getContext(), 10);
            setMeasuredDimension(s, s);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (T.radiusDp <= 3) canvas.drawRect(0, 0, getWidth(), getHeight(), p);
            else canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) / 2f, p);
        }
    }
}
