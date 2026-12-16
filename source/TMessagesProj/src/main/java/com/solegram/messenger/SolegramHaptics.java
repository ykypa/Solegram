/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

/**
 * The app's vibration: every haptic Telegram asks for ({@code View.performHapticFeedback}, caught by the in-process
 * hooks in SystemHooksImpl) is sorted into a kind (taps, long presses, ticks, gestures) that can be switched off, and
 * played Solegram's way — crisp system primitives (Android 11+) or a soft short pulse, at the chosen strength — or left
 * to the system. Telegram's direct vibrations (errors, calls…) can be switched off as «other». Solegram adds its own
 * moments too ({@link #event}): sending, an incoming message in the open chat, tabs, reactions, copying.
 */
public final class SolegramHaptics {

    public static final int STYLE_SYSTEM = 0, STYLE_CRISP = 1, STYLE_SOFT = 2;

    /** What a haptic is for (each can be switched off). */
    public static final int CAT_TAP = 0, CAT_LONG = 1, CAT_TICK = 2, CAT_GESTURE = 3;

    /** Solegram's own moments. */
    public static final int EVENT_SEND = 0, EVENT_INCOMING = 1, EVENT_TAB = 2, EVENT_REACTION = 3, EVENT_COPY = 4,
        EVENT_PROFILE = 5, EVENT_CHAT = 6, EVENT_SCROLL = 7, EVENT_EDGE = 8, EVENT_BACK = 9;

    /** How it feels. */
    public static final int KIND_TICK = 0, KIND_CLICK = 1, KIND_HEAVY = 2, KIND_CONFIRM = 3, KIND_REJECT = 4;

    private static Vibrator vibrator;
    private static int primitives = -1; // -1 unknown, 0 no, 1 yes
    /** Our own vibrate() on this thread (the hooked overloads let it through). */
    private static final ThreadLocal<Boolean> ownCall = new ThreadLocal<>();
    private static long lastTickAt;

    private SolegramHaptics() {
    }

    public static boolean enabled() {
        return !SolegramConfig.disableVibration;
    }

    /** Whether the hooks are needed at all (the system's own haptics everywhere need none). */
    public static boolean needsHooks() {
        return SolegramConfig.disableVibration || SolegramConfig.hapticStyle != STYLE_SYSTEM
            || !SolegramConfig.hapticTaps || !SolegramConfig.hapticLong || !SolegramConfig.hapticTicks
            || !SolegramConfig.hapticGestures || !SolegramConfig.hapticOther;
    }

    private static boolean categoryOn(int cat) {
        switch (cat) {
            case CAT_LONG:
                return SolegramConfig.hapticLong;
            case CAT_TICK:
                return SolegramConfig.hapticTicks;
            case CAT_GESTURE:
                return SolegramConfig.hapticGestures;
            default:
                return SolegramConfig.hapticTaps;
        }
    }

    private static int categoryOf(int constant) {
        switch (constant) {
            case HapticFeedbackConstants.LONG_PRESS:
            case 25: // DRAG_START
                return CAT_LONG;
            case HapticFeedbackConstants.CLOCK_TICK:
            case 5: // CALENDAR_DATE
            case 9: // TEXT_HANDLE_MOVE
            case 26: // SEGMENT_TICK
            case 27: // SEGMENT_FREQUENT_TICK
                return CAT_TICK;
            case 12: // GESTURE_START
            case 13: // GESTURE_END
            case 23: // GESTURE_THRESHOLD_ACTIVATE
            case 24: // GESTURE_THRESHOLD_DEACTIVATE
                return CAT_GESTURE;
            default:
                return CAT_TAP;
        }
    }

    private static int kindOf(int constant) {
        switch (constant) {
            case HapticFeedbackConstants.LONG_PRESS:
            case 25:
                return KIND_HEAVY;
            case HapticFeedbackConstants.CLOCK_TICK:
            case 5:
            case 9:
            case 26:
            case 27:
            case 7: // KEYBOARD_RELEASE
            case 8: // VIRTUAL_KEY_RELEASE
                return KIND_TICK;
            case 16: // CONFIRM
                return KIND_CONFIRM;
            case 17: // REJECT
                return KIND_REJECT;
            default:
                return KIND_CLICK;
        }
    }

    // region From the hooks (any thread; must never throw)

