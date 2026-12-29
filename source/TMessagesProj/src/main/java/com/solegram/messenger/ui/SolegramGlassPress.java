/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.solegram.messenger.SolegramGlass;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

/**
 * Material glass press: the glass button under a finger swells on a spring and shows a soft light where it is touched,
 * then springs back. The glass is mostly drawn by a parent, not by the view that takes the click, so the touch is only
 * watched (from {@link SolegramFluidTouch#onTouch}, every window) and matched to the glass by its rect on the screen.
 * Only scaled at draw time ({@link BlurredBackgroundDrawable#draw}): the bounds, captures and lens sources stay as they are.
 */
public final class SolegramGlassPress {

    private static final float PRESSED_SCALE = 1.075f;
    private static final ArrayList<WeakReference<BlurredBackgroundDrawable>> live = new ArrayList<>();
    private static int addsSincePrune;

    private static BlurredBackgroundDrawable pressed;
    private static float downX, downY;
    private static final Rect tmpRect = new Rect();
    private static final int[] tmpLoc = new int[2];

    /** A glass drawable drawn by {@code host}: it may be pressed from now on. */
    public static void register(BlurredBackgroundDrawable drawable) {
        if (drawable == null) {
            return;
        }
        live.add(new WeakReference<>(drawable));
        if (++addsSincePrune > 64) {
            addsSincePrune = 0;
            for (int i = live.size() - 1; i >= 0; i--) {
                if (live.get(i).get() == null) {
                    live.remove(i);
                }
            }
        }
    }

    public static boolean enabled() {
        return SolegramGlass.material() && LiteMode.isEnabled(LiteMode.FLAGS_CHAT);
    }

    private static View root;

    /** {@code window} is the root view of the window the touch is in: only glass in that window may be pressed. */
    public static void onTouch(View window, MotionEvent event) {
        root = window;
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            release();
            if (!enabled()) {
                return;
            }
            final BlurredBackgroundDrawable d = find(event.getRawX(), event.getRawY());
            if (d != null) {
                downX = event.getRawX();
                downY = event.getRawY();
                press(d, event.getRawX(), event.getRawY());
            }
        } else if (pressed != null) {
            if (action == MotionEvent.ACTION_MOVE) {
                if (!screenRect(pressed, tmpRect)) {
                    release();
                    return;
                }
                final int out = AndroidUtilities.dp(18);
                final float x = event.getRawX(), y = event.getRawY();
                if (x < tmpRect.left - out || x > tmpRect.right + out || y < tmpRect.top - out || y > tmpRect.bottom + out) {
                    release(); // the finger left the button (or the list under it scrolls)
                } else {
                    pressed.sgLightTo(x - tmpRect.left + pressed.sgBoundsLeft(), y - tmpRect.top + pressed.sgBoundsTop());
                    invalidate(pressed);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
                release();
            }
        }
    }

    /** The smallest pressable glass under the point (a button over a panel wins). */
    private static BlurredBackgroundDrawable find(float x, float y) {
        BlurredBackgroundDrawable best = null;
        long bestArea = Long.MAX_VALUE;
        final int maxH = AndroidUtilities.dp(72);
        final int maxW = Math.min(AndroidUtilities.dp(280), (int) (AndroidUtilities.displaySize.x * 0.72f));
        for (int i = live.size() - 1; i >= 0; i--) {
            final BlurredBackgroundDrawable d = live.get(i).get();
            if (d == null) {
                live.remove(i);
                continue;
            }
            if (!d.sgPressable() || d.getAlpha() < 20 || !screenRect(d, tmpRect)) {
                continue;
            }
            final View host = d.sgHost();
            if (root != null && host != null && host.getRootView() != root) {
                continue; // glass of another window (the screen under a dialog or a sheet)
            }
            final int w = tmpRect.width(), h = tmpRect.height();
            if (w <= 0 || h <= 0 || h > maxH || w > maxW) {
                continue; // big panels (the input bar, the tab bar, sheets) are not buttons
            }
            if (tmpRect.contains((int) x, (int) y)) {
                final long area = (long) w * h;
                if (area < bestArea) {
                    bestArea = area;
                    best = d;
                }
            }
        }
        return best;
    }

    /** The glass's rect on the screen (its host shown and attached), false when it can't be pressed now. */
    private static boolean screenRect(BlurredBackgroundDrawable d, Rect out) {
        final View host = d.sgHost();
        if (host == null || !host.isAttachedToWindow() || !host.isShown() || host.getAlpha() < 0.1f) {
            return false;
        }
        d.getBoundsWithPaddingInset(out);
        if (out.isEmpty()) {
            return false;
        }
        host.getLocationOnScreen(tmpLoc);
        out.offset(tmpLoc[0], tmpLoc[1]);
        return true;
    }

    private static void press(BlurredBackgroundDrawable d, float rawX, float rawY) {
        pressed = d;
        if (screenRect(d, tmpRect)) {
            d.sgLightTo(rawX - tmpRect.left + d.sgBoundsLeft(), rawY - tmpRect.top + d.sgBoundsTop());
        }
        animate(d, PRESSED_SCALE, 1f, true);
    }

    private static void release() {
        final BlurredBackgroundDrawable d = pressed;
        pressed = null;
        if (d != null) {
            animate(d, 1f, 0f, false);
        }
    }

    private static void animate(BlurredBackgroundDrawable d, float scale, float light, boolean in) {
        SpringAnimation s = d.sgScaleSpring;
        if (s == null) {
            final FloatValueHolder holder = new FloatValueHolder(d.sgScale);
            s = new SpringAnimation(holder);
            s.setMinimumVisibleChange(androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
            s.setSpring(new SpringForce(1f));
            s.addUpdateListener((a, value, velocity) -> {
                d.sgScale = value;
                invalidate(d);
            });
            d.sgScaleSpring = s;
        }
        // in: quick and firm; out: softer, it overshoots a little below and settles (the jelly of the example)
        s.getSpring().setStiffness(in ? 900f : 420f).setDampingRatio(in ? 0.62f : 0.42f).setFinalPosition(scale);
        s.start();

        SpringAnimation l = d.sgLightSpring;
        if (l == null) {
            final FloatValueHolder holder = new FloatValueHolder(d.sgLight);
            l = new SpringAnimation(holder);
            l.setMinimumVisibleChange(androidx.dynamicanimation.animation.DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA);
            l.setSpring(new SpringForce(0f).setDampingRatio(1f));
            l.addUpdateListener((a, value, velocity) -> {
                d.sgLight = Math.max(0f, Math.min(1f, value));
                invalidate(d);
            });
            d.sgLightSpring = l;
        }
        l.getSpring().setStiffness(in ? 1100f : 160f).setFinalPosition(light);
        l.start();
    }

    private static void invalidate(BlurredBackgroundDrawable d) {
        final View host = d.sgHost();
        if (host != null) {
            host.invalidate();
            final ViewParent parent = host.getParent();
            if (parent instanceof View) {
                ((View) parent).invalidate();
            }
        }
    }

    private SolegramGlassPress() {
    }
}
