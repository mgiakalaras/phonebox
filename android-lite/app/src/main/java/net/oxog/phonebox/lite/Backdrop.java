package net.oxog.phonebox.lite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.Random;

/**
 * The picture behind the cards, drawn in code for each theme: no image files, nothing animated, so it costs a few
 * draw calls and no memory. Shaders and positions are made once per size; the stars use a fixed seed so they stay put.
 */
final class Backdrop extends Drawable {
    static final int NONE = 0, GLOW = 1, STARS = 2, GRID = 3, SYNTH = 4, SCANLINES = 5, SOFT = 6;

    private final Theme t;
    private final float u; // 1 dp in pixels
    private final Paint base = new Paint(), glowA = new Paint(Paint.ANTI_ALIAS_FLAG), glowB = new Paint(Paint.ANTI_ALIAS_FLAG),
        line = new Paint(Paint.ANTI_ALIAS_FLAG), line2 = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
        vignette = new Paint();
    private int w = -1, h = -1;
    private float[] stars; // x, y, r, alpha
    private float[] floorY; // horizontal lines of the synthwave floor

    Backdrop(Context c, Theme theme) {
        t = theme;
        u = c.getResources().getDisplayMetrics().density;
    }

    private static int a(int color, int alpha) { return (color & 0x00FFFFFF) | (alpha << 24); }

    private void prepare(int width, int height) {
        w = width;
        h = height;
        float big = Math.max(w, h);
        base.setShader(null);
        base.setColor(t.bg);
        glowA.setShader(null);
        glowB.setShader(null);
        vignette.setShader(null);
        switch (t.backdrop) {
            case GLOW:
                base.setShader(new LinearGradient(0, 0, 0, h, lighten(t.bg, 0.06f), t.bg, Shader.TileMode.CLAMP));
                glowA.setShader(new RadialGradient(w * 0.12f, h * 0.05f, big * 0.55f, a(t.cpu, 0x26), a(t.cpu, 0), Shader.TileMode.CLAMP));
                glowB.setShader(new RadialGradient(w * 0.92f, h * 0.95f, big * 0.5f, a(t.gpu, 0x22), a(t.gpu, 0), Shader.TileMode.CLAMP));
                break;
            case SOFT:
                base.setShader(new LinearGradient(0, 0, w, h, t.bg, lighten(t.bg, -0.05f), Shader.TileMode.CLAMP));
                glowA.setShader(new RadialGradient(w * 0.1f, h * 0.1f, big * 0.5f, a(t.cpu, 0x1C), a(t.cpu, 0), Shader.TileMode.CLAMP));
                glowB.setShader(new RadialGradient(w * 0.9f, h * 0.9f, big * 0.5f, a(t.gpu, 0x18), a(t.gpu, 0), Shader.TileMode.CLAMP));
                break;
            case STARS: {
                base.setShader(new LinearGradient(0, 0, 0, h, lighten(t.bg, 0.04f), t.bg, Shader.TileMode.CLAMP));
                glowA.setShader(new RadialGradient(w * 0.78f, h * 0.22f, big * 0.45f, a(t.gpu, 0x40), a(t.gpu, 0), Shader.TileMode.CLAMP));
                glowB.setShader(new RadialGradient(w * 0.2f, h * 0.85f, big * 0.42f, a(t.cpu, 0x2A), a(t.cpu, 0), Shader.TileMode.CLAMP));
                Random r = new Random(7);
                int n = (int) Math.min(220, w * h / (u * u * 900));
                stars = new float[n * 4];
                for (int i = 0; i < n; i++) {
                    stars[i * 4] = r.nextFloat() * w;
                    stars[i * 4 + 1] = r.nextFloat() * h;
                    float k = r.nextFloat();
                    stars[i * 4 + 2] = (k > 0.94f ? 1.6f : k > 0.7f ? 1.0f : 0.6f) * u;
                    stars[i * 4 + 3] = 60 + r.nextInt(170);
                }
                dot.setColor(0xFFFFFFFF);
                break;
            }
            case GRID:
                base.setShader(new LinearGradient(0, 0, 0, h, lighten(t.bg, 0.03f), t.bg, Shader.TileMode.CLAMP));
                glowA.setShader(new RadialGradient(w * 0.5f, h * 0.45f, big * 0.6f, a(t.cpu, 0x1A), a(t.cpu, 0), Shader.TileMode.CLAMP));
                line.setColor(a(t.cpu, 0x16));
                line.setStrokeWidth(Math.max(1, u * 0.7f));
                line2.setColor(a(t.cpu, 0x30));
                line2.setStrokeWidth(Math.max(1, u));
                dot.setColor(a(t.cpu, 0x80));
                vignette.setShader(new RadialGradient(w / 2f, h / 2f, big * 0.75f, 0x00000000, 0x99000000, Shader.TileMode.CLAMP));
                break;
            case SYNTH: {
                float horizon = h * 0.58f;
                base.setShader(new LinearGradient(0, 0, 0, h, new int[] { t.bg, 0xFF1E0A2E, 0xFF3A0B3F, 0xFF120818 },
                    new float[] { 0f, horizon / h * 0.8f, horizon / h, 1f }, Shader.TileMode.CLAMP));
                // the sun on the horizon
                glowA.setShader(new LinearGradient(0, horizon - h * 0.3f, 0, horizon, a(t.cpu, 0x90), a(t.gpu, 0x90), Shader.TileMode.CLAMP));
                glowB.setShader(new RadialGradient(w * 0.5f, horizon, big * 0.45f, a(t.gpu, 0x55), a(t.gpu, 0), Shader.TileMode.CLAMP));
                line.setColor(a(t.gpu, 0x70));
                line.setStrokeWidth(Math.max(1, u));
                line2.setColor(a(t.ram, 0x18));
                line2.setStrokeWidth(Math.max(1, u * 0.6f));
                int rows = 12;
                floorY = new float[rows];
                for (int i = 0; i < rows; i++) {
                    float k = (i + 1f) / rows;
                    floorY[i] = horizon + (h - horizon) * k * k;
                }
                break;
            }
            case SCANLINES:
                glowA.setShader(new RadialGradient(w * 0.5f, h * 0.5f, big * 0.65f, a(t.text, 0x16), a(t.text, 0), Shader.TileMode.CLAMP));
                line.setColor(a(t.text, 0x0D));
                line.setStrokeWidth(Math.max(1, u));
                vignette.setShader(new RadialGradient(w / 2f, h / 2f, big * 0.7f, 0x00000000, 0xB0000000, Shader.TileMode.CLAMP));
                break;
            default:
                break;
        }
    }

