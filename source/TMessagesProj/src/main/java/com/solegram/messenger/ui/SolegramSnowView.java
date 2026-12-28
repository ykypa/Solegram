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
    /** Three crystal snowflakes (six arms: plain, with side branches, with plates at the tips). */
    private static final Bitmap[] crystals = new Bitmap[3];

    private final int mode;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Random random = new Random();
    private float[] x, y, size, speed, sway, phase, alpha, rot, spin, flutter;
    private int[] kind;
    private int count;
    private long lastTime;
    /** When this snow started: its own clock starts at 0 so the sway keeps full precision (float uptime stepped). */
    private long startTime;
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
        rot = new float[count];
        spin = new float[count];
        flutter = new float[count];
        kind = new int[count];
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
        // far ones are soft specks; nearer ones are crystals that turn slowly as they fall
        kind[i] = depth < 0.35f || random.nextFloat() < 0.25f ? 0 : 1 + random.nextInt(3);
        if (kind[i] != 0) {
            size[i] *= 1.35f + 0.5f * random.nextFloat();
            alpha[i] = Math.min(1f, alpha[i] * 1.1f);
        }
        rot[i] = random.nextFloat() * 360f;
        spin[i] = (random.nextBoolean() ? 1 : -1) * (12f + 40f * random.nextFloat());
        flutter[i] = 0.8f + 1.6f * random.nextFloat();
        x[i] = random.nextFloat() * w;
        y[i] = anywhere ? random.nextFloat() * h : -size[i] * 2 - random.nextFloat() * AndroidUtilities.dp(40);
    }

    private static Bitmap crystal(int k) {
        if (crystals[k] != null) {
            return crystals[k];
        }
        final int s = 96;
        final float c = s / 2f, R = s * 0.44f;
        final Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        final Canvas cv = new Canvas(b);
        final Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
        glowP.setShader(new RadialGradient(c, c, R, new int[]{0x55FFFFFF, 0x18E8F2FF, 0x00E8F2FF}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(c, c, R, glowP);
        final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(0xFFFFFFFF);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeWidth(s * 0.045f);
        for (int a = 0; a < 6; a++) {
            cv.save();
            cv.rotate(a * 60f, c, c);
            cv.drawLine(c, c, c, c - R, line);
            if (k == 1) {
                // two pairs of side branches
                for (float f : new float[]{0.45f, 0.7f}) {
                    final float by = c - R * f, bl = R * (0.42f - f * 0.25f);
                    cv.drawLine(c, by, c - bl * 0.8f, by - bl * 0.75f, line);
                    cv.drawLine(c, by, c + bl * 0.8f, by - bl * 0.75f, line);
                }
            } else if (k == 2) {
                // a small chevron near the tip and a dot at the end
                final float by = c - R * 0.62f, bl = R * 0.2f;
                cv.drawLine(c, by, c - bl, by - bl, line);
                cv.drawLine(c, by, c + bl, by - bl, line);
                final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
                dotP.setColor(0xFFFFFFFF);
                cv.drawCircle(c, c - R, s * 0.04f, dotP);
            } else {
                // a short fork at the middle
                final float by = c - R * 0.55f, bl = R * 0.26f;
                cv.drawLine(c, by, c - bl * 0.7f, by - bl, line);
                cv.drawLine(c, by, c + bl * 0.7f, by - bl, line);
            }
            cv.restore();
        }
        final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
        core.setColor(0xFFFFFFFF);
        cv.drawCircle(c, c, s * 0.06f, core);
        crystals[k] = b;
        return b;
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
        if (startTime == 0) {
            startTime = now;
        }
        final double t = (now - startTime) / 1000.0;
        final float wind = AndroidUtilities.dp(6) * (float) Math.sin(t * 0.13) + AndroidUtilities.dp(3);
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
            // a lazy sway plus a quicker small flutter: drifting, not swinging like a pendulum
            final double sw = t * (0.45 + speed[i] / AndroidUtilities.dp(110)) + phase[i];
            final float cx = x[i] + sway[i] * (float) (Math.sin(sw) * 0.8 + Math.sin(sw * 2.7 + phase[i]) * 0.2);
            final float cy = y[i] + AndroidUtilities.dp(1.5f) * (float) Math.sin(t * flutter[i] + phase[i]);
            final float r = size[i];
            rot[i] += spin[i] * dt;
            if (drawFlakes) {
                paint.setAlpha((int) (255 * alpha[i]));
                if (kind[i] == 0) {
                    dst.set(cx - r, cy - r, cx + r, cy + r);
                    canvas.drawBitmap(b, null, dst, paint);
                } else {
                    dst.set(-r, -r, r, r);
                    canvas.save();
                    canvas.translate(cx, cy);
                    canvas.rotate(rot[i]);
                    // a turning flake tilts a little: it looks thinner along one axis now and then
                    canvas.scale(1f, 0.82f + 0.18f * (float) Math.abs(Math.cos(Math.toRadians(rot[i] * 0.7f))));
                    canvas.drawBitmap(crystal(kind[i] - 1), null, dst, paint);
                    canvas.restore();
                }
            }
        }
        if (!drawFlakes) {
            postInvalidateDelayed(600); // only looks again now and then, until the chat is left
        } else if (still) {
            postInvalidateDelayed(1000); // Battery Saver: still, but notices when it is turned off
        } else {
            if (mode == CHAT) {
                postInvalidateOnAnimation(); // the chat's snow moves at the screen's own rate: smooth
            } else {
                SolegramPower.nextFrame(this);
            }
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
