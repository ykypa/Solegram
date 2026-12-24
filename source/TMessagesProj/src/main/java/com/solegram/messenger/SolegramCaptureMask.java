/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.app.Activity;
import android.os.Build;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;

import java.util.function.Consumer;

/**
 * Hides the own phone number (and, by the settings, the username, bio and birthday) on the own profile and the settings
 * header while the screen is being recorded (Android 15+ tells the app when its window is recorded), and from the moment a
 * screenshot of them is taken (Android 14+ tells the app only after the shot) until the person leaves the screen or taps
 * «Show». One watcher per screen, started in onResume and stopped in onPause.
 */
public final class SolegramCaptureMask {

    private SolegramCaptureMask() {
    }

    // the last recording state any watcher heard (kept between screens: the next watcher re-reads it at once)
    private static boolean recording;
    private static boolean afterShot;
    private static Watch shotBy;

    /** Whether own data must be hidden right now (any reason). */
    public static boolean active() {
        return SolegramConfig.captureMask && (recording || afterShot);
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

    /** «Show» after a screenshot: the data comes back until the next screenshot. */
    public static void reveal() {
        afterShot = false;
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
    }

    /**
     * @param changed called on the UI thread when the hiding turns on or off (re-show the data)
     * @param shot    called on the UI thread after a screenshot that turned the hiding on (offer «Show»)
     */
    public static Watch start(Activity activity, Runnable changed, Runnable shot) {
        if (activity == null || !SolegramConfig.captureMask) {
            return null;
        }
        final Watch w = new Watch(activity, changed, shot);
        w.on = true;
        try {
            if (Build.VERSION.SDK_INT >= 35) {
                // the starting state comes synchronously (we are on the UI thread), later changes are posted
                w.recordingCallback = Api35.add(activity, visible -> recordingState(w, visible), visible -> AndroidUtilities.runOnUIThread(() -> recordingState(w, visible)));
            }
            if (Build.VERSION.SDK_INT >= 34) {
                w.shotCallback = Api34.add(activity, () -> AndroidUtilities.runOnUIThread(() -> {
                    if (!w.on || !SolegramConfig.captureMask) {
                        return;
                    }
                    final boolean was = active();
                    afterShot = true;
                    shotBy = w;
                    if (!was) {
                        if (w.changed != null) {
                            w.changed.run();
                        }
                        if (w.shot != null) {
                            w.shot.run();
                        }
                    }
                }));
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        // the screen shows what is true now (also after coming back from another screen)
        if (w.changed != null) {
            w.changed.run();
        }
        return w;
    }

    private static void recordingState(Watch w, boolean visible) {
        if (!w.on) {
            return; // a change posted before the screen went away
        }
        if (recording != visible) {
            recording = visible;
            if (w.changed != null) {
                w.changed.run();
            }
        }
    }

    /** The screen goes away: the watcher stops; the after-screenshot hiding ends with it. */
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
        // the hiding that a screenshot of THIS screen turned on ends with it; the recording state stays known
        if (shotBy == w) {
            shotBy = null;
            afterShot = false;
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
