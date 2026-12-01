/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;

import androidx.core.graphics.ColorUtils;

import org.telegram.ui.ActionBar.Theme;

/**
 * «Аватарки в цветах темы» (a one-colour look): letter avatars take the theme's accent instead of Telegram's seven
 * colours, and, if chosen, profile photos are recoloured into two tones of the accent (dark shadows → light highlights).
 */
public final class SolegramMonoAvatars {

    public static final int OFF = 0;
    /** Only avatars without a photo (letters, icons) take the accent. */
    public static final int LETTERS = 1;
    /** Photos too: drawn in two tones of the accent. */
    public static final int ALL = 2;

    private static int filterAccent;
    private static boolean filterDark;
    private static ColorFilter filter;

    private SolegramMonoAvatars() {
    }

    public static boolean letters() {
        return SolegramConfig.monoAvatars != OFF;
    }

    public static boolean photos() {
        return SolegramConfig.monoAvatars == ALL;
    }

    public static int accent() {
        return Theme.getColor(Theme.key_chats_actionBackground);
    }

    /** The letter avatar's gradient, top: the accent, a little lighter. */
    public static int top() {
        return ColorUtils.blendARGB(accent(), Color.WHITE, 0.16f);
    }

    /** The letter avatar's gradient, bottom: the accent itself. */
    public static int bottom() {
        return accent();
    }

    /** A colour filter that maps a photo's brightness onto dark → light tones of the accent; cached per accent. */
    public static ColorFilter photoFilter() {
        final int a = accent() | 0xFF000000;
        final boolean dark = Theme.isCurrentThemeDark();
        if (filter == null || a != filterAccent || dark != filterDark) {
            final int lo = ColorUtils.blendARGB(a, Color.BLACK, dark ? 0.78f : 0.70f);
            final int hi = ColorUtils.blendARGB(a, Color.WHITE, dark ? 0.72f : 0.80f);
            final float[] m = new float[20];
            row(m, 0, Color.red(lo), Color.red(hi));
            row(m, 1, Color.green(lo), Color.green(hi));
            row(m, 2, Color.blue(lo), Color.blue(hi));
            m[18] = 1f; // alpha stays
            filter = new ColorMatrixColorFilter(new ColorMatrix(m));
            filterAccent = a;
            filterDark = dark;
        }
        return filter;
    }

    /** out = lo + (hi − lo) · luminance, with a little more contrast in the middle tones. */
    private static void row(float[] m, int r, int lo, int hi) {
        final float k = (hi - lo) / 255f * 1.08f;
        final int i = r * 5;
        m[i] = 0.2126f * k;
        m[i + 1] = 0.7152f * k;
        m[i + 2] = 0.0722f * k;
        m[i + 3] = 0f;
        m[i + 4] = lo - (hi - lo) * 0.04f;
    }
}
