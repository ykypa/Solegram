/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.View;

import com.solegram.messenger.Solegram;
import com.solegram.messenger.SolegramConfig;
import com.solegram.messenger.SolegramFonts;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.InputStream;
import java.util.ArrayList;

/**
 * The app's font: the bundled Roboto, the phone's font, or a font the user added from a TTF/OTF file. A small chat
 * preview at the top shows the font being chosen; the whole app takes it after a restart.
 */
public class SolegramFontsActivity extends UniversalFragment {

    private static final int ID_DEFAULT = 1;
    private static final int ID_SYSTEM = 2;
    private static final int ID_ADD = 3;
    private static final int ID_FLEX = 4;
    private static final int ID_FONT = 1000;
    private static final int ID_EMOJI_TELEGRAM = 5;
    private static final int ID_EMOJI_ADD = 6;
    private static final int ID_EMOJI_FONT = 2000;
    private static final int REQUEST_FONT = 0x5F0E;
    private static final int REQUEST_EMOJI = 0x5F0F;
    private ArrayList<SolegramFonts.Entry> emojiFonts = new ArrayList<>();

    private SolegramFontPreview preview;
    private ArrayList<SolegramFonts.Entry> fonts = new ArrayList<>();
    private boolean adding;
    /** The font changed on this screen: leaving it offers the restart that puts the font everywhere. */
    private boolean changed;
    private boolean asked;

