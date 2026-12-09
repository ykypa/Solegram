package com.solegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;

import org.telegram.messenger.FileLog;

/**
 * «Размер интерфейса»: the whole app is drawn at a scaled screen density (80–120 % of the system's), so every
 * size — Telegram's dp(), dimension resources, text in dp/sp, touch slop — grows or shrinks together.
 *
 * The scale is read once per process and applied at the start (a change needs a restart, like the system's own
 * display size). Only the density is overridden; the screen's size in dp stays the system's, so resource qualifiers
 * (sw600dp, land) and the tablet layout don't flip. Code that turns the configuration's screen dp into pixels must use
 * {@link #screenDpDensity(float)}.
 */
public final class SolegramUiScale {

    public static final String KEY = "uiScale";
    public static final int MIN = 80;
    public static final int MAX = 120;
    public static final int STEP = 5;
    /** A larger scale never leaves the app less than this many dp across the narrow side (Telegram's layouts need it). */
    private static final int MIN_WIDTH_DP = 320;

    private static int percent = -1;
    /** The system's density (dpi) the scale was last applied to. */
    private static volatile int systemDpi;
    private static volatile int scaledDpi;

    private static Resources appScaled;
    private static Resources appBase;
    private static int appBaseDpi;

    private SolegramUiScale() {
    }

    /** The scale the running app uses (read once; the saved one may be newer until a restart). */
    public static int percent(Context context) {
        if (percent < 0) {
            int p = 100;
            try {
                if (context != null) {
                    p = context.getSharedPreferences(SolegramConfig.PREFS, Context.MODE_PRIVATE).getInt(KEY, 100);
                }
            } catch (Throwable ignore) {
                // an isolated process can't read the app's data
            }
            percent = clamp(p);
        }
        return percent;
    }

    public static int saved() {
        try {
            return clamp(SolegramConfig.prefs().getInt(KEY, 100));
        } catch (Throwable e) {
            return 100;
        }
    }

    public static void save(int p) {
        SolegramConfig.prefs().edit().putInt(KEY, clamp(p)).apply();
    }

    /** The largest scale this screen takes (a narrow phone can't go to 120% and keep 320dp across). */
    public static int maxPercent() {
        try {
            final Configuration c = Resources.getSystem().getConfiguration();
            if (c.smallestScreenWidthDp != Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED) {
                final int fit = (int) Math.floor(c.smallestScreenWidthDp * 100f / MIN_WIDTH_DP / STEP) * STEP;
                return Math.max(100, Math.min(MAX, fit));
            }
        } catch (Throwable ignore) {
        }
        return MAX;
    }

    public static int clamp(int p) {
        p = Math.round(p / (float) STEP) * STEP;
        return Math.max(MIN, Math.min(MAX, p));
    }

    /** The density the app draws at for a system configuration, or 0 when it's the system's own. */
    private static int scaledDpiFor(Context context, Configuration system) {
        if (system == null || system.densityDpi == Configuration.DENSITY_DPI_UNDEFINED) {
            return 0;
        }
        final int p = percent(context);
        if (p == 100) {
            return 0;
        }
        final int sys = system.densityDpi;
        int dpi = Math.round(sys * p / 100f);
        if (dpi > sys && system.smallestScreenWidthDp != Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED) {
            final int widest = (int) Math.floor(system.smallestScreenWidthDp * (float) sys / MIN_WIDTH_DP);
            dpi = Math.max(sys, Math.min(dpi, widest));
        }
        if (dpi == sys) {
            return 0;
        }
        systemDpi = sys;
        scaledDpi = dpi;
        return dpi;
    }

    private static Configuration overrideFor(Context context, Configuration system) {
        final int dpi = scaledDpiFor(context, system);
        if (dpi == 0) {
            return null;
        }
        final Configuration c = new Configuration();
        c.densityDpi = dpi;
        return c;
    }

    /** From an Activity's attachBaseContext, right after super: draw it at the app's scale. */
    public static void applyTo(Activity activity, Context base) {
        try {
            final Configuration c = overrideFor(base, base.getResources().getConfiguration());
            if (c != null) {
                activity.applyOverrideConfiguration(c);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /**
     * The application's resources at the app's scale (from Application.getResources, a hot path: one int compare when
     * nothing changed). They follow later configuration changes (rotation, night mode); a new system density makes
     * new ones.
     */
    public static Resources app(Context base, Resources system) {
        if (percent == 100 || base == null || system == null) {
            return system;
        }
        final Configuration sc = system.getConfiguration();
        if (appScaled != null && appBase == system && appBaseDpi == sc.densityDpi) {
            return appScaled;
        }
        try {
            final Configuration c = overrideFor(base, sc);
            if (c == null) {
                appScaled = null;
                appBase = null;
                return system;
            }
            appScaled = base.createConfigurationContext(c).getResources();
            appBase = system;
            appBaseDpi = sc.densityDpi;
            return appScaled;
        } catch (Throwable e) {
            FileLog.e(e);
            percent = 100;
            return system;
        }
    }

    /**
     * App density / system density: a physical distance (cm, from xdpi) times this keeps its ratio to the app's dp
     * sizes (touch slops of lists are in app dp), as at 100%.
     */
    public static float touchScale() {
        if (!active() || systemDpi == 0) {
            return 1f;
        }
        return scaledDpi / (float) systemDpi;
    }

    /** True when the app draws at a density other than the system's. */
    public static boolean active() {
        return percent > 0 && percent != 100 && scaledDpi != 0;
    }

    /**
     * Pixels per dp of the configuration's screen size (screenWidthDp…): the system's density, not the app's.
     * {@code appDensity} is what the app draws with.
     */
    public static float screenDpDensity(float appDensity) {
        if (!active() || systemDpi == 0) {
            return appDensity;
        }
        return systemDpi / (float) DisplayMetrics.DENSITY_DEFAULT;
    }
}
