package net.oxog.phonebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** The AI dashboard's lists (usage limits, coding sessions) and the settings button, each drawn in one view. */
final class AiViews {
    private AiViews() {}

    private static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v * Views.SCALE, c.getResources().getDisplayMetrics());
    }

    /** Draws text cut to fit maxW with "…". */
    private static void fit(Canvas c, String s, float x, float y, float maxW, Paint p) {
        if (maxW <= 0 || s == null) return;
        if (p.measureText(s) <= maxW) { c.drawText(s, x, y, p); return; }
        int n = p.breakText(s, true, maxW - p.measureText("…"), null);
        c.drawText(s.substring(0, Math.max(0, n)) + "…", x, y, p);
    }

    /** Usage limits per subscription: "Claude · Max" then a bar per limit (5-hour, weekly…) with when it resets. */
    static final class Limits extends View {
        private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG),
            right = new Paint(Paint.ANTI_ALIAS_FLAG), track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private JSONArray providers;
        private String message = "Loading…";

        Limits(Context c) {
            super(c);
            Theme t = Views.T;
            head.setTextSize(sp(c, 15)); head.setColor(t.text); head.setTypeface(Views.face(Views.boldOk(15, true)));
            label.setTextSize(sp(c, 13)); label.setColor(t.text); label.setTypeface(Views.face(false));
            right.setTextSize(sp(c, 12)); right.setColor(t.muted); right.setTypeface(Views.face(false)); right.setTextAlign(Paint.Align.RIGHT);
            track.setColor(t.track);
            mark.setColor(t.text);
            mark.setStrokeWidth(Math.max(2, Views.dp(c, 2)));
        }

        void set(JSONArray p, String msg) { providers = p; message = msg; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            Theme t = Views.T;
            float w = getWidth(), y = 0, gap = Views.dp(getContext(), 6), barH = Views.dp(getContext(), 7);
            long now = System.currentTimeMillis();
            if (providers == null || providers.length() == 0) {
                c.drawText(message, 0, label.getTextSize() * 1.2f, label);
                return;
            }
            float rad = Math.min(barH / 2f, Views.dp(getContext(), t.radiusDp) / 2f);
            for (int i = 0; i < providers.length(); i++) {
                JSONObject p = providers.optJSONObject(i);
                if (p == null) continue;
                String plan = p.optString("plan", "");
                y += head.getTextSize() * 1.15f;
                if (y > getHeight()) return;
                fit(c, p.optString("name", "?") + (plan.length() > 0 ? " · " + plan : ""), 0, y, w, head);
                y += gap;
                String err = p.isNull("error") ? "" : p.optString("error", "");
                JSONArray limits = p.optJSONArray("limits");
                if (err.length() > 0 && (limits == null || limits.length() == 0)) {
                    y += label.getTextSize() * 1.2f;
                    right.setTextAlign(Paint.Align.LEFT);
                    fit(c, err, 0, y, w, right);
                    right.setTextAlign(Paint.Align.RIGHT);
                    y += gap * 2;
                    continue;
                }
                if (limits == null) continue;
                for (int k = 0; k < limits.length(); k++) {
                    JSONObject l = limits.optJSONObject(k);
                    if (l == null) continue;
                    double pct = l.optDouble("percent", 0);
                    y += label.getTextSize() * 1.25f;
                    if (y + barH > getHeight()) return;
                    String when = "";
                    long resets = l.optLong("resetsAt", 0);
                    if (resets > 0) when = "resets " + Fmt.until(resets, now);
                    else if (!l.isNull("resetDescription")) when = l.optString("resetDescription", "");
                    String rt = Math.round(pct) + "%" + (when.length() > 0 ? "  ·  " + when : "");
                    c.drawText(rt, w, y, right);
                    fit(c, l.optString("label", ""), 0, y, w - right.measureText(rt) - gap * 2, label);
                    y += gap;
                    r.set(0, y, w, y + barH);
                    c.drawRoundRect(r, rad, rad, track);
                    String sev = l.optString("severity", "normal");
                    fill.setColor("critical".equals(sev) || pct >= 90 ? t.bad : "warning".equals(sev) || pct >= 75 ? t.warm : t.cpu);
                    r.set(0, y, (float) Math.max(barH, w * Fmt.clamp01(pct / 100)), y + barH);
                    c.drawRoundRect(r, rad, rad, fill);
                    if (!l.isNull("expectedPercent")) {
                        // where usage would be at an even pace: past it means the limit runs out early
                        float x = (float) (w * Fmt.clamp01(l.optDouble("expectedPercent", 0) / 100));
                        c.drawLine(x, y - gap * 0.6f, x, y + barH + gap * 0.6f, mark);
                    }
                    y += barH + gap;
                }
                y += gap * 2;
            }
        }
    }

    /** Coding sessions (Claude Code, Codex…): status, name, tool · model · project, and how full the context is. */
    static final class Sessions extends View {
        private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG), meta = new Paint(Paint.ANTI_ALIAS_FLAG),
            right = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG), track = new Paint(Paint.ANTI_ALIAS_FLAG),
            fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final List<JSONObject> list = new ArrayList<JSONObject>();
        private String message = "Waiting for the computer…";

        Sessions(Context c) {
            super(c);
            Theme t = Views.T;
            name.setTextSize(sp(c, 14)); name.setColor(t.text); name.setTypeface(Views.face(Views.boldOk(14, true)));
            meta.setTextSize(sp(c, 12)); meta.setColor(t.muted); meta.setTypeface(Views.face(false));
            right.setTextSize(sp(c, 12)); right.setTypeface(Views.face(false)); right.setTextAlign(Paint.Align.RIGHT);
            track.setColor(t.track);
            fill.setColor(t.gpu);
        }

        static boolean waiting(JSONObject s) {
            return (!s.isNull("waitingFor") && s.optString("waitingFor", "").length() > 0) || s.optString("status", "").contains("wait");
        }

        static boolean busy(JSONObject s) {
            String st = s.optString("status", "");
            return st.equals("busy") || st.equals("working") || st.equals("running");
        }

        /** Busy and waiting first, then the most recent. */
        void set(JSONArray a, String msg) {
            list.clear();
            message = msg;
            if (a != null) for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) list.add(a.optJSONObject(i));
            Collections.sort(list, new Comparator<JSONObject>() {
                @Override public int compare(JSONObject x, JSONObject y) {
                    int rx = waiting(x) ? 0 : busy(x) ? 1 : 2, ry = waiting(y) ? 0 : busy(y) ? 1 : 2;
                    if (rx != ry) return rx - ry;
                    long sx = x.optLong("since", 0), sy = y.optLong("since", 0);
                    return sx == sy ? 0 : sx > sy ? -1 : 1;
                }
            });
            invalidate();
        }

        int count() { return list.size(); }

        int busyCount() {
            int n = 0;
            for (JSONObject s : list) if (busy(s) || waiting(s)) n++;
            return n;
        }

        @Override protected void onDraw(Canvas c) {
            Theme t = Views.T;
            float w = getWidth(), y = 0, gap = Views.dp(getContext(), 5), dotR = Views.dp(getContext(), 5), indent = dotR * 2 + gap * 2;
            float barH = Views.dp(getContext(), 4);
            long now = System.currentTimeMillis();
            if (list.isEmpty()) {
                c.drawText(message, 0, meta.getTextSize() * 1.4f, meta);
                return;
            }
            for (JSONObject s : list) {
                float rowH = name.getTextSize() * 1.2f + meta.getTextSize() * 1.3f + barH + gap * 3;
                if (y + rowH > getHeight()) {
                    int more = list.size() - list.indexOf(s);
                    c.drawText("+" + more + " more", 0, y + meta.getTextSize() * 1.2f, meta);
                    return;
                }
                boolean wait = waiting(s), run = busy(s);
                String state;
                int color;
                if (wait) {
                    String wf = s.optString("waitingFor", "");
                    state = wf.length() > 0 && !"null".equals(wf) ? "waiting: " + wf : "waiting";
                    color = t.warm;
                } else if (run) {
                    state = "working " + Fmt.ago(s.optLong("turnStartedAt", s.optLong("since", now)), now).replace("now", "<1 m");
                    color = t.ok;
                } else {
                    String outcome = s.isNull("outcome") ? "" : s.optString("outcome", "");
                    state = (outcome.length() > 0 ? outcome : "idle") + " · " + Fmt.ago(s.optLong("since", now), now);
                    color = t.muted;
                }
                y += name.getTextSize() * 1.1f;
                dot.setColor(color);
                c.drawCircle(dotR, y - name.getTextSize() * 0.35f, dotR, dot);
                right.setColor(color);
                c.drawText(state, w, y, right);
                String title = s.optString("name", "");
                if (title.length() == 0 || "null".equals(title)) title = s.optString("project", s.optString("tool", "session"));
                fit(c, title, indent, y, w - indent - right.measureText(state) - gap * 2, name);

                y += meta.getTextSize() * 1.35f;
                StringBuilder m = new StringBuilder(s.optString("tool", ""));
                String model = s.isNull("model") ? "" : s.optString("model", "");
                if (model.length() > 0) m.append(" · ").append(model);
                String project = s.optString("project", "");
                if (project.length() > 0 && !project.equals(title)) m.append(" · ").append(project);
                long tokens = s.optLong("totalTokens", 0);
                if (tokens > 0) m.append(" · ").append(Fmt.tokens(tokens)).append(" tok");
                fit(c, m.toString(), indent, y, w - indent, meta);

                long ctx = s.optLong("contextWindow", 0), used = s.optLong("lastInputTokens", 0);
                y += gap;
                if (ctx > 0 && used > 0) {
                    double k = Fmt.clamp01((double) used / ctx);
                    r.set(indent, y, w, y + barH);
                    c.drawRoundRect(r, barH / 2, barH / 2, track);
                    fill.setColor(k >= 0.9 ? t.bad : k >= 0.75 ? t.warm : t.gpu);
                    r.set(indent, y, indent + (float) Math.max(barH, (w - indent) * k), y + barH);
                    c.drawRoundRect(r, barH / 2, barH / 2, fill);
                }
                y += barH + gap * 2;
            }
        }
    }

    /** A gear: opens the settings menu. */
    static final class Gear extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), hole = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path(), cut = new android.graphics.Path();

        Gear(Context c) {
            super(c);
            p.setColor(Views.T.muted);
            setClickable(true);
            setContentDescription("Settings");
            int pad = Views.dp(c, 6);
            setPadding(pad, pad, pad, pad);
        }

        @Override protected void onMeasure(int w, int h) {
            int s = Views.dp(getContext(), 34);
            setMeasuredDimension(s, s);
        }

        @Override public void setPressed(boolean pressed) {
            super.setPressed(pressed);
            setAlpha(pressed ? 0.5f : 1f);
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, outer = (getWidth() - getPaddingLeft() - getPaddingRight()) / 2f;
            float body = outer * 0.72f, tooth = outer * 0.26f;
            path.reset();
            path.addCircle(cx, cy, body, android.graphics.Path.Direction.CW);
            for (int i = 0; i < 8; i++) {
                c.save();
                c.rotate(i * 45, cx, cy);
                c.drawRect(cx - tooth / 2f, cy - outer, cx + tooth / 2f, cy - body + 1, p);
                c.restore();
            }
            cut.reset();
            cut.addCircle(cx, cy, outer * 0.32f, android.graphics.Path.Direction.CW);
            path.op(cut, android.graphics.Path.Op.DIFFERENCE);
            c.drawPath(path, p);
        }
    }

    static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.US); }
}
