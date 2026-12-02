/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.os.Build;
import android.util.Log;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The last crash, for the developer: when the app falls, its error (device, Android, version, thread, stack trace —
 * nothing from chats) is written to files/sg_last_crash.txt; on the next start of a beta the app offers to copy it.
 * Release logs are off, so without this a crash on a tester's phone left nothing to look at.
 */
public final class SolegramCrashLog {

    private static boolean installed;
    private static boolean offered;

    private SolegramCrashLog() {
    }

    private static File file() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "sg_last_crash.txt");
    }

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                write(thread, error);
            } catch (Throwable ignore) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }

    private static void write(Thread thread, Throwable error) throws Exception {
        String trace = Log.getStackTraceString(error);
        if (trace.length() > 16000) {
            trace = trace.substring(0, 16000) + "\n…";
        }
        final String text = Solegram.getFullVersion() + "\n"
            + "Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
            + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + ", thread " + thread.getName() + "\n\n"
            + trace;
        try (FileOutputStream out = new FileOutputStream(file())) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static boolean beta() {
        return org.telegram.messenger.BuildConfig.SOLEGRAM_VERSION_NAME.contains("beta");
    }

    /** On start (betas): a crash left from the last run → offer to copy its report. */
    public static void offer(LaunchActivity activity) {
        if (offered || activity == null || !beta()) {
            return;
        }
        offered = true;
        AndroidUtilities.runOnUIThread(() -> {
            try {
                final File f = file();
                if (!f.exists() || f.length() == 0) {
                    return;
                }
                final String report = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                final BaseFragment fragment = LaunchActivity.getLastFragment();
                if (fragment == null || fragment.getParentActivity() == null) {
                    return;
                }
                final AlertDialog dialog = new AlertDialog.Builder(fragment.getParentActivity())
                    .setTitle(LocaleController.getString(R.string.SG_CrashTitle))
                    .setMessage(LocaleController.getString(R.string.SG_CrashInfo))
                    .setPositiveButton(LocaleController.getString(R.string.SG_CrashCopy), (d, w) -> {
                        AndroidUtilities.addToClipboard(report);
                        BulletinFactory.of(fragment).createCopyBulletin(LocaleController.getString(R.string.SG_CrashCopied)).show();
                    })
                    .setNegativeButton(LocaleController.getString(R.string.Close), null)
                    .create();
                fragment.showDialog(dialog);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }, 1800);
    }
}
