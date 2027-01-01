/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.solegram.messenger.SolegramProfileCard;
import com.solegram.messenger.SolegramSignature;
import com.solegram.messenger.SolegramSignatureShare;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.util.ArrayList;

/**
 * The profile's signatures (own drawings and ones received in chats): each with its picture and who drew it; a tap
 * moves / resizes it, the bin removes it, and a new one can be drawn while there is room.
 */
public class SolegramSignatureListSheet extends BottomSheet {

    private final int account;
    private final Runnable onChanged;
    private final LinearLayout rows;
    private final TextView note;
    private final ButtonWithCounterView addButton;
    private final ArrayList<Bitmap> pictures = new ArrayList<>();

    public static void show(Context context, int account, Theme.ResourcesProvider rp, Runnable onChanged) {
        new SolegramSignatureListSheet(context, account, rp, onChanged).show();
    }

    private SolegramSignatureListSheet(Context context, int account, Theme.ResourcesProvider rp, Runnable onChanged) {
        super(context, false, rp);
        this.account = account;
        this.onChanged = onChanged;
        fixNavigationBar(Theme.getColor(Theme.key_dialogBackground, rp));

        final LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(12));

        final TextView title = new TextView(context);
        title.setText(getString(R.string.SG_SignaturesTitle));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        title.setPadding(dp(22), 0, dp(22), dp(4));
        box.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final TextView hint = new TextView(context);
        hint.setText(getString(R.string.SG_SignaturesHint));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, rp));
        hint.setPadding(dp(22), 0, dp(22), dp(8));
        box.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        note = new TextView(context);
        note.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        note.setTextColor(Theme.getColor(Theme.key_text_RedRegular, rp));
        note.setPadding(dp(22), dp(6), dp(22), 0);
        box.addView(note, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        addButton = new ButtonWithCounterView(context, rp);
        addButton.setText(getString(R.string.SG_SignatureAdd), false);
        addButton.setOnClickListener(v -> {
            dismiss();
            SolegramSignatureSheet.show(context, account, rp, this::changed);
        });
        box.addView(addButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 12, 16, 0));

        setCustomView(box);
        fill();
    }

    private void changed() {
        if (onChanged != null) {
            onChanged.run();
        }
    }

    private void fill() {
        rows.removeAllViews();
        pictures.clear(); // (left to the GC: a removed row may still be drawn in this frame's leftovers)
        final Context context = getContext();
        final ArrayList<SolegramSignature.Own> list = SolegramSignature.ownAll(account);
        for (int i = 0; i < list.size(); i++) {
            final int index = i;
            final SolegramSignature.Own own = list.get(i);
            final LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(6), dp(8), dp(6));
            row.setBackground(Theme.getSelectorDrawable(false));

            final ImageView pic = new ImageView(context);
            pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
            final GradientDrawable frame = new GradientDrawable();
            frame.setCornerRadius(dp(10));
            frame.setColor(0xFF262A33);
            pic.setBackground(frame);
            pic.setClipToOutline(true);
            pic.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(android.view.View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
                }
            });
            final Bitmap b = SolegramSignatureShare.picture(own.sig, dp(96));
            if (b != null) {
                pictures.add(b);
                pic.setImageDrawable(new BitmapDrawable(context.getResources(), b));
            }
            row.addView(pic, LayoutHelper.createLinear(80, 48));

            final TextView name = new TextView(context);
            name.setText(label(own.author));
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            name.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 14, 0, 8, 0));

            final ImageView bin = new ImageView(context);
            bin.setImageResource(R.drawable.msg_delete);
            bin.setScaleType(ImageView.ScaleType.CENTER);
            bin.setColorFilter(Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
            bin.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(Theme.getColor(Theme.key_text_RedRegular, resourcesProvider), 0.12f), Theme.RIPPLE_MASK_CIRCLE_20DP));
            bin.setContentDescription(getString(R.string.SG_SignatureDelete));
            bin.setOnClickListener(v -> {
                SolegramSignature.removeOwn(account, index);
                changed();
                fill();
            });
            row.addView(bin, LayoutHelper.createLinear(44, 44));

            row.setOnClickListener(v -> {
                dismiss();
                SolegramSignatureSheet.showEdit(context, account, resourcesProvider, index, this::changed);
            });
            rows.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        if (list.isEmpty()) {
            final TextView empty = new TextView(context);
            empty.setText(getString(R.string.SG_SignaturesEmpty));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
            rows.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 64));
        }
        // the shared profile style has limited room: say when some signatures show only to the person
        final int shared = SolegramProfileCard.sharedSignatureCount(account);
        if (shared < list.size()) {
            note.setText(LocaleController.formatString(R.string.SG_SignaturesNotShared, shared, list.size()));
            note.setVisibility(android.view.View.VISIBLE);
        } else {
            note.setVisibility(android.view.View.GONE);
        }
        final boolean canAdd = SolegramSignature.canAddOwn(account);
        addButton.setEnabled(canAdd);
        addButton.setAlpha(canAdd ? 1f : 0.5f);
        addButton.setText(canAdd ? getString(R.string.SG_SignatureAdd)
            : LocaleController.formatString(R.string.SG_SignaturesFull, SolegramSignature.MAX_OWN), false);
    }

    private String label(SolegramSignature.Author a) {
        if (a == null) {
            return getString(R.string.SG_SignatureMine);
        }
        if (a.anonymous()) {
            return getString(R.string.SG_SignatureFromAnon);
        }
        final TLRPC.User u = MessagesController.getInstance(account).getUser(a.id);
        final String name = u != null ? UserObject.getUserName(u) : TextUtils.isEmpty(a.name) ? getString(R.string.SG_SignatureSomeone) : a.name;
        return LocaleController.formatString(R.string.SG_SignatureFrom, name);
    }
}
