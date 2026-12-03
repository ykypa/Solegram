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
import android.os.SystemClock;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceWrapped;

import java.lang.ref.WeakReference;

/**
 * «Сообщения из стекла» (Glass settings, off by default): message bubbles are glass over the chat's background, with
 * the same settings as the rest of the glass — thickness, refraction, index, dispersion, edge light (the app's liquid
 * glass shader, Android 13+), blur, glass density (how much of the bubble's colour lies over it), tint and outline.
 * What the glass refracts is the chat's background exactly as it is drawn (wallpaper with its pattern): the chat's
 * background view is drawn into a half-size picture when it changes (at most ~15 times a second while it animates),
 * blurred by the blur setting. The messages are never in it, so a bubble never sees itself.
 */
public final class SolegramBubbleGlass {

    private SolegramBubbleGlass() {
    }

    private static GlassSource source;
    private static WeakReference<View> backgroundRef;
    private static WeakReference<View> listRef;
    private static Runnable invalidator;

    /**
     * The chat in front hands its background view (drawn into the glass' picture), its messages' list (the bubbles'
     * places are in its coordinates) and a way to redraw its messages.
     */
    public static void attach(View background, View list, GlassSource fallback, Runnable redrawMessages) {
        final View old = backgroundRef != null ? backgroundRef.get() : null;
        if (old != background) {
            dirty = true;
        }
        backgroundRef = new WeakReference<>(background);
        listRef = list != null ? new WeakReference<>(list) : null;
        source = fallback;
        invalidator = redrawMessages;
    }

    public static void detach(View background) {
        if (backgroundRef != null && backgroundRef.get() == background) {
            backgroundRef = null;
            listRef = null;
            source = null;
            invalidator = null;
            capture = null;
            captureShader = null;
        }
    }

    /** The source alone (the chat's wallpaper changed before it was attached). */
    public static void setSource(GlassSource glassSource) {
        source = glassSource;
    }

    public static void clearSource(GlassSource glassSource) {
        if (source == glassSource) {
            source = null;
        }
    }

    public static boolean active() {
        return SolegramConfig.glassBubbles && SolegramConfig.glassOn && (source != null || backgroundRef != null && backgroundRef.get() != null);
    }

    // region The picture of the background

    private static final float SCALE = 0.5f;
    private static final long MIN_INTERVAL_MS = 66;
    private static boolean dirty = true;
    private static boolean capturing;
    private static long capturedAt;
    private static int capturedBlur = -1;
    private static Bitmap capture;
    private static BitmapShader captureShader;
    private static boolean redrawPosted;

    /** The background view drew itself (it changed): the glass' picture is made again. */
    public static void backgroundDrawn(View view) {
        if (capturing || backgroundRef == null || backgroundRef.get() != view || !SolegramConfig.glassBubbles) {
            return;
        }
        dirty = true;
        postRedraw(0);
    }

    private static void postRedraw(long delay) {
        if (redrawPosted || invalidator == null) {
            return;
        }
        redrawPosted = true;
        AndroidUtilities.runOnUIThread(() -> {
            redrawPosted = false;
            final Runnable r = invalidator;
            if (r != null) {
                r.run();
            }
        }, delay);
    }

