package com.solegram.messenger.ui;

import android.app.Activity;
import android.content.Context;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

import java.lang.ref.WeakReference;

/** Small hidden surprises. Five quick taps on the 3D Solegram logo: the grey cat fills the screen for five seconds. */
public final class SolegramEggs {

    private static final long CAT_MS = 5000;
    private static WeakReference<View> shownCat;

    private SolegramEggs() {
    }

    /** Counts quick taps on one view (feed it every touch event of that view); five in a row run the cat. */
    public static final class FiveTaps {
        private static final long TAP_MS = 350, GAP_MS = 650;
        private long downAt, lastTapAt;
        private float downX, downY;
        private int count;

        public void onTouch(View view, MotionEvent e) {
            if (view == null || e == null) return;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downAt = SystemClock.uptimeMillis();
                    downX = e.getX();
                    downY = e.getY();
                    break;
                case MotionEvent.ACTION_UP: {
                    final long now = SystemClock.uptimeMillis();
                    final float slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop() * 1.5f;
                    if (now - downAt > TAP_MS || Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop) {
                        count = 0;
                        break;
                    }
                    count = now - lastTapAt <= GAP_MS ? count + 1 : 1;
                    lastTapAt = now;
                    if (count >= 5) {
                        count = 0;
                        showCat(view.getContext());
                    }
                    break;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    count = 0;
                    break;
            }
        }
    }

    /** The photo stretched over the whole window (status bar too) for five seconds; touches are swallowed meanwhile. */
    public static void showCat(Context context) {
        try {
            final Activity activity = AndroidUtilities.findActivity(context);
            if (activity == null || activity.isFinishing() || activity.getWindow() == null) return;
            final View old = shownCat != null ? shownCat.get() : null;
            if (old != null && old.isAttachedToWindow()) return;
            final ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            final ImageView cat = new ImageView(activity);
            cat.setScaleType(ImageView.ScaleType.FIT_XY);
            cat.setImageResource(R.drawable.sg_egg_grey_cat);
            cat.setClickable(true);
            cat.setOnTouchListener((v, ev) -> true);
            cat.setTranslationZ(AndroidUtilities.dp(200));
            cat.setAlpha(0f);
            decor.addView(cat, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            shownCat = new WeakReference<>(cat);
            try {
                cat.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            } catch (Throwable ignore) {
            }
            cat.animate().alpha(1f).setDuration(160).start();
            cat.postDelayed(() -> cat.animate().alpha(0f).setDuration(260).withEndAction(() -> {
                if (cat.getParent() instanceof ViewGroup) {
                    ((ViewGroup) cat.getParent()).removeView(cat);
                }
                cat.setImageDrawable(null);
            }).start(), CAT_MS);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
}
