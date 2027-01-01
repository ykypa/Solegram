/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import com.solegram.messenger.SolegramNameEmoji;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.PremiumPreviewBottomSheet;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

/**
 * The sheet a tap on someone's Solegram name emoji opens: Telegram's emoji-status sheet (the emoji flies into it from the
 * name), but it says the emoji was set in Solegram and offers to put the same one by the own name (no Premium needed).
 */
public class SolegramNameEmojiSheet extends PremiumPreviewBottomSheet {

    private final long documentId;
    private final BaseFragment owner;

    public SolegramNameEmojiSheet(BaseFragment fragment, int account, TLRPC.User user, long documentId, Theme.ResourcesProvider rp) {
        super(fragment, account, user, rp);
        this.documentId = documentId;
        this.owner = fragment;
        isEmojiStatus = true;
        sgSmoothFlight = true;
        // (built here: the base class makes its views in its own constructor, before these fields are set)
        // one sheet background from the emoji to the button: no divider, no grey section between them
        final FrameLayout bar = new FrameLayout(getContext());
        ThemeBind.backgroundColor(bar, Theme.key_dialogBackground, resourcesProvider);

        final ButtonWithCounterView button = new ButtonWithCounterView(getContext(), resourcesProvider);
        final boolean already = SolegramNameEmoji.get(account) == documentId;
        button.setText(getString(already ? R.string.SG_NameEmojiSheetAlready : R.string.SG_NameEmojiSheetSet), false);
        button.setEnabled(!already);
        button.setAlpha(already ? 0.6f : 1f);
        button.setOnClickListener(v -> {
            if (SolegramNameEmoji.get(account) == documentId) {
                return;
            }
            SolegramNameEmoji.set(account, documentId);
            dismiss();
            if (owner != null) {
                BulletinFactory.of(owner).createSimpleBulletin(R.raw.contact_check, getString(R.string.SG_NameEmojiSheetDone)).show();
            }
        });
        bar.addView(button, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.CENTER_VERTICAL, 16, 0, 16, 0));
        containerView.addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 68, Gravity.BOTTOM));
        recyclerListView.setPadding(recyclerListView.getPaddingLeft(), recyclerListView.getPaddingTop(),
            recyclerListView.getPaddingRight(), dp(68));
        recyclerListView.setClipToPadding(false);
    }

    @Override
    protected void updateRows() {
        // no Premium features list: the emoji, the words and the button
        rowCount = 0;
        paddingRow = rowCount++;
        additionStartRow = additionEndRow = -1;
        featuresStartRow = featuresEndRow = rowCount;
        sectionRow = -1; // (its grey strip took the profile page's colour: a band of it showed above the button)
        buttonRow = -1;
        helpUsRow = -1;
        termsRow = -1;
    }

    @Override
    protected void afterCellCreated(int viewType, View view) {
        // soft light sparkles instead of Premium's gold ones
        if (viewType == 0 && starParticlesView != null) {
            try {
                starParticlesView.drawable.resourcesProvider = resourcesProvider;
                starParticlesView.drawable.useGradient = false;
                starParticlesView.drawable.colorKey = Theme.key_dialogTextGray2;
                starParticlesView.drawable.init();
            } catch (Throwable ignore) {
            }
        }
    }

    @Override
    protected boolean needDefaultPremiumBtn() {
        return false;
    }

    @Override
    public void setTitle(boolean animated) {
        if (titleView == null || subtitleView == null) {
            return;
        }
        final String name = user != null ? ContactsController.formatName(user.first_name, user.last_name) : "";
        titleView[0].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView[0].setText(getString(R.string.SG_NameEmojiSheetTitle));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        subtitleView.setLineSpacing(AndroidUtilities.dp(2), 1f);
        subtitleView.setText(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.SG_NameEmojiSheetSubtitle, name)));
    }

    /**
     * The big emoji: its edges fade out round the centre, so an emoji with its own glow never shows the square of its
     * picture against the sheet.
     */
    public static class SoftIcon extends BackupImageView {
        private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int maskW, maskH;

        public SoftIcon(Context context) {
            super(context);
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            if (maskW != w || maskH != h) {
                maskW = w;
                maskH = h;
                mask.setShader(new RadialGradient(w / 2f, h / 2f, Math.min(w, h) / 2f,
                    new int[]{0xFF000000, 0xFF000000, 0x90000000, 0x00000000}, new float[]{0f, 0.72f, 0.9f, 1f}, Shader.TileMode.CLAMP));
            }
            final int sc = canvas.saveLayer(0, 0, w, h, null);
            super.onDraw(canvas);
            canvas.drawRect(0, 0, w, h, mask);
            canvas.restoreToCount(sc);
        }
    }
}
