/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LiteMode;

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
}
