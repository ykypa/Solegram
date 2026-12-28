package com.solegram.messenger.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.AnimationUtils;

import com.solegram.messenger.SolegramNewYear;
import com.solegram.messenger.SolegramPower;

import org.telegram.messenger.AndroidUtilities;

/**
 * The New Year decoration of the bottom tab bar: a garland of small glass bulbs on a sagging wire along the top of the
 * pill (twinkling, each with a soft glow), or a soft cap of snow lying on it with a few glints. Drawn over the bar by
 * {@link #draw}; the pill is the given rect with fully round ends.
 */
public final class SolegramNewYearBar {

    private static final int[] BULBS = {0xFFFF4B4B, 0xFFFFC93C, 0xFF3FD07A, 0xFF4FA8FF, 0xFFFF7AD9};

    private static final Paint wire = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path path = new Path();
    private static final RectF r = new RectF();

    static {
        wire.setStyle(Paint.Style.STROKE);
        wire.setStrokeCap(Paint.Cap.ROUND);
    }

    private SolegramNewYearBar() {
    }

    /** Draws the chosen decoration over the bar's pill (left, top, right, bottom) and asks for the next frame. */
    private static final long T0 = AnimationUtils.currentAnimationTimeMillis();

    public static void draw(Canvas canvas, View host, float left, float top, float right, float bottom) {
        final int kind = SolegramNewYear.bar();
        if (kind == SolegramNewYear.BAR_NONE || right - left < AndroidUtilities.dp(80)) {
            return;
        }
        // seconds since the class loaded, kept small (a float of the whole uptime twinkles in coarse steps)
        final float t = (float) (((AnimationUtils.currentAnimationTimeMillis() - T0) % 3_600_000L) / 1000.0);
        final float radius = (bottom - top) / 2f;
        if (kind == SolegramNewYear.BAR_GARLAND) {
            garland(canvas, left + radius * 0.55f, top, right - radius * 0.55f, t);
        } else {
            snowCap(canvas, left, top, right, radius, t);
        }
        if (!SolegramPower.saving()) {
            SolegramPower.nextFrame(host);
        }
    }

