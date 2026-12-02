/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

/**
 * The refresh rate of the app's windows (main one, sheets, dialogs). Since 3.5.4-beta12 Android picks it (adaptive:
 * fast while things move, slow on a still screen — a pinned 120 Hz cost a lot of battery); the setting
 * «Максимальная частота экрана» pins the screen's fastest mode again (not while the phone saves battery). The
 * animations learn the real rate as soon as the screen switches.
 */
public final class SolegramRefreshRate {

    private static boolean listening;

    private SolegramRefreshRate() {
    }

    /** The display mode with the highest refresh rate at the current resolution, or null. */
    @Nullable
    private static Display.Mode fastestMode(Display display) {
        if (Build.VERSION.SDK_INT < 23 || display == null) {
            return null;
        }
        final Display.Mode current = display.getMode();
        Display.Mode best = current;
        for (Display.Mode m : display.getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth() && m.getPhysicalHeight() == current.getPhysicalHeight()
                && m.getRefreshRate() > best.getRefreshRate() + 0.1f) {
                best = m;
            }
        }
        return best;
    }

    /**
     * The window's refresh rate. By default Android chooses (high while something moves or the finger is on the
     * screen, low on a still screen: much less battery). With «Максимальная частота экрана» on and no battery saving,
     * the window asks for the screen's fastest mode all the time, as before 3.5.4-beta12.
     */
    public static void apply(@Nullable Window window) {
        if (window == null) {
            return;
        }
        try {
            final boolean max = SolegramConfig.maxRefreshRate && !SolegramPower.saving();
            final WindowManager.LayoutParams params = window.getAttributes();
            boolean changed = false;
            if (max) {
                final Display display = Build.VERSION.SDK_INT >= 30 ? window.getContext().getDisplay()
                    : ((WindowManager) window.getContext().getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
                final Display.Mode mode = fastestMode(display);
                if (mode != null && params.preferredDisplayModeId != mode.getModeId()) {
                    params.preferredDisplayModeId = mode.getModeId();
                    changed = true;
                }
                final float rate = mode != null ? mode.getRefreshRate() : AndroidUtilities.screenMaxRefreshRate;
                if (Math.abs(params.preferredRefreshRate - rate) > 0.1f) {
                    params.preferredRefreshRate = rate;
                    changed = true;
                }
            } else {
                if (params.preferredDisplayModeId != 0) {
                    params.preferredDisplayModeId = 0;
                    changed = true;
                }
                if (params.preferredRefreshRate != 0) {
                    params.preferredRefreshRate = 0;
                    changed = true;
                }
            }
            if (changed) {
                window.setAttributes(params);
            }
            if (Build.VERSION.SDK_INT >= 35) {
                try {
                    // Android 15+: keep the top rate only when asked; the rate still jumps up at once on touch
                    window.setFrameRatePowerSavingsBalanced(!max);
                    window.setFrameRateBoostOnTouchEnabled(true);
                    window.getDecorView().setRequestedFrameRate(max ? android.view.View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
                        : android.view.View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
                } catch (Throwable ignore) {
                }
            }
            listen();
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** Animations that step by the frame time follow the rate the screen really runs at. */
    private static void listen() {
        if (listening || Build.VERSION.SDK_INT < 23) {
            return;
        }
        listening = true;
        try {
            final DisplayManager dm = (DisplayManager) ApplicationLoader.applicationContext.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) {
                return;
            }
            dm.registerDisplayListener(new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId != Display.DEFAULT_DISPLAY) {
                        return;
                    }
                    final Display d = dm.getDisplay(displayId);
                    if (d != null) {
                        final float rate = d.getRefreshRate();
                        if (rate > 1) {
                            AndroidUtilities.screenRefreshRate = rate;
                            AndroidUtilities.screenRefreshTime = 1000 / rate;
                            AndroidUtilities.screenMaxRefreshRate = Math.max(AndroidUtilities.screenMaxRefreshRate, rate);
                        }
                    }
                }
            }, null);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
}
