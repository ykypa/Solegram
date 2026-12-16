/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.view.View;

import org.telegram.messenger.FileLog;

import java.lang.reflect.Method;
import java.util.ArrayList;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** In-process hooks (AliuHook) for options Telegram has no single switch for. */
public final class SystemHooksImpl implements Solegram.SystemHooks {

    private final ArrayList<XC_MethodHook.Unhook> vibrationUnhooks = new ArrayList<>();
    private boolean vibrationFailed;

    @Override
    public synchronized void setVibrationDisabled(boolean disabled) {
        // the vibration settings (SolegramHaptics) need the hooks unless everything is the system's own
        if (!SolegramHaptics.needsHooks() || vibrationFailed || !vibrationUnhooks.isEmpty()) {
            // Hooks stay installed once added and read the settings on every call, so changes are instant.
            return;
        }
        XC_MethodHook haptics = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                final Object[] args = param.args;
                if (args == null || args.length == 0 || !(args[0] instanceof Integer)) {
                    return;
                }
                final int constant = (Integer) args[0];
                final int flags = args != null && args.length > 1 && args[1] instanceof Integer ? (Integer) args[1] : 0;
                final Boolean handled = SolegramHaptics.onPerform(param.thisObject instanceof View ? (View) param.thisObject : null, constant, flags);
                if (handled != null) {
                    param.setResult(handled);
                }
            }
        };
        XC_MethodHook vibrator = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (SolegramHaptics.blocksVibrate()) {
                    param.setResult(null);
                }
            }
        };
        // a native crash while hooking can't be caught: a mark is left before it and cleared after it, so if the app
        // died there, the next start leaves the hooks off (the phone's own vibration) instead of crashing again
        final android.content.SharedPreferences marks = org.telegram.messenger.ApplicationLoader.applicationContext
            .getSharedPreferences("solegram_hooks", android.content.Context.MODE_PRIVATE);
        if (marks.getBoolean("hapticHooking", false)) {
            vibrationFailed = true;
            FileLog.e("Solegram: vibration hooks skipped (the last attempt did not finish)");
            return;
        }
        marks.edit().putBoolean("hapticHooking", true).commit();
        try {
            for (Method m : View.class.getDeclaredMethods()) {
                if (m.getName().equals("performHapticFeedback") && m.getReturnType() == boolean.class) {
                    vibrationUnhooks.add(XposedBridge.hookMethod(m, haptics));
                }
            }
            hookVibrate("android.os.SystemVibrator", vibrator);
            hookVibrate("android.os.Vibrator", vibrator);
        } catch (Throwable e) {
            vibrationFailed = true;
            FileLog.e(e);
        }
        marks.edit().putBoolean("hapticHooking", false).commit();
    }

    private void hookVibrate(String className, XC_MethodHook hook) {
        Class<?> cls;
        try {
            cls = Class.forName(className);
        } catch (Throwable e) {
            return;
        }
        for (Method m : cls.getDeclaredMethods()) {
            if (!m.getName().equals("vibrate") || m.getReturnType() != void.class || java.lang.reflect.Modifier.isAbstract(m.getModifiers())) {
                continue;
            }
            try {
                vibrationUnhooks.add(XposedBridge.hookMethod(m, hook));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }
}