    /**
     * A view asks for a haptic. Returns null to let the system play it as usual, TRUE when it was played here or
     * dropped (the hooked call then returns at once).
     */
    public static Boolean onPerform(View view, int constant, int flags) {
        try {
            if (ownCall.get() != null) {
                return null;
            }
            if (!enabled()) {
                return Boolean.FALSE;
            }
            final int cat = categoryOf(constant);
            if (!categoryOn(cat)) {
                return Boolean.FALSE;
            }
            if (SolegramConfig.hapticStyle == STYLE_SYSTEM) {
                return null;
            }
            // before Android 13 our vibration can't be marked as a touch: the phone's «touch vibration» switch is
            // honoured here instead (unless the view asked to ignore it, as the system would)
            if (Build.VERSION.SDK_INT < 33 && (flags & HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING) == 0 && !systemTouchOn()) {
                return Boolean.FALSE;
            }
            if (view != null && (flags & HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING) == 0 && !view.isHapticFeedbackEnabled()) {
                return Boolean.FALSE;
            }
            return play(kindOf(constant)) ? Boolean.TRUE : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** A direct vibration (not a view haptic): true = drop it. */
    public static boolean blocksVibrate() {
        if (ownCall.get() != null) {
            return false;
        }
        return !enabled() || !SolegramConfig.hapticOther;
    }
    // endregion

    /** One of Solegram's own moments (off when its switch or the whole vibration is off). */
    public static void event(int event) {
        if (!enabled()) {
            return;
        }
        boolean on;
        int kind;
        switch (event) {
            case EVENT_SEND:
                on = SolegramConfig.hapticSend;
                kind = KIND_CLICK;
                break;
            case EVENT_INCOMING:
                on = SolegramConfig.hapticIncoming;
                kind = KIND_TICK;
                break;
            case EVENT_TAB:
                on = SolegramConfig.hapticTabs;
                kind = KIND_TICK;
                break;
            case EVENT_REACTION:
                on = SolegramConfig.hapticReactions;
                kind = KIND_CONFIRM;
                break;
            case EVENT_COPY:
                on = SolegramConfig.hapticCopy;
                kind = KIND_CLICK;
                break;
            case EVENT_PROFILE:
                on = SolegramConfig.hapticProfile;
                kind = KIND_CLICK;
                break;
            case EVENT_CHAT:
                on = SolegramConfig.hapticChatOpen;
                kind = KIND_TICK;
                break;
            case EVENT_SCROLL:
                on = SolegramConfig.hapticScroll;
                kind = KIND_TICK;
                break;
            case EVENT_EDGE:
                on = SolegramConfig.hapticEdge;
                kind = KIND_CLICK;
                break;
            case EVENT_BACK:
                on = SolegramConfig.hapticBack;
                kind = KIND_TICK;
                break;
            default:
                return;
        }
        if (on && (Build.VERSION.SDK_INT >= 33 || systemTouchOn())) {
            playAny(kind);
        }
    }

    private static long touchCheckedAt;
    private static boolean touchOn = true;

    /** The phone's own «touch vibration» switch (read at most once a second). */
    private static boolean systemTouchOn() {
        final long now = SystemClock.uptimeMillis();
        if (now - touchCheckedAt > 1000) {
            touchCheckedAt = now;
            try {
                touchOn = android.provider.Settings.System.getInt(ApplicationLoader.applicationContext.getContentResolver(),
                    android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0;
            } catch (Throwable e) {
                touchOn = true;
            }
        }
        return touchOn;
    }

    /** Plays a kind in the chosen style (a system-style setting plays it crisp: there is no system haptic to borrow). */
    public static void playAny(int kind) {
        if (!play(kind)) {
            playPulse(kind);
        }
    }

    /** The settings' «try it»: a tick, a click and a long press one after another. */
    public static void demo() {
        if (!enabled()) {
            return;
        }
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> playAny(KIND_TICK));
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> playAny(KIND_CLICK), 260);
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> playAny(KIND_HEAVY), 560);
    }

