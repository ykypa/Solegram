package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;

/**
 * The round camera button of the attach sheet, over the left end of its tabs while the gallery is shown (in place of the
 * live camera tile the photo grid used to start with). Its glass is the view's background, made by the sheet with a
 * padding of {@link #PAD}; the sheet says when it is shown and moves it with the tabs (ChatAttachAlert#sgUpdateCameraButton).
 */
@SuppressLint("ViewConstructor")
public class SolegramAttachCameraButton extends FrameLayout {

    /** The circle and the room around it for the glass' shadow, in dp. */
    public static final int SIZE = 48, PAD = 7;

    private boolean shown;
    private float progress;
    private ValueAnimator animator;

    public SolegramAttachCameraButton(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);

        final ImageView icon = new ImageView(context);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setImageResource(R.drawable.outline_attach_camera_24);
        ThemeBind.colorFilter(icon, Theme.key_glass_tabUnselected, resourcesProvider, PorterDuff.Mode.SRC_IN);
        ThemeBind.selectorBackground(icon, Theme.createSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_TO_BOUND_EDGE), null, ThemeBind.of(Theme.key_dialogButtonSelector), resourcesProvider);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(icon, LayoutHelper.createFrame(SIZE, SIZE, Gravity.CENTER));

        setContentDescription(LocaleController.getString(R.string.GalleryAccessAllowAccessOpenCamera));
        setFocusable(true);
        apply(0f);
    }

    /** Comes up or goes, from where it is now; {@code animated} false: at once. */
    public void setButtonShown(boolean value, boolean animated) {
        if (shown == value && (animated || animator == null)) {
            return;
        }
        shown = value;
        if (animator != null) {
            final ValueAnimator running = animator;
            animator = null;
            running.cancel();
        }
        setEnabled(value);
        if (!animated) {
            apply(value ? 1f : 0f);
            return;
        }
        final ValueAnimator next = animator = ValueAnimator.ofFloat(progress, value ? 1f : 0f);
        next.addUpdateListener(a -> {
            if (animator == a) {
                apply((float) a.getAnimatedValue());
            }
        });
        next.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator == animation) {
                    animator = null;
                    apply(shown ? 1f : 0f);
                }
            }
        });
        next.setInterpolator(value ? CubicBezierInterpolator.EASE_OUT_BACK : CubicBezierInterpolator.EASE_OUT);
        next.setDuration(value ? 320 : 160);
        next.start();
    }

    private void apply(float value) {
        progress = value;
        setAlpha(Math.max(0f, Math.min(1f, value)));
        final float scale = 0.5f + 0.5f * value;
        setScaleX(scale);
        setScaleY(scale);
        final int visibility = value > 0f ? VISIBLE : INVISIBLE;
        if (getVisibility() != visibility) {
            setVisibility(visibility);
        }
    }

    /** The circle in its parent's coordinates; false while the button is hidden or goes. */
    public boolean getCircle(RectF out) {
        if (!shown || getWidth() == 0) {
            return false;
        }
        final float x = getX(), y = getY();
        out.set(x + dp(PAD), y + dp(PAD), x + getWidth() - dp(PAD), y + getHeight() - dp(PAD));
        return true;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
    }
}
