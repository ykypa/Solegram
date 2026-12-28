/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.SharedPreferences;

import org.telegram.messenger.SharedConfig;

/**
 * The look of the chat's message bubbles beyond their colours (those are painted by {@link SolegramThemeColors}):
 * the tail, the radius of corners inside a group, an outline, the shadow and how opaque the bubbles are.
 * {@link org.telegram.ui.ActionBar.MessageDrawable} reads these at draw time; {@link #generation()} tells its caches
 * (the nine-patch bubble pictures, the shadow, the cached paths) when to be redrawn.
 */
public final class SolegramBubbles {

    public static final int TAIL_CLASSIC = 0;
    public static final int TAIL_SMALL = 1;
    public static final int TAIL_NONE = 2;

    private static volatile int generation;
    private static long lastStyle = Long.MIN_VALUE;

    private SolegramBubbles() {
    }

    /** Called after the settings are (re)loaded: a new generation only when something about the shape changed. */
    public static void changed() {
        final long style = ((long) SolegramConfig.bubbleTail)
            | ((long) (SolegramConfig.bubbleNearRadius + 1) << 4)
            | ((long) SolegramConfig.bubbleOutline << 10)
            | ((SolegramConfig.bubbleShadow ? 1L : 0L) << 16);
        // (opacity is applied through setAlpha: it needs no new bubble pictures)
        if (style != lastStyle) {
            lastStyle = style;
            generation++;
        }
    }

    public static int generation() {
        return generation;
    }

    public static int tail() {
        return SolegramConfig.bubbleTail;
    }

    /** The radius (dp) of the corners that touch the next/previous message of a group. */
    public static int nearRadiusDp() {
        final int r = SolegramConfig.bubbleNearRadius;
        return r < 0 ? Math.min(6, SharedConfig.bubbleRadius) : r;
    }

    public static boolean shadow() {
        return SolegramConfig.bubbleShadow;
    }

    /** 0.3 .. 1 */
    public static float opacity() {
        return SolegramConfig.bubbleOpacity / 100f;
    }

    public static boolean translucent() {
        return SolegramConfig.bubbleOpacity < 100;
    }

    /** The outline's width in dp (0 = none). */
    public static float outlineDp() {
        return SolegramConfig.bubbleOutline / 10f;
    }

    public static boolean outline() {
        return SolegramConfig.bubbleOutline > 0;
    }

    /** Back to Telegram's bubbles (the radius slider and the colours included). */
    public static void reset() {
        final SharedPreferences.Editor e = SolegramConfig.prefs().edit();
        for (String k : new String[]{"bubbleTail", "bubbleNearRadius", "bubbleOutline", "bubbleShadow", "bubbleOpacity",
                "bubbleOutMode", "bubbleOutColor", "bubbleOutColor2", "bubbleInMode", "bubbleInColor"}) {
            e.remove(k);
        }
        e.apply();
        SolegramConfig.reload();
    }
}