    /** Shifts a colour towards white (amount > 0) or black (< 0). */
    private static int lighten(int c, float amount) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        if (amount >= 0) {
            r += (int) ((255 - r) * amount); g += (int) ((255 - g) * amount); b += (int) ((255 - b) * amount);
        } else {
            r += (int) (r * amount); g += (int) (g * amount); b += (int) (b * amount);
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.width() != w || b.height() != h) prepare(b.width(), b.height());
        c.save();
        c.translate(b.left, b.top);
        c.drawRect(0, 0, w, h, base);
        switch (t.backdrop) {
            case GLOW:
            case SOFT:
                c.drawRect(0, 0, w, h, glowA);
                c.drawRect(0, 0, w, h, glowB);
                break;
            case STARS:
                c.drawRect(0, 0, w, h, glowA);
                c.drawRect(0, 0, w, h, glowB);
                for (int i = 0; i < stars.length; i += 4) {
                    dot.setAlpha((int) stars[i + 3]);
                    c.drawCircle(stars[i], stars[i + 1], stars[i + 2], dot);
                }
                break;
            case GRID: {
                c.drawRect(0, 0, w, h, glowA);
                float step = 28 * u;
                int i = 0;
                for (float x = (w % step) / 2f; x < w; x += step, i++) c.drawLine(x, 0, x, h, i % 4 == 0 ? line2 : line);
                i = 0;
                for (float y = (h % step) / 2f; y < h; y += step, i++) c.drawLine(0, y, w, y, i % 4 == 0 ? line2 : line);
                // small crosses on the major intersections
                float big = step * 4, k = 3 * u;
                for (float x = (w % step) / 2f; x < w; x += big)
                    for (float y = (h % step) / 2f; y < h; y += big) {
                        c.drawLine(x - k, y, x + k, y, dot);
                        c.drawLine(x, y - k, x, y + k, dot);
                    }
                c.drawRect(0, 0, w, h, vignette);
                break;
            }
            case SYNTH: {
                float horizon = h * 0.58f, cx = w * 0.5f, sunR = Math.min(w, h) * 0.22f;
                c.drawRect(0, 0, w, h, glowB);
                // the sun, cut by stripes near the bottom
                c.save();
                c.clipRect(cx - sunR, horizon - sunR, cx + sunR, horizon);
                c.drawCircle(cx, horizon, sunR, glowA);
                c.restore();
                Paint gap = line2;
                for (int s = 0; s < 5; s++) {
                    float y = horizon - sunR * 0.12f - s * sunR * 0.13f, th = sunR * (0.06f - s * 0.01f);
                    int keep = gap.getColor();
                    gap.setColor(0xFF2A0B33);
                    c.drawRect(cx - sunR, y - th / 2f, cx + sunR, y + th / 2f, gap);
                    gap.setColor(keep);
                }
                // the floor grid
                c.drawLine(0, horizon, w, horizon, line);
                for (float y : floorY) c.drawLine(0, y, w, y, line);
                int cols = 14;
                for (int i = -cols; i <= cols; i++) {
                    float xb = cx + i * (w / (float) cols) * 1.6f;
                    c.drawLine(cx + i * (w / (float) cols) * 0.08f, horizon, xb, h, line);
                }
                // faint scanlines over the sky
                for (float y = 0; y < horizon; y += 4 * u) c.drawLine(0, y, w, y, line2);
                break;
            }
            case SCANLINES:
                c.drawRect(0, 0, w, h, glowA);
                for (float y = 0; y < h; y += 3 * u) c.drawLine(0, y, w, y, line);
                c.drawRect(0, 0, w, h, vignette);
                break;
            default:
                break;
        }
        c.restore();
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter cf) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
