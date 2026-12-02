/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Restarts the app: the main process can't open itself again (an activity it starts dies with it a moment later, so the
 * app only closed). This invisible activity runs in a process of its own (":sgrestart", see the manifest): it waits for
 * the old process to be gone, opens the app anew and quits. ApplicationLoader starts nothing of the client in this
 * process.
 */
public class SolegramRestartActivity extends Activity {

    private static final String EXTRA_PID = "sg_main_pid";
    private static final String PROCESS_SUFFIX = ":sgrestart";
    private static volatile String processName;

    /** Restarts the whole app (call from the main process; the caller's activity is finished). */
    public static void restart(Context context, Activity activity) {
        final Intent intent = new Intent(context, SolegramRestartActivity.class)
            .putExtra(EXTRA_PID, Process.myPid())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        context.startActivity(intent);
        if (activity != null) {
            activity.finishAffinity();
        }
        Runtime.getRuntime().exit(0);
    }

    public static boolean isRestartProcess() {
        String name = processName;
        if (name == null) {
            try (InputStream input = new FileInputStream("/proc/self/cmdline")) {
                final byte[] buffer = new byte[256];
                final int length = input.read(buffer);
                int end = 0;
                while (end < Math.max(0, length) && buffer[end] != 0) end++;
                name = new String(buffer, 0, end, StandardCharsets.UTF_8);
            } catch (Exception e) {
                name = "";
            }
            processName = name;
        }
        return name.endsWith(PROCESS_SUFFIX);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final int pid = getIntent() != null ? getIntent().getIntExtra(EXTRA_PID, -1) : -1;
        if (pid > 0 && pid != Process.myPid()) {
            Process.killProcess(pid); // in case it is still there
        }
        try {
            final Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(launch);
            }
        } catch (Throwable ignore) {
        }
        finish();
        Runtime.getRuntime().exit(0);
    }
}
