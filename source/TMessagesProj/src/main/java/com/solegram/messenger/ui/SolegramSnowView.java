package com.solegram.messenger.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.AnimationUtils;

import com.solegram.messenger.SolegramNewYear;
import com.solegram.messenger.SolegramPower;

import org.telegram.messenger.AndroidUtilities;

import java.util.Random;

/**
 * Falling snow for the New Year mode: soft flakes in three depths (far ones small, slow and faint; near ones bigger and
 * faster), each swaying on its own, with a light shared wind. CHAT sits behind the messages (over the wallpaper);
 * APP lies over the whole app, sparser and fainter, and never takes a touch. Frames come from the shared ambient grid
 * (not the screen's top rate); with Battery Saver the snow stands still.
 */
public class SolegramSnowView extends View {

    public static final int CHAT = 0, APP = 1;

    private static Bitmap flakeBitmap;

    private final int mode;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Random random = new Random();
    private float[] x, y, size, speed, sway, phase, alpha;
    private int count;
    private long lastTime;
    private int lastW, lastH;
    private boolean shown;

    public SolegramSnowView(Context context, int mode) {
        super(context);
        this.mode = mode;
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        update();
    }

    /** Shows or hides the snow by the New Year settings. */
    public void update() {
        shown = mode == CHAT ? SolegramNewYear.chatSnow() : SolegramNewYear.appSnow();
        setVisibility(shown ? VISIBLE : GONE);
        if (shown) {
            lastTime = 0;
            invalidate();
        }
    }

    private static Bitmap flake() {
        if (flakeBitmap == null) {
            final int s = 48;
            flakeBitmap = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(s / 2f, s / 2f, s / 2f,
                new int[]{0xFFFFFFFF, 0xF2FFFFFF, 0x80F4F8FF, 0x00F4F8FF},
                new float[]{0f, 0.35f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            new Canvas(flakeBitmap).drawCircle(s / 2f, s / 2f, s / 2f, p);
        }
        return flakeBitmap;
    }

    private void seed(int w, int h) {
        final float area = w * (float) h / (AndroidUtilities.dp(1) * AndroidUtilities.dp(1));
        // flakes per screen: a phone screen (~360×780 dp) gets ~90 in chats, ~45 over the app
        count = Math.max(12, Math.min(mode == CHAT ? 140 : 70, (int) (area / (mode == CHAT ? 3100 : 6200))));
        x = new float[count];
        y = new float[count];
        size = new float[count];
        speed = new float[count];
        sway = new float[count];
        phase = new float[count];
        alpha = new float[count];
        for (int i = 0; i < count; i++) {
            respawn(i, w, h, true);
        }
    }

    private void respawn(int i, int w, int h, boolean anywhere) {
        // depth: 0 far … 1 near (fewer near ones)
        final float depth = (float) Math.pow(random.nextFloat(), 1.7);
        final float scale = mode == CHAT ? 1f : 0.8f;
        size[i] = AndroidUtilities.dp(1.4f + 3.4f * depth) * scale;
        speed[i] = AndroidUtilities.dp(14 + 46 * depth) * (0.85f + 0.3f * random.nextFloat());
        sway[i] = AndroidUtilities.dp(4 + 12 * depth) * (0.6f + 0.8f * random.nextFloat());
        phase[i] = random.nextFloat() * 6.2832f;
        alpha[i] = (0.35f + 0.6f * depth) * (mode == CHAT ? 0.95f : 0.6f);
        x[i] = random.nextFloat() * w;
        y[i] = anywhere ? random.nextFloat() * h : -size[i] * 2 - random.nextFloat() * AndroidUtilities.dp(40);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!shown) {
            return;
        }
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (x == null || w != lastW || h != lastH) {
            lastW = w;
            lastH = h;
            seed(w, h);
        }
        final boolean still = SolegramPower.saving();
        final long now = AnimationUtils.currentAnimationTimeMillis();
        float dt = lastTime == 0 ? 0 : Math.min(0.05f, (now - lastTime) / 1000f);
        lastTime = now;
        if (still) {
            dt = 0;
        }
        final float t = now / 1000f;
        final float wind = AndroidUtilities.dp(6) * (float) Math.sin(t * 0.13f) + AndroidUtilities.dp(3);
        final Bitmap b = flake();
        final boolean drawFlakes = !hiddenByChat();
        for (int i = 0; i < count; i++) {
            y[i] += speed[i] * dt;
            x[i] += wind * dt * (0.4f + speed[i] / AndroidUtilities.dp(60));
            if (y[i] - size[i] > h) {
                respawn(i, w, h, false);
            }
            if (x[i] < -size[i] * 2) {
                x[i] += w + size[i] * 4;
            } else if (x[i] > w + size[i] * 2) {
                x[i] -= w + size[i] * 4;
            }
            final float cx = x[i] + sway[i] * (float) Math.sin(t * (0.6f + speed[i] / AndroidUtilities.dp(80)) + phase[i]);
            final float r = size[i];
            dst.set(cx - r, y[i] - r, cx + r, y[i] + r);
            if (drawFlakes) {
                paint.setAlpha((int) (255 * alpha[i]));
                canvas.drawBitmap(b, null, dst, paint);
            }
        }
        if (!drawFlakes) {
            postInvalidateDelayed(600); // only looks again now and then, until the chat is left
        } else if (!still) {
            SolegramPower.nextFrame(this);
        }
    }

    private final org.telegram.messenger.NotificationCenter.NotificationCenterDelegate settings = (id, account, args) -> {
        if (args.length > 0 && "newyear".equals(args[0])) {
            update();
        }
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        org.telegram.messenger.NotificationCenter.getGlobalInstance().addObserver(settings, org.telegram.messenger.NotificationCenter.solegramSettingsChanged);
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        org.telegram.messenger.NotificationCenter.getGlobalInstance().removeObserver(settings, org.telegram.messenger.NotificationCenter.solegramSettingsChanged);
    }

    /** The app-wide snow steps aside in a chat that has its own snow behind the messages. */
    private boolean hiddenByChat() {
        if (mode != APP || !SolegramNewYear.chatSnow()) {
            return false;
        }
        final org.telegram.ui.ActionBar.BaseFragment top = org.telegram.ui.LaunchActivity.getSafeLastFragment();
        return top instanceof org.telegram.ui.ChatActivity;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            lastTime = 0;
            invalidate();
        }
    }
}
