package com.solegram.messenger.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.solegram.messenger.SolegramAvatarShape;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.tlgen.*;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.VectorAvatarThumbDrawable;

/**
 * Hold a person's avatar in a chat: it grows from its place into the middle of the screen over a slightly dimmed
 * background and stays there while the finger is down; letting go puts it back.
 */
public final class SolegramAvatarPeek extends View {

    private static final int DIM = 0x80;
    private static final CubicBezierInterpolator OPEN = new CubicBezierInterpolator(0.34, 1.3, 0.64, 1);
    private static SolegramAvatarPeek current;

    private final ImageReceiver image = new ImageReceiver(this);
    private final AvatarDrawable placeholder = new AvatarDrawable();
    private final RectF from = new RectF(), to = new RectF(), clipRect = new RectF();
    private final Path clip = new Path();
    private final Matrix clipMatrix = new Matrix();
    private ImageReceiver source;
    private View sourceView;
    private float sourceAlpha = 1f;
    private ViewGroup list;
    private ValueAnimator anim;
    private float progress, eased;
    private boolean closing;

    private SolegramAvatarPeek(Activity activity) {
        super(activity);
        // lifted over everything, but never with a shadow or a focus frame of its own (a tablet with a keyboard or a pen)
        setOutlineProvider(null);
        setFocusable(false);
        if (Build.VERSION.SDK_INT >= 26) {
            setDefaultFocusHighlightEnabled(false);
        }
    }

    /** True while the avatar is up and follows the finger that opened it. */
    public static boolean active() {
        return current != null && !current.closing;
    }

