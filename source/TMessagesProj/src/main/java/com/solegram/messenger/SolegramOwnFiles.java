/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Files inside the app's own folder that Solegram itself made to be sent (a chat export, a beautiful screenshot, a
 * shared theme). Telegram refuses to send anything from the app's own folder ({@code AndroidUtilities.isInternalUri});
 * only the exact files on this list — made in this run, by the app — are let out. Another app pointing a share at
 * those folders (a guessed export name) gets nothing: the folder alone is not enough.
 */
public final class SolegramOwnFiles {

    private static final Set<String> allowed = Collections.synchronizedSet(new HashSet<>());

    private SolegramOwnFiles() {
    }

    /** The app made this file to send it: it may leave the app's folder (until the app restarts). */
    public static void allow(File file) {
        if (file == null) {
            return;
        }
        try {
            allowed.add(file.getCanonicalPath());
        } catch (Throwable ignore) {
        }
    }

    /** Whether this canonical path is one the app made to send. */
    public static boolean isAllowed(String canonicalPath) {
        return canonicalPath != null && allowed.contains(canonicalPath);
    }
}
