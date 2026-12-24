/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.app.Activity;
import android.os.Build;
import android.os.SystemClock;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;

import java.util.function.Consumer;

/**
 * Own phone number (and, by the settings, the username, bio and birthday) on the own profile and the settings header are
 * HIDDEN BY DEFAULT, so neither a screenshot nor a screen recording can catch them: Android lets no app delay or edit a
 * screenshot (it only reports one AFTER it was taken), so the data has to be hidden before. A tap shows it for a few
 * seconds; while the screen is recorded (Android 15+) it is not shown at all, and a screenshot (Android 14+) hides it
 * again at once. One watcher per screen, started in onResume and stopped in onPause.
 */
public final class SolegramCaptureMask {

    private SolegramCaptureMask() {
    }

    /** How long a tap shows the data. */
    private static final long REVEAL_MS = 6000;

    public static final int REVEALED = 0;
    public static final int REFUSED_RECORDING = 1;
    public static final int NOT_HIDDEN = 2;

    // the last recording state any watcher heard (kept between screens: the next watcher re-reads it at once)
    private static boolean recording;
    private static long revealedUntil;
    private static Watch revealedBy;
    private static Runnable hideLater;
    // every screen whose watcher is on (Telegram resumes the next screen before it pauses the previous one)
    private static final java.util.ArrayList<Watch> watches = new java.util.ArrayList<>();

    private static void fireAll() {
        for (Watch w : new java.util.ArrayList<>(watches)) {
            w.fire();
        }
    }

    private static boolean revealed() {
        return !recording && SystemClock.uptimeMillis() < revealedUntil;
    }

    /** Whether own data must be hidden right now. */
    public static boolean active() {
        return SolegramConfig.captureMask && !revealed();
    }

    public static boolean phone() {
        return active() && SolegramConfig.captureHidePhone;
    }

    public static boolean username() {
        return active() && SolegramConfig.captureHideUsername;
    }

    public static boolean bio() {
        return active() && SolegramConfig.captureHideBio;
    }

    public static boolean birthday() {
        return active() && SolegramConfig.captureHideBirthday;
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

    /** A tap on hidden data: shows it for a few seconds (the screen re-shows itself through its watcher). */
    public static int reveal(Watch w) {
        if (!SolegramConfig.captureMask || w == null || !w.on) {
            return NOT_HIDDEN;
        }
        if (recording) {
            return REFUSED_RECORDING;
        }
        revealedUntil = SystemClock.uptimeMillis() + REVEAL_MS;
        revealedBy = w;
        cancelHide();
        hideLater = () -> {
            hideLater = null;
            hideNow();
        };
        AndroidUtilities.runOnUIThread(hideLater, REVEAL_MS);
        w.fire();
        return REVEALED;
    }

    private static void cancelHide() {
        if (hideLater != null) {
            AndroidUtilities.cancelRunOnUIThread(hideLater);
            hideLater = null;
        }
    }

    /** Hidden again: every screen showing own data re-shows itself. */
    private static void hideNow() {
        cancelHide();
        final boolean was = revealedUntil != 0;
        revealedUntil = 0;
        revealedBy = null;
        if (was) {
            fireAll();
        }
    }

    /** A screen showing own data: what it hears about recording / screenshots. */
    public static final class Watch {
        private final Activity activity;
        private final Runnable changed;
        private final Runnable shot;
        private Object recordingCallback, shotCallback;
        private boolean on;

        Watch(Activity activity, Runnable changed, Runnable shot) {
            this.activity = activity;
            this.changed = changed;
            this.shot = shot;
        }

        void fire() {
            if (on && changed != null) {
                changed.run();
            }
        }
    }

    /**
     * @param changed called on the UI thread when the data is hidden or shown (re-show it)
     * @param shot    called on the UI thread after a screenshot hid data that a tap had shown
     */
    public static Watch start(Activity activity, Runnable changed, Runnable shot) {
        if (activity == null || !SolegramConfig.captureMask) {
            return null;
        }
        // a new screen always starts hidden (a reveal made on the previous screen ends here)
        hideNow();
        final Watch w = new Watch(activity, changed, shot);
        w.on = true;
        watches.add(w);
        try {
            if (Build.VERSION.SDK_INT >= 35) {
                // the starting state comes synchronously (we are on the UI thread), later changes are posted
                w.recordingCallback = Api35.add(activity, visible -> recordingState(w, visible), visible -> AndroidUtilities.runOnUIThread(() -> recordingState(w, visible)));
            }
            if (Build.VERSION.SDK_INT >= 34) {
                w.shotCallback = Api34.add(activity, () -> AndroidUtilities.runOnUIThread(() -> {
                    if (!w.on || !SolegramConfig.captureMask || !revealed()) {
                        return;
                    }
                    hideNow();
                    if (w.shot != null) {
                        w.shot.run();
                    }
                }));
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        // the screen shows what is true now (also after coming back from another screen)
        w.fire();
        return w;
    }

    private static void recordingState(Watch w, boolean visible) {
        if (!w.on) {
            return; // a change posted before the screen went away
        }
        if (recording != visible) {
            recording = visible;
            if (visible) {
                revealedUntil = 0; // a recording never shows what a tap opened
                revealedBy = null;
                cancelHide();
            }
            fireAll();
        }
    }

    /** The screen goes away: the watcher stops; whatever a tap showed is hidden again. */
    public static void stop(Watch w) {
        if (w == null) {
            return;
        }
        try {
            if (w.recordingCallback != null && Build.VERSION.SDK_INT >= 35) {
                Api35.remove(w.activity, w.recordingCallback);
            }
            if (w.shotCallback != null && Build.VERSION.SDK_INT >= 34) {
                Api34.remove(w.activity, w.shotCallback);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        w.recordingCallback = null;
        w.shotCallback = null;
        w.on = false;
        watches.remove(w);
        if (revealedUntil != 0) {
            hideNow(); // whatever a tap showed is hidden on every screen still showing own data
        }
    }

    @RequiresApi(35)
    private static final class Api35 {
        static Object add(Activity activity, Consumer<Boolean> now, Consumer<Boolean> later) {
            final WindowManager wm = activity.getWindowManager();
            final Consumer<Integer> callback = state -> later.accept(state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE);
            final int state = wm.addScreenRecordingCallback(activity.getMainExecutor(), callback);
            now.accept(state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE);
            return callback;
        }

        @SuppressWarnings("unchecked")
        static void remove(Activity activity, Object callback) {
            activity.getWindowManager().removeScreenRecordingCallback((Consumer<Integer>) callback);
        }
    }

    @RequiresApi(34)
    private static final class Api34 {
        static Object add(Activity activity, Runnable onShot) {
            final Activity.ScreenCaptureCallback callback = onShot::run;
            activity.registerScreenCaptureCallback(activity.getMainExecutor(), callback);
            return callback;
        }

        static void remove(Activity activity, Object callback) {
            activity.unregisterScreenCaptureCallback((Activity.ScreenCaptureCallback) callback);
        }
    }
}
