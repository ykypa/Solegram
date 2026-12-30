package com.solegram.messenger;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.Theme;

import java.util.Random;

/**
 * Solegram's own default chat wallpaper «Сияние»: soft patches of light in shades made from the theme's background and
 * accent, with a fine grain. It is a small picture stretched over the chat (smooth gradients scale up cleanly) plus a
 * repeating grain tile drawn at screen pixels. The picture is re-painted in place when the theme's colours change, so
 * it follows generated themes, system colours and the theme editor without reloading the wallpaper.
 */
public class SolegramAuroraWallpaper extends BitmapDrawable {

    private static final int PIC_W = 180;
    /** Gaussian-like falloff of a patch (offset, alpha). */
    private static final float[] STOP_POS = {0f, .25f, .5f, .72f, .88f, 1f};
    private static final float[] STOP_ALPHA = {1f, .86f, .55f, .26f, .08f, 0f};

    private static Bitmap grainTile;

    private final Paint grainPaint = new Paint();
    private int paintedBg, paintedAccent;

    /** Whether the Solegram wallpaper stands in for Telegram's default one. */
    public static boolean enabled() {
        return SolegramConfig.auroraWallpaper;
    }

    public static SolegramAuroraWallpaper create() {
        final int w = Math.max(1, Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y));
        final int h = Math.max(1, Math.max(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y));
        final int ph = Math.max(PIC_W, Math.round(PIC_W * (float) h / w));
        return new SolegramAuroraWallpaper(Bitmap.createBitmap(PIC_W, ph, Bitmap.Config.ARGB_8888));
    }

    private SolegramAuroraWallpaper(Bitmap bitmap) {
        super(ApplicationLoader.applicationContext != null ? ApplicationLoader.applicationContext.getResources() : null, bitmap);
        setFilterBitmap(true);
        grainPaint.setShader(new BitmapShader(grain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        refresh(true);
    }

    private static int themeBackground() {
        return Theme.getColor(Theme.key_windowBackgroundWhite, null, true) | 0xFF000000;
    }

    private static int themeAccent() {
        return Theme.getColor(Theme.key_featuredStickers_addButton, null, true) | 0xFF000000;
    }

    /** For code that reads the picture itself (getBitmap) instead of drawing the drawable. */
    public void refreshNow() {
        refresh(false);
    }

    /** Re-paints the picture when the theme's background or accent changed (or always with force). */
    private void refresh(boolean force) {
        final int bg = themeBackground(), accent = themeAccent();
        if (!force && bg == paintedBg && accent == paintedAccent) {
            return;
        }
        paintedBg = bg;
        paintedAccent = accent;
        final Bitmap b = getBitmap();
        if (b == null || b.isRecycled()) {
            return;
        }
        try {
            render(new Canvas(b), b.getWidth(), b.getHeight(), bg, accent);
        } catch (Throwable e) {
            org.telegram.messenger.FileLog.e(e);
        }
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        refresh(false);
        super.draw(canvas);
        canvas.drawRect(getBounds(), grainPaint);
    }

    @Override
    public void setAlpha(int alpha) {
        super.setAlpha(alpha);
        grainPaint.setAlpha(alpha);
    }

    // ---- painting ----

    private static int hsl(float h, float s, float l) {
        h = ((h % 360f) + 360f) % 360f;
        return ColorUtils.HSLToColor(new float[]{h, Math.max(0f, Math.min(1f, s)), Math.max(0f, Math.min(1f, l))});
    }

    private static int withAlpha(int color, float a) {
        return ColorUtils.setAlphaComponent(color, Math.max(0, Math.min(255, Math.round(255 * a))));
    }

    /** The picture in a w×h bitmap: the theme's light/dark base and four patches of light. */
    static void render(Canvas c, int w, int h, int bg, int accent) {
        final boolean dark = ColorUtils.calculateLuminance(bg) < 0.4;
        final float[] a = new float[3];
        ColorUtils.colorToHSL(accent, a);
        final float hue = a[0], sat = a[1];
        final float k = dark ? .45f : .55f;
        final float[] lit = dark ? new float[]{.16f, .22f, .13f, .19f} : new float[]{.86f, .80f, .90f, .83f};
        final int t1 = ColorUtils.blendARGB(hsl(hue + 14, sat * k * 1.1f, lit[1]), bg, .25f);
        final int t2 = ColorUtils.blendARGB(hsl(hue + 40, sat * k * .8f, lit[2]), bg, .25f);
        final int t3 = ColorUtils.blendARGB(hsl(hue - 45, sat * k, lit[3]), bg, .25f);

        c.drawColor(dark ? ColorUtils.blendARGB(bg, 0xFF000000, .2f) : t2);
        // sizes are in parts of the width; places in parts of the width / height
        patch(c, w * .10f, h * .16f, w * .85f, w * .50f, -.35f, t1, 1f);
        patch(c, w * .92f, h * .36f, w * .70f, w * .42f, .6f, ColorUtils.blendARGB(accent, 0xFFFFFFFF, .3f), dark ? .30f : .32f);
        patch(c, w * .05f, h * .62f, w * .80f, w * .46f, .25f, t3, 1f);
        patch(c, w * .80f, h * .88f, w * 1.0f, w * .55f, -.5f, accent, dark ? .42f : .34f);
    }

    private static void patch(Canvas c, float x, float y, float rx, float ry, float rotation, int color, float alpha) {
        final int[] colors = new int[STOP_POS.length];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = withAlpha(color, alpha * STOP_ALPHA[i]);
        }
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(0, 0, rx, colors, STOP_POS, Shader.TileMode.CLAMP));
        c.save();
        c.translate(x, y);
        c.rotate((float) Math.toDegrees(rotation));
        c.scale(1f, ry / rx);
        c.drawCircle(0, 0, rx, p);
        c.restore();
    }

    /** A 96 px tile of faint light/dark specks (repeated over the chat at screen pixels). */
    private static synchronized Bitmap grain() {
        if (grainTile == null) {
            final int n = 96;
            final int[] px = new int[n * n];
            final Random r = new Random(11);
            for (int i = 0; i < px.length; i++) {
                final float v = r.nextFloat() - .5f;
                final int alpha = Math.round(Math.abs(v) * 2 * 8);
                px[i] = v > 0 ? Color.argb(alpha, 255, 255, 255) : Color.argb(alpha, 0, 0, 0);
            }
            grainTile = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        }
        return grainTile;
    }
}
