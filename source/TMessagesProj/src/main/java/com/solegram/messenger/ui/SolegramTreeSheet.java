/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.solegram.messenger.SolegramTree;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;
import org.telegram.ui.Stories.recorder.EmojiBottomSheet;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Decorating the chat's tree: the big tree with everyone's ornaments; hang new ones (quick emoji, stickers and emoji
 * from the packs, photos), drag them, pinch to resize and turn, drop one on the bin to take it off. «Готово» sends the
 * changes to the chat (hidden in Solegram, a short line elsewhere).
 */
public class SolegramTreeSheet extends BottomSheet {

    private static final String[] QUICK = {"\uD83D\uDD34", "\uD83D\uDFE1", "\uD83D\uDD35", "\u2B50", "\uD83C\uDF81", "\uD83D\uDD14", "\u2744\uFE0F", "\uD83C\uDF6C", "\uD83E\uDDE6", "\uD83C\uDF80", "\uD83C\uDF6D", "\uD83E\uDD8C", "\u26C4", "\uD83C\uDF6A"};

    private final BaseFragment fragment;
    private final int account;
    private final long dialogId;
    private final ArrayList<SolegramTree.Ornament> before = new ArrayList<>();
    private final ArrayList<SolegramTree.Ornament> work = new ArrayList<>();
    private final boolean hello;
    private final TreeCanvas canvasView;