    private static void garland(Canvas canvas, float x0, float y, float x1, float t) {
        final float span = AndroidUtilities.dp(34);
        final int n = Math.max(2, Math.round((x1 - x0) / span));
        final float step = (x1 - x0) / n;
        final float sag = AndroidUtilities.dp(5);
        // the wire: a sagging arc between hooks on the pill's top edge
        path.reset();
        path.moveTo(x0, y);
        for (int i = 0; i < n; i++) {
            final float a = x0 + i * step, b = a + step;
            path.quadTo((a + b) / 2f, y + sag * 2f, b, y);
        }
        wire.setStrokeWidth(AndroidUtilities.dp(1.1f));
        wire.setColor(0xCC2E4A35);
        canvas.drawPath(path, wire);
        // bulbs: one at each hook's middle and at a quarter on both sides, hanging from the wire
        int k = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < 3; j++) {
                final float f = 0.22f + j * 0.28f;
                final float bx = x0 + (i + f) * step;
                // the quad's y at this point (t = f): (1-f)^2·y + 2f(1-f)·(y + 2·sag) + f^2·y
                final float by = y + 4f * f * (1 - f) * sag;
                bulb(canvas, bx, by, BULBS[k % BULBS.length], t, k);
                k++;
            }
        }
    }

    private static void bulb(Canvas canvas, float x, float y, int color, float t, int i) {
        // each bulb breathes on its own: bright most of the time, dimming now and then
        final float tw = 0.55f + 0.45f * (float) Math.pow(0.5 + 0.5 * Math.sin(t * (1.3 + (i % 5) * 0.23) + i * 1.7), 0.6);
        final float bw = AndroidUtilities.dp(2.6f), bh = AndroidUtilities.dp(4.2f);
        final float cy = y + AndroidUtilities.dp(1.4f) + bh / 2f;
        final float gr = AndroidUtilities.dp(9);
        glow.setShader(glowShader(color, gr));
        glow.setAlpha((int) (255 * tw));
        canvas.save();
        canvas.translate(x, cy);
        canvas.drawCircle(0, 0, gr, glow);
        canvas.restore();
        glow.setShader(null);
        // cap
        fill.setColor(0xFF9AA38F);
        r.set(x - bw * 0.42f, y, x + bw * 0.42f, y + AndroidUtilities.dp(1.8f));
        canvas.drawRoundRect(r, AndroidUtilities.dp(0.6f), AndroidUtilities.dp(0.6f), fill);
        // glass
        fill.setColor(mixWhite(color, 0.15f * tw));
        fill.setAlpha((int) (255 * (0.75f + 0.25f * tw)));
        r.set(x - bw, cy - bh / 2f, x + bw, cy + bh / 2f);
        canvas.drawOval(r, fill);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha((int) (200 * tw));
        canvas.drawCircle(x - bw * 0.35f, cy - bh * 0.18f, AndroidUtilities.dp(0.7f), fill);
        fill.setAlpha(255);
    }

    private static void snowCap(Canvas canvas, float left, float top, float right, float radius, float t) {
        // a soft lumpy layer lying on the pill's top, thinning out down the round ends
        final float x0 = left + radius * 0.35f, x1 = right - radius * 0.35f;
        final int steps = 48;
        path.reset();
        for (int i = 0; i <= steps; i++) {
            final float f = i / (float) steps;
            final float x = x0 + (x1 - x0) * f;
            final float ends = (float) Math.sin(Math.PI * f);            // 0 at the ends
            final float lump = 0.65f + 0.35f * (float) (Math.sin(f * 23.0 + 1.3) * 0.5 + Math.sin(f * 9.0 + 0.4) * 0.5);
            final float th = AndroidUtilities.dp(1.2f + 3.4f * lump) * (float) Math.pow(ends, 0.35);
            final float yTop = top + edgeDrop(x, left, right, radius) - th;
            if (i == 0) {
                path.moveTo(x, yTop);
            } else {
                path.lineTo(x, yTop);
            }
        }
        for (int i = steps; i >= 0; i--) {
            final float f = i / (float) steps;
            final float x = x0 + (x1 - x0) * f;
            path.lineTo(x, top + edgeDrop(x, left, right, radius) + AndroidUtilities.dp(1.6f));
        }
        path.close();
        fill.setColor(0x33203048);
        canvas.save();
        canvas.translate(0, AndroidUtilities.dp(0.8f));
        canvas.drawPath(path, fill);
        canvas.restore();
        fill.setColor(0xFFF6FAFF);
        canvas.drawPath(path, fill);
        // glints
        for (int i = 0; i < 9; i++) {
            final float f = (i + 0.5f) / 9f;
            final float x = x0 + (x1 - x0) * f + AndroidUtilities.dp(3) * (float) Math.sin(i * 7.1);
            final float y = top + edgeDrop(x, left, right, radius) - AndroidUtilities.dp(1.5f);
            final float a = (float) Math.max(0, Math.sin(t * (1.1 + i * 0.17) + i * 2.3));
            if (a > 0.6f) {
                fill.setColor(0xFFFFFFFF);
                fill.setAlpha((int) (255 * (a - 0.6f) / 0.4f));
                canvas.drawCircle(x, y, AndroidUtilities.dp(0.9f), fill);
            }
        }
        fill.setAlpha(255);
    }

    /** How far below the pill's top its outline is at x (the round ends curve down). */
    private static float edgeDrop(float x, float left, float right, float radius) {
        final float cx;
        if (x < left + radius) {
            cx = left + radius;
        } else if (x > right - radius) {
            cx = right - radius;
        } else {
            return 0;
        }
        final float dx = Math.min(radius, Math.abs(x - cx));
        return radius - (float) Math.sqrt(radius * radius - dx * dx);
    }

    private static final android.util.SparseArray<RadialGradient> glows = new android.util.SparseArray<>();
    private static float glowRadius;

    /** One glow per bulb colour, round (0, 0), made once (the alpha of the paint does the twinkle). */
    private static RadialGradient glowShader(int color, float gr) {
        if (gr != glowRadius) {
            glows.clear();
            glowRadius = gr;
        }
        RadialGradient g = glows.get(color);
        if (g == null) {
            g = new RadialGradient(0, 0, gr, (color & 0x00FFFFFF) | 0x70000000, color & 0x00FFFFFF, Shader.TileMode.CLAMP);
            glows.put(color, g);
        }
        return g;
    }

    private static int mixWhite(int c, float k) {
        final int rr = (int) (((c >> 16) & 0xFF) * (1 - k) + 255 * k);
        final int gg = (int) (((c >> 8) & 0xFF) * (1 - k) + 255 * k);
        final int bb = (int) ((c & 0xFF) * (1 - k) + 255 * k);
        return 0xFF000000 | (rr << 16) | (gg << 8) | bb;
    }
}
