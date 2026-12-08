/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;

import com.solegram.messenger.SolegramLaunchMedia;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.InputStream;
import java.util.ArrayList;

/**
 * «Анимация запуска»: Solegram's logo animation, or the user's own GIF / video in the middle of the screen or over all
 * of it, when the app opens from the launcher.
 */
public class SolegramLaunchAnimationActivity extends UniversalFragment {

    private static final int ID_DEFAULT = 1, ID_CENTER = 2, ID_FULL = 3, ID_PICK = 4, ID_REMOVE = 5;
    private static final int REQUEST_MEDIA = 0x5F1A;
    /** The mode to switch to once a file is picked (a mode chosen before any file). */
    private int pendingMode = SolegramLaunchMedia.MODE_CENTER;
    private boolean adding;

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.SG_LaunchAnimation);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final int mode = SolegramLaunchMedia.mode();
        final boolean has = SolegramLaunchMedia.file() != null;
        items.add(UItem.asHeader(getString(R.string.SG_LaunchAnimation)));
        items.add(UItem.asRadio(ID_DEFAULT, getString(R.string.SG_LaunchDefault)).setChecked(mode == SolegramLaunchMedia.MODE_DEFAULT));
        items.add(UItem.asRadio(ID_CENTER, getString(R.string.SG_LaunchCenter)).setChecked(mode == SolegramLaunchMedia.MODE_CENTER));
        items.add(UItem.asRadio(ID_FULL, getString(R.string.SG_LaunchFull)).setChecked(mode == SolegramLaunchMedia.MODE_FULLSCREEN));
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(ID_PICK, R.drawable.msg_gif, getString(has ? R.string.SG_LaunchPickOther : R.string.SG_LaunchPick)).accent());
        if (has) {
            items.add(UItem.asButton(ID_REMOVE, R.drawable.msg_delete, getString(R.string.SG_LaunchRemove)).red());
        }
        items.add(UItem.asShadow(getString(R.string.SG_LaunchInfo)));
    }

    private void refresh() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_DEFAULT) {
            SolegramLaunchMedia.setMode(SolegramLaunchMedia.MODE_DEFAULT);
            refresh();
        } else if (item.id == ID_CENTER || item.id == ID_FULL) {
            final int mode = item.id == ID_FULL ? SolegramLaunchMedia.MODE_FULLSCREEN : SolegramLaunchMedia.MODE_CENTER;
            if (SolegramLaunchMedia.file() == null) {
                pendingMode = mode; // nothing picked yet: pick first, the mode follows
                pick();
            } else {
                SolegramLaunchMedia.setMode(mode);
                refresh();
            }
        } else if (item.id == ID_PICK) {
            pendingMode = SolegramLaunchMedia.mode() == SolegramLaunchMedia.MODE_DEFAULT ? SolegramLaunchMedia.MODE_CENTER : SolegramLaunchMedia.mode();
            pick();
        } else if (item.id == ID_REMOVE) {
            SolegramLaunchMedia.remove();
            refresh();
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void pick() {
        if (adding || getParentActivity() == null) {
            return;
        }
        try {
            final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/gif", "image/webp", "image/png", "video/*"});
            startActivityForResult(intent, REQUEST_MEDIA);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_MEDIA || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        adding = true;
        Utilities.globalQueue.postRunnable(() -> {
            int error;
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
                error = in == null ? R.string.SG_LaunchNotMedia : SolegramLaunchMedia.add(in);
            } catch (Throwable e) {
                FileLog.e(e);
                error = R.string.SG_LaunchNotMedia;
            }
            final int err = error;
            AndroidUtilities.runOnUIThread(() -> {
                adding = false;
                if (err != 0) {
                    BulletinFactory.of(this).createErrorBulletin(getString(err)).show();
                    return;
                }
                SolegramLaunchMedia.setMode(pendingMode);
                refresh();
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.SG_LaunchSet)).show();
            });
        });
    }
}
