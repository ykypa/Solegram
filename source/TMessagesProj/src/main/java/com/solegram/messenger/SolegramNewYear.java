package com.solegram.messenger;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;

import java.util.Calendar;

/**
 * The New Year mode: from 7 December to 17 January the person can turn it on (Appearance → «Новый год»). It puts snow
 * on the 3D logo, a garland or snow on the bottom tab bar, snow falling behind the messages in chats and, if wanted,
 * light snow over the whole app. Outside those dates everything is off whatever the switches say.
 */
public final class SolegramNewYear {

    public static final int BAR_NONE = 0, BAR_GARLAND = 1, BAR_SNOW = 2;

    private static final String K_ON = "nyOn", K_LOGO = "nyLogoSnow", K_CHATS = "nyChatSnow", K_APP = "nyAppSnow", K_BAR = "nyBar";

    private static long seasonCheckedAt;
    private static boolean season;

    private SolegramNewYear() {
    }

    /** 7 December … 17 January (the phone's own date). */
    public static boolean season() {
        final long now = System.currentTimeMillis();
        if (seasonCheckedAt == 0 || Math.abs(now - seasonCheckedAt) > 60_000) {
            seasonCheckedAt = now;
            final Calendar c = Calendar.getInstance();
            final int month = c.get(Calendar.MONTH), day = c.get(Calendar.DAY_OF_MONTH);
            season = month == Calendar.DECEMBER && day >= 7 || month == Calendar.JANUARY && day <= 17;
        }
        return season;
    }

    private static SharedPreferences p() {
        return SolegramConfig.prefs();
    }

    /** The mode is on (in the season and switched on). */
    public static boolean on() {
        return season() && p().getBoolean(K_ON, false);
    }

    public static boolean switchedOn() {
        return p().getBoolean(K_ON, false);
    }

    public static boolean logoSnow() {
        return on() && p().getBoolean(K_LOGO, true);
    }

    public static boolean chatSnow() {
        return on() && p().getBoolean(K_CHATS, true);
    }

    /** The snow over the whole app was dropped (owner: snow only in chats). */
    public static boolean appSnow() {
        return false;
    }

    public static int bar() {
        return on() ? p().getInt(K_BAR, BAR_GARLAND) : BAR_NONE;
    }

    public static boolean logoSnowSetting() {
        return p().getBoolean(K_LOGO, true);
    }

    public static boolean chatSnowSetting() {
        return p().getBoolean(K_CHATS, true);
    }

    public static boolean appSnowSetting() {
        return p().getBoolean(K_APP, false);
    }

    public static int barSetting() {
        return p().getInt(K_BAR, BAR_GARLAND);
    }

    public static void setOn(boolean v) {
        p().edit().putBoolean(K_ON, v).apply();
        changed();
    }

    public static void setLogoSnow(boolean v) {
        p().edit().putBoolean(K_LOGO, v).apply();
        changed();
    }

    public static void setChatSnow(boolean v) {
        p().edit().putBoolean(K_CHATS, v).apply();
        changed();
    }

    public static void setAppSnow(boolean v) {
        p().edit().putBoolean(K_APP, v).apply();
        changed();
    }

    public static void setBar(int v) {
        p().edit().putInt(K_BAR, v).apply();
        changed();
    }

    private static void changed() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance()
            .postNotificationName(NotificationCenter.solegramSettingsChanged, "newyear"));
    }
}
