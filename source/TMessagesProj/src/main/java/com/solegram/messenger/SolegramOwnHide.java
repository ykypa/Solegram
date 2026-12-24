/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;

import java.util.ArrayList;

/**
 * Local hiding of the own data: the phone number, username, bio and birthday chosen in the settings (all off by default)
 * are shown as dots on the own profile and the settings header, on this phone only (others see the profile as usual).
 * A tap shows them for a few seconds. One watcher per screen, started in onResume and stopped in onPause.
 */
public final class SolegramOwnHide {

    private SolegramOwnHide() {
    }

    /** How long a tap shows the data. */
    private static final long REVEAL_MS = 6000;

    private static long revealedUntil;
    private static Runnable hideLater;
    // every screen whose watcher is on (Telegram resumes the next screen before it pauses the previous one)
    private static final ArrayList<Watch> watches = new ArrayList<>();

    private static boolean hidden() {
        return SystemClock.uptimeMillis() >= revealedUntil;
    }

    public static boolean phone() {
        return SolegramConfig.hidePhoneNumber && hidden();
    }

    public static boolean username() {
        return SolegramConfig.captureHideUsername && hidden();
    }

    public static boolean bio() {
        return SolegramConfig.captureHideBio && hidden();
    }

    public static boolean birthday() {
        return SolegramConfig.captureHideBirthday && hidden();
    }

    /** The same text with every letter and digit replaced by dots (spaces and signs kept, so it keeps its shape). */
    public static String dots(CharSequence text) {
        if (text == null) {
            return null;
        }
        final StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            sb.append(Character.isLetterOrDigit(c) ? '•' : c);
        }
        return sb.toString();
    }

    /** A tap on hidden data: shows it for a few seconds on every open screen. */
    public static void reveal() {
        revealedUntil = SystemClock.uptimeMillis() + REVEAL_MS;
        cancelHide();
        hideLater = () -> {
            hideLater = null;
            hideNow();
        };
        AndroidUtilities.runOnUIThread(hideLater, REVEAL_MS);
        fireAll();
    }

    private static void cancelHide() {
        if (hideLater != null) {
            AndroidUtilities.cancelRunOnUIThread(hideLater);
            hideLater = null;
        }
    }

    private static void hideNow() {
        cancelHide();
        final boolean was = revealedUntil != 0;
        revealedUntil = 0;
        if (was) {
            fireAll();
        }
    }

    private static void fireAll() {
        for (Watch w : new ArrayList<>(watches)) {
            if (w.changed != null) {
                w.changed.run();
            }
        }
    }

    /** A screen showing own data. */
    public static final class Watch {
        private final Runnable changed;

        Watch(Runnable changed) {
            this.changed = changed;
        }
    }

    /** @param changed called on the UI thread when the data is hidden or shown (re-show it) */
    public static Watch start(Runnable changed) {
        hideNow(); // a new screen always starts hidden
        final Watch w = new Watch(changed);
        watches.add(w);
        if (changed != null) {
            changed.run(); // the screen shows the current settings (they may have changed meanwhile)
        }
        return w;
    }

    public static void stop(Watch w) {
        if (w == null) {
            return;
        }
        watches.remove(w);
        if (revealedUntil != 0) {
            hideNow();
        }
    }
}
