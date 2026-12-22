/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import com.solegram.messenger.SolegramTree;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

/**
 * The chat's New Year tree at the top left, under the header: a tap opens it to decorate, a swipe to the left folds
 * it into a small tab at the edge (a tap there brings it back). Only in the season and only when the chat has a tree.
 */
@SuppressLint("ViewConstructor")
public class SolegramTreeView extends View implements SolegramTree.Listener {

    public static final int WIDTH_DP = 74;
    private static final int TAB_DP = 26;

    private final int account;
    private final long dialogId;
    private final Runnable onOpen;
    private final SolegramTreeArt.Holders holders;
    private final Paint tabPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float fold; // 0 open … 1 folded
    private ValueAnimator foldAnimator;
    private float downX, downY, dragDx;
    private boolean dragging, tracking;
    private VelocityTracker velocity;
    private boolean shown;

    public SolegramTreeView(Context context, int account, long dialogId, Runnable onOpen) {
        super(context);
        this.account = account;
        this.dialogId = dialogId;
        this.onOpen = onOpen;
        holders = new SolegramTreeArt.Holders(this, account);
        fold = SolegramTree.isFolded(dialogId) ? 1f : 0f;
        refresh();
    }

    public static int heightDp() {
        return Math.round(WIDTH_DP * SolegramTreeArt.ASPECT) + 8;
    }

    /** Re-reads the chat's tree; hidden when there is none (or out of season). */
    public void refresh() {
        final SolegramTree.Tree t = SolegramTree.get(account, dialogId);
        shown = SolegramTree.available() && t.exists;
        setVisibility(shown ? VISIBLE : GONE);
        holders.set(t.list());
    }

    @Override
    public void onTreeChanged(int account, long dialogId) {
        if (account == this.account && dialogId == this.dialogId) {
            refresh();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        SolegramTree.addListener(this);
        holders.attach();
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        SolegramTree.removeListener(this);
        holders.detach();
        if (foldAnimator != null) {
            foldAnimator.cancel();
            foldAnimator = null;
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(dp(WIDTH_DP + 8), dp(heightDp()));
    }

    /** Where the tree reaches now (this view's coordinates): the whole tree, or only the tab when folded. */
    public boolean hit(float x, float y) {
        if (!shown || getVisibility() != VISIBLE) {
            return false;
        }
        if (fold > 0.5f) {
            return x <= dp(TAB_DP + 6) && y >= dp(20) && y <= getHeight() - dp(20);
        }
        return x >= 0 && x <= getWidth() && y >= 0 && y <= getHeight();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float w = dp(WIDTH_DP);
        final float shift = -fold * (w + dp(8)) + Math.min(0, dragDx);
        if (fold < 0.999f) {
            final float a = 1f - fold;
            SolegramTreeArt.drawTree(canvas, dp(4) + shift, dp(2), w, a);
            holders.draw(canvas, dp(4) + shift, dp(2), w, a);
        }
        if (fold > 0.001f) {
            // the folded tab: a small glass-like pill at the edge with a tiny tree
            final float tabW = dp(TAB_DP), tabH = dp(40);
            final float top = (getHeight() - tabH) / 2f;
            final float x = -tabW + fold * tabW;
            rect.set(x - dp(10), top, x + tabW, top + tabH);
            tabPaint.setColor(Theme.multAlpha(Theme.getColor(Theme.key_chat_serviceBackground), 0.95f));
            canvas.drawRoundRect(rect, dp(12), dp(12), tabPaint);
            SolegramTreeArt.drawTree(canvas, x + dp(3), top + dp(5), dp(18), fold);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!hit(e.getX(), e.getY())) {
                    return false;
                }
                tracking = true;
                dragging = false;
                downX = e.getX();
                downY = e.getY();
                velocity = VelocityTracker.obtain();
                velocity.addMovement(e);
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) {
                    return false;
                }
                velocity.addMovement(e);
                final float dx = e.getX() - downX;
                if (!dragging && Math.abs(dx) > ViewConfiguration.get(getContext()).getScaledTouchSlop() && Math.abs(dx) > Math.abs(e.getY() - downY) && fold < 0.5f) {
                    dragging = true;
                }
                if (dragging) {
                    dragDx = Math.min(0, dx);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!tracking) {
                    return false;
                }
                tracking = false;
                velocity.addMovement(e);
                velocity.computeCurrentVelocity(1000);
                final float vx = velocity.getXVelocity();
                velocity.recycle();
                velocity = null;
                if (dragging) {
                    final boolean away = dragDx < -dp(WIDTH_DP) * 0.35f || vx < -dp(600);
                    final float startShift = dragDx / (dp(WIDTH_DP) + dp(8));
                    dragDx = 0;
                    animateFold(away ? 1f : 0f, Math.min(1f, -startShift));
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    && Math.hypot(e.getX() - downX, e.getY() - downY) < ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    // a tap (a scroll that started on the tree opens nothing)
                    if (fold > 0.5f) {
                        animateFold(0f, fold);
                    } else if (onOpen != null) {
                        onOpen.run();
                    }
                }
                dragging = false;
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return false;
    }

    private void animateFold(float to, float from) {
        if (foldAnimator != null) {
            foldAnimator.cancel();
        }
        SolegramTree.setFolded(dialogId, to > 0.5f);
        foldAnimator = ValueAnimator.ofFloat(from, to);
        foldAnimator.addUpdateListener(a -> {
            fold = (float) a.getAnimatedValue();
            invalidate();
        });
        foldAnimator.setDuration(320);
        foldAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        foldAnimator.start();
    }
}
