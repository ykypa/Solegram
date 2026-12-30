/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.PlayPauseDrawable;

/**
 * Three Material glass buttons drawn on someone else's canvas (the video viewer's centre): back 10 s, play/pause, forward
 * 10 s. Side pills and a rounded square in the middle (a wide pill while paused); under the finger a button swells on a
 * spring and changes its shape (a pill squarer, the square into a pill), its neighbours make room, a soft light follows
 * the finger. The host only draws it, forwards touches (in the same coordinates it draws in) and acts on {@link #release}.
 */
public class SolegramGlassTrio {

    public static final int BACK = 0, PLAY = 1, FORWARD = 2;

    private static final float SIDE = 0.8f, MID_PLAY = 1.25f, MID_PAUSED = 1.55f;
    private final View host;
    private PlayPauseDrawable play;
    private final float[] wv = {SIDE, MID_PLAY, SIDE}, wvel = new float[3];
    private final float[] cv = {1f, 0.46f, 1f}, cvel = new float[3];
    private final float[] hv = {1f, 1f, 1f}, hvel = new float[3];
    private final RectF[] rects = {new RectF(), new RectF(), new RectF()};
    private boolean paused;
    private int pressed = -1, lastPressed = -1;
    private float lightX, lightY, light, lightVel;
    private long lastFrame;
    private boolean moving;
    private float cx, cy;
    private long drawnAt;
    private float drawnAlpha;

    private final Path path = new Path(), arrow = new Path();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
        glow = new Paint(Paint.ANTI_ALIAS_FLAG), icon = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient rimGrad;
    private RadialGradient lightGrad;
    private final android.graphics.Matrix m = new android.graphics.Matrix();
    private final RectF tmp = new RectF();

    // the host's own glass (blur + liquid lens of what is under it), one per button; null = a drawn tint only
    private org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable[] glass;
    private float offX, offY;
    private final float[] glassRadius = {-1, -1, -1};

    /** Real glass for the buttons: drawables of the host's glass factory (they refract what is under them). */
    public void setGlass(org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable[] glass) {
        this.glass = glass != null && glass.length == 3 ? glass : null;
        java.util.Arrays.fill(glassRadius, -1);
    }

    private int glassLook = Integer.MIN_VALUE;

    /** The glass settings changed (opacity, style) since the buttons' glass read its colours: read them again. */
    public void refreshGlassLook() {
        final int look = com.solegram.messenger.SolegramConfig.glassOpacity * 4 + (com.solegram.messenger.SolegramGlass.material() ? 2 : 0)
            + (com.solegram.messenger.SolegramConfig.glassOn ? 1 : 0);
        if (look == glassLook || glass == null) return;
        glassLook = look;
        for (org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable g : glass) {
            if (g != null) g.updateColors();
        }
    }

    /** The canvas is translated by this from the host's own coordinates (the glass samples in the host's). */
    public void setCanvasOffset(float x, float y) {
        offX = x;
        offY = y;
    }

