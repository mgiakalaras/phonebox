package net.oxog.phonebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

/** Views for the Weather and Gaming dashboards: the 10-day list, the Moon, Discord members and small buttons. */
final class ExtraViews {
    private ExtraViews() {}

    private static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v * Views.SCALE, c.getResources().getDisplayMetrics());
    }

    /**
     * The 10-day forecast: day, picture, chance of rain, and the day's low–high drawn as a bar on the scale of the
     * whole ten days (so warm and cold days stand out).
     */
    static final class Forecast extends View {
        private final Paint day = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG),
            rain = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG), track = new Paint(Paint.ANTI_ALIAS_FLAG),
            bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final WeatherIcon.Painter icon;
        private List<Weather.Day> days;

        Forecast(Context c) {
            super(c);
            Theme t = Views.T;
            day.setTextSize(sp(c, 14)); day.setColor(t.text); day.setTypeface(Views.face(Views.boldOk(14, true)));
            small.setTextSize(sp(c, 12)); small.setColor(t.muted); small.setTypeface(Views.face(false));
            rain.setTextSize(sp(c, 12)); rain.setColor(t.cpu); rain.setTypeface(Views.face(false)); rain.setTextAlign(Paint.Align.RIGHT);
            num.setTextSize(sp(c, 14)); num.setColor(t.text); num.setTypeface(Views.face(false)); num.setTextAlign(Paint.Align.RIGHT);
            track.setColor(t.track);
            icon = new WeatherIcon.Painter(t);
        }

        void set(List<Weather.Day> d) { days = d; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (days == null || days.isEmpty()) {
                c.drawText("Loading the forecast…", 0, small.getTextSize() * 1.4f, small);
                return;
            }
            Theme t = Views.T;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (Weather.Day d : days) {
                if (d.min != null) lo = Math.min(lo, d.min);
                if (d.max != null) hi = Math.max(hi, d.max);
            }
            if (hi <= lo) hi = lo + 1;
            int n = days.size();
            float w = getWidth(), rowH = getHeight() / (float) n, gap = Views.dp(getContext(), 8);
            float dayW = day.measureText("Wed 30") + gap * 2;
            float iconS = Math.min(rowH * 0.8f, Views.dp(getContext(), 30));
            float rainW = rain.measureText("100%") + gap;
            float numW = num.measureText("-10°") + gap;
            float barX0 = dayW + iconS + gap + rainW + gap + numW, barX1 = w - numW;
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            SimpleDateFormat out = new SimpleDateFormat("EEE d", Locale.getDefault());
            for (int i = 0; i < n; i++) {
                Weather.Day d = days.get(i);
                float top = i * rowH, cy = top + rowH / 2f, base = cy + day.getTextSize() / 3f;
                String label;
                if (i == 0) label = "Today";
                else {
                    try { label = out.format(in.parse(d.date)); } catch (Exception e) { label = d.date; }
                    if (label.length() > 0) label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
                }
                c.drawText(label, 0, base, day);
                icon.draw(c, Weather.kind(d.code), true, dayW, cy - iconS / 2f, iconS);
                if (d.rain != null && d.rain > 0) c.drawText(d.rain + "%", dayW + iconS + gap + rainW, base, rain);
                if (d.min != null) c.drawText(Math.round(d.min) + "°", barX0 - gap / 2f, base, num);
                if (d.max != null) c.drawText(Math.round(d.max) + "°", w, base, num);
                float bh = Views.dp(getContext(), 6), rad = Math.min(bh / 2f, Views.dp(getContext(), t.radiusDp) / 2f);
                r.set(barX0, cy - bh / 2f, barX1, cy + bh / 2f);
                c.drawRoundRect(r, rad, rad, track);
                if (d.min != null && d.max != null) {
                    float a = barX0 + (float) ((d.min - lo) / (hi - lo)) * (barX1 - barX0);
                    float b = barX0 + (float) ((d.max - lo) / (hi - lo)) * (barX1 - barX0);
                    bar.setShader(new android.graphics.LinearGradient(barX0, 0, barX1, 0, t.cpu, t.down, android.graphics.Shader.TileMode.CLAMP));
                    r.set(a, cy - bh / 2f, Math.max(a + bh, b), cy + bh / 2f);
                    c.drawRoundRect(r, rad, rad, bar);
                }
                if (i < n - 1) {
                    track.setAlpha(90);
                    c.drawLine(0, top + rowH, w, top + rowH, track);
                    track.setAlpha(255);
                }
            }
        }
    }

    /** The Moon as it looks tonight (northern hemisphere: lit on the right while waxing). */
    static final class MoonView extends View {
        private final Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG), lit = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path half = new Path(), ell = new Path(), shape = new Path();
        private final RectF r = new RectF();
        private final int sizeDp;
        private double fraction;

        MoonView(Context c, int sizeDp) {
            super(c);
            this.sizeDp = sizeDp;
            Theme t = Views.T;
            dark.setColor(Views.alpha(t.text, 0.10f));
            lit.setColor(t.dark ? 0xFFF1EAD0 : 0xFFB8AE8E);
            glow.setColor(Views.alpha(t.text, 0.06f));
        }

        void set(double f) { fraction = f; invalidate(); }

        @Override protected void onMeasure(int w, int h) {
            int s = Views.dp(getContext(), sizeDp);
            setMeasuredDimension(resolveSize(s, w), resolveSize(s, h));
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, rad = Math.min(getWidth(), getHeight()) / 2f * 0.86f;
            c.drawCircle(cx, cy, rad / 0.86f, glow);
            c.drawCircle(cx, cy, rad, dark);
            double f = fraction;
            boolean waxing = f < 0.5;
            double k = Math.cos(2 * Math.PI * f); // 1 at new moon, -1 at full
            // the lit half (right while waxing, left while waning)
            half.reset();
            r.set(cx - rad, cy - rad, cx + rad, cy + rad);
            half.addCircle(cx, cy, rad, Path.Direction.CW);
            Path side = new Path();
            if (waxing) side.addRect(cx, cy - rad, cx + rad, cy + rad, Path.Direction.CW);
            else side.addRect(cx - rad, cy - rad, cx, cy + rad, Path.Direction.CW);
            half.op(side, Path.Op.INTERSECT);
            // the terminator: an ellipse as wide as |cos| of the phase angle
            ell.reset();
            float ew = (float) (rad * Math.abs(k));
            r.set(cx - ew, cy - rad, cx + ew, cy + rad);
            ell.addOval(r, Path.Direction.CW);
            shape.set(half);
            // crescent: the half minus the ellipse; gibbous: the half plus the ellipse
            shape.op(ell, k > 0 ? Path.Op.DIFFERENCE : Path.Op.UNION);
            c.drawPath(shape, lit);
        }
    }

    /** A small rounded button with text, in the theme's colours; "on" fills it. */
    static TextView chip(Context ctx, String text, boolean on) {
        Theme t = Views.T;
        TextView b = Views.text(ctx, 13, on ? t.buttonText : t.text, false);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        int ph = Views.dp(ctx, 12), pv = Views.dp(ctx, 8);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(Views.rounded(ctx, on ? t.button : t.track, Math.min(t.radiusDp, 10)));
        b.setClickable(true);
        return b;
    }

    /** People in the Discord voice channel, with muted / deafened marks. */
    static final class Members extends View {
        private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private JSONArray members;

        Members(Context c) {
            super(c);
            Theme t = Views.T;
            name.setTextSize(sp(c, 13)); name.setColor(t.text); name.setTypeface(Views.face(false));
            mark.setTextSize(sp(c, 12)); mark.setColor(t.bad); mark.setTypeface(Views.face(false)); mark.setTextAlign(Paint.Align.RIGHT);
            dot.setColor(t.ok);
        }

        void set(JSONArray m) { members = m; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (members == null || members.length() == 0) return;
            float w = getWidth(), rowH = name.getTextSize() * 1.7f, r = Views.dp(getContext(), 4), y = 0;
            for (int i = 0; i < members.length(); i++) {
                JSONObject m = members.optJSONObject(i);
                if (m == null) continue;
                if (y + rowH > getHeight()) {
                    c.drawText("+" + (members.length() - i) + " more", 0, y + rowH * 0.7f, name);
                    return;
                }
                float base = y + rowH * 0.68f;
                boolean muted = m.optBoolean("muted", false), deaf = m.optBoolean("deafened", false);
                dot.setColor(deaf || muted ? Views.T.muted : Views.T.ok);
                c.drawCircle(r, base - name.getTextSize() * 0.35f, r, dot);
                String state = deaf ? "deafened" : muted ? "muted" : "";
                if (state.length() > 0) c.drawText(state, w, base, mark);
                String n = m.optString("name", "?");
                float max = w - r * 4 - mark.measureText(state) - r * 2;
                if (name.measureText(n) > max) n = n.substring(0, Math.max(1, name.breakText(n, true, max - name.measureText("…"), null))) + "…";
                c.drawText(n, r * 4, base, name);
                y += rowH;
            }
        }
    }
}
