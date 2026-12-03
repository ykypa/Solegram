/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceWrapped;

/**
 * «Сообщения из стекла» (Glass settings, off by default): message bubbles are glass over the chat's wallpaper, with
 * the same settings as the rest of the glass — thickness, refraction, index, dispersion, edge light (the app's liquid
 * glass shader, Android 13+), glass density (how much of the bubble's colour lies over it), tint and outline. The
 * wallpaper comes from the chat's own wallpaper glass source (the picture the header's glass reads), placed where the
 * bubble is on the screen; the messages are never in it, so a bubble never sees itself.
 */
public final class SolegramBubbleGlass {

    private SolegramBubbleGlass() {
    }

    private static GlassSource source;

    /** The chat in front hands its wallpaper source (it follows wallpaper changes by itself). */
    public static void setSource(GlassSource glassSource) {
        source = glassSource;
    }

    public static void clearSource(GlassSource glassSource) {
        if (source == glassSource) {
            source = null;
        }
    }

    public static boolean active() {
        return SolegramConfig.glassBubbles && SolegramConfig.glassOn && source != null;
    }

    private static GlassSource resolved() {
        GlassSource s = source;
        int guard = 0;
        while (s instanceof GlassSourceWrapped && guard++ < 8) {
            s = ((GlassSourceWrapped) s).getSource();
        }
        return s;
    }

    private static final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Matrix matrix = new Matrix();
    private static Bitmap shaderBitmap;
    private static BitmapShader bitmapShader;
    private static Object runtimeShader; // RuntimeShader on Android 13+
    private static boolean runtimeFailed;
    private static LinearGradient sheen;
    private static float sheenHeight;

    static {
        rimPaint.setStyle(Paint.Style.STROKE);
    }

    /**
     * Draws the bubble as glass. {@code body} is the bubble without its tail (the lens' shape), {@code screenY} where
     * the drawable's y = 0 is on the chat screen. Returns false when there is nothing to draw glass from (the caller
     * draws the bubble as usual).
     */
    public static boolean draw(Canvas canvas, Path path, RectF body, float radius, float screenX, float screenY, int bubbleColor, int alpha) {
        final GlassSource s = resolved();
        Shader backdrop = null;
        int flat = 0;
        if (s instanceof GlassSourceBitmap) {
            final Bitmap bitmap = ((GlassSourceBitmap) s).getBitmap();
            if (bitmap == null || bitmap.isRecycled()) {
                return false;
            }
            if (bitmap != shaderBitmap || bitmapShader == null) {
                shaderBitmap = bitmap;
                bitmapShader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            matrix.set(((GlassSourceBitmap) s).getMatrix());
            matrix.postTranslate(-screenX, -screenY);
            bitmapShader.setLocalMatrix(matrix);
            backdrop = bitmapShader;
        } else if (s instanceof GlassSourceColor) {
            flat = ((GlassSourceColor) s).getColor() | 0xFF000000;
        } else {
            return false;
        }

        final float opacity = Math.max(0.22f, SolegramGlass.alpha(true));
        final int tint = SolegramGlass.tint(bubbleColor | 0xFF000000);
        final int fg = ColorUtils.setAlphaComponent(tint, Math.round(255 * opacity * (Color.alpha(bubbleColor) / 255f)));
        final float a = alpha / 255f;

        boolean drawn = false;
        if (Build.VERSION.SDK_INT >= 33 && SolegramConfig.glassRefraction > 0 && !runtimeFailed) {
            drawn = drawLiquid(canvas, path, body, radius, backdrop, flat, fg, alpha);
        }
        if (!drawn) {
            // the frosted way: the wallpaper under the bubble and the bubble's colour over it
            if (backdrop != null) {
                glassPaint.setShader(backdrop);
            } else {
                glassPaint.setShader(null);
                glassPaint.setColor(flat);
            }
            glassPaint.setAlpha(alpha);
            canvas.drawPath(path, glassPaint);
            glassPaint.setShader(null);
            tintPaint.setColor(fg);
            tintPaint.setAlpha(Math.round(Color.alpha(fg) * a));
            canvas.drawPath(path, tintPaint);
        }

        // light from above across the upper part, and the outline (the outline brightness setting)
        final float h = Math.max(1, body.height());
        if (sheen == null || Math.abs(sheenHeight - h) > 0.5f) {
            sheenHeight = h;
            sheen = new LinearGradient(0, 0, 0, h, new int[]{0x2EFFFFFF, 0x0AFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.35f, 0.7f}, Shader.TileMode.CLAMP);
        }
        matrix.reset();
        matrix.postTranslate(0, body.top);
        sheen.setLocalMatrix(matrix);
        tintPaint.setShader(sheen);
        tintPaint.setAlpha(alpha);
        canvas.drawPath(path, tintPaint);
        tintPaint.setShader(null);

        final boolean dark = ColorUtils.calculateLuminance(tint) < 0.5;
        int rim = SolegramGlass.highlight(dark ? 0x40FFFFFF : 0x80FFFFFF, true);
        rimPaint.setStrokeWidth(Math.max(AndroidUtilities.dpf2(0.7f), SolegramGlass.highlightWidth(AndroidUtilities.dpf2(0.8f), true)));
        rimPaint.setColor(rim);
        rimPaint.setAlpha(Math.round(Color.alpha(rim) * a));
        canvas.drawPath(path, rimPaint);
        return true;
    }

    private static boolean drawLiquid(Canvas canvas, Path path, RectF body, float radius, Shader backdrop, int flat, int fg, int alpha) {
        try {
            android.graphics.RuntimeShader shader = (android.graphics.RuntimeShader) runtimeShader;
            if (shader == null) {
                shader = SolegramShaderPool.take(R.raw.solegram_glass_shader);
                runtimeShader = shader;
            }
            final Shader img = backdrop != null ? backdrop : new LinearGradient(0, 0, 0, 1, flat, flat, Shader.TileMode.CLAMP);
            shader.setInputShader("img", img);
            final float w = body.width(), h = body.height();
            float r = Math.min(radius, Math.min(w, h) / 2f);
            final float thickness = Math.max(1, Math.min(SolegramGlass.thickness(AndroidUtilities.dp(11)), SolegramGlass.thicknessLimit(Math.min(w, h))));
            shader.setFloatUniform("center", body.centerX(), body.centerY());
            shader.setFloatUniform("size", w / 2f, h / 2f);
            shader.setFloatUniform("radius", r, r, r, r);
            shader.setFloatUniform("thickness", thickness);
            shader.setFloatUniform("refract_intensity", SolegramGlass.intensity(1f));
            shader.setFloatUniform("refract_index", SolegramGlass.index(1.5f));
            final float fa = Color.alpha(fg) / 255f;
            shader.setFloatUniform("foreground_color_premultiplied",
                Color.red(fg) / 255f * fa, Color.green(fg) / 255f * fa, Color.blue(fg) / 255f * fa, fa);
            shader.setFloatUniform("dispersion", SolegramGlass.dispersion());
            shader.setFloatUniform("rim", SolegramGlass.rim());
            shader.setFloatUniform("squircle", 0, 0, 0, 0);
            shader.setFloatUniform("squircle_r", 1, 1, 2);
            glassPaint.setShader(shader);
            glassPaint.setAlpha(alpha);
            canvas.drawPath(path, glassPaint);
            glassPaint.setShader(null);
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            runtimeFailed = true;
            glassPaint.setShader(null);
            return false;
        }
    }
}
