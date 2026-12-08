/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * The user's own launch animation: a GIF / animated WebP or a short video, played instead of Solegram's logo when the
 * app opens from the launcher, in the middle of the screen or over all of it. The file is copied into the app's own
 * folder (files/solegram_launch), so it plays even when the original is moved or deleted.
 */
public final class SolegramLaunchMedia {

    public static final int MODE_DEFAULT = 0, MODE_CENTER = 1, MODE_FULLSCREEN = 2;
    public static final long MAX_SIZE = 25L * 1024 * 1024;
    /** The longest the animation is shown (a long video is cut there; a tap skips it at any time). */
    public static final long MAX_SHOW_MS = 6000;

    private SolegramLaunchMedia() {
    }

    private static SharedPreferences prefs() {
        return SolegramConfig.prefs();
    }

    public static int mode() {
        final int m = prefs().getInt("launchMediaMode", MODE_DEFAULT);
        return m == MODE_CENTER || m == MODE_FULLSCREEN ? (file() != null ? m : MODE_DEFAULT) : MODE_DEFAULT;
    }

    public static void setMode(int mode) {
        prefs().edit().putInt("launchMediaMode", mode).apply();
    }

    public static boolean isVideo() {
        return prefs().getBoolean("launchMediaVideo", false);
    }

    private static File dir() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "solegram_launch");
    }

    /** The picked file, or null. */
    @Nullable
    public static File file() {
        final File[] files = dir().listFiles((d, n) -> n.startsWith("launch."));
        return files != null && files.length > 0 && files[0].length() > 0 ? files[0] : null;
    }

    /**
     * Copies a picked file in (background thread). A GIF / WebP / PNG animation or a video only (checked by its first
     * bytes, not by the name). Returns 0, or a string resource of the error.
     */
    public static int add(InputStream in) {
        try {
            final File d = dir();
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
            final File part = new File(d, "part.tmp");
            long size = 0;
            final byte[] head = new byte[16];
            int headLen = 0;
            try (FileOutputStream out = new FileOutputStream(part)) {
                final byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (headLen < head.length) {
                        final int k = Math.min(n, head.length - headLen);
                        System.arraycopy(buf, 0, head, headLen, k);
                        headLen += k;
                    }
                    size += n;
                    if (size > MAX_SIZE) {
                        //noinspection ResultOfMethodCallIgnored
                        part.delete();
                        return org.telegram.messenger.R.string.SG_LaunchTooBig;
                    }
                    out.write(buf, 0, n);
                }
            }
            final String kind = kindOf(head, headLen);
            if (kind == null) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return org.telegram.messenger.R.string.SG_LaunchNotMedia;
            }
            final File[] old = d.listFiles((dd, nn) -> nn.startsWith("launch."));
            if (old != null) {
                for (File f : old) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
            final File dst = new File(d, "launch." + kind);
            if (!part.renameTo(dst)) {
                return org.telegram.messenger.R.string.SG_LaunchNotMedia;
            }
            prefs().edit().putBoolean("launchMediaVideo", "mp4".equals(kind) || "webm".equals(kind)).apply();
            return 0;
        } catch (Throwable e) {
            FileLog.e(e);
            return org.telegram.messenger.R.string.SG_LaunchNotMedia;
        }
    }

    /** gif / webp / png (animated) / mp4 (also mov, 3gp) / webm by the file's magic bytes, else null. */
    @Nullable
    static String kindOf(byte[] h, int n) {
        if (n >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') {
            return "gif";
        }
        if (n >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') {
            return "webp";
        }
        if (n >= 8 && (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') {
            return "png";
        }
        if (n >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            return "mp4";
        }
        if (n >= 4 && (h[0] & 0xFF) == 0x1A && (h[1] & 0xFF) == 0x45 && (h[2] & 0xFF) == 0xDF && (h[3] & 0xFF) == 0xA3) {
            return "webm";
        }
        return null;
    }

    public static void remove() {
        final File[] files = dir().listFiles();
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        setMode(MODE_DEFAULT);
    }
}