    private static Vibrator vibrator() {
        if (vibrator == null) {
            try {
                final Context ctx = ApplicationLoader.applicationContext;
                if (Build.VERSION.SDK_INT >= 31) {
                    final android.os.VibratorManager vm = (android.os.VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    vibrator = vm != null ? vm.getDefaultVibrator() : null;
                } else {
                    vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        return vibrator;
    }

    private static float strength() {
        return Math.max(0.1f, Math.min(1f, SolegramConfig.hapticStrength / 100f));
    }

    /** Plays in the chosen style; false when this phone can't (the caller then leaves it to the system). */
    private static boolean play(int kind) {
        if (Build.VERSION.SDK_INT < 26) {
            return false;
        }
        if (kind == KIND_TICK) {
            // a slider or a text handle can ask dozens of times a second
            final long now = SystemClock.uptimeMillis();
            if (now - lastTickAt < 28) {
                return true;
            }
            lastTickAt = now;
        }
        if (SolegramConfig.hapticStyle == STYLE_SOFT) {
            // soft: gentle low taps — the system's lightest primitive where there is one, else a quiet pulse
            if (Build.VERSION.SDK_INT >= 30 && hasPrimitives()) {
                return playSoftPrimitives(kind);
            }
            return playPulse(kind, true);
        }
        // crisp: a short full-strength pulse (the system's primitives felt weak on many phones)
        return playPulse(kind, false);
    }

    private static boolean hasPrimitives() {
        if (primitives < 0) {
            boolean ok = false;
            final Vibrator v = vibrator();
            if (v == null) {
                return false; // asked again next time
            }
            try {
                ok = Build.VERSION.SDK_INT >= 30
                    && v.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_TICK);
            } catch (Throwable ignore) {
            }
            primitives = ok ? 1 : 0;
        }
        return primitives == 1;
    }

    @android.annotation.TargetApi(30)
    private static boolean playSoftPrimitives(int kind) {
        final float s = 0.18f + 0.42f * strength(); // 0.2 … 0.6: always light
        final VibrationEffect.Composition c = VibrationEffect.startComposition();
        switch (kind) {
            case KIND_TICK:
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s * 0.7f);
                break;
            case KIND_HEAVY:
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, Math.min(1f, s * 1.3f));
                break;
            case KIND_CONFIRM:
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s * 0.7f);
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s, 80);
                break;
            case KIND_REJECT:
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s);
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s, 100);
                break;
            default:
                c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, s);
        }
        return vibrate(c.compose());
    }

    private static boolean playPulse(int kind) {
        return playPulse(kind, SolegramConfig.hapticStyle == STYLE_SOFT);
    }

    /**
     * A pulse (any phone with Android 8+). Crisp: short and at (nearly) full strength — a sharp click. Soft: quieter;
     * without amplitude control (the motor is on or off) a soft one is simply shorter.
     */
    private static boolean playPulse(int kind, boolean soft) {
        if (Build.VERSION.SDK_INT < 26) {
            return false;
        }
        final Vibrator v = vibrator();
        if (v == null || !hasMotor(v)) {
            return false;
        }
        final float s = strength();
        final boolean amp = hasAmp(v);
        // crisp 0.55…1 of the motor's strength, soft 0.12…0.4
        final int a = Math.max(1, Math.min(255, Math.round(255 * (soft ? 0.12f + 0.28f * s : 0.55f + 0.45f * s))));
        final int aTick = Math.max(1, a * 3 / 4);
        final VibrationEffect effect;
        if (amp) {
            switch (kind) {
                case KIND_TICK:
                    effect = VibrationEffect.createOneShot(soft ? 10 : 6, aTick);
                    break;
                case KIND_HEAVY:
                    effect = VibrationEffect.createOneShot(soft ? 26 : 18, Math.min(255, soft ? a * 4 / 3 : a * 5 / 4));
                    break;
                case KIND_CONFIRM:
                    effect = VibrationEffect.createWaveform(new long[]{0, soft ? 10 : 6, 60, soft ? 14 : 10}, new int[]{0, aTick, 0, a}, -1);
                    break;
                case KIND_REJECT:
                    effect = VibrationEffect.createWaveform(new long[]{0, soft ? 14 : 10, 80, soft ? 14 : 10}, new int[]{0, a, 0, a}, -1);
                    break;
                default:
                    effect = VibrationEffect.createOneShot(soft ? 14 : 10, a);
            }
        } else {
            // on/off motor: the length is the only strength there is. Below ~8 ms many motors don't spin up at all,
            // so soft stays at a just-felt 8–10 ms and crisp is a firmer, longer knock.
            switch (kind) {
                case KIND_TICK:
                    effect = VibrationEffect.createOneShot(soft ? 8 : 14, VibrationEffect.DEFAULT_AMPLITUDE);
                    break;
                case KIND_HEAVY:
                    effect = VibrationEffect.createOneShot(soft ? 14 : 30, VibrationEffect.DEFAULT_AMPLITUDE);
                    break;
                case KIND_CONFIRM:
                    effect = VibrationEffect.createWaveform(new long[]{0, soft ? 8 : 14, 60, soft ? 10 : 18}, -1);
                    break;
                case KIND_REJECT:
                    effect = VibrationEffect.createWaveform(new long[]{0, soft ? 10 : 18, 80, soft ? 10 : 18}, -1);
                    break;
                default:
                    effect = VibrationEffect.createOneShot(soft ? 10 : 18, VibrationEffect.DEFAULT_AMPLITUDE);
            }
        }
        return vibrate(effect);
    }

    private static int motorKnown = -1, ampKnown = -1; // hasVibrator / hasAmplitudeControl are binder calls before Android 12

    private static boolean hasMotor(Vibrator v) {
        if (motorKnown < 0) {
            try {
                motorKnown = v.hasVibrator() ? 1 : 0;
            } catch (Throwable e) {
                return false;
            }
        }
        return motorKnown == 1;
    }

    @android.annotation.TargetApi(26)
    private static boolean hasAmp(Vibrator v) {
        if (ampKnown < 0) {
            try {
                ampKnown = v.hasAmplitudeControl() ? 1 : 0;
            } catch (Throwable e) {
                return false;
            }
        }
        return ampKnown == 1;
    }

    private static boolean vibrate(VibrationEffect effect) {
        final Vibrator v = vibrator();
        if (v == null || effect == null) {
            return false;
        }
        ownCall.set(Boolean.TRUE);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                // as a touch: the phone's own «touch vibration» strength and switch apply
                v.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_TOUCH));
            } else {
                v.vibrate(effect, new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            }
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            ownCall.remove();
        }
    }
}
