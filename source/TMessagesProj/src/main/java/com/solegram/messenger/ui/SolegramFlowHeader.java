/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.InputStream;

/**
 * Banner of the Updates and About pages: logo, name and version over a haze of the theme colours
 * that slowly flows and curls like ink in water (only the colours move), fading into the page.
 * Android 13+: a GPU shader; older versions: soft colour blobs drifting over a gradient.
 */
@SuppressLint("ViewConstructor")
public class SolegramFlowHeader extends FrameLayout {

    private static final int HEIGHT_DP = 220;
    private static final int SPARKS_ABOVE_DP = 160;
    private static String shaderSource;
    private static boolean shaderFailed;

    private final Paint flowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fadePaint = new Paint();
    private final int[] palette = new int[4];
    private final TextView titleView, subtitleView;
    // one clock for every banner (with a random phase per app start): a banner that is created again
    // while a page refreshes continues the same picture instead of jumping to another one
    private static final long startTime = SystemClock.elapsedRealtime() - (long) (Math.random() * 600_000);
    private Object runtimeShader; // android.graphics.RuntimeShader, API 33+
    private int paletteAccent, paletteBackground, fadeHeight;

    public SolegramFlowHeader(Context context, CharSequence title, CharSequence subtitle, int iconBackground, int iconForeground) {
        super(context);
        setWillNotDraw(false);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(context);
        Drawable bg = ContextCompat.getDrawable(context, iconBackground);
        Drawable fg = ContextCompat.getDrawable(context, iconForeground);
        // the haze, the 3D logo and its sparks take the launcher icon's own colours
        readIconColors(bg, fg);
        logo.setImageDrawable(new LayerDrawable(new Drawable[]{bg, fg}));
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                // app-icon squircle approximation, as on the home screen
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), view.getWidth() * 0.28f);
            }
        });
        logo.setClipToOutline(true);
        logo.setElevation(dp(6));
        // the icon's logo in 3D (turns under the finger, sparks around it, as on the welcome screen); the flat icon
        // stays until its first frame and comes back if the GPU can't draw it
        final FrameLayout stage = new FrameLayout(context);
        stage.setClipChildren(false);
        content.setClipChildren(false);
        stage.addView(logo, LayoutHelper.createFrame(76, 76, Gravity.CENTER));
        content.addView(stage, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 112, Gravity.CENTER_HORIZONTAL));
        flatLogo = logo;
        logoStage = stage;

        titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        content.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 14, 0, 0));

        subtitleView = new TextView(context);
        subtitleView.setText(subtitle);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitleView.setGravity(Gravity.CENTER);
        content.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 24, 4, 24, 0));

        // the sparks fill the banner behind everything
        // while the phone saves battery: no sparks and no 3D logo (both draw every frame) — the flat icon stays
        final boolean light = com.solegram.messenger.SolegramPower.saving();
        if (light) {
            sparks = null;
        } else try {
            sparks = org.telegram.ui.Stars.StarsIntroActivity.makeParticlesView(context, 46, 3, iconLogo);
            sparks.setAlpha(0f);
            // the sparks reach well above the banner (under the header bar), so none is cut off at its top edge
            setClipChildren(false);
            addView(sparks, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP, 0, -SPARKS_ABOVE_DP, 0, 40));
        } catch (Throwable e) {
            FileLog.e(e);
            sparks = null;
        }
        // a little above the middle: the lower part of the banner dissolves into the page
        addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 0, 0, 0, 28));
        if (!light) {
            create3d(context);
        }
        if (glLogo != null) {
            // the flat icon is not flashed before the 3D logo: it only shows if the 3D one can't be drawn
            flatLogo.setAlpha(0f);
            flatLogo.setVisibility(INVISIBLE);
        }

        if (Build.VERSION.SDK_INT >= 33) {
            createShader();
        }
        updatePalette();
    }

    // region the 3D logo

    private ImageView flatLogo;
    private FrameLayout logoStage;
    private org.telegram.ui.Components.Premium.StarParticlesView sparks;
    private org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView glLogo;
    /** The launcher icon's background, its logo's sun and lines (0 until read). */
    private int iconBackgroundColor, iconLogo, iconLines;

    private void readIconColors(Drawable bg, Drawable fg) {
        try {
            final android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(108, 108, android.graphics.Bitmap.Config.ARGB_8888);
            final Canvas c = new Canvas(b);
            bg.setBounds(0, 0, 108, 108);
            bg.draw(c);
            iconBackgroundColor = b.getPixel(6, 6) | 0xFF000000;
            b.eraseColor(0);
            fg.setBounds(0, 0, 108, 108);
            fg.draw(c);
            // the logo's place on the icon (viewport 108): the sun's middle and the first line's middle
            iconLogo = opaqueOr(b.getPixel(54, 46), averageOpaque(b));
            iconLines = opaqueOr(b.getPixel(54, 61), iconLogo);
            b.recycle();
        } catch (Throwable e) {
            FileLog.e(e);
            iconBackgroundColor = 0xFFFF5B3A;
            iconLogo = 0xFFFFF2EF;
            iconLines = 0xFFFFCEC4;
        }
    }

    private static int opaqueOr(int pixel, int fallback) {
        return Color.alpha(pixel) > 200 ? pixel | 0xFF000000 : fallback;
    }

    private static int averageOpaque(android.graphics.Bitmap b) {
        long r = 0, g = 0, bl = 0, n = 0;
        for (int y = 0; y < b.getHeight(); y += 2) {
            for (int x = 0; x < b.getWidth(); x += 2) {
                final int p = b.getPixel(x, y);
                if (Color.alpha(p) > 200) {
                    r += Color.red(p);
                    g += Color.green(p);
                    bl += Color.blue(p);
                    n++;
                }
            }
        }
        return n == 0 ? 0xFFFFFFFF : Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
    }

    private void create3d(Context context) {
        try {
            glLogo = new org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView(context,
                    org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer.FRAGMENT_STYLE,
                    org.telegram.ui.Components.Premium.GLIcon.Icon3D.TYPE_SOLEGRAM) {
                private final SolegramEggs.FiveTaps eggTaps = new SolegramEggs.FiveTaps();

                @Override
                protected void onRenderError() {
                    glFailed();
                }

                @Override
                public boolean dispatchTouchEvent(android.view.MotionEvent event) {
                    eggTaps.onTouch(this, event);
                    return super.dispatchTouchEvent(event);
                }

                @Override
                public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture surface, int width, int height) {
                    // the list re-attaches the banner now and then (its surface comes anew): wait for the first frame
                    // of every new start, not only the very first one
                    whenReady(SolegramFlowHeader.this::glShown);
                    super.onSurfaceTextureAvailable(surface, width, height);
                }
            };
            glLogo.mRenderer.sgSun = iconLogo;
            glLogo.mRenderer.sgLines = iconLines;
            if (sparks != null) {
                glLogo.setStarParticlesView(sparks);
            }
            glLogo.setAlpha(0f);
            // GLIconTextureView starts paused (it draws nothing until told): the banner runs it while it is shown
            glLogo.setPaused(false);
            // not inside the list: the list re-attaches its rows, and a TextureView there loses its surface (the logo
            // never got drawn). It lives on the list's parent, above the list and below the header bar, and follows
            // the banner's place (see placeGl)
            glLogo.whenReady(this::glShown);
        } catch (Throwable e) {
            FileLog.e(e);
            fallBack();
        }
    }

    private int glRetries;


    /** The first frame is there: the 3D logo takes the flat icon's place. */
    /** No 3D frame for a while (a slow or failing GPU): the flat icon fills the place meanwhile. */
    private final Runnable flatIfSlow = () -> {
        if (glLogo != null && glLogo.getAlpha() <= 0f && flatLogo != null && flatLogo.getVisibility() != VISIBLE) {
            flatLogo.setVisibility(VISIBLE);
            flatLogo.animate().alpha(1f).setDuration(180).start();
        }
    };

    private void glShown() {
        AndroidUtilities.cancelRunOnUIThread(flatIfSlow);
        if (glLogo == null || glLogo.getAlpha() >= 1f) return;
        // at once: the 3D logo replaces the flat icon in the same place, a short cross-fade hides the swap
        glLogo.animate().cancel();
        glLogo.animate().alpha(1f).setDuration(90).start();
        if (sparks != null) sparks.animate().alpha(1f).setDuration(220).start();
        flatLogo.animate().cancel();
        flatLogo.animate().alpha(0f).setDuration(90).withEndAction(() -> {
            if (glLogo != null && glLogo.getAlpha() > 0f) flatLogo.setVisibility(INVISIBLE);
        }).start();
    }

    /**
     * Drawing stopped on an error. Inside a list this happens when the banner's cell is re-attached while the GL thread
     * starts (its surface goes away): the flat icon shows meanwhile and the logo tries again a few times; only a GPU
     * that keeps failing leaves the flat icon for good.
     */
    private void glFailed() {
        final org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView gl = glLogo;
        if (gl == null) return;
        gl.animate().cancel();
        gl.setAlpha(0f);
        if (sparks != null) {
            sparks.animate().cancel();
            sparks.setAlpha(0f);
        }
        if (glRetries++ >= 5) {
            fallBack();
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (glLogo != gl || !gl.isAttachedToWindow()) {
                return; // detached: the next attach starts it again by itself
            }
            final android.graphics.SurfaceTexture st = gl.getSurfaceTexture();
            if (st != null && gl.getWidth() > 0 && gl.getHeight() > 0) {
                gl.whenReady(this::glShown);
                gl.startThread(st, gl.getWidth(), gl.getHeight());
            }
        }, 350L * glRetries);
    }

    private void fallBack() {
        final View gl = glLogo, sp = sparks;
        glLogo = null;
        sparks = null;
        if (flatLogo != null) {
            flatLogo.animate().cancel();
            flatLogo.setVisibility(VISIBLE);
            flatLogo.setAlpha(1f);
        }
        for (View v : new View[]{gl, sp}) {
            if (v != null && v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
        }
    }
    // endregion

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(HEIGHT_DP), MeasureSpec.EXACTLY));
    }

    // region open top: the haze reaches up to the top of the list (behind the header, and when the
    // page is pulled down) instead of stopping at the banner's own edge
    private float drawnGap = -1;
    private final ViewTreeObserver.OnPreDrawListener gapWatcher = () -> {
        // the banner is there at once: fading in with the list's rows, it let the bare page show under the
        // header for a moment, like the old solid header
        if (getParent() instanceof View && ((View) getParent()).getAnimation() != null) {
            ((View) getParent()).clearAnimation();
            ((View) getParent()).invalidate();
        }
        if (gapAbove() != drawnGap) {
            invalidate();
        }
        placeGl();
        return true;
    };

    /** Free space between the top of the list and the banner, which the haze fills too. */
    private float gapAbove() {
        float top = getTop() + getTranslationY();
        // the list wraps the banner in a cell: count up to the list itself
        for (android.view.ViewParent p = getParent(); p instanceof View && !(p instanceof androidx.recyclerview.widget.RecyclerView); p = p.getParent()) {
            final View v = (View) p;
            top += v.getTop() + v.getTranslationY();
        }
        return Math.max(0f, top);
    }

    /** Puts the 3D logo on the list's parent (once), right above the list. */
    private void hostGl() {
        if (glLogo == null) return;
        android.view.ViewParent p = getParent();
        while (p != null && !(p instanceof androidx.recyclerview.widget.RecyclerView)) {
            p = p.getParent();
        }
        if (!(p instanceof View) || !(((View) p).getParent() instanceof FrameLayout)) {
            // not in a list (or an unusual parent): right in the banner, as before
            if (glLogo.getParent() == null) {
                logoStage.post(() -> {
                    if (glLogo != null && glLogo.getParent() == null) {
                        logoStage.addView(glLogo, LayoutHelper.createFrame(132, 132, Gravity.CENTER));
                    }
                });
            }
            return;
        }
        final View list = (View) p;
        final FrameLayout host = (FrameLayout) list.getParent();
        if (glLogo.getParent() != host) {
            // the banner is attached in the middle of the list's layout: a view added to the page right then is not
            // laid out (it stayed 0×0 without a surface until the page was opened again), so it is added just after
            host.post(() -> {
                if (glLogo == null || glLogo.getParent() == host || !isAttachedToWindow() || list.getParent() != host) {
                    return;
                }
                AndroidUtilities.removeFromParent(glLogo);
                host.addView(glLogo, host.indexOfChild(list) + 1, LayoutHelper.createFrame(132, 132, Gravity.LEFT | Gravity.TOP));
                glLogo.setVisibility(VISIBLE);
                glLogo.setPaused(false);
                placeGl();
                host.requestLayout();
            });
            return;
        }
        glLogo.setVisibility(VISIBLE);
        glLogo.setPaused(false);
        placeGl();
    }

    private final int[] locStage = new int[2], locHost = new int[2];

    /**
     * The sparks fly out of the logo's middle (the sparks' area is centred lower). Set at layout, before the first frame,
     * and the sparks already made are placed anew, so none starts from the old centre.
     */
    private void aimSparks() {
        if (sparks == null || sparks.drawable == null || logoStage == null || sparks.getWidth() == 0) {
            return;
        }
        float stageX = logoStage.getWidth() / 2f, stageY = logoStage.getHeight() / 2f;
        for (View v = logoStage; v != null && v != this; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            stageX += v.getLeft();
            stageY += v.getTop();
        }
        final float dx = stageX - (sparks.getLeft() + sparks.getWidth() / 2f);
        final float dy = stageY - (sparks.getTop() + sparks.getHeight() / 2f);
        if (Math.abs(sparks.drawable.centerOffsetX - dx) > 0.5f || Math.abs(sparks.drawable.centerOffsetY - dy) > 0.5f) {
            sparks.drawable.centerOffsetX = dx;
            sparks.drawable.centerOffsetY = dy;
            sparks.drawable.resetPositions();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        aimSparks();
    }

    /** Keeps the 3D logo over the banner's logo place as the list scrolls. */
    private void placeGl() {
        if (glLogo == null || logoStage == null || glLogo.getParent() == logoStage || !(glLogo.getParent() instanceof View)) {
            return;
        }
        final View host = (View) glLogo.getParent();
        logoStage.getLocationInWindow(locStage);
        host.getLocationInWindow(locHost);
        final float size = dp(132);
        final float x = locStage[0] - locHost[0] + (logoStage.getWidth() - size) / 2f;
        final float y = locStage[1] - locHost[1] + (logoStage.getHeight() - size) / 2f;
        if (glLogo.getTranslationX() != x) glLogo.setTranslationX(x);
        if (glLogo.getTranslationY() != y) glLogo.setTranslationY(y);
        // shown and running for as long as the banner is attached (hostGl / onDetachedFromWindow); not tied to
        // isShown(), which is false while the page slides in and could leave the logo paused
        if (glLogo.getVisibility() != VISIBLE) glLogo.setVisibility(VISIBLE);
        if (glLogo.isPaused()) glLogo.setPaused(false);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (glLogo != null && glLogo.getAlpha() <= 0f) {
            AndroidUtilities.cancelRunOnUIThread(flatIfSlow);
            AndroidUtilities.runOnUIThread(flatIfSlow, 3000);
        }
        hostGl();
        // so the banner may paint above itself: its cell (see UItem.setChecked at the call sites) and the list
        for (android.view.ViewParent p = getParent(); p instanceof ViewGroup; p = p.getParent()) {
            ((ViewGroup) p).setClipChildren(false);
            if (p instanceof androidx.recyclerview.widget.RecyclerView) {
                break;
            }
        }
        getViewTreeObserver().addOnPreDrawListener(gapWatcher);
    }

    @Override
    protected void onDetachedFromWindow() {
        // the banner left the screen (scrolled away, or its row is being re-attached): the logo waits hidden on the
        // list's parent, with its surface kept
        if (glLogo != null && glLogo.getParent() != logoStage) {
            glLogo.setVisibility(INVISIBLE);
            glLogo.setPaused(true); // nothing to draw meanwhile
        }
        getViewTreeObserver().removeOnPreDrawListener(gapWatcher);
        super.onDetachedFromWindow();
    }
    // endregion

    // region colours

    /**
     * Four shades of the launcher icon's background (the banner is the icon's colour, the logo on it in the icon's
     * logo colour); the theme accent only when the icon could not be read.
     */
    private void updatePalette() {
        final boolean fromIcon = iconBackgroundColor != 0;
        final int accent = fromIcon ? iconBackgroundColor : Theme.getColor(Theme.key_featuredStickers_addButton);
        final int background = Theme.getColor(Theme.key_windowBackgroundGray);
        if (accent == paletteAccent && background == paletteBackground && fadePaint.getShader() != null) {
            return;
        }
        paletteAccent = accent;
        paletteBackground = background;
        final boolean dark = Theme.isCurrentThemeDark();
        if (fromIcon) {
            // close to the icon's own colour: it flows, but stays that colour
            palette[0] = accent;
            palette[1] = shade(accent, 9, 0.05f);
            palette[2] = shade(accent, -9, dark ? -0.08f : -0.05f);
            palette[3] = shade(accent, 4, 0.09f);
        } else {
            palette[0] = shade(accent, 0, dark ? -0.05f : 0f);
            palette[1] = shade(accent, 40, 0.05f);
            palette[2] = shade(accent, -35, dark ? -0.08f : -0.02f);
            palette[3] = shade(accent, 15, dark ? 0f : 0.12f);
        }

        // white text unless the haze is very light
        float luminance = 0;
        for (int c : palette) {
            luminance += (float) ColorUtils.calculateLuminance(c) / palette.length;
        }
        final boolean lightHaze = luminance > 0.62f;
        titleView.setTextColor(lightHaze ? Theme.getColor(Theme.key_windowBackgroundWhiteBlackText) : Color.WHITE);
        subtitleView.setTextColor(lightHaze ? Theme.getColor(Theme.key_windowBackgroundWhiteGrayText) : 0xD9FFFFFF);
        titleView.setShadowLayer(lightHaze ? 0 : dp(8), 0, dp(1), 0x40000000);
        subtitleView.setShadowLayer(lightHaze ? 0 : dp(6), 0, dp(1), 0x33000000);
        fadeHeight = 0; // the fade is rebuilt for the new background
        invalidate();
    }

    private static int shade(int color, float hueShift, float lightness) {
        final float[] hsl = new float[3];
        ColorUtils.colorToHSL(color, hsl);
        hsl[0] = (hsl[0] + hueShift + 360f) % 360f;
        hsl[2] = Math.max(0f, Math.min(1f, hsl[2] + lightness));
        return ColorUtils.HSLToColor(hsl);
    }
    // endregion

    // region drawing

    @androidx.annotation.RequiresApi(33)
    private void createShader() {
        if (shaderFailed) {
            return;
        }
        try {
            if (shaderSource == null) {
                try (InputStream in = ApplicationLoader.applicationContext.getResources().openRawResource(R.raw.solegram_flow_shader)) {
                    final byte[] bytes = new byte[in.available()];
                    int read = 0;
                    while (read < bytes.length) {
                        final int n = in.read(bytes, read, bytes.length - read);
                        if (n < 0) {
                            break;
                        }
                        read += n;
                    }
                    shaderSource = new String(bytes, 0, read, "UTF-8");
                }
            }
            final android.graphics.RuntimeShader shader = new android.graphics.RuntimeShader(shaderSource);
            runtimeShader = shader;
            flowPaint.setShader(shader);
        } catch (Throwable e) {
            FileLog.e(e);
            shaderFailed = true;
            runtimeShader = null;
            flowPaint.setShader(null);
        }
    }

    private boolean animates() {
        return LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND) && !com.solegram.messenger.SolegramPower.saving();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        updatePalette();
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        // kept small so float precision stays fine however long the app runs (a jump at most every ~3 hours)
        final float time = (float) (((SystemClock.elapsedRealtime() - startTime) / 1000.0) % 10000.0);
        // the haze is drawn from the top of the list down to the banner's bottom
        final float gap = gapAbove();
        drawnGap = gap;
        final int fullH = (int) Math.ceil(h + gap);
        canvas.save();
        canvas.translate(0, -gap);
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null) {
            final android.graphics.RuntimeShader shader = (android.graphics.RuntimeShader) runtimeShader;
            shader.setFloatUniform("size", w, fullH);
            shader.setFloatUniform("time", time);
            shader.setColorUniform("c1", palette[0]);
            shader.setColorUniform("c2", palette[1]);
            shader.setColorUniform("c3", palette[2]);
            shader.setColorUniform("c4", palette[3]);
            canvas.drawRect(0, 0, w, fullH, flowPaint);
        } else {
            drawBlobs(canvas, w, fullH, time);
        }
        canvas.restore();

        // the haze dissolves into the page below it
        if (fadeHeight != h) {
            fadeHeight = h;
            final int bg = paletteBackground;
            fadePaint.setShader(new LinearGradient(0, h * 0.5f, 0, h,
                new int[]{bg & 0x00FFFFFF, ColorUtils.setAlphaComponent(bg, 0x55), ColorUtils.setAlphaComponent(bg, 0xC0), bg},
                new float[]{0f, 0.45f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        }
        canvas.drawRect(0, h * 0.5f, w, h, fadePaint);

        if (animates() && isAttachedToWindow()) {
            // the haze drifts slowly: 30 frames a second look the same and keep the screen off its top rate
            postInvalidateDelayed(33);
        }
    }

    /** Older Android: large soft blobs of the palette drift slowly over a diagonal gradient. */
    // the blobs animate every frame: their gradients are made once per palette (a unit circle moved and scaled
    // by a matrix) instead of four new shaders per frame
    private LinearGradient blobBase;
    private int blobBaseW, blobBaseH, blobBaseC1, blobBaseC2;
    private final RadialGradient[] blobShaders = new RadialGradient[3];
    private final int[] blobColors = new int[3];
    private final android.graphics.Matrix blobMatrix = new android.graphics.Matrix();

    private void drawBlobs(Canvas canvas, int w, int h, float t) {
        if (blobBase == null || blobBaseW != w || blobBaseH != h || blobBaseC1 != palette[0] || blobBaseC2 != palette[2]) {
            blobBaseW = w;
            blobBaseH = h;
            blobBaseC1 = palette[0];
            blobBaseC2 = palette[2];
            blobBase = new LinearGradient(0, 0, w, h, palette[0], palette[2], Shader.TileMode.CLAMP);
        }
        blobPaint.setShader(blobBase);
        canvas.drawRect(0, 0, w, h, blobPaint);
        drawBlob(canvas, 0, w * (0.25f + 0.2f * (float) Math.sin(t * 0.21f)), h * (0.35f + 0.2f * (float) Math.cos(t * 0.17f)), w * 0.6f, palette[1]);
        drawBlob(canvas, 1, w * (0.75f + 0.2f * (float) Math.cos(t * 0.15f + 1.3f)), h * (0.45f + 0.25f * (float) Math.sin(t * 0.19f + 0.4f)), w * 0.55f, palette[3]);
        drawBlob(canvas, 2, w * (0.5f + 0.3f * (float) Math.sin(t * 0.12f + 2.1f)), h * (0.8f + 0.15f * (float) Math.cos(t * 0.23f + 1.0f)), w * 0.5f, palette[0]);
    }

    private void drawBlob(Canvas canvas, int index, float cx, float cy, float r, int color) {
        RadialGradient shader = blobShaders[index];
        if (shader == null || blobColors[index] != color) {
            blobColors[index] = color;
            blobShaders[index] = shader = new RadialGradient(0, 0, 1, new int[]{color, ColorUtils.setAlphaComponent(color, 0x80), color & 0x00FFFFFF},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        blobMatrix.setScale(r, r);
        blobMatrix.postTranslate(cx, cy);
        shader.setLocalMatrix(blobMatrix);
        blobPaint.setShader(shader);
        canvas.drawCircle(cx, cy, r, blobPaint);
    }
    // endregion
}