    @Override
    public boolean onFragmentCreate() {
        fonts = SolegramFonts.installed();
        emojiFonts = com.solegram.messenger.SolegramFontsEmoji.installed();
        return super.onFragmentCreate();
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.SG_Font);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (preview == null) {
            preview = new SolegramFontPreview(getContext());
            showFaces(SolegramConfig.appFont, entry(SolegramFonts.activeId()));
            showEmoji(emojiEntry(com.solegram.messenger.SolegramFontsEmoji.activeId()));
        }
        items.add(UItem.asCustom(preview));
        items.add(UItem.asShadow(null));
        final String active = SolegramFonts.activeId();
        items.add(UItem.asHeader(getString(R.string.SG_FontTitle)));
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            items.add(UItem.asRadio(ID_FLEX, getString(R.string.SG_FontFlex)).setChecked("flex".equals(SolegramConfig.appFont)));
        }
        items.add(UItem.asRadio(ID_DEFAULT, getString(R.string.SG_FontDefault)).setChecked(SolegramConfig.appFont.isEmpty()));
        items.add(UItem.asRadio(ID_SYSTEM, getString(R.string.SG_FontSystem)).setChecked("system".equals(SolegramConfig.appFont)));
        for (int i = 0; i < fonts.size(); i++) {
            final SolegramFonts.Entry e = fonts.get(i);
            items.add(UItem.asRadio(ID_FONT + i, e.name).setChecked(e.id.equals(active)));
        }
        items.add(UItem.asButton(ID_ADD, R.drawable.msg_add, getString(R.string.SG_FontAdd)).accent());
        items.add(UItem.asShadow(getString(R.string.SG_FontOwnInfo)));
        if ("flex".equals(SolegramConfig.appFont) && android.os.Build.VERSION.SDK_INT >= 26) {
            // Roboto Flex's own axes: the width of the letters and their grade (stroke thickness at the same width)
            items.add(UItem.asHeader(getString(R.string.SG_FontFlexWidth)));
            items.add(UItem.asIntSlideView(1, 75, SolegramConfig.fontFlexWidth, 125,
                v -> v == 100 ? getString(R.string.SG_FontFlexNormal) : v + "%",
                v -> {
                    SolegramConfig.putInt("fontFlexWidth", v);
                    flexTuned();
                }));
            items.add(UItem.asHeader(getString(R.string.SG_FontFlexGrade)));
            items.add(UItem.asIntSlideView(1, -100, SolegramConfig.fontFlexGrade, 150,
                v -> v == 0 ? getString(R.string.SG_FontFlexNormal) : (v > 0 ? "+" + v : String.valueOf(v)),
                v -> {
                    SolegramConfig.putInt("fontFlexGrade", v);
                    flexTuned();
                }));
            items.add(UItem.asShadow(getString(R.string.SG_FontFlexInfo)));
        }
        // the emoji font: Telegram's emoji, or a colour emoji font the user added
        final String emojiActive = com.solegram.messenger.SolegramFontsEmoji.activeId();
        items.add(UItem.asHeader(getString(R.string.SG_EmojiFont)));
        items.add(UItem.asRadio(ID_EMOJI_TELEGRAM, getString(R.string.SG_EmojiFontTelegram)).setChecked(emojiActive == null));
        for (int i = 0; i < emojiFonts.size(); i++) {
            final SolegramFonts.Entry e = emojiFonts.get(i);
            items.add(UItem.asRadio(ID_EMOJI_FONT + i, e.name).setChecked(e.id.equals(emojiActive)));
        }
        items.add(UItem.asButton(ID_EMOJI_ADD, R.drawable.msg_add, getString(R.string.SG_EmojiFontAdd)).accent());
        items.add(UItem.asShadow(getString(R.string.SG_EmojiFontInfo)));
    }

    private SolegramFonts.Entry emojiEntry(String id) {
        if (id == null) {
            return null;
        }
        for (SolegramFonts.Entry e : emojiFonts) {
            if (e.id.equals(id)) {
                return e;
            }
        }
        return null;
    }

    private void showEmoji(SolegramFonts.Entry e) {
        if (preview != null) {
            preview.setEmojiFace(e == null ? null : com.solegram.messenger.SolegramFontsEmoji.typeface(e.file));
        }
    }

    private SolegramFonts.Entry entry(String id) {
        if (id == null) {
            return null;
        }
        for (SolegramFonts.Entry e : fonts) {
            if (e.id.equals(id)) {
                return e;
            }
        }
        return null;
    }

    private void showFaces(String mode, SolegramFonts.Entry e) {
        if (preview == null) {
            return;
        }
        final Typeface[] faces = SolegramFonts.previewFaces(mode, e);
        preview.setFaces(faces[0], faces[1]);
    }

    private void refresh() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (changed && !asked && getParentActivity() != null) {
            if (invoked) {
                asked = true;
                final AlertDialog dialog = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(getString(R.string.SG_FontRestartTitle))
                    .setMessage(getString(R.string.SG_FontRestartInfo))
                    .setPositiveButton(getString(R.string.SG_Restart), (d, w) -> Solegram.restartApp(getParentActivity()))
                    .setNegativeButton(getString(R.string.SG_FontRestartLater), (d, w) -> finishFragment())
                    .create();
                showDialog(dialog);
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    /** A Roboto Flex axis moved: the preview shows it at once, the app after a restart (offered once). */
    private final Runnable flexPreviewLater = () -> showFaces("flex", null);

    private void flexTuned() {
        // the preview follows once the slider rests for a moment (each step would make new faces)
        AndroidUtilities.cancelRunOnUIThread(flexPreviewLater);
        AndroidUtilities.runOnUIThread(flexPreviewLater, 180);
        if (!changed) {
            restartOffer();
        }
    }

    private void restartOffer() {
        changed = true;
        BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.SG_FontRestart), getString(R.string.SG_Restart),
            () -> Solegram.restartApp(getParentActivity())).show();
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_DEFAULT || item.id == ID_SYSTEM || item.id == ID_FLEX) {
            final String mode = item.id == ID_SYSTEM ? "system" : item.id == ID_FLEX ? "flex" : "";
            if (!mode.equals(SolegramConfig.appFont)) {
                SolegramFonts.selectBuiltIn(mode);
                showFaces(mode, null);
                refresh();
                restartOffer();
            }
        } else if (item.id >= ID_FONT && item.id - ID_FONT < fonts.size()) {
            final SolegramFonts.Entry e = fonts.get(item.id - ID_FONT);
            if (!e.id.equals(SolegramFonts.activeId())) {
                if (SolegramFonts.select(e)) {
                    showFaces("custom", e);
                    refresh();
                    restartOffer();
                } else {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.SG_FontFailed)).show();
                }
            }
        } else if (item.id == ID_ADD) {
            pickFile(REQUEST_FONT);
        } else if (item.id == ID_EMOJI_TELEGRAM) {
            if (com.solegram.messenger.SolegramFontsEmoji.activeId() != null) {
                com.solegram.messenger.SolegramFontsEmoji.selectTelegram();
                showEmoji(null);
                refresh();
                restartOffer();
            }
        } else if (item.id >= ID_EMOJI_FONT && item.id - ID_EMOJI_FONT < emojiFonts.size()) {
            final SolegramFonts.Entry e = emojiFonts.get(item.id - ID_EMOJI_FONT);
            if (!e.id.equals(com.solegram.messenger.SolegramFontsEmoji.activeId())) {
                com.solegram.messenger.SolegramFontsEmoji.select(e);
                showEmoji(e);
                refresh();
                restartOffer();
            }
        } else if (item.id == ID_EMOJI_ADD) {
            pickFile(REQUEST_EMOJI);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id >= ID_EMOJI_FONT && item.id - ID_EMOJI_FONT < emojiFonts.size() && getParentActivity() != null) {
            final SolegramFonts.Entry e = emojiFonts.get(item.id - ID_EMOJI_FONT);
            final AlertDialog dialog = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.SG_EmojiFontDelete))
                .setMessage(formatString(R.string.SG_FontDeleteInfo, e.name))
                .setPositiveButton(getString(R.string.Delete), (d, w) -> {
                    final boolean wasActive = e.id.equals(com.solegram.messenger.SolegramFontsEmoji.activeId());
                    com.solegram.messenger.SolegramFontsEmoji.remove(e);
                    emojiFonts = com.solegram.messenger.SolegramFontsEmoji.installed();
                    if (wasActive) {
                        showEmoji(null);
                        restartOffer();
                    }
                    refresh();
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
            showDialog(dialog);
            final View button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            if (button instanceof android.widget.TextView) {
                ((android.widget.TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
            }
            return true;
        }
        if (item.id < ID_FONT || item.id >= ID_EMOJI_FONT || item.id - ID_FONT >= fonts.size() || getParentActivity() == null) {
            return false;
        }
        final SolegramFonts.Entry e = fonts.get(item.id - ID_FONT);
        final AlertDialog dialog = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(R.string.SG_FontDelete))
            .setMessage(formatString(R.string.SG_FontDeleteInfo, e.name))
            .setPositiveButton(getString(R.string.Delete), (d, w) -> {
                final boolean wasActive = e.id.equals(SolegramFonts.activeId());
                SolegramFonts.remove(e);
                fonts = SolegramFonts.installed();
                if (wasActive) {
                    showFaces("", null);
                    restartOffer();
                }
                refresh();
            })
            .setNegativeButton(getString(R.string.Cancel), null)
            .create();
        showDialog(dialog);
        final View button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (button instanceof android.widget.TextView) {
            ((android.widget.TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
        return true;
    }

    private void pickFile(int request) {
        if (adding || getParentActivity() == null) {
            return;
        }
        try {
            final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            // some file managers tag fonts this way; any file may still be picked and is checked
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf",
                "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream", "*/*"});
            startActivityForResult(intent, request);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_FONT && requestCode != REQUEST_EMOJI || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        if (requestCode == REQUEST_EMOJI) {
            addEmojiFont(data.getData());
            return;
        }
        final Uri uri = data.getData();
        adding = true;
        Utilities.globalQueue.postRunnable(() -> {
            SolegramFonts.Entry added = null;
            int error = 0;
            String fileName = null;
            try (Cursor c = ApplicationLoader.applicationContext.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    fileName = c.getString(0);
                }
            } catch (Throwable ignore) {
            }
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    error = R.string.SG_FontNotFont;
                } else {
                    added = SolegramFonts.add(in, fileName);
                }
            } catch (SolegramFonts.FontException e) {
                error = e.tooBig ? R.string.SG_FontTooBig : R.string.SG_FontNotFont;
            } catch (Throwable e) {
                FileLog.e(e);
                error = R.string.SG_FontNotFont;
            }
            final SolegramFonts.Entry result = added;
            final int err = error;
            AndroidUtilities.runOnUIThread(() -> {
                adding = false;
                if (result == null) {
                    BulletinFactory.of(this).createErrorBulletin(getString(err != 0 ? err : R.string.SG_FontNotFont)).show();
                    return;
                }
                fonts = SolegramFonts.installed();
                // a new font is put in use at once: that is why it was added
                if (SolegramFonts.select(result)) {
                    showFaces("custom", result);
                    changed = true;
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.done, formatString(R.string.SG_FontAdded, result.name),
                        getString(R.string.SG_Restart), () -> Solegram.restartApp(getParentActivity())).show();
                }
                refresh();
            });
        });
    }

    /** An emoji font from a file: checked (a colour emoji font Android can draw), then put in use. */
    private void addEmojiFont(Uri uri) {
        if (adding) {
            return;
        }
        adding = true;
        Utilities.globalQueue.postRunnable(() -> {
            SolegramFonts.Entry added = null;
            int error = 0;
            String fileName = null;
            try (Cursor c = ApplicationLoader.applicationContext.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    fileName = c.getString(0);
                }
            } catch (Throwable ignore) {
            }
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
                if (in == null) {
                    error = R.string.SG_EmojiFontNotEmoji;
                } else {
                    added = com.solegram.messenger.SolegramFontsEmoji.add(in, fileName);
                }
            } catch (SolegramFonts.FontException e) {
                error = e.tooBig ? R.string.SG_EmojiFontTooBig : R.string.SG_EmojiFontNotEmoji;
            } catch (Throwable e) {
                FileLog.e(e);
                error = R.string.SG_EmojiFontNotEmoji;
            }
            final SolegramFonts.Entry result = added;
            final int err = error;
            AndroidUtilities.runOnUIThread(() -> {
                adding = false;
                if (result == null) {
                    BulletinFactory.of(this).createErrorBulletin(getString(err != 0 ? err : R.string.SG_EmojiFontNotEmoji)).show();
                    return;
                }
                emojiFonts = com.solegram.messenger.SolegramFontsEmoji.installed();
                com.solegram.messenger.SolegramFontsEmoji.select(result);
                showEmoji(result);
                changed = true;
                BulletinFactory.of(this).createSimpleBulletin(R.raw.done, formatString(R.string.SG_FontAdded, result.name),
                    getString(R.string.SG_Restart), () -> Solegram.restartApp(getParentActivity())).show();
                refresh();
            });
        });
    }
}