    /** An event of the gesture that opened the peek (from the chat's own touch dispatch). */
    public static void touch(MotionEvent e) {
        final int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            close();
        }
    }

    public static void close() {
        if (current != null) current.animateOut();
    }

    /** The chat list skips drawing this avatar while it is up here (the list sets it visible every frame). */
    public static boolean hides(ImageReceiver receiver) {
        return current != null && receiver != null && current.source == receiver;
    }

    public static void closeNow() {
        final SolegramAvatarPeek p = current;
        if (p != null) p.finish();
    }

    public static boolean show(ChatMessageCell cell, TLGen_User user) {
        try {
            if (cell == null || user == null || current != null) return false;
            final ImageReceiver src = cell.getAvatarImage();
            if (src == null || !src.getVisible() || src.getImageWidth() <= 0) return false;
            final Activity activity = AndroidUtilities.findActivity(cell.getContext());
            if (activity == null || activity.getWindow() == null) return false;
            final ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            if (decor.getWidth() <= 0 || decor.getHeight() <= 0) return false;

            final SolegramAvatarPeek p = new SolegramAvatarPeek(activity);
            if (!(cell.getParent() instanceof ViewGroup)) return false;
            final ViewGroup list = (ViewGroup) cell.getParent();
            // the chat list places the avatar itself: x is the cell's own, y is in the list's coordinates
            final int[] at = new int[2], base = new int[2];
            list.getLocationOnScreen(at);
            decor.getLocationOnScreen(base);
            final float x = at[0] - base[0] + cell.getX() + src.getImageX(), y = at[1] - base[1] + src.getImageY();
            p.from.set(x, y, x + src.getImageWidth(), y + src.getImageHeight());
            final float size = Math.min(AndroidUtilities.dp(340), Math.min(decor.getWidth(), decor.getHeight()) * 0.74f);
            final float cx = decor.getWidth() / 2f, cy = decor.getHeight() / 2f;
            p.to.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);

            p.placeholder.setInfo(cell.getMessageObject() != null ? cell.getMessageObject().currentAccount : org.telegram.messenger.UserConfig.selectedAccount, user);
            p.image.setForUserOrChat(user, p.placeholder, null, true, VectorAvatarThumbDrawable.TYPE_STATIC, true);
            p.source = src;
            p.setTranslationZ(AndroidUtilities.dp(120));
            decor.addView(p, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            current = p;
            p.list = list;
            // no swipe back / drawer while the finger holds the avatar up
            list.requestDisallowInterceptTouchEvent(true);
            list.invalidate();
            p.animateTo(1f, 380, OPEN, null);
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        }
    }

    /** The same, from an avatar view (the chat header's): a user's or a chat's photo. */
    public static boolean showFrom(View avatarView, org.telegram.tgnet.TLObject peer, int account) {
        try {
            if (avatarView == null || peer == null || current != null || !avatarView.isAttachedToWindow()
                || avatarView.getWidth() <= 0 || !(peer instanceof TLGen_User || peer instanceof TLGen_Chat)) {
                return false;
            }
            final Activity activity = AndroidUtilities.findActivity(avatarView.getContext());
            if (activity == null || activity.getWindow() == null) return false;
            final ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            if (decor.getWidth() <= 0 || decor.getHeight() <= 0) return false;
            final SolegramAvatarPeek p = new SolegramAvatarPeek(activity);
            final int[] at = new int[2], base = new int[2];
            avatarView.getLocationOnScreen(at);
            decor.getLocationOnScreen(base);
            float x = at[0] - base[0], y = at[1] - base[1], w = avatarView.getWidth() * avatarView.getScaleX(), h = avatarView.getHeight() * avatarView.getScaleY();
            if (avatarView instanceof org.telegram.ui.Components.BackupImageView) {
                final ImageReceiver r = ((org.telegram.ui.Components.BackupImageView) avatarView).getImageReceiver();
                if (r != null && r.getImageWidth() > 0) {
                    x += r.getImageX() * avatarView.getScaleX();
                    y += r.getImageY() * avatarView.getScaleY();
                    w = r.getImageWidth() * avatarView.getScaleX();
                    h = r.getImageHeight() * avatarView.getScaleY();
                }
            }
            p.from.set(x, y, x + w, y + h);
            final float size = Math.min(AndroidUtilities.dp(340), Math.min(decor.getWidth(), decor.getHeight()) * 0.74f);
            final float cx = decor.getWidth() / 2f, cy = decor.getHeight() / 2f;
            p.to.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
            if (peer instanceof TLGen_User) {
                p.placeholder.setInfo(account, (TLGen_User) peer);
            } else {
                p.placeholder.setInfo(account, (TLGen_Chat) peer);
            }
            p.image.setForUserOrChat(peer, p.placeholder, null, true, VectorAvatarThumbDrawable.TYPE_STATIC, true);
            p.sourceView = avatarView;
            p.sourceAlpha = avatarView.getAlpha();
            p.setTranslationZ(AndroidUtilities.dp(120));
            decor.addView(p, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            current = p;
            avatarView.setAlpha(0f);
            if (avatarView.getParent() != null) {
                avatarView.getParent().requestDisallowInterceptTouchEvent(true);
            }
            p.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            p.animateTo(1f, 380, OPEN, null);
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        }
    }

    private void animateTo(float target, long ms, CubicBezierInterpolator curve, Runnable end) {
        if (anim != null) {
            anim.removeAllListeners();
            anim.cancel();
        }
        final float start = target < progress ? eased : progress;
        progress = start;
        final long d = Math.max(60, (long) (ms * Math.abs(target - start)));
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(d);
        anim.addUpdateListener(a -> {
            final float f = (float) a.getAnimatedValue();
            progress = start + (target - start) * f;
            // the overshoot only on the way in; out goes straight back to the avatar's place
            eased = start + (target - start) * curve.getInterpolation(f);
            invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (end != null) end.run();
            }
        });
        anim.start();
    }

    private void animateOut() {
        if (closing) return;
        closing = true;
        animateTo(0f, 260, CubicBezierInterpolator.EASE_OUT_QUINT, this::finish);
    }

    private void finish() {
        if (current == this) current = null;
        closing = true;
        if (anim != null) {
            anim.removeAllListeners();
            anim.cancel();
            anim = null;
        }
        release();
        if (getParent() instanceof ViewGroup) {
            ((ViewGroup) getParent()).removeView(this);
        }
    }

    private void release() {
        if (current == this) current = null;
        closing = true;
        source = null;
        if (sourceView != null) {
            sourceView.setAlpha(sourceAlpha);
            sourceView = null;
        }
        if (list != null) {
            list.invalidate();
            list = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        image.onAttachedToWindow();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        image.onDetachedFromWindow();
        // removing a view while its parent detaches its children is not allowed: only let go of the state here
        if (anim != null) {
            anim.removeAllListeners();
            anim.cancel();
            anim = null;
        }
        release();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // a new finger on the dim (the one that opened it is still followed by the chat): letting go closes too
        touch(event);
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float p = Math.max(0f, Math.min(1f, progress));
        canvas.drawColor((int) (DIM * p) << 24);
        final float e = eased;
        final float l = from.left + (to.left - from.left) * e, t = from.top + (to.top - from.top) * e;
        final float w = from.width() + (to.width() - from.width()) * e, h = from.height() + (to.height() - from.height()) * e;
        if (w <= 1 || h <= 1) return;
        image.setImageCoords(l, t, w, h);
        final float half = Math.min(w, h) / 2f;
        image.setRoundRadius((int) half);
        // everything the receiver draws (the photo, the small one under it while it loads, a video's frame) stays inside
        // the avatar's outline: nothing square may show round it
        clipRect.set(l, t, l + w, t + h);
        clipRect.inset(-0.5f, -0.5f);
        final int form = image.solegramAvatarForm();
        if (form >= 0) {
            SolegramAvatarShape.fill(form, clipRect, clipMatrix, clip);
        } else {
            final float radius = image.solegramAvatarRadius(half) + 0.5f;
            clip.rewind();
            clip.addRoundRect(clipRect, radius, radius, Path.Direction.CW);
        }
        canvas.save();
        canvas.clipPath(clip);
        image.draw(canvas);
        canvas.restore();
    }
}
