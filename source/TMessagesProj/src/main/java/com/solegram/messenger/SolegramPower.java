/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

import java.lang.ref.WeakReference;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;

/**
 * Whether the phone is saving battery: Android's Battery Saver is on, or Telegram's own power saving kicked in on a
 * low battery. Solegram's decorations (name effects, floating gift bubbles, the screen's top refresh rate) step back
 * then. Read often from drawing code, so the answer is kept for two seconds.
 */
public final class SolegramPower {

    private static long checkedAt;
    private static boolean saving;

    private SolegramPower() {
    }

    public static boolean saving() {
        final long now = SystemClock.uptimeMillis();
        if (checkedAt == 0 || now - checkedAt > 2000) {
            checkedAt = now;
            saving = compute();
        }
        return saving;
    }

    private static boolean compute() {
        try {
            final PowerManager pm = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isPowerSaveMode()) {
                return true;
            }
        } catch (Throwable ignore) {
        }
        try {
            return LiteMode.isPowerSaverApplied();
        } catch (Throwable ignore) {
            return false;
        }
    }

    // region ambient frames

    /**
     * Milliseconds between frames of a decoration that keeps moving on its own (a flame, a wave, drifting bubbles):
     * 60 a second (a 90/120 Hz screen no longer redraws the whole window at its top rate for them), 30 on a weak
     * phone, 20 while saving battery. Touch-driven motion is not meant for this: it keeps the screen's own rate.
     */
    public static float ambientInterval() {
        float target = 60f;
        if (saving()) {
            target = 20f;
        } else {
            try {
                if (SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW) {
                    target = 30f;
                }
            } catch (Throwable ignore) {
            }
        }
        // a whole number of screen frames, so the ticks are evenly spaced (60/s on 90 or 144 Hz alternated 1 and 2
        // frames = judder): 60 Hz → every frame, 90 → every frame, 120 → every 2nd, 144 → every 2nd (72/s)
        final float rate = Math.max(30f, AndroidUtilities.screenRefreshRate);
        final int frames = Math.max(1, (int) Math.floor(rate / target + 0.01f));
        return frames * 1000f / rate;
    }

    /**
     * Asks for the next frame of an ambient animation (call it where the view would call postInvalidateOnAnimation).
     * Every such animation ticks on one shared grid, so several of them on a screen redraw in the same frames instead
     * of each pulling the window through a redraw at its own moment. Nothing happens for a detached view.
     */
    public static void nextFrame(View view) {
        if (view == null || !view.isAttachedToWindow()) {
            return;
        }
        Object tag = view.getTag(TAG_AMBIENT);
        Ambient a;
        if (tag instanceof Ambient) {
            a = (Ambient) tag;
        } else {
            a = new Ambient(view);
            view.setTag(TAG_AMBIENT, a);
        }
        a.drawnSlot = slot(SystemClock.uptimeMillis(), ambientInterval());
        if (!a.posted) {
            a.posted = true;
            view.postOnAnimation(a);
        }
    }

    /** A resource id used only as a view tag key. */
    private static final int TAG_AMBIENT = org.telegram.messenger.R.id.sg_ambient_frame;

    private static long slot(long now, float interval) {
        // half a screen frame of slack: a frame that comes a little early still counts as the next slot
        final float half = 500f / Math.max(30f, AndroidUtilities.screenRefreshRate);
        return (long) ((now + half) / interval);
    }

    private static final class Ambient implements Runnable {
        final WeakReference<View> ref;
        long drawnSlot;
        boolean posted;

        Ambient(View view) {
            ref = new WeakReference<>(view);
        }

        @Override
        public void run() {
            posted = false;
            final View view = ref.get();
            if (view == null || !view.isAttachedToWindow()) {
                return;
            }
            if (slot(SystemClock.uptimeMillis(), ambientInterval()) > drawnSlot) {
                view.invalidate();
            } else {
                posted = true;
                view.postOnAnimation(this); // wait for the grid's next tick (costs a vsync callback, not a redraw)
            }
        }
    }

    // endregion
}