    public static void show(BaseFragment fragment, long dialogId) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        new SolegramTreeSheet(fragment, dialogId).show();
    }

    private SolegramTreeSheet(BaseFragment fragment, long dialogId) {
        super(fragment.getParentActivity(), false, fragment.getResourceProvider());
        this.fragment = fragment;
        this.account = fragment.getCurrentAccount();
        this.dialogId = dialogId;
        final SolegramTree.Tree tree = SolegramTree.get(account, dialogId);
        hello = !tree.exists;
        for (SolegramTree.Ornament o : tree.list()) {
            before.add(o.copy());
            work.add(o.copy());
        }
        final Context context = getContext();
        fixNavigationBar(Theme.getColor(Theme.key_dialogBackground, resourcesProvider));
        setCanDismissWithSwipe(false); // drags on the tree move ornaments

        final LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(16), 0, dp(12));

        final TextView title = new TextView(context);
        title.setText(getString(R.string.SG_TreeTitle));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        title.setPadding(dp(22), 0, dp(22), dp(4));
        box.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final TextView hint = new TextView(context);
        hint.setText(getString(hello ? R.string.SG_TreeHintNew : R.string.SG_TreeHint));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        hint.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        hint.setPadding(dp(22), 0, dp(22), dp(8));
        box.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        canvasView = new TreeCanvas(context);
        box.addView(canvasView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 330, 16, 0, 16, 0));

        // quick emoji ornaments, then the packs and photos
        final HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout quick = new LinearLayout(context);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setPadding(dp(12), 0, dp(12), 0);
        for (String e : QUICK) {
            final TextView t = new TextView(context);
            t.setText(Emoji.replaceEmoji(e, t.getPaint().getFontMetricsInt(), false));
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 26);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
            t.setOnClickListener(v -> addEmoji(e));
            quick.addView(t, LayoutHelper.createLinear(46, 46));
        }
        scroll.addView(quick);
        box.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50, 0, 8, 0, 0));

        final LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        buttons.addView(textButton(context, R.string.SG_TreeAddSticker, this::openStickers), LayoutHelper.createLinear(0, 44, 1f, 16, 0, 4, 0));
        buttons.addView(textButton(context, R.string.SG_TreeAddPhoto, this::openPhotos), LayoutHelper.createLinear(0, 44, 1f, 4, 0, 16, 0));
        box.addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 6, 0, 0));

        final ButtonWithCounterView done = new ButtonWithCounterView(context, resourcesProvider);
        done.setText(getString(hello ? R.string.SG_TreeInvite : R.string.SG_TreeDone), false);
        done.setOnClickListener(v -> {
            SolegramTree.send(account, dialogId, before, work, hello);
            dismiss();
        });
        box.addView(done, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 8, 16, 0));

        setCustomView(box);
        canvasView.sync();
    }

    private TextView textButton(Context context, int text, Runnable run) {
        final TextView t = new TextView(context);
        t.setText(getString(text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        t.setTypeface(AndroidUtilities.bold());
        t.setGravity(Gravity.CENTER);
        final int c = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        t.setTextColor(c);
        t.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12), Theme.multAlpha(c, 0.12f), Theme.multAlpha(c, 0.24f)));
        t.setOnClickListener(v -> run.run());
        return t;
    }

    private boolean full() {
        if (work.size() >= SolegramTree.MAX_ORNAMENTS) {
            BulletinFactory.of(container, resourcesProvider).createSimpleBulletin(R.raw.error,
                LocaleController.formatString(R.string.SG_TreeFull, SolegramTree.MAX_ORNAMENTS)).show();
            return true;
        }
        return false;
    }

    /** A new ornament somewhere on the green part, not on top of the others if it can help it. */
    private SolegramTree.Ornament fresh(int kind) {
        final SolegramTree.Ornament o = new SolegramTree.Ornament();
        o.id = SolegramTree.newId();
        o.kind = kind;
        final java.util.Random r = new java.util.Random();
        // tiers: y 0.15..0.75 of the box, wider lower down
        final float y = 0.18f + r.nextFloat() * 0.55f;
        final float half = 0.08f + (y - 0.12f) * 0.55f;
        o.x = 0.5f + (r.nextFloat() * 2 - 1) * half;
        o.y = y;
        o.size = kind == SolegramTree.KIND_PHOTO ? 0.16f : 0.13f;
        o.rot = kind == SolegramTree.KIND_PHOTO ? 0 : (r.nextFloat() * 2 - 1) * 14f;
        o.author = UserConfig.getInstance(account).getClientUserId();
        return o;
    }

    private void addEmoji(String e) {
        if (full()) {
            return;
        }
        final SolegramTree.Ornament o = fresh(SolegramTree.KIND_EMOJI);
        o.emoji = e;
        work.add(o);
        canvasView.sync();
    }

    private void addDocument(TLRPC.Document d) {
        if (d == null || full()) {
            return;
        }
        boolean custom = false;
        TLRPC.InputStickerSet set = null;
        for (TLRPC.DocumentAttribute a : d.attributes) {
            if (a instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                custom = true;
            } else if (a instanceof TLRPC.TL_documentAttributeSticker) {
                set = a.stickerset;
            }
        }
        final SolegramTree.Ornament o;
        if (custom) {
            o = fresh(SolegramTree.KIND_CUSTOM);
        } else if (set instanceof TLRPC.TL_inputStickerSetID) {
            o = fresh(SolegramTree.KIND_STICKER);
            o.setId = set.id;
            o.setHash = set.access_hash;
            o.size = 0.2f;
        } else {
            // a sticker others can't look up by its pack: try its emoji instead
            final String alt = MessageObject.findAnimatedEmojiEmoticon(d, null);
            if (alt != null && !alt.isEmpty()) {
                addEmoji(alt);
            } else {
                BulletinFactory.of(container, resourcesProvider).createSimpleBulletin(R.raw.error, getString(R.string.SG_TreeCantUse)).show();
            }
            return;
        }
        o.docId = d.id;
        work.add(o);
        canvasView.sync();
    }

    private void openStickers() {
        final EmojiBottomSheet sheet = new EmojiBottomSheet(getContext(), false, resourcesProvider, false);
        sheet.whenDocumentSelected((parentObject, document, isGif) -> {
            if (!isGif) {
                addDocument(document);
            }
            return true;
        });
        sheet.show();
    }

    private void openPhotos() {
        if (full()) {
            return;
        }
        final Activity activity = AndroidUtilities.findActivity(getContext());
        if (activity == null) {
            return;
        }
        final ChatAttachAlert alert = new ChatAttachAlert(activity, new ChatActivity(null) {
            @Override
            public long getDialogId() {
                return 0;
            }

            @Override
            public Theme.ResourcesProvider getResourceProvider() {
                return resourcesProvider;
            }

            @Override
            public boolean isKeyboardVisible() {
                return false;
            }

            @Override
            public Activity getParentActivity() {
                return activity;
            }

            @Override
            public TLRPC.User getCurrentUser() {
                return UserConfig.getInstance(account).getCurrentUser();
            }

            @Override
            public boolean isLightStatusBar() {
                return false;
            }
        }, false, false, false, resourcesProvider);
        alert.setupPhotoPicker(getString(R.string.SG_TreeAddPhoto));
        alert.setDelegate(new ChatAttachAlert.ChatAttachViewDelegate() {
            @Override
            public boolean selectItemOnClicking() {
                return true;
            }

            @Override
            public void didPressedButton(int button, boolean arg, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long effectId, boolean invertMedia, boolean forceDocument, long payStars) {
                try {
                    final HashMap<Object, Object> photos = alert.getPhotoLayout().getSelectedPhotos();
                    if (!photos.isEmpty()) {
                        final MediaController.PhotoEntry entry = (MediaController.PhotoEntry) photos.values().iterator().next();
                        final String path = entry.imagePath != null ? entry.imagePath : entry.path;
                        if (path != null) {
                            final SolegramTree.Ornament o = fresh(SolegramTree.KIND_PHOTO);
                            o.emoji = path; // the path until it is sent (see SolegramTree.send)
                            work.add(o);
                            canvasView.sync();
                        }
                        alert.dismiss();
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        });
        alert.setOnDismissListener(d -> MediaController.forceBroadcastNewPhotos = false);
        alert.setMaxSelectedPhotos(1, false);
        alert.init();
        MediaController.forceBroadcastNewPhotos = true;
        alert.getPhotoLayout().loadGalleryPhotos();
        alert.show();
    }

    // region The big tree

    private class TreeCanvas extends View {
        private final SolegramTreeArt.Holders holders;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint binPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Drawable binIcon;
        private SolegramTree.Ornament active;
        private float lastX, lastY, lastDist, lastAngle;
        private boolean pinching, overBin;
        private float treeLeft, treeTop, treeWidth;

        TreeCanvas(Context context) {
            super(context);
            holders = new SolegramTreeArt.Holders(this, account);
            binIcon = context.getResources().getDrawable(R.drawable.msg_delete).mutate();
        }

        void sync() {
            holders.set(work);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            holders.attach();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            holders.detach();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final int w = getWidth(), h = getHeight();
            // a winter evening behind the tree
            bgPaint.setShader(new RadialGradient(w / 2f, h * 0.35f, Math.max(w, h) * 0.75f,
                new int[]{0xFF2C3E66, 0xFF16213A}, null, Shader.TileMode.CLAMP));
            AndroidUtilities.rectTmp.set(0, 0, w, h);
            canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(18), dp(18), bgPaint);
            treeWidth = Math.min(w * 0.78f, (h - dp(16)) / SolegramTreeArt.ASPECT);
            treeLeft = (w - treeWidth) / 2f;
            treeTop = (h - treeWidth * SolegramTreeArt.ASPECT) / 2f;
            SolegramTreeArt.drawTree(canvas, treeLeft, treeTop, treeWidth, 1f);
            holders.draw(canvas, treeLeft, treeTop, treeWidth, 1f);
            if (active != null) {
                // the bin, while something is held
                final float bx = w / 2f, by = h - dp(30), br = dp(overBin ? 24 : 20);
                binPaint.setColor(overBin ? 0xEEFF4D4D : 0x99000000);
                canvas.drawCircle(bx, by, br, binPaint);
                binIcon.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN));
                binIcon.setBounds((int) (bx - dp(12)), (int) (by - dp(12)), (int) (bx + dp(12)), (int) (by + dp(12)));
                binIcon.draw(canvas);
            }
        }

        private SolegramTree.Ornament at(float x, float y) {
            final float th = treeWidth * SolegramTreeArt.ASPECT;
            for (int i = work.size() - 1; i >= 0; i--) {
                final SolegramTree.Ornament o = work.get(i);
                final float cx = treeLeft + o.x * treeWidth, cy = treeTop + o.y * th, r = o.size * treeWidth / 2f + dp(6);
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) {
                    return o;
                }
            }
            return null;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    active = at(e.getX(), e.getY());
                    if (active == null) {
                        return false;
                    }
                    // the held one comes to the front
                    work.remove(active);
                    work.add(active);
                    sync();
                    getParent().requestDisallowInterceptTouchEvent(true);
                    lastX = e.getX();
                    lastY = e.getY();
                    pinching = false;
                    invalidate();
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (active != null && e.getPointerCount() == 2) {
                        pinching = true;
                        lastDist = dist(e);
                        lastAngle = angle(e);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (active == null || treeWidth <= 0) {
                        return false;
                    }
                    if (pinching && e.getPointerCount() >= 2) {
                        final float d = dist(e), a = angle(e);
                        if (lastDist > 0) {
                            active.size = Math.max(0.05f, Math.min(0.5f, active.size * d / lastDist));
                        }
                        active.rot += a - lastAngle;
                        lastDist = d;
                        lastAngle = a;
                    } else if (!pinching) {
                        final float th = treeWidth * SolegramTreeArt.ASPECT;
                        active.x = Math.max(0f, Math.min(1f, active.x + (e.getX() - lastX) / treeWidth));
                        active.y = Math.max(0f, Math.min(1f, active.y + (e.getY() - lastY) / th));
                        lastX = e.getX();
                        lastY = e.getY();
                        final float bx = getWidth() / 2f, by = getHeight() - dp(30);
                        overBin = Math.hypot(e.getX() - bx, e.getY() - by) < dp(32);
                    }
                    sync();
                    invalidate();
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    pinching = false;
                    // the finger left keeps moving it from where it is
                    final int keep = e.getActionIndex() == 0 ? 1 : 0;
                    lastX = e.getX(keep);
                    lastY = e.getY(keep);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (active != null && overBin && e.getActionMasked() == MotionEvent.ACTION_UP) {
                        work.remove(active);
                        sync();
                    }
                    active = null;
                    overBin = false;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    invalidate();
                    return true;
            }
            return false;
        }

        private float dist(MotionEvent e) {
            return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
        }

        private float angle(MotionEvent e) {
            return (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
        }
    }
    // endregion
}