    public SolegramGlassTrio(View host, PlayPauseDrawable play) {
        this.host = host;
        this.play = play;
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        text.setTypeface(AndroidUtilities.bold());
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** Made for this view and this play/pause drawable (a rebuilt viewer has new ones). */
    public boolean isFor(View host) {
        return this.host == host;
    }

    /** The play/pause drawable of the centre button now (swiping between media changes it). */
    public void setPlay(PlayPauseDrawable play) {
        if (play != null) {
            this.play = play;
        }
    }

    public void setPaused(boolean paused) {
        if (this.paused != paused) {
            this.paused = paused;
            kick();
        }
    }

    /** Drawn lately and clearly enough to be pressed. */
    public boolean isShown() {
        return drawnAlpha > 0.4f && SystemClock.uptimeMillis() - drawnAt < 250;
    }

    /** Which button is under the point (with a small margin), -1 none. */
    public int hit(float x, float y) {
        if (!isShown()) {
            return -1;
        }
        for (int i = 0; i < 3; i++) {
            final RectF r = rects[i];
            if (x >= r.left - dp(4) && x <= r.right + dp(4) && y >= r.top - dp(8) && y <= r.bottom + dp(8)) {
                return i;
            }
        }
        return -1;
    }

    public boolean press(float x, float y) {
        final int i = hit(x, y);
        if (i < 0) {
            return false;
        }
        pressed = lastPressed = i;
        lightX = x;
        lightY = y;
        host.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
        kick();
        return true;
    }

    /** False when the finger slid away (the press is dropped). */
    public boolean move(float x, float y) {
        if (pressed < 0) {
            return false;
        }
        lightX = x;
        lightY = y;
        final RectF r = rects[pressed];
        if (x < r.left - dp(24) || x > r.right + dp(24) || y < r.top - dp(32) || y > r.bottom + dp(32)) {
            pressed = -1;
            kick();
            return false;
        }
        kick();
        return true;
    }

    /** The button that was pressed (to act on), -1 when none; {@code cancel}: nothing happens. */
    public int release(boolean cancel) {
        final int which = pressed;
        pressed = -1;
        kick();
        return cancel ? -1 : which;
    }

    public boolean isPressed() {
        return pressed >= 0;
    }

    private void kick() {
        if (!moving) {
            lastFrame = 0;
        }
        moving = true;
        host.invalidate();
    }

    private float targetW(int i) {
        float w = i == 1 ? (paused ? MID_PAUSED : MID_PLAY) : SIDE;
        if (pressed >= 0) {
            w *= i == pressed ? 1.22f : 0.9f;
        }
        return w;
    }

    private float targetC(int i) {
        final boolean round = i != 1 || paused;
        if (i == pressed) {
            return round ? 0.6f : 1f;
        }
        return round ? 1f : 0.46f;
    }

    private static float spring(float[] v, float[] vel, int i, float target, float dt, float k, float ratio) {
        final float d = 2f * ratio * (float) Math.sqrt(k);
        vel[i] += (k * (target - v[i]) - d * vel[i]) * dt;
        v[i] += vel[i] * dt;
        return Math.abs(target - v[i]) + Math.abs(vel[i]) * 0.02f;
    }

    /** Draws the three buttons centred on ({@code cx}, {@code cy}) of the canvas. */
    public void draw(Canvas canvas, float cx, float cy, float alpha) {
        this.cx = cx;
        this.cy = cy;
        drawnAt = SystemClock.uptimeMillis();
        drawnAlpha = alpha;
        if (alpha <= 0.004f) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.032f, (now - lastFrame) / 1000f);
        lastFrame = now;
        float rest = dt <= 0 && moving ? 1f : 0f;
        while (dt > 0) {
            final float st = Math.min(dt, 1 / 120f);
            dt -= st;
            rest = 0;
            for (int i = 0; i < 3; i++) {
                final boolean in = i == pressed;
                rest += spring(wv, wvel, i, targetW(i), st, in ? 620f : 340f, in ? 0.62f : 0.48f);
                rest += spring(cv, cvel, i, targetC(i), st, in ? 520f : 300f, 0.55f);
                rest += spring(hv, hvel, i, in ? 1.05f : 1f, st, in ? 620f : 340f, 0.5f);
            }
            final float lt = pressed >= 0 ? 1f : 0f, lk = pressed >= 0 ? 900f : 90f;
            lightVel += (lk * (lt - light) - 2f * (float) Math.sqrt(lk) * lightVel) * st;
            light = Math.max(0f, Math.min(1f, light + lightVel * st));
            if (pressed < 0 && light < 0.01f) {
                light = 0;
                lightVel = 0;
            }
            rest += Math.abs(lt - light) * (pressed >= 0 ? 1 : 0.2f) + (pressed < 0 && light > 0 ? 1 : 0);
        }
        layout();
        final int accent = Theme.getColor(Theme.key_chats_actionBackground) | 0xFF000000;
        final int lightTone = ColorUtils.blendARGB(accent, Color.WHITE, 0.72f);
        final int deepTone = ColorUtils.blendARGB(accent, Color.WHITE, 0.08f);
        // over real glass the side icons are white (the glass is dark and clear); over the drawn tint, dark
        final int iconOnLight = glass != null ? Color.WHITE : ColorUtils.blendARGB(accent, Color.BLACK, 0.45f);
        for (int i = 0; i < 3; i++) {
            final RectF r = rects[i];
            final float radius = Math.min(r.width(), r.height()) / 2f * cv[i];
            final boolean deep = i == 1;
            drawGlass(canvas, i, r, radius, deep ? deepTone : lightTone, deep ? 0.86f : 0.74f, alpha,
                i == pressed || (pressed < 0 && i == lastPressed) ? light : 0f);
            if (i == 1) {
                final int s = dp(26);
                play.setColor(Color.WHITE);
                play.setAlpha((int) (255 * alpha));
                play.setBounds((int) (r.centerX() - s / 2f), (int) (r.centerY() - s / 2f), (int) (r.centerX() + s / 2f), (int) (r.centerY() + s / 2f));
                play.draw(canvas);
            } else {
                drawSeekIcon(canvas, r.centerX(), r.centerY(), Math.min(r.width(), r.height()), i == FORWARD, iconOnLight, alpha);
            }
        }
        moving = rest > 0.002f;
        if (moving) {
            host.postInvalidateOnAnimation();
        } else {
            lastFrame = 0;
        }
    }

    private void layout() {
        final float h = dp(64), gap = dp(10);
        final float sum = wv[0] + wv[1] + wv[2];
        float x = cx - (sum * h + 2 * gap) / 2f;
        for (int i = 0; i < 3; i++) {
            final float w = wv[i] * h, hh = h * hv[i] / 2f;
            rects[i].set(x, cy - hh, x + w, cy + hh);
            x += w + gap;
        }
    }