    private static boolean ensureCapture() {
        final View view = backgroundRef != null ? backgroundRef.get() : null;
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        final int w = Math.max(1, Math.round(view.getWidth() * SCALE));
        final int h = Math.max(1, Math.round(view.getHeight() * SCALE));
        final int blur = SolegramConfig.glassBlur;
        final boolean sizeChanged = capture == null || capture.getWidth() != w || capture.getHeight() != h;
        if (!dirty && !sizeChanged && capturedBlur == blur) {
            return true;
        }
        final long now = SystemClock.elapsedRealtime();
        if (!sizeChanged && capture != null && now - capturedAt < MIN_INTERVAL_MS) {
            // animating: the picture follows a few times a second, the messages are redrawn once it is new
            postRedraw(MIN_INTERVAL_MS - (now - capturedAt));
            return true;
        }
        try {
            if (sizeChanged) {
                capture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                captureShader = null;
            } else {
                capture.eraseColor(0);
            }
            final Canvas canvas = new Canvas(capture);
            canvas.scale(SCALE, SCALE);
            capturing = true;
            try {
                view.draw(canvas);
            } finally {
                capturing = false;
            }
            // the blur of the clear glass everywhere else (6dp × the blur setting), on this half-size picture
            final int radius = Math.min(25, Math.round(AndroidUtilities.dpf2(6f) * SolegramGlass.blurScale() * SCALE * 1.2f));
            if (radius >= 1) {
                Utilities.stackBlurBitmap(capture, radius);
            }
            if (captureShader == null) {
                captureShader = new BitmapShader(capture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            dirty = false;
            capturedAt = now;
            capturedBlur = blur;
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            capture = null;
            captureShader = null;
            return false;
        }
    }

    // endregion

    private static final float[] offset = new float[2];

    private static void listOffset() {
        offset[0] = offset[1] = 0;
        final View list = listRef != null ? listRef.get() : null;
        final View background = backgroundRef != null ? backgroundRef.get() : null;
        if (list == null || background == null) {
            return;
        }
        final View root = background.getParent() instanceof View ? (View) background.getParent() : null;
        View v = list;
        int guard = 0;
        while (v != null && v != root && guard++ < 16) {
            offset[0] += v.getX();
            offset[1] += v.getY();
            if (v != list) {
                offset[0] -= v.getScrollX();
                offset[1] -= v.getScrollY();
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        if (v != root) {
            offset[0] = offset[1] = 0;
            return;
        }
        offset[0] -= background.getX();
        offset[1] -= background.getY();
    }

    private static final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Matrix matrix = new Matrix();
    private static Bitmap shaderBitmap;
    private static BitmapShader bitmapShader;
    private static Object runtimeShader; // RuntimeShader on Android 13+
    private static boolean runtimeFailed;

    static {
        rimPaint.setStyle(Paint.Style.STROKE);
    }

    private static GlassSource resolved() {
        GlassSource s = source;
        int guard = 0;
        while (s instanceof GlassSourceWrapped && guard++ < 8) {
            s = ((GlassSourceWrapped) s).getSource();
        }
        return s;
    }

    /**
     * Draws the bubble as glass. {@code body} is the bubble without its tail (as the path draws it), {@code tail} the tail
     * joined to it in the shader (see MessageDrawable.sgDrawGlass; null = none), {@code radii} its corners (right-bottom,
     * right-top, left-bottom, left-top; the tail's corner 0), {@code screenX/Y} where the drawable's 0, 0 is over the
     * chat's background. Returns false when there is nothing to draw glass from (the caller draws the bubble as usual).
     */
    public static boolean draw(Canvas canvas, Path path, RectF body, float[] radii, float[] tail, float screenX, float screenY, int bubbleColor, int alpha) {
        Shader backdrop = null;
        int flat = 0;
        if (!capturing && ensureCapture() && captureShader != null) {
            // the list's place over the background view (both in the chat's screen), so the picture lies right under
            listOffset();
            matrix.setScale(1f / SCALE, 1f / SCALE);
            matrix.postTranslate(-(screenX + offset[0]), -(screenY + offset[1]));
            captureShader.setLocalMatrix(matrix);
            backdrop = captureShader;
        } else {
            final GlassSource s = resolved();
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
        }

        // the glass density of every other glass element (the glass settings' «density»)
        final float opacity = SolegramGlass.alpha(true);
        final int tint = SolegramGlass.tint(bubbleColor | 0xFF000000);
        final int fg = ColorUtils.setAlphaComponent(tint, Math.round(255 * opacity * (Color.alpha(bubbleColor) / 255f)));
        final float a = alpha / 255f;

        boolean drawn = false;
        if (Build.VERSION.SDK_INT >= 33 && !runtimeFailed && SolegramConfig.glassRefraction > 0) {
            drawn = drawLiquid(canvas, path, body, radii, tail, backdrop, flat, fg, alpha);
        }
        if (!drawn) {
            // the frosted way: the background under the bubble and the bubble's colour over it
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

        // the outline, as the rest of the glass has it (the outline brightness setting; none at 0)
        final boolean dark = ColorUtils.calculateLuminance(tint) < 0.5;
        final int rim = SolegramGlass.highlight(dark ? 0x40FFFFFF : 0x80FFFFFF, true);
        if (Color.alpha(rim) > 0) {
            rimPaint.setStrokeWidth(Math.max(AndroidUtilities.dpf2(0.7f), SolegramGlass.highlightWidth(AndroidUtilities.dpf2(0.8f), true)));
            rimPaint.setColor(rim);
            rimPaint.setAlpha(Math.round(Color.alpha(rim) * a));
            canvas.drawPath(path, rimPaint);
        }
        return true;
    }

    private static boolean drawLiquid(Canvas canvas, Path path, RectF body, float[] radii, float[] tail, Shader backdrop, int flat, int fg, int alpha) {
        try {
            android.graphics.RuntimeShader shader = (android.graphics.RuntimeShader) runtimeShader;
            if (shader == null) {
                shader = SolegramShaderPool.take(R.raw.solegram_glass_shader);
                runtimeShader = shader;
            }
            final Shader img = backdrop != null ? backdrop : new LinearGradient(0, 0, 0, 1, flat, flat, Shader.TileMode.CLAMP);
            shader.setInputShader("img", img);
            final float w = body.width(), h = body.height();
            final float max = Math.min(w, h) / 2f;
            final float thickness = Math.max(1, Math.min(SolegramGlass.thickness(AndroidUtilities.dp(11)), SolegramGlass.thicknessLimit(Math.min(w, h))));
            shader.setFloatUniform("center", body.centerX(), body.centerY());
            shader.setFloatUniform("size", w / 2f, h / 2f);
            shader.setFloatUniform("radius", Math.min(radii[0], max), Math.min(radii[1], max), Math.min(radii[2], max), Math.min(radii[3], max));
            shader.setFloatUniform("thickness", thickness);
            shader.setFloatUniform("refract_intensity", SolegramGlass.intensity(0.75f));
            shader.setFloatUniform("refract_index", SolegramGlass.index(1.5f));
            final float fa = Color.alpha(fg) / 255f;
            shader.setFloatUniform("foreground_color_premultiplied",
                Color.red(fg) / 255f * fa, Color.green(fg) / 255f * fa, Color.blue(fg) / 255f * fa, fa);
            shader.setFloatUniform("dispersion", SolegramGlass.dispersion());
            shader.setFloatUniform("rim", SolegramGlass.rim());
            shader.setFloatUniform("squircle", 0, 0, 0, 0);
            shader.setFloatUniform("squircle_r", 1, 1, 2);
            if (tail != null) {
                shader.setFloatUniform("tail_box", tail[0], tail[1], tail[2], tail[3]);
                shader.setFloatUniform("tail_ellipse", tail[4], tail[5], tail[6], tail[7]);
                shader.setFloatUniform("tail_mirror", tail[8], tail[9]);
            } else {
                shader.setFloatUniform("tail_box", 0, 0, 0, 0);
                shader.setFloatUniform("tail_ellipse", 0, 0, 0, 0);
                shader.setFloatUniform("tail_mirror", 1, 0);
            }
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