    private void drawGlass(Canvas canvas, int index, RectF r, float radius, int tone, float density, float alpha, float lit) {
        if (r.width() < 1 || r.height() < 1) {
            return;
        }
        if (rimGrad == null) {
            rimGrad = new LinearGradient(0, 0, 0, 1, new int[]{0x59FFFFFF, 0x1AFFFFFF, 0x0FFFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            lightGrad = new RadialGradient(0, 0, 1, new int[]{0x70FFFFFF, 0x24FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        path.rewind();
        if (glass != null && glass[index] != null) {
            // the app's own glass: blur and lens of the video under it, its tint, rim and shadow
            final org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable g = glass[index];
            final int l = Math.round(r.left + offX), t = Math.round(r.top + offY), rt = Math.round(r.right + offX), b = Math.round(r.bottom + offY);
            // (set only when changed: each change rebuilds the glass's shape and records it again)
            if (glassRadius[index] != radius) {
                glassRadius[index] = radius;
                g.setRadius(radius);
            }
            final android.graphics.Rect gb = g.getBounds();
            if (gb.left != l || gb.top != t || gb.right != rt || gb.bottom != b) {
                g.setBounds(l, t, rt, b);
            }
            g.setAlpha(Math.round(255 * alpha));
            canvas.save();
            canvas.translate(-offX, -offY);
            g.draw(canvas);
            canvas.restore();
            // the tint and the light follow the glass's own (whole-pixel) outline
            tmp.set(l - offX, t - offY, rt - offX, b - offY);
            path.addRoundRect(tmp, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(path);
            if (index == PLAY) {
                // the main button keeps the theme's colour, as a tinted glass (the video still shows through)
                fill.setShader(null);
                fill.setColor(ColorUtils.setAlphaComponent(tone, Math.round(255 * 0.5f * alpha)));
                canvas.drawRect(r, fill);
            }
            drawLight(canvas, r, alpha, lit);
            canvas.restore();
            return;
        }
        path.addRoundRect(r, radius, radius, Path.Direction.CW);
        // a soft shadow under the glass
        glow.setShader(null);
        glow.setColor(Color.TRANSPARENT);
        glow.setShadowLayer(dp(10), 0, dp(3), ColorUtils.setAlphaComponent(Color.BLACK, Math.round(0x40 * alpha)));
        canvas.save();
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            canvas.clipOutPath(path); // the shadow only outside: it would darken the translucent glass
        }
        canvas.drawPath(path, glow);
        canvas.restore();
        glow.clearShadowLayer();
        canvas.save();
        canvas.clipPath(path);
        fill.setShader(null);
        fill.setColor(ColorUtils.setAlphaComponent(tone, Math.round(255 * density * alpha)));
        canvas.drawRect(r, fill);
        drawLight(canvas, r, alpha, lit);
        canvas.restore();
        final float sw = AndroidUtilities.dpf2(1.1f), in = sw / 2f, rr = Math.max(0, radius - in);
        m.setScale(1, r.height());
        m.postTranslate(r.left, r.top);
        rimGrad.setLocalMatrix(m);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(sw);
        rim.setShader(rimGrad);
        rim.setAlpha(Math.round(255 * alpha));
        tmp.set(r.left + in, r.top + in, r.right - in, r.bottom - in);
        canvas.drawRoundRect(tmp, rr, rr, rim);
    }

    private void drawLight(Canvas canvas, RectF r, float alpha, float lit) {
        if (lit <= 0.004f) {
            return;
        }
        final float lr = Math.max(r.width(), r.height()) * 0.6f;
        m.setScale(lr, lr);
        m.postTranslate(lightX, lightY);
        lightGrad.setLocalMatrix(m);
        glow.setShader(lightGrad);
        glow.setAlpha(Math.round(255 * lit * alpha));
        canvas.drawCircle(lightX, lightY, lr, glow);
        glow.setShader(null);
    }

    /** A round arrow (back / forward) with «10» inside. */
    private void drawSeekIcon(Canvas canvas, float x, float y, float size, boolean forward, int color, float alpha) {
        final float rad = Math.min(dp(11), size * 0.3f);
        icon.setColor(color);
        icon.setAlpha(Math.round(255 * alpha));
        icon.setStrokeWidth(AndroidUtilities.dpf2(2f));
        tmp.set(x - rad, y - rad, x + rad, y + rad);
        // the usual «10 s» icon: the circle comes round (300°) into a small solid arrow head at the top centre that points
        // the way it turns (forward = clockwise, to the right; back = to the left); the gap is ahead of the head
        final float dir = forward ? 1f : -1f;
        canvas.drawArc(tmp, -90f - dir * 4f, -dir * 296f, false, icon);
        final float hs = AndroidUtilities.dpf2(3.6f), top = y - rad;
        arrow.rewind();
        arrow.moveTo(x + dir * hs * 1.15f, top);
        arrow.lineTo(x - dir * hs * 0.55f, top - hs);
        arrow.lineTo(x - dir * hs * 0.55f, top + hs);
        arrow.close();
        icon.setStyle(Paint.Style.FILL_AND_STROKE);
        icon.setStrokeJoin(Paint.Join.ROUND);
        icon.setStrokeWidth(AndroidUtilities.dpf2(1f));
        canvas.drawPath(arrow, icon);
        icon.setStyle(Paint.Style.STROKE);
        text.setColor(color);
        text.setAlpha(Math.round(255 * alpha));
        text.setTextSize(dp(9));
        canvas.drawText("10", x, y + dp(3.2f), text);
    }
}
