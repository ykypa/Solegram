/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.ActionBar;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.find;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.VectorDrawable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.transition.TransitionValues;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewPropertyAnimator;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.Adapters.FiltersView;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ChatAvatarContainer;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EllipsizeSpanAnimator;
import org.telegram.ui.Components.FireworksEffect;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SectionsScrollView;
import org.telegram.ui.Components.SnowflakesEffect;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.utils.glass.source.GlassSourceCrossfade;
import org.telegram.ui.MainTabsLayout;

import java.util.ArrayList;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;
import me.vkryl.android.animator.ReplaceAnimator;
import java.util.HashSet;

public class ActionBar extends FrameLayout implements FactorAnimator.Target, Theme.Colorable, MenuOverlayHost, com.solegram.messenger.ui.SolegramFluidTouch.Shape {

    public static class ActionBarMenuOnItemClick {
        public void onItemClick(int id) {

        }

        public boolean canOpenMenu() {
            return true;
        }
    }

    private BlurredBackgroundDrawable glassDrawable;
    private BlurredBackgroundDrawable glassDrawableBack;
    private BlurredBackgroundDrawable glassDrawableMenu;
    private INavigationLayout.BackButtonState backButtonState = INavigationLayout.BackButtonState.BACK;
    public ImageView backButtonImageView;
    private BackupImageView avatarSearchImageView;
    private Drawable backButtonDrawable;
    private final SimpleTextView[] titleTextView = new SimpleTextView[2];
    private SimpleTextView subtitleTextView;
    private SimpleTextView additionalSubtitleTextView;
    private View actionModeTop;
    private int actionModeColor;
    private int actionBarColor;
    private boolean isMenuOffsetSuppressed;
    public ActionBarMenu menu;
    private ActionBarMenu actionMode;
    private String actionModeTag;
    private boolean ignoreLayoutRequest;
    protected boolean occupyStatusBar = true;
    protected boolean actionModeVisible;
    private boolean addToContainer = true;
    private boolean clipContent;
    private boolean interceptTouches = true;
    private boolean forceSkipTouches;
    private int extraHeight;
    private AnimatorSet actionModeAnimation;
    private View actionModeExtraView;
    private View actionModeTranslationView;
    private View actionModeShowingView;
    private View[] actionModeHidingViews;

    private boolean supportsHolidayImage;
    private SnowflakesEffect snowflakesEffect;
    private FireworksEffect fireworksEffect;
    private Paint.FontMetricsInt fontMetricsInt;
    private boolean manualStart;
    private Rect rect;

    private int titleRightMargin;

    private boolean allowOverlayTitle;
    private CharSequence lastTitle;
    private Drawable lastRightDrawable;
    private OnClickListener rightDrawableOnClickListener;
    private CharSequence lastOverlayTitle;
    private Object[] overlayTitleToSet = new Object[3];
    private Runnable lastRunnable;
    private boolean titleOverlayShown;
    private Runnable titleActionRunnable;
    private boolean castShadows = true;
    private int shadowAlpha = 0xFF;

    public boolean menuOccupyBack;
    protected boolean isSearchFieldVisible;
    public float searchFieldVisibleAlpha;
    public int itemsBackgroundColor;
    protected int itemsActionModeBackgroundColor;
    protected int itemsColor;
    protected int itemsActionModeColor;
    private boolean isBackOverlayVisible;
    protected BaseFragment parentFragment;
    public ActionBarMenuOnItemClick actionBarMenuOnItemClick;
    private int titleColorToSet = 0;
    private boolean overlayTitleAnimation;
    private boolean titleAnimationRunning;
    private boolean fromBottom;
    private boolean centerScale;
    private CharSequence subtitle;
    private boolean drawBackButton;
    private boolean attached;
    private boolean resumed;
    private boolean attachState;
    private FrameLayout titlesContainer;
    private boolean useContainerForTitles;
    private boolean centerTitleAndGlass;
    private boolean drawSectionsBackground;

    private View.OnTouchListener interceptTouchEventListener;
    private final Theme.ResourcesProvider resourcesProvider;

    /** Draws the frosted background under the action bar and its action mode. */
    public interface BlurredBackgroundDrawer {
        void drawBlurRect(Canvas canvas, float y, Rect rect, Paint scrimPaint);
    }

    private BlurredBackgroundDrawer blurredBackgroundDrawer;
    boolean blurredBackground;
    public Paint blurScrimPaint = new Paint();
    Rect rectTmp = new Rect();

    EllipsizeSpanAnimator ellipsizeSpanAnimator = new EllipsizeSpanAnimator(this);

    public ActionBar(Context context) {
        this(context, null);
    }

    public ActionBar(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setOnClickListener(v -> {
            if (isSearchFieldVisible()) {
                return;
            }
            if (titleActionRunnable != null) {
                titleActionRunnable.run();
            }
        });
    }

    private boolean glassMode;
    private boolean glassOnlyBack;
    private boolean glassModeIsForum;

    private ChatAvatarContainer chatAvatarContainer;
    public boolean doNotDrawCenterGlass;

    public void setGlassOnlyBack() {
        glassOnlyBack = true;
    }

    public void setChatAvatarContainer(ChatAvatarContainer chatAvatarContainer) {
        this.chatAvatarContainer = chatAvatarContainer;
    }

    public void setupGlass(BlurredBackgroundDrawableViewFactory factory, BlurredBackgroundColorProvider colorProvider) {
        setupGlass(factory, colorProvider, false);
    }

    public void setupGlass(BlurredBackgroundDrawableViewFactory factory,
                           BlurredBackgroundColorProvider colorProvider,
                           boolean isForum) {
        setBackground(null);
        setClipChildren(false);
        glassMode = true;
        glassModeIsForum = isForum;
        solegramButtonsGlass = false; // the full glass header has its own bubbles
        solegramTonal = false;
        if (menu != null) {
            menu.solegramKeepTextItems = false;
        }
        glassFactory = factory;
        glassColorProvider = colorProvider;

        glassDrawable = factory.create(this)
                .setColorProvider(colorProvider)
                .setPadding(dp(6));
        solegramTitleLeftRadius = -1; // a new pill: its ends are fitted again
        if (isForum) {
            glassDrawable.setRadius(dp(18.33f), dp(23), dp(23), dp(18.33f));
        } else {
            glassDrawable.setRadius(dp(23));
        }


        glassDrawableBack = factory.create(this)
                .setColorProvider(colorProvider)
                .setRadius(dp(23))
                .setPadding(dp(6));

        glassDrawableMenu = factory.create(this)
                .setColorProvider(colorProvider)
                .setRadius(dp(23))
                .setPadding(dp(6));

        if (menu != null) {
            menu.setTranslationX(-dp(10));
            menu.setGlassMode(true);
        }
        if (actionMode != null) {
            actionMode.setTranslationX(-dp(10));
            actionMode.setGlassMode(true);
        }
        if (backButtonImageView != null) {
            backButtonImageView.setTranslationX(dp(2));
        }
    }

    /** Solegram: glass bubbles for the buttons only (back button and menu); the title stays plain text. */
    private boolean solegramButtonsGlass;
    private float solegramMenuGlassAlpha = 1f;

    private final float[] solegramExtent = new float[2];
    private boolean solegramTonal;
    /** Solegram floating header of an ordinary screen: the bar stays clear, the screen goes on under it. */
    private boolean solegramFloating;
    /** The bubbles' glass has no root view to follow: their place in the picture is set from this bar's position. */
    private boolean solegramManualGlassOffset;

    public void solegramSetFloating(boolean manualGlassOffset) {
        solegramFloating = true;
        solegramManualGlassOffset = manualGlassOffset;
        super.setBackgroundColor(Color.TRANSPARENT);
        setCastShadows(false);
    }

    private int solegramLockedColor;

    /** Solegram soft header (SolegramFloatingScreen.soften): the bar keeps the page's colour. */
    public void solegramLockColor(int color) {
        solegramLockedColor = color;
        setBackgroundColor(color);
        setShadowAlpha(0);
    }

    public int solegramLockedColor() {
        return solegramLockedColor;
    }

    public boolean solegramIsFloating() {
        return solegramFloating;
    }

    /** The header's own colour (kept while the bar is clear): the floating header's search panel uses it. */
    public int solegramHeaderColor() {
        return actionBarColor;
    }

    // Solegram floating header: the page behind the clear bar; the icons and the title stay readable on it
    private int solegramPageColor;
    private int solegramRawItemsColor, solegramRawTitleColor, solegramRawSubtitleColor;

    public void solegramSetPageColor(int pageColor, int readableColor) {
        if (solegramPageColor == pageColor && solegramReadableColor == readableColor) {
            return;
        }
        solegramPageColor = pageColor;
        solegramReadableColor = readableColor;
        // the colours the screen asked for, checked again against the new page
        if (solegramRawItemsColor != 0) {
            setItemsColor(solegramRawItemsColor, false);
        }
        if (solegramRawTitleColor != 0) {
            setTitleColor(solegramRawTitleColor);
        }
        if (solegramRawSubtitleColor != 0) {
            setSubtitleColor(solegramRawSubtitleColor);
        }
    }

    private int solegramReadableColor;

    /** A colour that would hardly show on the page behind the clear bar gives way to the page's text colour. */
    private int solegramReadable(int color) {
        if (!solegramFloating || solegramPageColor == 0 || solegramReadableColor == 0 || color == 0) {
            return color;
        }
        final double page = ColorUtils.calculateLuminance(solegramPageColor | 0xFF000000);
        if (Math.abs(ColorUtils.calculateLuminance(color | 0xFF000000) - page) >= 0.3) {
            return color;
        }
        return ColorUtils.setAlphaComponent(solegramReadableColor, Color.alpha(color));
    }

    public boolean solegramIsGlassMode() {
        return glassMode;
    }

    public int solegramExtraHeight() {
        return extraHeight;
    }
    // the menu's bubble changing between a circle and a capsule
    private org.telegram.ui.Components.AnimatedFloat solegramBubbleMorph;
    private float solegramMorphFromLeft, solegramMorphFromRight;
    private BlurredBackgroundDrawableViewFactory solegramMenuFactory;
    private BlurredBackgroundColorProvider solegramMenuColors;

    private BlurredBackgroundDrawable solegramCreateMenuBubble() {
        return solegramMenuFactory.create(menu)
            .setColorProvider(solegramMenuColors)
            .setRadius(dp(23))
            .setPadding(dp(6));
    }

    /** Solegram: the menu's bubble, drawn by the menu under its buttons (in the menu's coordinates). */
    /**
     * Solegram: draws a bubble the way fluid touch moves and stretches the view it belongs to; the glass takes what
     * it shows from where the bubble is now, so its refraction changes as it moves instead of freezing.
     */
    private void solegramDrawFluid(Canvas canvas, BlurredBackgroundDrawable drawable, View owner) {
        final int count = canvas.save();
        final boolean held = com.solegram.messenger.ui.SolegramFluidTouch.applyTo(canvas, owner);
        if (held && !solegramManualGlassOffset) {
            final float ox = drawable.getSourceOffsetX(), oy = drawable.getSourceOffsetY();
            drawable.setSourceOffset(ox + com.solegram.messenger.ui.SolegramFluidTouch.heldDX(owner), oy + com.solegram.messenger.ui.SolegramFluidTouch.heldDY(owner));
            drawable.draw(canvas);
            drawable.setSourceOffset(ox, oy);
        } else {
            drawable.draw(canvas);
        }
        canvas.restoreToCount(count);
    }

    /** Solegram, fluid touch: the real shape of a button's bubble, so the light under the finger stays inside it. */
    @Override
    public boolean fluidShape(View child, android.graphics.Path out) {
        if (child == backButtonImageView && glassDrawableBack != null && !glassDrawableBack.getBounds().isEmpty()) {
            out.set(glassDrawableBack.getPath());
            out.offset(-child.getLeft(), -child.getTop());
            return !out.isEmpty();
        }
        if (child == menu && glassDrawableMenu != null && !glassDrawableMenu.getBounds().isEmpty()) {
            out.set(glassDrawableMenu.getPath());
            if (!solegramButtonsGlass) {
                out.offset(-child.getLeft(), -child.getTop()); // drawn by the bar, in the bar's frame
            }
            return !out.isEmpty();
        }
        return false;
    }

    void solegramDrawMenuBubble(Canvas canvas) {
        if (isMenuPillInOverlay()) {
            return; // its menu grows out of it: the overlay draws the bubble meanwhile
        }
        if (!solegramButtonsGlass || glassDrawableMenu == null || menu == null || glassOnlyBack || doNotDrawGlassMenu) {
            solegramClipSearchField(null, 0, 0);
            return;
        }
        // an open search field sits in this bubble: the bubble stretches out of the buttons over the field and
        // shrinks back into them when it closes, as the search of Telegram 13.2 grows out of its button
        final View field = solegramSearchFrame();
        final boolean searchShape = field != null && isSearchFieldVisible;
        final boolean searchMorph = field != null || solegramMorphFromSearch && solegramBubbleMorph != null && solegramBubbleMorph.isInProgress();
        // when the selection bar fades the menu itself, the bubble (drawn in the menu) already fades with it
        float alpha = (menu.getAlpha() < 1f ? 1f : 1f - solegramActionModeFactor()) * (searchMorph ? 1f : 1f - searchFieldVisibleAlpha) * solegramMenuGlassAlpha
            * (hasForcedMenuWidth || searchMorph ? 1f : animatorHasMenuItems.getFloatValue());
        final int menuWidth = solegramMenuWidth();
        if (alpha <= 0f || menuWidth <= 0 && !searchMorph) {
            solegramClipSearchField(null, 0, 0);
            return;
        }
        float left = Float.POSITIVE_INFINITY, right = Float.NEGATIVE_INFINITY, anyRight = Float.NEGATIVE_INFINITY;
        boolean textLeft = false, textRight = false;
        float buttonsAlpha = 0f;
        for (int i = 0, n = menu.getChildCount(); i < n; i++) {
            final View child = menu.getChildAt(i);
            if (child != field && child.getVisibility() == VISIBLE && child.getWidth() > 0) {
                anyRight = Math.max(anyRight, child.getRight());
            }
            if (solegramShown(child)) {
                final boolean text = child instanceof ActionBarMenuItem && ((ActionBarMenuItem) child).getTextView() != null;
                if (child.getRight() > right) {
                    right = child.getRight();
                    textRight = text;
                }
                if (child.getLeft() < left) {
                    left = child.getLeft();
                    textLeft = text;
                }
                buttonsAlpha = Math.max(buttonsAlpha, child.getAlpha());
            }
        }
        if (right == Float.NEGATIVE_INFINITY && !searchShape) {
            solegramClipSearchField(null, 0, 0);
            return;
        }
        alpha *= searchMorph ? 1f : Math.min(1f, buttonsAlpha); // the bubble fades with its buttons
        final int p = dp(6);
        final int s = dp(46);
        // the row of buttons in the bar, in the menu's coordinates
        final int t = (occupyStatusBar ? getStatusBarInset() : 0) + (getCurrentActionBarHeight() - s) / 2 - p - (int) menu.getY();
        final int shape;
        int boundsLeft, boundsRight;
        if (searchShape) {
            shape = SOLEGRAM_SHAPE_SEARCH;
            // from the back button's bubble (with a gap) to the last button: the buttons that stay beside the field
            // (with hidden icons) and its clear button are in it
            final int back = backButtonImageView != null && backButtonImageView.getVisibility() == VISIBLE
                ? s + p + dp(6) : dp(10);
            final int l = Math.max(field.getLeft() - dp(8), (int) (back - menu.getX()));
            final int r = (int) Math.max(field.getRight(), anyRight) - dp(SOLEGRAM_BUBBLE_INSET);
            boundsLeft = l - p;
            boundsRight = Math.max(r, l + s) + p;
        } else if (textLeft || textRight) {
            shape = SOLEGRAM_SHAPE_CAPSULE;
            // a word ("Save", "Done") gets a capsule round it with even room on both sides, not an icon's circle
            final int textPad = dp(10);
            int l = (int) left + (textLeft ? -textPad : dp(SOLEGRAM_BUBBLE_INSET));
            int r = (int) right + (textRight ? textPad : -dp(SOLEGRAM_BUBBLE_INSET));
            if (r - l < s) {
                final int grow = (s - (r - l) + 1) / 2;
                l -= grow;
                r += grow;
            }
            boundsLeft = l - p;
            boundsRight = r + p;
        } else {
            shape = SOLEGRAM_SHAPE_BUTTONS;
            boundsRight = (int) right - dp(SOLEGRAM_BUBBLE_INSET) + p;
            boundsLeft = boundsRight - Math.max(s, menuWidth) - p * 2;
        }
        // a circle turning into a capsule (a word appears among the buttons), the buttons stretching into the search
        // field, and back: the bubble changes shape smoothly
        if (shape != solegramBubbleShape) {
            final boolean wasSearch = solegramBubbleShape == SOLEGRAM_SHAPE_SEARCH;
            solegramBubbleShape = shape;
            final android.graphics.Rect was = glassDrawableMenu.getBounds();
            final boolean search = wasSearch || shape == SOLEGRAM_SHAPE_SEARCH;
            final boolean drawn = !was.isEmpty() && glassDrawableMenu.getAlpha() > 0;
            if (drawn || search) {
                if (drawn) {
                    // from where it is drawn now, also when it turns back halfway
                    solegramMorphFromLeft = was.left;
                    solegramMorphFromRight = was.right;
                } else {
                    // a bar with no bubble yet: the search field still grows out of a button-sized one at its end
                    solegramMorphFromLeft = boundsRight - s - p * 2;
                    solegramMorphFromRight = boundsRight;
                }
                if (solegramBubbleMorph == null) {
                    solegramBubbleMorph = new org.telegram.ui.Components.AnimatedFloat(menu, 0, 320, CubicBezierInterpolator.EASE_OUT_QUINT);
                }
                solegramBubbleMorph.setDuration(search ? 420 : 320);
                solegramMorphFromSearch = search;
                solegramBubbleMorph.set(0f, true);
            }
        }
        if (solegramBubbleMorph != null) {
            final float morph = solegramBubbleMorph.set(1f);
            if (morph < 1f) {
                boundsLeft = (int) AndroidUtilities.lerp(solegramMorphFromLeft, boundsLeft, morph);
                boundsRight = (int) AndroidUtilities.lerp(solegramMorphFromRight, boundsRight, morph);
            }
        }
        glassDrawableMenu.setBounds(boundsLeft, t, boundsRight, t + s + p * 2);
        if (solegramActionModeFactor() <= 0f && !searchMorph) {
            solegramMenuBubbleFrom.set(boundsLeft, t, boundsRight, t + s + p * 2);
        }
        // the field shows only inside the bubble, so it comes out of the button with it
        solegramClipSearchField(field, boundsLeft + p, boundsRight - p);
        if (solegramManualGlassOffset) {
            glassDrawableMenu.setSourceOffset(getX() + menu.getX(), getY() + menu.getY());
        }
        final int alpha255 = (int) (255 * alpha);
        if (glassDrawableMenu.getAlpha() != alpha255) {
            glassDrawableMenu.setAlpha(alpha255);
        }
        // fluid touch moves the whole menu (its buttons share this bubble): the bubble goes with it, and the glass
        // follows the menu's real position, so what it shows keeps changing as it moves
        glassDrawableMenu.draw(canvas);
    }

    private BlurredBackgroundDrawable solegramActionBackGlass, solegramActionMenuGlass;

    boolean solegramIsActionMode(ActionBarMenu menu) {
        return menu != null && menu == actionMode;
    }
    private final android.graphics.Rect solegramMenuBubbleFrom = new android.graphics.Rect();

    /**
     * Solegram: bubbles of the selection bar, drawn by it over its own panel (in its coordinates): one under the
     * close button and one round its buttons. The latter grows out of the header's bubble as the bar comes in and
     * goes back into it, so the buttons look like they change, not like a second bar crossfading in.
     */
    void solegramDrawActionModeBubbles(Canvas canvas) {
        if (!solegramButtonsGlass || solegramMenuFactory == null || actionMode == null || glassOnlyBack) {
            return;
        }
        final float factor = solegramActionModeFactor();
        if (factor <= 0f) {
            return;
        }
        final int p = dp(6);
        final int s = dp(46);
        final float ox = actionMode.getX();
        final float oy = actionMode.getY();
        final int t = (occupyStatusBar ? getStatusBarInset() : 0) + (getCurrentActionBarHeight() - s) / 2 - p - (int) oy;
        final int b = t + s + p * 2;
        if (backButtonImageView != null && backButtonImageView.getVisibility() == VISIBLE && backButtonImageView.getAlpha() > 0.02f) {
            if (solegramActionBackGlass == null) {
                solegramActionBackGlass = solegramMenuFactory.create(actionMode)
                    .setColorProvider(solegramMenuColors)
                    .setRadius(dp(23))
                    .setPadding(p);
            }
            solegramActionBackGlass.setBounds((int) -ox, t, (int) (s + p * 2 - ox), b);
            if (solegramManualGlassOffset) {
                solegramActionBackGlass.setSourceOffset(getX() + ox, getY() + oy);
            }
            final int alpha255 = (int) (255 * backButtonImageView.getAlpha());
            if (solegramActionBackGlass.getAlpha() != alpha255) {
                solegramActionBackGlass.setAlpha(alpha255);
            }
            solegramDrawFluid(canvas, solegramActionBackGlass, backButtonImageView);
        }
        float left = Float.POSITIVE_INFINITY, right = Float.NEGATIVE_INFINITY;
        boolean textLeft = false, textRight = false;
        for (int i = 0, n = actionMode.getChildCount(); i < n; i++) {
            final View child = actionMode.getChildAt(i);
            if (!(child instanceof ActionBarMenuItem) || !solegramShown(child)) {
                continue; // the counter and other views of the bar are not buttons
            }
            final boolean text = ((ActionBarMenuItem) child).getTextView() != null;
            if (child.getRight() > right) {
                right = child.getRight();
                textRight = text;
            }
            if (child.getLeft() < left) {
                left = child.getLeft();
                textLeft = text;
            }
        }
        if (right == Float.NEGATIVE_INFINITY) {
            return;
        }
        final int textPad = dp(10);
        int l = (int) left + (textLeft ? -textPad : dp(SOLEGRAM_BUBBLE_INSET));
        int r = (int) right + (textRight ? textPad : -dp(SOLEGRAM_BUBBLE_INSET));
        if (r - l < s) {
            final int grow = (s - (r - l) + 1) / 2;
            l -= grow;
            r += grow;
        }
        int boundsLeft = l - p, boundsRight = r + p;
        // out of the header's bubble (where it was last drawn), back into it as the bar goes
        if (factor < 1f && glassDrawableMenu != null && menu != null && !solegramMenuBubbleFrom.isEmpty()) {
            final float k = CubicBezierInterpolator.EASE_OUT.getInterpolation(factor);
            final float dx = menu.getX() - ox;
            boundsLeft = (int) AndroidUtilities.lerp(solegramMenuBubbleFrom.left + dx, boundsLeft, k);
            boundsRight = (int) AndroidUtilities.lerp(solegramMenuBubbleFrom.right + dx, boundsRight, k);
        }
        if (solegramActionMenuGlass == null) {
            solegramActionMenuGlass = solegramMenuFactory.create(actionMode)
                .setColorProvider(solegramMenuColors)
                .setRadius(dp(23))
                .setPadding(p);
        }
        solegramActionMenuGlass.setBounds(boundsLeft, t, boundsRight, b);
        if (solegramManualGlassOffset) {
            solegramActionMenuGlass.setSourceOffset(getX() + ox, getY() + oy);
        }
        solegramActionMenuGlass.draw(canvas);
    }

    private static final int SOLEGRAM_SHAPE_BUTTONS = 0, SOLEGRAM_SHAPE_CAPSULE = 1, SOLEGRAM_SHAPE_SEARCH = 2;
    private int solegramBubbleShape;
    private boolean solegramMorphFromSearch;
    private View solegramClippedField;
    private final android.graphics.Rect solegramFieldClip = new android.graphics.Rect();

    /** Solegram: the frame of this bar's search field while it shows (also while it fades away), else null. */
    private View solegramSearchFrame() {
        if (menu == null) {
            return null;
        }
        for (int i = 0, n = menu.getChildCount(); i < n; i++) {
            final View child = menu.getChildAt(i);
            if (child instanceof ActionBarMenuItem) {
                final View frame = ((ActionBarMenuItem) child).solegramSearchFrame();
                if (frame != null) {
                    return frame;
                }
            }
        }
        return null;
    }

    /** Solegram: lets the search field show only between these edges of the menu (null field: no clip). */
    private void solegramClipSearchField(View field, int left, int right) {
        if (solegramClippedField != null && solegramClippedField != field) {
            solegramClippedField.setClipBounds(null);
            solegramClippedField = null;
        }
        if (field == null) {
            return;
        }
        // in the field's own coordinates: it may still be sliding in
        final int x = (int) field.getX();
        solegramFieldClip.set(left - x, 0, Math.max(left, right) - x, field.getHeight());
        final android.graphics.Rect now = field.getClipBounds();
        if (now == null || !now.equals(solegramFieldClip)) {
            field.setClipBounds(solegramFieldClip);
        }
        solegramClippedField = field;
    }

    /**
     * A button that really shows: visible, not faded or scaled away (done buttons hide that way), and not the
     * search field that stretches over the bar while the search is open.
     */
    private static boolean solegramShown(View child) {
        if (child.getVisibility() != VISIBLE || child.getWidth() <= 0 || child.getAlpha() <= 0.02f || child.getScaleX() <= 0.02f) {
            return false;
        }
        final ViewGroup.LayoutParams params = child.getLayoutParams();
        return !(params instanceof LinearLayout.LayoutParams && ((LinearLayout.LayoutParams) params).weight > 0);
    }

    boolean solegramMenuBubbleActive() {
        return solegramButtonsGlass;
    }

    private void solegramInvalidateBubbles() {
        invalidate();
        if (solegramButtonsGlass && menu != null) {
            menu.invalidate();
        }
    }

    /**
     * Solegram: bubbles for the back button and the menu of an ordinary header - a soft veil of the icons'
     * own colour with a light rim, so they read on any header colour.
     */
    public void solegramSetupTonalButtons() {
        final org.telegram.utils.glass.source.GlassSourceColor source = new org.telegram.utils.glass.source.GlassSourceColor();
        source.setColor(0);
        final BlurredBackgroundDrawableViewFactory factory = new BlurredBackgroundDrawableViewFactory(source);
        final BlurredBackgroundColorProvider colors = new org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder(resourcesProvider)
            .setBackgroundColor((r, isDark) -> Theme.multAlpha(solegramIconColor(), 0.09f))
            .setStrokeColorTop((r, isDark) -> Theme.multAlpha(solegramIconColor(), 0.16f))
            .setStrokeColorBottom((r, isDark) -> Theme.multAlpha(solegramIconColor(), 0.06f))
            .setShadowColor(0, 0)
            .setStrokeWidth(dp(1) * 0.8f, dp(1) * 0.8f)
            .build();
        solegramSetupButtonsGlass(factory, colors);
        solegramTonal = true;
    }

    private int solegramIconColor() {
        return itemsColor != 0 ? itemsColor : Theme.getColor(Theme.key_actionBarDefaultIcon, resourcesProvider);
    }

    /**
     * Solegram: left and right edges of the visible buttons in this bar, from where they really are -
     * any view in the menu counts, also ones that plugins add.
     */
    private boolean solegramMenuExtent(float[] out) {
        if (menu == null || menu.getVisibility() == GONE) {
            return false;
        }
        float left = Float.POSITIVE_INFINITY, right = Float.NEGATIVE_INFINITY;
        for (int i = 0, n = menu.getChildCount(); i < n; i++) {
            final View child = menu.getChildAt(i);
            if (!solegramShown(child)) {
                continue;
            }
            left = Math.min(left, child.getLeft());
            right = Math.max(right, child.getRight());
        }
        if (right <= left) {
            return false;
        }
        out[0] = menu.getX() + left;
        out[1] = menu.getX() + right;
        return true;
    }

    /** Solegram: left edge of the buttons' glass bubble as drawn, or -1 when there is none. */
    public float solegramMenuBubbleLeft() {
        if (!solegramButtonsGlass || !solegramMenuExtent(solegramExtent)) {
            return -1;
        }
        return solegramExtent[1] - dp(SOLEGRAM_BUBBLE_INSET) - solegramMenuWidth();
    }

    // the bubble ends this far inside the last button, so it is centred on 48dp icon buttons
    private static final int SOLEGRAM_BUBBLE_INSET = 1;

    /** Solegram: where the left edge of the buttons' bubble ends up once its width animation is over, or -1. */
    public float solegramMenuBubbleTargetLeft() {
        if (!solegramButtonsGlass || !solegramMenuExtent(solegramExtent)) {
            return -1;
        }
        return solegramExtent[1] - dp(SOLEGRAM_BUBBLE_INSET) - (hasForcedMenuWidth ? forcedMenuWidth : animatorMenuItemsWidth.getToFactor());
    }

    private int solegramMenuWidth() {
        return hasForcedMenuWidth ? forcedMenuWidth : (int) animatorMenuItemsWidth.getFactor();
    }

    /** Solegram: how much of the menu's bubble shows, following the screen's own hiding of its buttons. */
    public void solegramSetMenuGlassAlpha(float alpha) {
        if (solegramMenuGlassAlpha != alpha) {
            solegramMenuGlassAlpha = alpha;
            solegramInvalidateBubbles();
        }
    }

    public void solegramSetupButtonsGlass(BlurredBackgroundDrawableViewFactory factory, BlurredBackgroundColorProvider colorProvider) {
        solegramButtonsGlass = true;
        solegramTonal = false;
        solegramMenuFactory = factory;
        solegramMenuColors = colorProvider;
        // the menus of its buttons grow out of this glass (Telegram 13.2's menus in the overlay of the screen)
        glassFactory = factory;
        glassColorProvider = colorProvider;
        setClipChildren(false);
        glassDrawableBack = factory.create(this)
            .setColorProvider(colorProvider)
            .setRadius(dp(23))
            .setPadding(dp(6));
        // the menu draws its own bubble (see solegramDrawMenuBubble): it fades and moves with the buttons
        glassDrawableMenu = menu != null ? solegramCreateMenuBubble() : null;
        if (menu != null) {
            // the items sit closer together inside their bubble, as in a chat
            menu.setTranslationX(-dp(10));
            menu.setGlassMode(true);
            menu.solegramKeepTextItems = true;
            menu.requestLayout();
        }
        if (backButtonImageView != null) {
            backButtonImageView.setTranslationX(dp(2));
        }
        invalidate();
    }

    /* Menus in the overlay of the screen (see ActionBarMenuItem#setSubMenuOverlayProvider) */

    /**
     * Solegram: the overlay of the screen this bar is on (its fragment's). Every menu of a button on glass grows out of
     * that glass, as Telegram 13.2 does it in its new headers, not only the menus Telegram set up for it.
     */
    public org.telegram.messenger.Utilities.Callback0Return<SimpleActionBarMenuOverlay> solegramMenuOverlayProvider;

    /** Solegram: a menu of this bar can grow out of its glass (the bar has glass buttons). */
    /**
     * Solegram: its menus can grow out of its glass in the screen's overlay - a bar whose glass sees the screen. The
     * tonal bubbles of an ordinary header see nothing (a veil of a colour): their menus stay live glass popups.
     */
    public boolean solegramHasMenuGlass() {
        return glassFactory != null && !solegramTonal;
    }

    private BlurredBackgroundDrawableViewFactory glassFactory;
    private BlurredBackgroundColorProvider glassColorProvider;
    private BlurredBackgroundDrawableViewFactory menuGlassFactory;
    private GlassSourceCrossfade menuGlassSource;
    private int menuRise;
    private SimpleActionBarMenuOverlay openMenuOverlay;
    private ActionBarMenuItem openMenuItem;
    private final RectF menuItemRect = new RectF();

    /**
     * The glass of the menus in the overlay: the glass of the buttons going over to frosted glass by {@code source}'s
     * progress; without a factory the menus are on the glass of the buttons.
     */
    public void setMenuGlass(BlurredBackgroundDrawableViewFactory factory, GlassSourceCrossfade source) {
        menuGlassFactory = factory;
        menuGlassSource = source;
    }

    public void setMenuRise(int rise) {
        menuRise = rise;
    }

    @Override
    public int getMenuRise() {
        return menuRise;
    }

    @Override
    public BlurredBackgroundDrawable createMenuGlass(View owner) {
        final BlurredBackgroundDrawableViewFactory factory = menuGlassFactory != null ? menuGlassFactory : glassFactory;
        if (factory == null) {
            return null;
        }
        return factory.create(owner).setColorProvider(glassColorProvider).setRadius(dp(23)).setPadding(dp(6));
    }

    @Override
    public BlurredBackgroundColorProvider getMenuGlassColorProvider() {
        return glassColorProvider;
    }

    @Override
    public int getButtonsGlassBackgroundColor() {
        return glassColorProvider != null ? glassColorProvider.getBackgroundColor() : 0;
    }

    @Override
    public BlurredBackgroundColorProvider getButtonsGlassColorProvider() {
        return glassColorProvider;
    }

    @Override
    public boolean hasMenuGlassStroke() {
        return true;
    }

    @Override
    public void setMenuGlassFrostedProgress(float progress) {
        if (menuGlassSource != null) {
            menuGlassSource.setProgress(progress);
        }
    }

    @Override
    public boolean getMenuItemGlassRect(ActionBarMenuItem item, RectF out) {
        final int p = dp(6);
        if (solegramButtonsGlass) {
            // Solegram: the bubble is drawn by the menu, its bounds are in the menu's coordinates, not the bar's
            if (item.getParent() == menu && glassDrawableMenu != null && menu != null && !doNotDrawGlassMenu && !glassOnlyBack
                    && solegramBubbleShape != SOLEGRAM_SHAPE_SEARCH && solegramActionModeFactor() == 0
                    && !glassDrawableMenu.getBounds().isEmpty() && glassDrawableMenu.getAlpha() > 0) {
                out.set(glassDrawableMenu.getBounds());
                out.offset(menu.getX(), menu.getY());
                out.inset(p, p);
                return true;
            }
            // a button of the selection bar (or a bar without its bubble): a circle round it, on the row of buttons
            final int s = dp(46);
            final float half = s / 2f;
            final View itemMenu = (View) item.getParent();
            final float cx = (itemMenu != null ? itemMenu.getX() : 0) + item.getX() + item.getWidth() / 2f;
            final float cy = (occupyStatusBar ? getStatusBarInset() : 0) + getCurrentActionBarHeight() / 2f;
            out.set(cx - half, cy - half, cx + half, cy + half);
            return false;
        }
        if (item.getParent() == menu && glassDrawableMenu != null && !doNotDrawGlassMenu && !glassOnlyBack
                && searchFactor == 0 && getActionModeFactor() == 0 && !glassDrawableMenu.getBounds().isEmpty()) {
            out.set(glassDrawableMenu.getBounds());
            out.inset(p, p);
            return true;
        }
        final int s = dp(46);
        final float half = s / 2f;
        final View itemMenu = (View) item.getParent();
        final float cx = (itemMenu != null ? itemMenu.getX() : 0) + item.getX() + item.getWidth() / 2f;
        final float cy = getHeight() - extraHeight - (getCurrentActionBarHeight() + s) / 2f + half;
        out.set(cx - half, cy - half, cx + half, cy + half);
        return false;
    }

    @Override
    public View getMenuView() {
        return menu;
    }

    /** Solegram: told when a menu of this bar opens in the screen's overlay and when it has closed. */
    public Runnable solegramOnMenuOverlayChanged;

    /** Solegram: how much the title and subtitle fade while a menu opens under them (0: not at all). */
    private float solegramTitleFade;

    /**
     * Solegram: a menu of this bar in an overlay drawn under the bar (a screen whose header is not one of its own
     * views, as SoleWallet): the title would stay on top of the open menu, so it fades out as the menu grows.
     */
    @Override
    public void solegramMenuProgress(float progress) {
        final float fade = solegramMenuUnderBar() ? org.telegram.messenger.Utilities.clamp01(progress) : 0f;
        if (Math.abs(fade - solegramTitleFade) > 0.002f) {
            solegramTitleFade = fade;
            invalidate();
        }
    }

    private boolean solegramMenuUnderBar() {
        final SimpleActionBarMenuOverlay overlay = openMenuOverlay;
        if (overlay == null || !(getParent() instanceof ViewGroup)) {
            return false;
        }
        final ViewGroup parent = (ViewGroup) getParent();
        // the overlay drawn after the bar (in the same parent) is over it: nothing to do
        return !(overlay.getParent() == parent && parent.indexOfChild(overlay) > parent.indexOfChild(this));
    }

    @Override
    public void setMenuOverlay(SimpleActionBarMenuOverlay overlay, ActionBarMenuItem item) {
        openMenuOverlay = overlay;
        openMenuItem = item;
        if (overlay == null && solegramTitleFade != 0f) {
            solegramTitleFade = 0f;
        }
        invalidate();
        if (solegramOnMenuOverlayChanged != null) {
            solegramOnMenuOverlayChanged.run();
        }
        if (menu != null) {
            // Solegram: the menu draws the bubble itself; while the overlay drew the menu it was left out of the menu's
            // drawing, which the bar then kept showing (only the icons, no pill) until something redrew the menu
            menu.invalidate();
        }
    }

    @Override
    public SimpleActionBarMenuOverlay getOpenMenuOverlay() {
        return openMenuOverlay;
    }

    @Override
    public Theme.ResourcesProvider getMenuResourcesProvider() {
        return resourcesProvider;
    }

    /** A menu growing out of the pill of the buttons takes over its glass and its buttons. */
    private boolean isMenuPillInOverlay() {
        return openMenuItem != null && openMenuItem.getParent() == menu && getMenuItemGlassRect(openMenuItem, menuItemRect);
    }

    public boolean isMenuOverlayOpened() {
        return openMenuOverlay != null && openMenuOverlay.isOpened();
    }

    public void closeMenuOverlay(boolean animated) {
        if (openMenuOverlay != null) {
            openMenuOverlay.close(animated);
        }
    }

    public INavigationLayout.BackButtonState getBackButtonState() {
        if (backButtonDrawable instanceof INavigationLayout.IBackButtonDrawable) {
            return ((INavigationLayout.IBackButtonDrawable) backButtonDrawable).getBackButtonState();
        }
        return backButtonState;
    }

    private void createBackButtonImage() {
        if (backButtonImageView != null) {
            return;
        }
        backButtonImageView = new ImageView(getContext());
        backButtonImageView.setScaleType(ImageView.ScaleType.CENTER);
        backButtonImageView.setBackgroundDrawable(Theme.createSelectorDrawable(itemsBackgroundColor));
        backButtonImageView.setPadding(dp(1), 0, 0, 0);
        addView(backButtonImageView, LayoutHelper.createFrame(54, 54, Gravity.LEFT | Gravity.TOP));
        if (solegramButtonsGlass) {
            backButtonImageView.setTranslationX(dp(2)); // centred in its bubble
        }

        backButtonImageView.setOnClickListener(v -> {
            com.solegram.messenger.ui.SolegramIconMotion.play(backButtonImageView, com.solegram.messenger.ui.SolegramIconMotion.NUDGE_BACK); // Solegram
            if (!actionModeVisible && isSearchFieldVisible) {
                closeSearchField();
                return;
            }
            if (actionBarMenuOnItemClick != null) {
                actionBarMenuOnItemClick.onItemClick(-1);
            }
        });
        backButtonImageView.setContentDescription(LocaleController.getString(R.string.AccDescrGoBack));
    }

    public Drawable getBackButtonDrawable() {
        return backButtonDrawable;
    }

    public void setBackButtonDrawable(Drawable drawable) {
        if (backButtonImageView == null) {
            createBackButtonImage();
        }
        backButtonImageView.setVisibility(drawable == null ? GONE : VISIBLE);
        backButtonImageView.setImageDrawable(backButtonDrawable = drawable);
        if (drawable instanceof BackDrawable) {
            BackDrawable backDrawable = (BackDrawable) drawable;
            backDrawable.setRotation(isActionModeShowed() ? 1 : 0, false);
            backDrawable.setRotatedColor(itemsActionModeColor);
            backDrawable.setColor(itemsColor);
        } else if (drawable instanceof MenuDrawable) {
            MenuDrawable menuDrawable = (MenuDrawable) drawable;
            menuDrawable.setBackColor(actionBarColor);
            menuDrawable.setIconColor(itemsColor);
        } else if (drawable instanceof BitmapDrawable || drawable instanceof VectorDrawable) {
            backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        }
        if (mAlwaysApplyColorFilterToBackButton) {
            backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        }

        checkBackButtonLayerType();
    }

    private void checkBackButtonLayerType() {
        if (backButtonImageView == null) {
            return;
        }

        // BackDrawable is expensive for render thread because it uses PathStencilCoverOp

        final Drawable drawable = backButtonImageView.getDrawable();
        final int layerToSet = (drawable instanceof BackDrawable || drawable instanceof MenuDrawable) ?
                View.LAYER_TYPE_HARDWARE :
                View.LAYER_TYPE_NONE;

        if (backButtonImageView.getLayerType() != layerToSet) {
            backButtonImageView.setLayerType(layerToSet, null);
            backButtonImageView.invalidate();
        }
    }

    public void setBackButtonContentDescription(CharSequence description) {
        if (backButtonImageView != null) {
            backButtonImageView.setContentDescription(description);
        }
    }

    public void setSupportsHolidayImage(boolean value) {
        supportsHolidayImage = value;
        if (supportsHolidayImage) {
            fontMetricsInt = new Paint.FontMetricsInt();
            rect = new Rect();
        }
        invalidate();
    }

    public BackupImageView getSearchAvatarImageView() {
        return avatarSearchImageView;
    }

    public void setSearchAvatarImageView(BackupImageView backupImageView) {
        if (avatarSearchImageView == backupImageView) {
            return;
        }
        if (avatarSearchImageView != null) {
            removeView(avatarSearchImageView);
        }
        avatarSearchImageView = backupImageView;
        if (avatarSearchImageView != null) {
            addView(avatarSearchImageView);
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (supportsHolidayImage && !titleOverlayShown && !LocaleController.isRTL && ev.getAction() == MotionEvent.ACTION_DOWN) {
            Drawable drawable = Theme.getCurrentHolidayDrawable();
            if (drawable != null && drawable.getBounds().contains((int) ev.getX(), (int) ev.getY())) {
                manualStart = true;
                if (snowflakesEffect == null) {
                    fireworksEffect = null;
                    snowflakesEffect = new SnowflakesEffect(0);
                    titleTextView[0].invalidate();
                    invalidate();
                } else {
                    snowflakesEffect = null;
                    fireworksEffect = new FireworksEffect();
                    titleTextView[0].invalidate();
                    invalidate();
                }
            }
        }
        return interceptTouchEventListener != null && interceptTouchEventListener.onTouch(this, ev) || super.onInterceptTouchEvent(ev);
    }

    protected boolean shouldClipChild(View child) {
        return clipContent && (child == titleTextView[0] || child == titleTextView[1] || child == subtitleTextView || child == menu || child == backButtonImageView || child == additionalSubtitleTextView || child == titlesContainer);
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (child == chatAvatarContainer && chatAvatarContainer.sgAvatarRight && solegramPillRight > solegramPillLeft
                && searchFactor == 0 && getActionModeFactor() == 0) {
            // Solegram: the name never shows past its pill (a text longer than the pill fades out at its end)
            canvas.save();
            canvas.clipRect(solegramPillLeft + dp(4), 0, solegramPillRight - dp(4), getHeight());
            final boolean r = solegramDrawChild(canvas, child, drawingTime);
            canvas.restore();
            return r;
        }
        return solegramDrawChild(canvas, child, drawingTime);
    }

    private boolean solegramDrawChild(Canvas canvas, View child, long drawingTime) {
        if (parentFragment != null && parentFragment.getParentLayout() != null && parentFragment.getParentLayout().isActionBarInCrossfade()) {
            return false;
        }
        if (solegramTitleFade > 0f && (child == titleTextView[0] || child == titleTextView[1] || child == subtitleTextView
                || child == additionalSubtitleTextView || child == titlesContainer)) {
            // Solegram: the title gives way to a menu opening under the bar (solegramMenuProgress)
            final int alpha = Math.round(255 * (1f - solegramTitleFade));
            if (alpha <= 0) {
                return false;
            }
            canvas.saveLayerAlpha(null, alpha);
            final boolean drawn = super.drawChild(canvas, child, drawingTime);
            canvas.restore();
            return drawn;
        }
        if (drawBackButton && child == backButtonImageView) {
            return true;
        }
        if (child == menu && openMenuItem != null && isMenuPillInOverlay()) {
            return true;
        }

        boolean clip = shouldClipChild(child);
        if (clip) {
            canvas.save();
            canvas.clipRect(0, -getTranslationY() + (occupyStatusBar ? getStatusBarInset() : 0), getMeasuredWidth(), getMeasuredHeight());
        }
        boolean result = super.drawChild(canvas, child, drawingTime);
        if (supportsHolidayImage && !titleOverlayShown && !LocaleController.isRTL && (child == titleTextView[0] || child == titleTextView[1] || child == titlesContainer && useContainerForTitles)) {
            Drawable drawable = Theme.getCurrentHolidayDrawable();
            if (drawable != null) {
                SimpleTextView titleView = child == titlesContainer ? titleTextView[0] : (SimpleTextView) child;
                if (titleView != null && titleView.getVisibility() == View.VISIBLE && titleView.getText() instanceof String) {
                    TextPaint textPaint = titleView.getTextPaint();
                    textPaint.getFontMetricsInt(fontMetricsInt);
                    textPaint.getTextBounds((String) titleView.getText(), 0, 1, rect);
                    int x = titleView.getTextStartX() + Theme.getCurrentHolidayDrawableXOffset() + (rect.width() - (drawable.getIntrinsicWidth() + Theme.getCurrentHolidayDrawableXOffset())) / 2;
                    int y = titleView.getTextStartY() + Theme.getCurrentHolidayDrawableYOffset() + (int) Math.ceil((titleView.getTextHeight() - rect.height()) / 2.0f) + (int) (dp(8) * (1f - titlesContainer.getScaleY()));
                    drawable.setBounds(x, y - drawable.getIntrinsicHeight(), x + drawable.getIntrinsicWidth(), y);
                    drawable.setAlpha((int) (255 * titlesContainer.getAlpha() * titleView.getAlpha()));
                    drawable.draw(canvas);
                    if (overlayTitleAnimationInProgress) {
                        child.invalidate();
                        invalidate();
                    }
                }

                if (Theme.canStartHolidayAnimation()) {
                    if (snowflakesEffect == null) {
                        snowflakesEffect = new SnowflakesEffect(0);
                    }
                } else if (!manualStart) {
                    if (snowflakesEffect != null) {
                        snowflakesEffect = null;
                    }
                }
                if (snowflakesEffect != null) {
                    snowflakesEffect.onDraw(this, canvas);
                } else if (fireworksEffect != null) {
                    fireworksEffect.onDraw(this, canvas);
                }
            }
        }
        if (clip) {
            canvas.restore();
        }
        return result;
    }

    @Override
    public void setTranslationY(float translationY) {
        super.setTranslationY(translationY);
        if (clipContent) {
            invalidate();
        }
    }

    public void setBackButtonImage(int resource) {
        if (backButtonImageView == null) {
            createBackButtonImage();
        }
        backButtonImageView.setVisibility(resource == 0 ? GONE : VISIBLE);
        backButtonImageView.setImageResource(resource);
        backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        checkBackButtonLayerType();
    }

    private boolean mAlwaysApplyColorFilterToBackButton;

    public void alwaysApplyColorFilterToBackButton() {
        mAlwaysApplyColorFilterToBackButton = true;
    }

    private void createSubtitleTextView() {
        if (subtitleTextView != null) {
            return;
        }
        subtitleTextView = new SimpleTextView(getContext());
        subtitleTextView.setGravity(Gravity.LEFT);
        subtitleTextView.setVisibility(GONE);
        ThemeBind.textColor(subtitleTextView, Theme.key_actionBarDefaultSubtitle, resourcesProvider);
        addView(subtitleTextView, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
    }

    public void createAdditionalSubtitleTextView() {
        if (additionalSubtitleTextView != null) {
            return;
        }
        additionalSubtitleTextView = new SimpleTextView(getContext());
        additionalSubtitleTextView.setGravity(Gravity.LEFT);
        additionalSubtitleTextView.setVisibility(GONE);
        ThemeBind.textColor(additionalSubtitleTextView, Theme.key_actionBarDefaultSubtitle, resourcesProvider);
        addView(additionalSubtitleTextView, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
    }

    public SimpleTextView getAdditionalSubtitleTextView() {
        return additionalSubtitleTextView;
    }

    public void setAddToContainer(boolean value) {
        addToContainer = value;
    }

    public boolean shouldAddToContainer() {
        return addToContainer;
    }

    public void setClipContent(boolean value) {
        clipContent = value;
    }

    public void setSubtitle(CharSequence value) {
        if (value != null && subtitleTextView == null) {
            createSubtitleTextView();
        }
        if (subtitleTextView != null) {
            boolean isEmpty = TextUtils.isEmpty(value);
            subtitleTextView.setVisibility(!isEmpty && !isSearchFieldVisible ? VISIBLE : GONE);
            subtitleTextView.setAlpha(1f);
            if (!isEmpty) {
                subtitleTextView.setText(value);
            }
            subtitle = value;
        }
    }

    private void createTitleTextView(int i) {
        if (titleTextView[i] != null) {
            return;
        }
        titleTextView[i] = new SimpleTextView(getContext());
        titleTextView[i].setGravity(isCenterTitle || centerTitleAndGlass ? Gravity.CENTER : Gravity.LEFT | Gravity.CENTER_VERTICAL);
        if (titleColorToSet != 0) {
            titleTextView[i].setTextColor(titleColorToSet);
        } else {
            ThemeBind.textColor(titleTextView[i], Theme.key_actionBarDefaultTitle, resourcesProvider);
        }
        titleTextView[i].setEmojiColor(titleTextView[i].getTextColor());
        titleTextView[i].setTypeface(AndroidUtilities.bold());
        titleTextView[i].setDrawablePadding(dp(4));
        titleTextView[i].setPadding(0, dp(8), 0, dp(8));
        titleTextView[i].setRightDrawableTopPadding(-dp(1));
        if (useContainerForTitles) {
            titlesContainer.addView(titleTextView[i], 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
        } else {
            addView(titleTextView[i], 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
        }
    }

    private boolean isCenterTitle;

    public void centerTitle() {
        isCenterTitle = true;
        if (titleTextView != null) {
            for (int a = 0; a < titleTextView.length; a++) {
                if (titleTextView[a] != null) {
                    titleTextView[a].setGravity(Gravity.CENTER);
                }
            }
        }
    }

    public void setSectionsBackground() {
        this.drawSectionsBackground = true;
    }

    public void setCenterTitleAndGlass(boolean value) {
        if (centerTitleAndGlass == value) {
            return;
        }
        centerTitleAndGlass = value;
        for (SimpleTextView title : titleTextView) {
            if (title != null) {
                title.setGravity(isCenterTitle || value ? Gravity.CENTER : Gravity.LEFT | Gravity.CENTER_VERTICAL);
            }
        }
        if (subtitleTextView != null) {
            subtitleTextView.setGravity(isCenterTitle || value ? Gravity.CENTER : Gravity.LEFT | Gravity.CENTER_VERTICAL);
        }
        requestLayout();
        invalidate();
    }

    public void setTitleRightMargin(int value) {
        titleRightMargin = value;
    }

    public void setTitle(CharSequence value) {
        setTitle(value, null);
    }

    public void setTitle(CharSequence value, Drawable rightDrawable) {
        if (value != null && titleTextView[0] == null) {
            createTitleTextView(0);
        }
        if (titleTextView[0] != null) {
            titleTextView[0].setVisibility(value != null && !isSearchFieldVisible ? VISIBLE : INVISIBLE);
            titleTextView[0].setText(lastTitle = value);
            if (attached && lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
                ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(null);
            }
            titleTextView[0].setRightDrawable(lastRightDrawable = rightDrawable);
            if (attached && lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
                ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(titleTextView[0]);
            }
            titleTextView[0].setRightDrawableOnClick(rightDrawableOnClickListener);
        }
        fromBottom = false;
    }

    public void setRightDrawableOnClick(OnClickListener onClickListener) {
        rightDrawableOnClickListener = onClickListener;
        if (titleTextView[0] != null) {
            titleTextView[0].setRightDrawableOnClick(rightDrawableOnClickListener);
        }
        if (titleTextView[1] != null) {
            titleTextView[1].setRightDrawableOnClick(rightDrawableOnClickListener);
        }
    }

    public void setTitleColor(int color) {
        if (titleTextView[0] == null) {
            createTitleTextView(0);
        }
        solegramRawTitleColor = color;
        color = solegramReadable(color);
        titleColorToSet = color;
        // the caller owns the title color now: drop the default key binding so a theme switch does not overwrite it
        ThemeBind.clear(titleTextView[0]);
        titleTextView[0].setTextColor(color);
        titleTextView[0].setEmojiColor(color);
        if (titleTextView[1] != null) {
            ThemeBind.clear(titleTextView[1]);
            titleTextView[1].setTextColor(color);
            titleTextView[1].setEmojiColor(color);
        }
    }

    int getTitleColorToSet() {
        return titleColorToSet;
    }

    int getSubtitleColorInternal() {
        return subtitleTextView != null ? subtitleTextView.getTextColor() : 0;
    }

    public void setSubtitleColor(int color) {
        if (subtitleTextView == null) {
            createSubtitleTextView();
        }
        solegramRawSubtitleColor = color;
        color = solegramReadable(color);
        ThemeBind.clear(subtitleTextView);
        subtitleTextView.setTextColor(color);
    }

    public void setTitleScrollNonFitText(boolean b) {
        titleTextView[0].setScrollNonFitText(b);
    }

    public void setPopupItemsColor(int color, boolean icon, boolean forActionMode) {
        if (forActionMode && actionMode != null) {
            actionMode.setPopupItemsColor(color, icon);
        } else if (!forActionMode && menu != null) {
            menu.setPopupItemsColor(color, icon);
        }
    }

    public void setPopupItemsSelectorColor(int color, boolean forActionMode) {
        if (forActionMode && actionMode != null) {
            actionMode.setPopupItemsSelectorColor(color);
        } else if (!forActionMode && menu != null) {
            menu.setPopupItemsSelectorColor(color);
        }
    }

    public void setPopupBackgroundColor(int color, boolean forActionMode) {
        if (forActionMode && actionMode != null) {
            actionMode.redrawPopup(color);
        } else if (!forActionMode && menu != null) {
            menu.redrawPopup(color);
        }
    }

    public SimpleTextView getSubtitleTextView() {
        return subtitleTextView;
    }

    public SimpleTextView getTitleTextView() {
        return titleTextView[0];
    }

    public Paint.FontMetricsInt getTitleFontMetricsInt() {
        if (titleTextView[0] == null) {
            TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(dp(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20));
            return paint.getFontMetricsInt();
        }
        return titleTextView[0].getPaint().getFontMetricsInt();
    }

    public SimpleTextView getTitleTextView2() {
        return titleTextView[1];
    }

    public String getTitle() {
        if (titleTextView[0] == null) {
            return null;
        }
        return titleTextView[0].getText().toString();
    }

    public String getSubtitle() {
        if (subtitleTextView == null || subtitle == null) {
            return null;
        }
        return subtitle.toString();
    }

    public ActionBarMenu createMenu() {
        if (menu != null) {
            return menu;
        }
        menu = new ActionBarMenu(getContext(), this);
        addView(menu, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.RIGHT));
        if (solegramButtonsGlass) {
            // Solegram: the buttons sit closer together inside their bubble
            menu.setTranslationX(-dp(10));
            menu.setGlassMode(true);
            menu.solegramKeepTextItems = true;
            glassDrawableMenu = solegramCreateMenuBubble();
        }
        return menu;
    }

    public void setActionBarMenuOnItemClick(ActionBarMenuOnItemClick listener) {
        actionBarMenuOnItemClick = listener;
    }

    public ActionBarMenuOnItemClick getActionBarMenuOnItemClick() {
        return actionBarMenuOnItemClick;
    }

    public ImageView getBackButton() {
        return backButtonImageView;
    }

    public ActionBarMenu createActionMode() {
        return createActionMode(true, null);
    }

    public boolean actionModeIsExist(String tag) {
        if (actionMode != null && ((actionModeTag == null && tag == null) || (actionModeTag != null && actionModeTag.equals(tag)))) {
            return true;
        }
        return false;
    }

    private Runnable doOnActionModeFactorChanged;

    public void setOnActionModeFactorChangeListener(Runnable listener) {
        doOnActionModeFactorChanged = listener;
    }

    public float getActionModeFactor() {
        return actionMode != null ? actionMode.getAlpha() : 0;
    }

    /** Solegram: how much the selection bar shows; one that was created but never shown counts as hidden. */
    public float solegramActionModeFactor() {
        if (actionMode == null || !actionModeVisible && actionMode.getVisibility() != VISIBLE) {
            return 0;
        }
        return actionMode.getAlpha();
    }

    public ActionBarMenu createActionMode(boolean needTop, String tag) {
        if (actionModeIsExist(tag)) {
            return actionMode;
        }
        if (actionMode != null) {
            removeView(actionMode);
            actionMode = null;
        }
        actionModeTag = tag;
        actionMode = new ActionBarMenu(getContext(), this) {
            @Override
            public void setBackgroundColor(int color) {
                actionModeColor = color;
                if (!blurredBackground) {
                    super.setBackgroundColor(actionModeColor);
                }
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (blurredBackground && drawBlur && actionModeColor != 0) {
                    rectTmp.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                    blurScrimPaint.setColor(actionModeColor);
                    blurredBackgroundDrawer.drawBlurRect(canvas, 0, rectTmp, blurScrimPaint);
                }
                super.dispatchDraw(canvas);
            }

            @Override
            public void setAlpha(float alpha) {
                super.setAlpha(alpha);
                solegramInvalidateBubbles();
                if (doOnActionModeFactorChanged != null) {
                    doOnActionModeFactorChanged.run();
                }
            }
        };
        actionMode.setTranslationX(glassMode ? -dp(10) : 0);
        actionMode.setGlassMode(glassMode);
        actionMode.isActionMode = true;
        actionMode.setClickable(true);
        if (!glassMode) {
            ThemeBind.backgroundColor(actionMode, Theme.key_actionBarActionModeDefault, resourcesProvider);
        }
        addView(actionMode, indexOfChild(backButtonImageView));
        actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
        FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionMode.getLayoutParams();
        layoutParams.height = LayoutHelper.MATCH_PARENT;
        layoutParams.width = LayoutHelper.MATCH_PARENT;
        layoutParams.bottomMargin = extraHeight;
        layoutParams.gravity = Gravity.RIGHT;
        actionMode.setLayoutParams(layoutParams);
        actionMode.setVisibility(INVISIBLE);

//        if (occupyStatusBar && needTop && actionModeTop == null && !blurredBackground) {
//            actionModeTop = new View(getContext());
//            actionModeTop.setBackgroundColor(getThemedColor(Theme.key_actionBarActionModeDefaultTop));
//            addView(actionModeTop);
//            layoutParams = (FrameLayout.LayoutParams) actionModeTop.getLayoutParams();
//            layoutParams.height = AndroidUtilities.statusBarHeight;
//            layoutParams.width = LayoutHelper.MATCH_PARENT;
//            layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
//            actionModeTop.setLayoutParams(layoutParams);
//            actionModeTop.setVisibility(INVISIBLE);
//        }

        return actionMode;
    }

    public void onDrawCrossfadeContent(Canvas canvas, boolean front, boolean hideBackDrawable, float progress) {
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if ((!hideBackDrawable || ch != backButtonImageView) && ch.getVisibility() == View.VISIBLE && ch instanceof ActionBarMenu) {
                canvas.save();
                canvas.translate(ch.getX(), ch.getY());
                ch.draw(canvas);
                canvas.restore();
            }
        }

        canvas.save();
        canvas.translate(front ? getWidth() * progress * 0.5f : -getWidth() * 0.4f * (1f - progress), 0);
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if ((!hideBackDrawable || ch != backButtonImageView) && ch.getVisibility() == View.VISIBLE && !(ch instanceof ActionBarMenu)) {
                canvas.save();
                canvas.translate(ch.getX(), ch.getY());
                ch.draw(canvas);
                canvas.restore();
            }
        }
        canvas.restore();
    }

    public void showActionMode() {
        showActionMode(true, null, null, null, null, null, 0);
    }

    public void showActionMode(boolean animated) {
        showActionMode(animated, null, null, null, null, null, 0);
    }

    public void showActionMode(boolean animated, View extraView, View showingView, View[] hidingViews, boolean[] hideView, View translationView, int translation) {
        if (actionMode == null || actionModeVisible) {
            return;
        }
        actionModeVisible = true;
        checkMenuItemsWidth();
        if (animated) {
            ArrayList<Animator> animators = new ArrayList<>();
            animators.add(ObjectAnimator.ofFloat(actionMode, View.ALPHA, 0.0f, 1.0f));
            if (hidingViews != null) {
                for (int a = 0; a < hidingViews.length; a++) {
                    if (hidingViews[a] != null) {
                        animators.add(ObjectAnimator.ofFloat(hidingViews[a], View.ALPHA, 1.0f, 0.0f));
                    }
                }
            }
            if (showingView != null) {
                animators.add(ObjectAnimator.ofFloat(showingView, View.ALPHA, 0.0f, 1.0f));
            }
            if (translationView != null) {
                animators.add(ObjectAnimator.ofFloat(translationView, View.TRANSLATION_Y, translation));
                actionModeTranslationView = translationView;
            }
            actionModeExtraView = extraView;
            actionModeShowingView = showingView;
            actionModeHidingViews = hidingViews;
            if (actionModeExtraView != null) {
                animators.add(ObjectAnimator.ofFloat(actionModeExtraView, View.TRANSLATION_Y, 0));
            }
            if (actionModeColor == 0) {
                if (!isSearchFieldVisible) {
                    if (titleTextView[0] != null) {
                        animators.add(ObjectAnimator.ofFloat(titleTextView[0], View.ALPHA, 0));
                    }
                    if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                        animators.add(ObjectAnimator.ofFloat(subtitleTextView, View.ALPHA, 0));
                    }
                }
                if (menu != null) {
                    animators.add(ObjectAnimator.ofFloat(menu, View.ALPHA, 0));
                }
            }
            final int color = actionModeColor == 0 ? actionBarColor : actionModeColor;
            if (color == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else if (ColorUtils.calculateLuminance(color) < 0.7f) {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
            } else {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
            }
            if (actionModeAnimation != null) {
                actionModeAnimation.cancel();
            }
            actionModeAnimation = new AnimatorSet();
            actionModeAnimation.playTogether(animators);
            if (backgroundUpdateListener != null) {
                ValueAnimator alphaUpdate = ValueAnimator.ofFloat(0, 1);
                alphaUpdate.addUpdateListener(anm -> {
                    if (backgroundUpdateListener != null) {
                        backgroundUpdateListener.run();
                    }
                });
                actionModeAnimation.playTogether(alphaUpdate);
            }
            actionModeAnimation.setDuration(200);
            actionModeAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationStart(Animator animation) {
                    actionMode.setVisibility(VISIBLE);
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                        actionModeAnimation = null;
                        if (titleTextView[0] != null) {
                            titleTextView[0].setVisibility(INVISIBLE);
                        }
                        if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                            subtitleTextView.setVisibility(INVISIBLE);
                        }
                        if (menu != null) {
                            menu.setVisibility(INVISIBLE);
                        }
                        if (actionModeHidingViews != null) {
                            for (int a = 0; a < actionModeHidingViews.length; a++) {
                                if (actionModeHidingViews[a] != null) {
                                    if (hideView == null || a >= hideView.length || hideView[a]) {
                                        actionModeHidingViews[a].setVisibility(INVISIBLE);
                                    }
                                }
                            }
                        }
                    }
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                        actionModeAnimation = null;
                    }
                }
            });
            actionModeAnimation.start();
            if (backButtonImageView != null) {
                Drawable drawable = backButtonImageView.getDrawable();
                if (drawable instanceof BackDrawable) {
                    ((BackDrawable) drawable).setRotation(1, true);
                }
                backButtonImageView.setBackgroundDrawable(Theme.createSelectorDrawable(itemsActionModeBackgroundColor));
            }
        } else {
            actionMode.setAlpha(1.0f);
            if (hidingViews != null) {
                for (int a = 0; a < hidingViews.length; a++) {
                    if (hidingViews[a] != null) {
                        hidingViews[a].setAlpha(0.0f);
                    }
                }
            }
            if (showingView != null) {
                showingView.setAlpha(1.0f);
            }
            if (translationView != null) {
                translationView.setTranslationY(translation);
                actionModeTranslationView = translationView;
            }
            actionModeExtraView = extraView;
            if (actionModeExtraView != null) {
                actionModeExtraView.setTranslationY(0);
            }
            actionModeShowingView = showingView;
            actionModeHidingViews = hidingViews;
            final int color = actionModeColor == 0 ? actionBarColor : actionModeColor;
            if (color == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else if (ColorUtils.calculateLuminance(color) < 0.7f) {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
            } else {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
            }
            actionMode.setVisibility(VISIBLE);
            if (titleTextView[0] != null) {
                titleTextView[0].setVisibility(INVISIBLE);
            }
            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                subtitleTextView.setVisibility(INVISIBLE);
            }
            if (menu != null) {
                menu.setVisibility(INVISIBLE);
            }
            if (actionModeHidingViews != null) {
                for (int a = 0; a < actionModeHidingViews.length; a++) {
                    if (actionModeHidingViews[a] != null) {
                        if (hideView == null || a >= hideView.length || hideView[a]) {
                            actionModeHidingViews[a].setVisibility(INVISIBLE);
                        }
                    }
                }
            }
            if (backButtonImageView != null) {
                Drawable drawable = backButtonImageView.getDrawable();
                if (drawable instanceof BackDrawable) {
                    ((BackDrawable) drawable).setRotation(1, false);
                }
                backButtonImageView.setBackgroundDrawable(Theme.createSelectorDrawable(itemsActionModeBackgroundColor));
            }
        }
    }

    public void hideActionMode() {
        if (actionMode == null || !actionModeVisible) {
            return;
        }
        actionMode.hideAllPopupMenus();
        actionModeVisible = false;
        checkMenuItemsWidth();
        ArrayList<Animator> animators = new ArrayList<>();
        animators.add(ObjectAnimator.ofFloat(actionMode, View.ALPHA, 0.0f));
        if (actionModeHidingViews != null) {
            for (int a = 0; a < actionModeHidingViews.length; a++) {
                if (actionModeHidingViews[a] != null) {
                    actionModeHidingViews[a].setVisibility(VISIBLE);
                    animators.add(ObjectAnimator.ofFloat(actionModeHidingViews[a], View.ALPHA, 1.0f));
                }
            }
        }
        if (actionModeTranslationView != null) {
            animators.add(ObjectAnimator.ofFloat(actionModeTranslationView, View.TRANSLATION_Y, 0.0f));
            actionModeTranslationView = null;
        }
        if (actionModeShowingView != null) {
            animators.add(ObjectAnimator.ofFloat(actionModeShowingView, View.ALPHA, 0.0f));
        }
        if (actionModeExtraView != null) {
            animators.add(ObjectAnimator.ofFloat(actionModeExtraView, View.TRANSLATION_Y, actionModeExtraView.getMeasuredHeight()));
        }
        if (!isSearchFieldVisible) {
            if (titleTextView[0] != null) {
                animators.add(ObjectAnimator.ofFloat(titleTextView[0], View.ALPHA, 1));
            }
            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                animators.add(ObjectAnimator.ofFloat(subtitleTextView, View.ALPHA, 1));
            }
        }
        if (menu != null) {
            animators.add(ObjectAnimator.ofFloat(menu, View.ALPHA, 1));
        }
        if (actionBarColor == 0 || glassMode || solegramFloating) {
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
        } else if (ColorUtils.calculateLuminance(actionBarColor) < 0.7f) {
            AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
        } else {
            AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
        }
        if (actionModeAnimation != null) {
            actionModeAnimation.cancel();
        }
        actionModeAnimation = new AnimatorSet();
        actionModeAnimation.playTogether(animators);
        if (backgroundUpdateListener != null) {
            ValueAnimator alphaUpdate = ValueAnimator.ofFloat(0, 1);
            alphaUpdate.addUpdateListener(anm -> {
                if (backgroundUpdateListener != null) {
                    backgroundUpdateListener.run();
                }
            });
            actionModeAnimation.playTogether(alphaUpdate);
        }
        actionModeAnimation.setDuration(200);
        actionModeAnimation.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                    actionModeAnimation = null;
                    actionMode.setVisibility(INVISIBLE);
                    if (actionModeExtraView != null) {
                        actionModeExtraView.setVisibility(INVISIBLE);
                    }
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (actionModeAnimation != null && actionModeAnimation.equals(animation)) {
                    actionModeAnimation = null;
                }
            }
        });
        actionModeAnimation.start();
        if (!isSearchFieldVisible) {
            if (titleTextView[0] != null) {
                titleTextView[0].setVisibility(VISIBLE);
            }
            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                subtitleTextView.setVisibility(VISIBLE);
            }
        }
        if (menu != null) {
            menu.setVisibility(VISIBLE);
        }
        if (backButtonImageView != null) {
            Drawable drawable = backButtonImageView.getDrawable();
            if (drawable instanceof BackDrawable) {
                ((BackDrawable) drawable).setRotation(0, true);
            }
            backButtonImageView.setBackgroundDrawable(Theme.createSelectorDrawable(itemsBackgroundColor));
        }
    }

    public void showActionModeTop() {
        if (occupyStatusBar && actionModeTop == null) {
            actionModeTop = new View(getContext());
            ThemeBind.backgroundColor(actionModeTop, Theme.key_actionBarActionModeDefaultTop, resourcesProvider);
            addView(actionModeTop);
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionModeTop.getLayoutParams();
            layoutParams.height = getStatusBarInset();
            layoutParams.width = LayoutHelper.MATCH_PARENT;
            layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
            actionModeTop.setLayoutParams(layoutParams);
        }
    }

    public void setActionModeTopColor(int color) {
        if (actionModeTop != null) {
            ThemeBind.clear(actionModeTop);
            actionModeTop.setBackgroundColor(color);
        }
    }

    public void setSearchTextColor(int color, boolean placeholder) {
        if (menu != null) {
            menu.setSearchTextColor(color, placeholder);
        }
    }

    public void setSearchCursorColor(int color) {
        if (menu != null) {
            menu.setSearchCursorColor(color);
        }
    }

    public void setActionModeColor(int color) {
        if (actionMode != null) {
            ThemeBind.clear(actionMode);
            actionMode.setBackgroundColor(color);
        }
    }

    public void setActionModeOverrideColor(int color) {
        actionModeColor = color;
    }

    @Override
    public void setBackgroundColor(int color) {
        if (solegramLockedColor != 0) {
            color = solegramLockedColor; // Solegram soft header: the page's colour, whatever the screen asks
        }
        actionBarColor = color;
        if (!blurredBackground && !solegramFloating) {
            super.setBackgroundColor(actionBarColor);
        }
        if (backButtonImageView != null) {
            Drawable drawable = backButtonImageView.getDrawable();
            if (drawable instanceof MenuDrawable) {
                ((MenuDrawable) drawable).setBackColor(color);
            }
        }
    }

    public int getBackgroundColor() {
        return actionBarColor;
    }

    /** ThemeBind: the color an action mode view keeps (it is not a real background while the bar is blurred) */
    int getActionModeColorFor(View view) {
        return actionMode != null && actionMode == view ? actionModeColor : 0;
    }

    boolean isActionModeView(View view) {
        return actionMode != null && actionMode == view;
    }

    public boolean isActionModeShowed() {
        return actionMode != null && actionModeVisible;
    }

    public boolean isActionModeShowed(String tag) {
        return actionMode != null && actionModeVisible && ((actionModeTag == null && tag == null) || (actionModeTag != null && actionModeTag.equals(tag)));
    }

    Runnable backgroundUpdateListener;
    AnimatorSet searchVisibleAnimator;

    public void listenToBackgroundUpdate(Runnable invalidate) {
        backgroundUpdateListener = invalidate;
    }

    protected boolean onSearchChangedIgnoreTitles() {
        return false;
    }

    public void onSearchFieldVisibilityChanged(boolean visible) {
        isSearchFieldVisible = visible;
        checkMenuItemsWidth();
        if (searchVisibleAnimator != null) {
            searchVisibleAnimator.cancel();
        }
        searchVisibleAnimator = new AnimatorSet();
        final ArrayList<View> viewsToHide = new ArrayList<>();

        final boolean ignoreTitles = onSearchChangedIgnoreTitles();
        if (!ignoreTitles) {
            if (titleTextView[0] != null) {
                viewsToHide.add(titleTextView[0]);
            }

            if (subtitleTextView != null && !TextUtils.isEmpty(subtitle)) {
                viewsToHide.add(subtitleTextView);
                subtitleTextView.setVisibility(visible ? INVISIBLE : VISIBLE);
            }
        }

        ValueAnimator alphaUpdate = ValueAnimator.ofFloat(searchFieldVisibleAlpha, visible ? 1f : 0f);
        alphaUpdate.addUpdateListener(anm -> {
            searchFieldVisibleAlpha = (float) anm.getAnimatedValue();

            if (glassDrawable != null && glassModeIsForum) {
                final float r1 = dp(23);
                final float r2 = lerp(dp(18.33f), dp(23), searchFieldVisibleAlpha);
                glassDrawable.setRadius(r2, r1, r1, r2);
                invalidate();
            }

            if (glassMode && menu != null) {
                menu.setTranslationX(-lerp((float) dp(10), dp(5), searchFieldVisibleAlpha));
            }
            if (solegramButtonsGlass) {
                solegramInvalidateBubbles(); // the bubbles give way to the search field
            }
            if (solegramFloating && getParent() instanceof View) {
                ((View) getParent()).invalidate(); // the screen draws the search's panel under a floating bar
            }
            if (backgroundUpdateListener != null) {
                backgroundUpdateListener.run();
            }
        });
        searchVisibleAnimator.playTogether(alphaUpdate);

        for (int i = 0; i < viewsToHide.size(); i++) {
            View view = viewsToHide.get(i);
            if (!visible) {
                view.setVisibility(View.VISIBLE);
                view.setAlpha(0);
                view.setScaleX(0.95f);
                view.setScaleY(0.95f);
            }
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(view, View.ALPHA, visible ? 0f : 1f));
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_Y, visible ? 0.95f : 1f));
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_X, visible ? 0.95f : 1f));
        }
        if (avatarSearchImageView != null) {
            avatarSearchImageView.setVisibility(View.VISIBLE);
            searchVisibleAnimator.playTogether(ObjectAnimator.ofFloat(avatarSearchImageView, View.ALPHA, visible ? 1f : 0f));
        }
        centerScale = true;
        requestLayout();
        searchVisibleAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                for (int i = 0; i < viewsToHide.size(); i++) {
                    View view = viewsToHide.get(i);
                    if (visible) {
                        view.setVisibility(View.INVISIBLE);
                        view.setAlpha(0);
                    } else {
                        view.setAlpha(1f);
                    }
                }

                if (visible && !ignoreTitles) {
                    if (titleTextView[0] != null) {
                        titleTextView[0].setVisibility(View.GONE);
                    }
                    if (titleTextView[1] != null) {
                        titleTextView[1].setVisibility(View.GONE);
                    }
                }

                if (avatarSearchImageView != null) {
                    if (!visible) {
                        avatarSearchImageView.setVisibility(View.GONE);
                    }
                }
            }
        });

        searchVisibleAnimator.setDuration(150).start();

        if (backButtonImageView != null) {
            Drawable drawable = backButtonImageView.getDrawable();
            if (drawable instanceof MenuDrawable) {
                MenuDrawable menuDrawable = (MenuDrawable) drawable;
                menuDrawable.setRotateToBack(true);
                menuDrawable.setRotation(visible ? 1 : 0, true);
            }
        }
    }

    public void setInterceptTouches(boolean value) {
        interceptTouches = value;
    }

    public void setInterceptTouchEventListener(View.OnTouchListener listener) {
        interceptTouchEventListener = listener;
    }

    public void setExtraHeight(int value) {
        extraHeight = value;
        if (actionMode != null) {
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionMode.getLayoutParams();
            layoutParams.bottomMargin = extraHeight;
            actionMode.setLayoutParams(layoutParams);
        }
    }

    public int getExtraHeight() {
        return extraHeight;
    }

    public int getMeasuredHeightNoExtra() {
        return getMeasuredHeight() - extraHeight;
    }

    public void closeSearchField() {
        closeSearchField(true);
    }

    public void closeSearchField(boolean closeKeyboard) {
        if (!isSearchFieldVisible || menu == null) {
            return;
        }
        menu.closeSearchField(closeKeyboard);
    }

    public void openSearchField(String text, boolean animated) {
        if (menu == null || text == null) {
            return;
        }
        menu.openSearchField(!isSearchFieldVisible, !isSearchFieldVisible, text, animated);
    }

    public void openSearchField(boolean animated) {
        if (menu == null) {
            return;
        }
        menu.openSearchField(!isSearchFieldVisible, false, "", animated);
    }

    public void setSearchFilter(FiltersView.MediaFilterData filter) {
        if (menu != null) {
            menu.setFilter(filter);
        }
    }

    public void clearSearchFilters() {
        if (menu != null) {
            menu.clearSearchFilters();
        }
    }

    public void setSearchFieldText(String text) {
        menu.setSearchFieldText(text);
    }

    public void onSearchPressed() {
        menu.onSearchPressed();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (backButtonImageView != null) {
            backButtonImageView.setEnabled(enabled);
        }
        if (menu != null) {
            menu.setEnabled(enabled);
        }
        if (actionMode != null) {
            actionMode.setEnabled(enabled);
        }
    }

    @Override
    public void requestLayout() {
        if (ignoreLayoutRequest) {
            return;
        }
        super.requestLayout();
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
    }

    private int additionalTextLeft;

    public void setAdditionalTextLeft(int x) {
        additionalTextLeft = x;
    }


    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int actionBarHeight = getCurrentActionBarHeight();
        int actionBarHeightSpec = MeasureSpec.makeMeasureSpec(actionBarHeight, MeasureSpec.EXACTLY);

        ignoreLayoutRequest = true;
        if (actionModeTop != null) {
            FrameLayout.LayoutParams layoutParams = (FrameLayout.LayoutParams) actionModeTop.getLayoutParams();
            layoutParams.height = getStatusBarInset();
        }
        if (actionMode != null) {
            actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
        }
        ignoreLayoutRequest = false;

        setMeasuredDimension(width, actionBarHeight + (occupyStatusBar ? getStatusBarInset() : 0) + extraHeight);

        int textLeft;
        if (backButtonImageView != null && backButtonImageView.getVisibility() != GONE) {
            backButtonImageView.measure(MeasureSpec.makeMeasureSpec(dp(54), MeasureSpec.EXACTLY), actionBarHeightSpec);
            textLeft = dp(AndroidUtilities.isTablet() ? 80 : 72);
        } else {
            textLeft = dp(AndroidUtilities.isTablet() ? 26 : 18);
        }
        // textLeft += additionalTextLeft;

        if (menu != null && menu.getVisibility() != GONE) {
            int menuWidth;
            boolean searchFieldIsVisible = menu.searchFieldVisible();
            if (searchFieldIsVisible && !this.isSearchFieldVisible) {
                menuWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
                menu.measure(menuWidth, actionBarHeightSpec);
                int itemsWidth = menu.getItemsMeasuredWidth(true);
                menuWidth = MeasureSpec.makeMeasureSpec(width - dp(menuOccupyBack ? 0 : AndroidUtilities.isTablet() ? 74 : 66) + menu.getItemsMeasuredWidth(true), MeasureSpec.EXACTLY);
                if (!isMenuOffsetSuppressed) {
                    menu.translateXItems(-itemsWidth);
                }
            } else if (isSearchFieldVisible) {
                menuWidth = MeasureSpec.makeMeasureSpec(width - dp(menuOccupyBack ? 0 : AndroidUtilities.isTablet() ? 74 : 66), MeasureSpec.EXACTLY);
                if (!isMenuOffsetSuppressed) {
                    menu.translateXItems(0);
                }
            } else {
                menuWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
                if (!isMenuOffsetSuppressed) {
                    menu.translateXItems(0);
                }
            }
            menu.measure(menuWidth, actionBarHeightSpec);

        }

        for (int i = 0; i < 2; i++) {
            if (titleTextView[0] != null && titleTextView[0].getVisibility() != GONE || subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                int menuWidth = menu != null ? menu.getMeasuredWidth() : 0;
                int availableWidth;
                if (centerTitleAndGlass) {
                    int sideInset = Math.max(textLeft, menuWidth + dp(16) + titleRightMargin);
                    availableWidth = width - sideInset * 2;
                } else {
                    availableWidth = width - menuWidth - dp(16) - textLeft - titleRightMargin;
                }
                availableWidth = Math.max(availableWidth, 0);

                if (((fromBottom && i == 0) || (!fromBottom && i == 1)) && overlayTitleAnimation && titleAnimationRunning) {
                    titleTextView[i].setTextSize(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20);
                } else {
                    if (titleTextView[0] != null && titleTextView[0].getVisibility() != GONE && subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                        if (titleTextView[i] != null) {
                            titleTextView[i].setTextSize(glassMode || centerTitleAndGlass ? 17 : AndroidUtilities.isTablet() ? 20 : 18);
                        }
                        subtitleTextView.setTextSize(AndroidUtilities.isTablet() ? 16 : 14);
                        if (additionalSubtitleTextView != null) {
                            additionalSubtitleTextView.setTextSize(AndroidUtilities.isTablet() ? 16 : 14);
                        }
                    } else {
                        if (titleTextView[i] != null && titleTextView[i].getVisibility() != GONE) {
                            titleTextView[i].setTextSize(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20);
                        }
                        if (subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                            subtitleTextView.setTextSize(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 14 : 16);
                        }
                        if (additionalSubtitleTextView != null) {
                            additionalSubtitleTextView.setTextSize(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 14 : 16);
                        }
                    }
                }

                if (titleTextView[i] != null && titleTextView[i].getVisibility() != GONE) {
                    titleTextView[i].measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(24) + titleTextView[i].getPaddingTop() + titleTextView[i].getPaddingBottom(), MeasureSpec.AT_MOST));
                    if (centerScale) {
                        CharSequence text = titleTextView[i].getText();
                        titleTextView[i].setPivotX(titleTextView[i].getTextPaint().measureText(text, 0, text.length()) / 2f);
                        titleTextView[i].setPivotY((dp(24) >> 1));
                    } else {
                        titleTextView[i].setPivotX(0);
                        titleTextView[i].setPivotY(0);
                    }
                }
                if (subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
                    subtitleTextView.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.AT_MOST));
                }
                if (additionalSubTitleOverlayContainer != null) {
                    additionalSubTitleOverlayContainer.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
                }
                if (additionalSubtitleTextView != null && additionalSubtitleTextView.getVisibility() != GONE) {
                    additionalSubtitleTextView.measure(MeasureSpec.makeMeasureSpec(availableWidth, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.AT_MOST));
                }
            }
        }

        if (avatarSearchImageView != null) {
            avatarSearchImageView.measure(
                    MeasureSpec.makeMeasureSpec(dp(42), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(dp(42), MeasureSpec.EXACTLY)
            );
        }

        int childCount = getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE || child == titleTextView[0] || child == titleTextView[1] || child == additionalSubTitleOverlayContainer || child == subtitleTextView || child == menu || child == backButtonImageView || child == additionalSubtitleTextView || child == avatarSearchImageView) {
                continue;
            }
            measureChildWithMargins(child, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY), 0);
        }
    }

    public void setMenuOffsetSuppressed(boolean menuOffsetSuppressed) {
        isMenuOffsetSuppressed = menuOffsetSuppressed;
    }

    int prevWidth;

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int additionalTop = occupyStatusBar ? getStatusBarInset() : 0;
        if (prevWidth != getMeasuredWidth()) {
            prevWidth = getMeasuredWidth();
            checkAvatarContainerWidth(animatorAvatarContainerWidth.isAnimating());
        }

        int textLeft;
        final boolean sgSwap = solegramSwapLaid = solegramSwapSides();
        if (backButtonImageView != null && backButtonImageView.getVisibility() != GONE) {
            // (in glass mode the button is drawn 2dp to the right: mirrored, 4dp more in from the right edge)
            final int sgBackLeft = sgSwap ? getMeasuredWidth() - backButtonImageView.getMeasuredWidth() - (glassMode ? dp(4) : 0) : 0;
            backButtonImageView.layout(sgBackLeft, additionalTop, sgBackLeft + backButtonImageView.getMeasuredWidth(), additionalTop + backButtonImageView.getMeasuredHeight());
            textLeft = glassMode ? dp(76) : dp(AndroidUtilities.isTablet() ? 80 : 72);
        } else {
            textLeft = glassMode ? dp(24) : dp(AndroidUtilities.isTablet() ? 26 : 18);
        }
        textLeft += additionalTextLeft;

        if (menu != null && menu.getVisibility() != GONE) {
            // Solegram (header settings): swapped, the menu's pill is on the left with its items mirrored (the avatar at the
            // outer end); in glass mode the menu is drawn 10dp to the left, so it is laid 20dp in to sit in its glass
            if (menu.solegramMirror != sgSwap) {
                menu.solegramMirror = sgSwap;
                menu.forceLayout();
            }
            int menuLeft = menu.searchFieldVisible() ? dp(menuOccupyBack ? 0 : AndroidUtilities.isTablet() ? 74 : 66) : sgSwap ? (glassMode ? dp(20) : 0) : (getMeasuredWidth()) - menu.getMeasuredWidth();
            menu.layout(menuLeft, additionalTop, menuLeft + menu.getMeasuredWidth(), additionalTop + menu.getMeasuredHeight());
        }

        for (int i = 0; i < 2; i++) {
            if (titleTextView[i] != null && titleTextView[i].getVisibility() != GONE) {
                int textTop;
                if (((fromBottom && i == 0) || (!fromBottom && i == 1)) && overlayTitleAnimation && titleAnimationRunning) {
                    textTop = (getCurrentActionBarHeight() - titleTextView[i].getTextHeight()) / 2;
                } else {
                    if ((subtitleTextView != null && subtitleTextView.getVisibility() != GONE)) {
                        textTop = (getCurrentActionBarHeight() / 2 - titleTextView[i].getTextHeight()) / 2 + dp(2) + dp(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 2 : 3);
                    } else {
                        textTop = (getCurrentActionBarHeight() - titleTextView[i].getTextHeight()) / 2;
                    }
                }
                int titleLeft = centerTitleAndGlass ? (getMeasuredWidth() - titleTextView[i].getMeasuredWidth()) / 2 : textLeft;
                titleTextView[i].layout(titleLeft, additionalTop + textTop - titleTextView[i].getPaddingTop(), titleLeft + titleTextView[i].getMeasuredWidth(), additionalTop + textTop + titleTextView[i].getTextHeight() - titleTextView[i].getPaddingTop() + titleTextView[i].getPaddingBottom());
            }
        }
        if (additionalSubTitleOverlayContainer != null) {
            int textTop = getCurrentActionBarHeight() / 2 + (getCurrentActionBarHeight() / 2 - additionalSubTitleOverlayContainer.getMeasuredHeight()) / 2 - dp(2);
            additionalSubTitleOverlayContainer.layout(textLeft, additionalTop + textTop, textLeft + additionalSubTitleOverlayContainer.getMeasuredWidth(), additionalTop + textTop + additionalSubTitleOverlayContainer.getMeasuredHeight());
        }
        if (subtitleTextView != null && subtitleTextView.getVisibility() != GONE) {
            int textTop = getCurrentActionBarHeight() / 2 + (getCurrentActionBarHeight() / 2 - subtitleTextView.getTextHeight()) / 2 - dp(2);
            int titleLeft = centerTitleAndGlass ? (getMeasuredWidth() - subtitleTextView.getMeasuredWidth()) / 2 : textLeft;
            subtitleTextView.layout(titleLeft, additionalTop + textTop, titleLeft + subtitleTextView.getMeasuredWidth(), additionalTop + textTop + subtitleTextView.getTextHeight());
        }

        if (additionalSubtitleTextView != null && additionalSubtitleTextView.getVisibility() != GONE) {
            int textTop = getCurrentActionBarHeight() / 2 + (getCurrentActionBarHeight() / 2 - additionalSubtitleTextView.getTextHeight()) / 2 - dp(!AndroidUtilities.isTablet() && getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 1 : 1);
            additionalSubtitleTextView.layout(textLeft, additionalTop + textTop, textLeft + additionalSubtitleTextView.getMeasuredWidth(), additionalTop + textTop + additionalSubtitleTextView.getTextHeight());
        }

        if (avatarSearchImageView != null) {
            avatarSearchImageView.layout(
                    dp(56 + 8),
                    additionalTop + (getCurrentActionBarHeight() - avatarSearchImageView.getMeasuredHeight()) / 2,
                    dp(56 + 8) + avatarSearchImageView.getMeasuredWidth(),
                    additionalTop + (getCurrentActionBarHeight() + avatarSearchImageView.getMeasuredHeight()) / 2
            );
        }

        int childCount = getChildCount();
        for (int i = 0; i < childCount; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE || child == titleTextView[0] || child == titleTextView[1] || child == additionalSubTitleOverlayContainer || child == subtitleTextView || child == menu || child == backButtonImageView || child == additionalSubtitleTextView || child == avatarSearchImageView) {
                continue;
            }

            LayoutParams lp = (LayoutParams) child.getLayoutParams();

            int width = child.getMeasuredWidth();
            int height = child.getMeasuredHeight();
            int childLeft;
            int childTop;

            int gravity = lp.gravity;
            if (gravity == -1) {
                gravity = Gravity.TOP | Gravity.LEFT;
            }

            final int absoluteGravity = gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
            final int verticalGravity = gravity & Gravity.VERTICAL_GRAVITY_MASK;

            switch (absoluteGravity & Gravity.HORIZONTAL_GRAVITY_MASK) {
                case Gravity.CENTER_HORIZONTAL:
                    childLeft = (getMeasuredWidth() - width) / 2 + lp.leftMargin - lp.rightMargin;
                    break;
                case Gravity.RIGHT:
                    childLeft = getMeasuredWidth() - width - lp.rightMargin;
                    break;
                case Gravity.LEFT:
                default:
                    childLeft = lp.leftMargin;
            }

            switch (verticalGravity) {
                case Gravity.CENTER_VERTICAL:
                    childTop = (bottom - top - height) / 2 + lp.topMargin - lp.bottomMargin;
                    break;
                case Gravity.BOTTOM:
                    childTop = (bottom - top) - height - lp.bottomMargin;
                    break;
                default:
                    childTop = lp.topMargin;
            }
            child.layout(childLeft, childTop, childLeft + width, childTop + height);
        }
    }

    public void onMenuButtonPressed() {
        if (isActionModeShowed()) {
            return;
        }
        if (menu != null) {
            menu.onMenuButtonPressed();
        }
    }

    public void onResume() {
        resumed = true;
        updateAttachState();
    }

    protected void onPause() {
        resumed = false;
        updateAttachState();
        if (menu != null) {
            menu.hideAllPopupMenus();
        }
    }

    public void setAllowOverlayTitle(boolean value) {
        allowOverlayTitle = value;
    }

    public void setTitleActionRunnable(Runnable action) {
        lastRunnable = titleActionRunnable = action;
    }

    boolean overlayTitleAnimationInProgress;

    public void setTitleOverlayText(String title, int titleId, Runnable action) {
        if (!allowOverlayTitle || parentFragment.parentLayout == null) {
            return;
        }
        overlayTitleToSet[0] = title;
        overlayTitleToSet[1] = titleId;
        overlayTitleToSet[2] = action;
        if (overlayTitleAnimationInProgress) {
            return;
        }
        if (lastOverlayTitle == null && title == null || (lastOverlayTitle != null && lastOverlayTitle.equals(title))) {
            return;
        }
        lastOverlayTitle = title;

        if (additionalSubTitleOverlayContainer != null) {
            final CharSequence textToSet;
            if (titleId == R.string.ConnectingToProxyWithDots) {
                textToSet = AndroidUtilities.replaceArrows(getString(R.string.TitleSetupProxy), true, dp(8f / 3f), dp(2));
            } else {
                textToSet = null;
            }
            additionalSubTitleOverlayContainer.setText(textToSet, true);
        }


        CharSequence textToSet = title != null ? LocaleController.getString(title, titleId) : lastTitle;
        Drawable rightDrawableToSet = title != null ? null : lastRightDrawable;
        boolean ellipsize = false;
        if (title != null) {
            int index = TextUtils.indexOf(textToSet, "...");
            if (index >= 0) {
                SpannableString spannableString = SpannableString.valueOf(textToSet);
                ellipsizeSpanAnimator.wrap(spannableString, index);
                textToSet = spannableString;
                ellipsize = true;
            }
        }
        titleOverlayShown = title != null;
        if ((textToSet != null && titleTextView[0] == null) || getMeasuredWidth() == 0 || (titleTextView[0] != null && titleTextView[0].getVisibility() != View.VISIBLE)) {
            createTitleTextView(0);
            if (supportsHolidayImage) {
                titleTextView[0].invalidate();
                invalidate();
            }
            titleTextView[0].setText(textToSet);
            titleTextView[0].setDrawablePadding(dp(4));
            titleTextView[0].setRightDrawable(rightDrawableToSet);
            titleTextView[0].setRightDrawableOnClick(rightDrawableOnClickListener);
            if (rightDrawableToSet instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
                ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) rightDrawableToSet).setParentView(titleTextView[0]);
            }
            if (ellipsize) {
                ellipsizeSpanAnimator.addView(titleTextView[0]);
            } else {
                ellipsizeSpanAnimator.removeView(titleTextView[0]);
            }
        } else if (titleTextView[0] != null) {
            titleTextView[0].animate().cancel();
            if (titleTextView[1] != null) {
                titleTextView[1].animate().cancel();
            }
            if (titleTextView[1] == null) {
                createTitleTextView(1);
            }
            titleTextView[1].setText(textToSet);
            titleTextView[1].setDrawablePadding(dp(4));
            titleTextView[1].setRightDrawable(rightDrawableToSet);
            titleTextView[1].setRightDrawableOnClick(rightDrawableOnClickListener);
            if (rightDrawableToSet instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
                ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) rightDrawableToSet).setParentView(titleTextView[1]);
            }
            if (ellipsize) {
                ellipsizeSpanAnimator.addView(titleTextView[1]);
            }
            overlayTitleAnimationInProgress = true;
            // the new title keeps the alpha the title had, e.g. hidden under the topics opened in the side panel
            final float titleAlpha = adaptiveBackgroundHideTitle ? 1.0f - onTopAnimated : titleTextView[0].getAlpha();
            SimpleTextView tmp = titleTextView[1];
            titleTextView[1] = titleTextView[0];
            titleTextView[0] = tmp;
            titleTextView[0].setAlpha(0);
            titleTextView[0].setTranslationY(-dp(20));
            titleTextView[0].animate()
                    .alpha(titleAlpha)
                    .translationY(0)
                    .setDuration(220).start();
            ViewPropertyAnimator animator = titleTextView[1].animate()
                    .alpha(0);
            if (subtitleTextView == null) {
                animator.translationY(dp(20));
            } else {
                animator.scaleY(0.7f).scaleX(0.7f);
            }
            requestLayout();
            centerScale = true;
            animator.setDuration(220).setListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (titleTextView[1] != null && titleTextView[1].getParent() != null) {
                        ViewGroup viewGroup = (ViewGroup) titleTextView[1].getParent();
                        viewGroup.removeView(titleTextView[1]);
                    }
                    ellipsizeSpanAnimator.removeView(titleTextView[1]);
                    titleTextView[1] = null;
                    overlayTitleAnimationInProgress = false;
                    setTitleOverlayText((String) overlayTitleToSet[0], (int) overlayTitleToSet[1], (Runnable) overlayTitleToSet[2]);
                }
            }).start();
        }
        titleActionRunnable = action != null ? action : lastRunnable;
    }

    public boolean isSearchFieldVisible() {
        return isSearchFieldVisible;
    }

    /** The status bar's height of the bar's own window (a sheet's) when it has insets of its own; -1: the app's. */
    private int statusBarInsetOverride = -1;

    public void setStatusBarInsetOverride(int inset) {
        if (statusBarInsetOverride != inset) {
            statusBarInsetOverride = inset;
            if (actionMode != null) {
                actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
            }
            requestLayout();
        }
    }

    protected int getStatusBarInset() {
        return statusBarInsetOverride >= 0 ? statusBarInsetOverride : AndroidUtilities.statusBarHeight;
    }

    public void setOccupyStatusBar(boolean value) {
        occupyStatusBar = value;
        if (actionMode != null) {
            actionMode.setPadding(0, occupyStatusBar ? getStatusBarInset() : 0, 0, 0);
        }
    }

    public boolean getOccupyStatusBar() {
        return occupyStatusBar;
    }

    public void setItemsBackgroundColor(int color, boolean isActionMode) {
        if (isActionMode) {
            itemsActionModeBackgroundColor = color;
            if (actionModeVisible) {
                if (backButtonImageView != null) {
                    backButtonImageView.setBackgroundDrawable(Theme.createSelectorDrawable(itemsActionModeBackgroundColor));
                }
            }
            if (actionMode != null) {
                actionMode.updateItemsBackgroundColor();
            }
        } else {
            itemsBackgroundColor = color;
            if (backButtonImageView != null) {
                backButtonImageView.setBackgroundDrawable(Theme.createSelectorDrawable(itemsBackgroundColor));
            }
            if (menu != null) {
                menu.updateItemsBackgroundColor();
            }
        }
    }

    public void setItemsColor(int color, boolean isActionMode) {
        if (isActionMode) {
            itemsActionModeColor = color;
            if (actionMode != null) {
                actionMode.updateItemsColor();
            }
            if (backButtonImageView != null) {
                Drawable drawable = backButtonImageView.getDrawable();
                if (drawable instanceof BackDrawable) {
                    ((BackDrawable) drawable).setRotatedColor(color);
                } else if (drawable instanceof BitmapDrawable || drawable instanceof VectorDrawable) {
                    backButtonImageView.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                }
            }
        } else {
            solegramRawItemsColor = color;
            color = solegramReadable(color);
            itemsColor = color;
            if (solegramTonal) {
                if (glassDrawableMenu != null) {
                    glassDrawableMenu.updateColors();
                }
                if (glassDrawableBack != null) {
                    glassDrawableBack.updateColors();
                }
                solegramInvalidateBubbles();
            }
            if (backButtonImageView != null) {
                if (itemsColor != 0) {
                    Drawable drawable = backButtonImageView.getDrawable();
                    if (drawable instanceof BackDrawable) {
                        ((BackDrawable) drawable).setColor(color);
                    } else if (drawable instanceof MenuDrawable) {
                        ((MenuDrawable) drawable).setIconColor(color);
                    } else if (drawable instanceof BitmapDrawable || drawable instanceof VectorDrawable) {
                        backButtonImageView.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                    }
                }
            }
            if (menu != null) {
                menu.updateItemsColor();
            }
        }

        if (backButtonImageView != null && mAlwaysApplyColorFilterToBackButton) {
            backButtonImageView.setColorFilter(new PorterDuffColorFilter(itemsColor, PorterDuff.Mode.SRC_IN));
        }
    }

    public void setCastShadows(boolean value) {
        if (castShadows != value && getParent() instanceof View) {
            ((View) getParent()).invalidate();
            invalidate();
        }
        castShadows = value;
    }

    public void setShadowAlpha(int alpha) {
        if (this.shadowAlpha == alpha) return;
        if (getParent() instanceof View) {
            ((View) getParent()).invalidate();
            invalidate();
        }
        this.shadowAlpha = alpha;
    }

    public int getShadowAlpha() {
        return shadowAlpha;
    }

    public boolean getCastShadows() {
        return castShadows && !solegramFloating; // a floating header has no edge to cast a shadow from
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (solegramPillTouch(ev)) {
            return true;
        }
        if (chatAvatarContainer != null && glassMode) {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                final int x = (int) ev.getX();
                final int y = (int) ev.getY();
                View child = findChildUnder(this, x, y, chatAvatarContainer);
                if (child == null) {
                    child = findChildUnder(this, x, y, null);
                }

                boolean contains = false;
                contains |= glassDrawable != null && glassDrawable.getBounds().contains(x, y);
                if (child != null && child != chatAvatarContainer) {
                    contains |= glassDrawableBack != null && glassDrawableBack.getBounds().contains(x, y);
                    contains |= glassDrawableMenu != null && glassDrawableMenu.getBounds().contains(x, y);
                }

                if (!contains) {
                    // Solegram: an ordinary chat's header (avatar on the right) still swallows taps on its empty space,
                    // as before, so they never reach the messages scrolling under the glass
                    return chatAvatarContainer.sgAvatarRight && interceptTouches;
                }
            }
        }

        return super.dispatchTouchEvent(ev);
    }

    public static View findChildUnder(ViewGroup parent, float x, float y, View exclude) {
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View child = parent.getChildAt(i);

            if (child.getVisibility() != View.VISIBLE || child == exclude) continue;

            if (x >= child.getX() && x <= (child.getX() + child.getWidth())
                    && y >= child.getTop() && y <= child.getBottom()) {
                return child;
            }
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (forceSkipTouches) {
            return false;
        }
        return super.onTouchEvent(event) || interceptTouches;
    }

    public static int getCurrentActionBarHeight() {
        if (AndroidUtilities.isTablet()) {
            // not lower in the landscape: the glass buttons (46dp) are as far from the top as from the side (6dp)
            return dp(46 + 6 * 2);
        } else if (AndroidUtilities.displaySize.x > AndroidUtilities.displaySize.y) {
            return dp(48);
        } else {
            return dp(56);
        }
    }

    public void setTitleAnimated(CharSequence title, boolean fromBottom, long duration) {
        setTitleAnimated(title, fromBottom, duration, null);
    }

    public void setTitleAnimated(CharSequence title, boolean fromBottom, long duration, Interpolator interpolator) {
        if (titleTextView[0] == null || title == null) {
            setTitle(title);
            return;
        }
        boolean crossfade = overlayTitleAnimation && !TextUtils.isEmpty(subtitle);
        if (crossfade) {
            if (subtitleTextView.getVisibility() != View.VISIBLE) {
                subtitleTextView.setVisibility(View.VISIBLE);
                subtitleTextView.setAlpha(0);
            }
            subtitleTextView.animate().alpha(fromBottom ? 0 : 1f).setDuration(220).start();
        }
        if (titleTextView[1] != null) {
            if (titleTextView[1].getParent() != null) {
                ViewGroup viewGroup = (ViewGroup) titleTextView[1].getParent();
                viewGroup.removeView(titleTextView[1]);
            }
            titleTextView[1] = null;
        }
        titleTextView[1] = titleTextView[0];
        titleTextView[0] = null;
        setTitle(title);
        this.fromBottom = fromBottom;
        titleTextView[0].setAlpha(0);
        if (!crossfade) {
            titleTextView[0].setTranslationY(fromBottom ? dp(20) : -dp(20));
        }
        ViewPropertyAnimator a1 = titleTextView[0].animate().alpha(1f).translationY(0).setDuration(duration);
        if (interpolator != null) {
            a1.setInterpolator(interpolator);
        }
        a1.start();

        titleAnimationRunning = true;
        ViewPropertyAnimator a = titleTextView[1].animate().alpha(0);
        if (!crossfade) {
            a.translationY(fromBottom ? -dp(20) : dp(20));
        }
        if (interpolator != null) {
            a.setInterpolator(interpolator);
        }
        a.setDuration(duration).setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (titleTextView[1] != null && titleTextView[1].getParent() != null) {
                    ViewGroup viewGroup = (ViewGroup) titleTextView[1].getParent();
                    viewGroup.removeView(titleTextView[1]);
                }
                titleTextView[1] = null;
                titleAnimationRunning = false;

                if (crossfade && fromBottom) {
                    subtitleTextView.setVisibility(View.GONE);
                }

                requestLayout();
            }
        }).start();
        requestLayout();
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        updateAttachState();
        if (actionModeVisible) {
            final int color = actionModeColor == 0 ? actionBarColor : actionModeColor;
            if (color == 0 || glassMode) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else if (ColorUtils.calculateLuminance(color) < 0.7f) {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
            } else {
                AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
            }
        }
        if (lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
            ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(titleTextView[0]);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        updateAttachState();
        if (actionModeVisible) {
            if (actionBarColor == 0 || actionModeColor == 0 || glassMode || solegramFloating) {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
            } else {
                if (ColorUtils.calculateLuminance(actionBarColor) < 0.7f) {
                    AndroidUtilities.setLightStatusBar((Activity) getContext(), false);
                } else {
                    AndroidUtilities.setLightStatusBar((Activity) getContext(), true);
                }
            }
        }
        if (lastRightDrawable instanceof AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) {
            ((AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable) lastRightDrawable).setParentView(null);
        }
    }

    private void updateAttachState() {
        boolean attachState = attached && resumed;
        if (this.attachState != attachState) {
            this.attachState = attachState;
            if (attachState) {
                ellipsizeSpanAnimator.onAttachedToWindow();
            } else {
                ellipsizeSpanAnimator.onDetachedFromWindow();
            }
        }
    }

    public ActionBarMenu getActionMode() {
        return actionMode;
    }

    public void setOverlayTitleAnimation(boolean ovelayTitleAnimation) {
        this.overlayTitleAnimation = ovelayTitleAnimation;
    }

    public void beginDelayedTransition() {
        if (!LocaleController.isRTL) {
            TransitionSet transitionSet = new TransitionSet();
            transitionSet.setOrdering(TransitionSet.ORDERING_TOGETHER);
            transitionSet.addTransition(new Fade());
            transitionSet.addTransition(new ChangeBounds() {


                public void captureStartValues(TransitionValues transitionValues) {
                    super.captureStartValues(transitionValues);
                    if (transitionValues.view instanceof SimpleTextView) {
                        float textSize = ((SimpleTextView) transitionValues.view).getTextPaint().getTextSize();
                        transitionValues.values.put("text_size", textSize);
                    }
                }

                public void captureEndValues(TransitionValues transitionValues) {
                    super.captureEndValues(transitionValues);
                    if (transitionValues.view instanceof SimpleTextView) {
                        float textSize= ((SimpleTextView) transitionValues.view).getTextPaint().getTextSize();
                        transitionValues.values.put("text_size", textSize);
                    }
                }

                @Override
                public Animator createAnimator(ViewGroup sceneRoot, TransitionValues startValues, TransitionValues endValues) {
                    if (startValues != null && startValues.view instanceof SimpleTextView) {
                        AnimatorSet animatorSet = new AnimatorSet();
                        if (startValues != null && endValues != null) {
                            Animator animator = super.createAnimator(sceneRoot, startValues, endValues);
                            float s = (float) startValues.values.get("text_size") / (float) endValues.values.get("text_size");
                            startValues.view.setScaleX(s);
                            startValues.view.setScaleY(s);
                            if (animator != null) {
                                animatorSet.playTogether(animator);
                            }
                        }
                        animatorSet.playTogether(ObjectAnimator.ofFloat(startValues.view, SCALE_X, 1f));
                        animatorSet.playTogether(ObjectAnimator.ofFloat(startValues.view, SCALE_Y, 1f));
                        animatorSet.addListener(new AnimatorListenerAdapter() {

                            @Override
                            public void onAnimationStart(Animator animation) {
                                super.onAnimationStart(animation);
                                startValues.view.setLayerType(LAYER_TYPE_HARDWARE, null);
                            }

                            @Override
                            public void onAnimationEnd(Animator animation) {
                                super.onAnimationEnd(animation);
                                startValues.view.setLayerType(LAYER_TYPE_NONE, null);
                            }
                        });
                        return animatorSet;
                    } else {
                        return super.createAnimator(sceneRoot, startValues, endValues);
                    }
                }
            });
            centerScale = false;
            transitionSet.setDuration(220);
            transitionSet.setInterpolator(CubicBezierInterpolator.DEFAULT);
            TransitionManager.beginDelayedTransition(this, transitionSet);
        }
    }

    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    public void setDrawBlurBackground(BlurredBackgroundDrawer drawer) {
        blurredBackground = true;
        blurredBackgroundDrawer = drawer;
        setBackground(null);
    }

    private boolean doNotDrawChild;

    /**
     * The visible glass pill of the title (the chat's avatar and name) as last drawn, in this bar's coordinates: what a
     * screen opened from the title grows out of (BotProfileWidgetActivity). False when the bar draws none.
     */
    public boolean getCenterGlassRect(Rect out) {
        if (glassDrawable == null || glassOnlyBack || !drawGlassTitle) {
            return false;
        }
        glassDrawable.getBoundsWithPaddingInset(out);
        return out.width() > 0 && out.height() > 0;
    }

    public void setSkipDrawChild(boolean skip) {
        if (doNotDrawChild != skip) {
            doNotDrawChild = skip;
            invalidate();
        }
    }

    private float searchFactor;

    public void setSearchFactor(float factor) {
        if (searchFactor != factor) {
            searchFactor = factor;
            invalidate();
        }
    }

    private float solegramTitleLeftRadius = -1;
    /** The avatar shape the title pill's left end is cut along (-1: none), and where the avatar is in this bar. */
    private int solegramPillForm = -1;
    private float solegramPillCx, solegramPillCy, solegramPillHalf;
    private final Path solegramPillShape = new Path(), solegramPillGrownRel = new Path(), solegramPillGrown = new Path(),
        solegramPillBody = new Path(), solegramPillFull = new Path(), solegramPillOutline = new Path();
    private final android.graphics.Matrix solegramPillMatrix = new android.graphics.Matrix();
    private final float[] solegramPillKey = new float[11], solegramPillKeyNow = new float[11], solegramPillGrownKey = new float[4];
    private final com.solegram.messenger.ui.SolegramSquircle.Shape solegramPillSquircle = new com.solegram.messenger.ui.SolegramSquircle.Shape();
    private Paint solegramPillGrow;
    private android.graphics.Region solegramPillRegion, solegramPillRegionClip;
    private float solegramPillTopRel, solegramPillBottomRel;
    private boolean solegramPillFailed;

    /**
     * The title pill's glass. With an avatar shape its outline IS the shape grown by the even gap round the avatar,
     * joined to the pill's sides — set on the glass itself, so its blur, tint, shadow and light edge all follow it (one
     * glass, no seam); otherwise the plain rounded pill.
     */
    private void solegramDrawTitleGlass(Canvas canvas, int left, int t, int right, int b) {
        final Rect v = glassDrawable.getPaddedBounds();
        if (solegramPillForm < 0 || solegramPillCx <= left || solegramPillCx >= right || v.height() <= 0) {
            glassDrawable.solegramSetShape(null);
            glassDrawable.draw(canvas);
            return;
        }
        final float[] key = solegramPillKeyNow;
        key[0] = solegramPillForm;
        key[1] = Math.round(solegramPillCx * 4);
        key[2] = Math.round(solegramPillCy * 4);
        key[3] = Math.round(solegramPillHalf * 4);
        key[4] = v.left;
        key[5] = v.top;
        key[6] = v.right;
        key[7] = v.bottom;
        key[8] = Math.round(solegramTitleLeftRadius * 4);
        key[9] = AndroidUtilities.density;
        key[10] = com.solegram.messenger.ui.SolegramSquircle.enabled() ? 1 : 0;
        if (!java.util.Arrays.equals(key, solegramPillKey) || (!solegramPillFailed && !glassDrawable.solegramHasShape())) {
            System.arraycopy(key, 0, solegramPillKey, 0, key.length);
            solegramPillFailed = !solegramBuildPillOutline(v);
            glassDrawable.solegramSetShape(solegramPillFailed ? null : solegramPillOutline);
        }
        glassDrawable.draw(canvas);
    }

    /**
     * The pill's outline: the avatar's shape grown by the gap (stroked round) ∪ the pill's own shape from where the
     * grown shape reaches its top and bottom, all inside the pill's bounds (the glass is never drawn past them).
     */
    private boolean solegramBuildPillOutline(Rect v) {
        try {
            final float cx = solegramPillCx, cy = solegramPillCy, half = solegramPillHalf, gap = AndroidUtilities.dpf2(2.33f);
            if (solegramPillGrow == null) {
                solegramPillGrow = new Paint(Paint.ANTI_ALIAS_FLAG);
                solegramPillGrow.setStyle(Paint.Style.FILL_AND_STROKE);
                solegramPillGrow.setStrokeJoin(Paint.Join.ROUND);
                solegramPillGrow.setStrokeCap(Paint.Cap.ROUND);
                solegramPillRegion = new android.graphics.Region();
                solegramPillRegionClip = new android.graphics.Region();
            }
            // the grown shape round (0, 0) and where it reaches the pill's rows: made once per shape / size, then moved
            final float topRow = v.top + 1 - cy, bottomRow = v.bottom - 2 - cy;
            if (solegramPillGrownKey[0] != solegramPillForm || solegramPillGrownKey[1] != Math.round(half * 4)
                || solegramPillGrownKey[2] != Math.round(topRow) || solegramPillGrownKey[3] != Math.round(bottomRow)) {
                AndroidUtilities.rectTmp.set(-half, -half, half, half);
                com.solegram.messenger.SolegramAvatarShape.fill(solegramPillForm, AndroidUtilities.rectTmp, solegramPillMatrix, solegramPillShape);
                solegramPillGrow.setStrokeWidth(gap * 2f);
                solegramPillGrownRel.rewind();
                solegramPillGrow.getFillPath(solegramPillShape, solegramPillGrownRel);
                final int reach = (int) Math.ceil(half + gap) + 2;
                solegramPillRegionClip.set(-reach, -reach, reach, reach);
                solegramPillRegion.setPath(solegramPillGrownRel, solegramPillRegionClip);
                solegramPillTopRel = solegramReach(reach, Math.round(topRow));
                solegramPillBottomRel = solegramReach(reach, Math.round(bottomRow));
                solegramPillGrownKey[0] = solegramPillForm;
                solegramPillGrownKey[1] = Math.round(half * 4);
                solegramPillGrownKey[2] = Math.round(topRow);
                solegramPillGrownKey[3] = Math.round(bottomRow);
            }
            solegramPillGrownRel.offset(cx, cy, solegramPillGrown);
            // the pill's own shape (a squircle like the plain pill when that is one), cut where the shape takes over
            final float top = v.top, bottom = v.bottom, round = Math.min(dp(23), v.height() / 2f);
            solegramPillFull.rewind();
            if (com.solegram.messenger.ui.SolegramSquircle.enabled() && solegramTitleLeftRadius >= round - 0.5f) {
                com.solegram.messenger.ui.SolegramSquircle.addTo(solegramPillFull, v.left, top, v.right, bottom, round, solegramPillSquircle);
            } else {
                AndroidUtilities.rectTmp.set(v.left, top, v.right, bottom);
                solegramPillFull.addRoundRect(AndroidUtilities.rectTmp, round, round, Path.Direction.CW);
            }
            final float xTop = cx + solegramPillTopRel, xBottom = cx + solegramPillBottomRel, ease = dp(6);
            final Path body = solegramPillBody;
            body.rewind();
            body.moveTo(xTop, top + 1);
            body.quadTo(xTop + ease * 0.5f, top, xTop + ease, top - 1);
            body.lineTo(v.right + 2, top - 1);
            body.lineTo(v.right + 2, bottom + 1);
            body.lineTo(xBottom + ease, bottom + 1);
            body.quadTo(xBottom + ease * 0.5f, bottom, xBottom, bottom - 1);
            body.lineTo(cx, cy);
            body.close();
            if (!body.op(solegramPillFull, Path.Op.INTERSECT)) {
                return false;
            }
            solegramPillOutline.rewind();
            if (!solegramPillOutline.op(solegramPillGrown, body, Path.Op.UNION)) {
                return false;
            }
            // never past the pill's bounds: the glass's picture is clipped to them, a strip outside would be edge only
            solegramPillFull.rewind();
            solegramPillFull.addRect(v.left, top, v.right, bottom, Path.Direction.CW);
            return solegramPillOutline.op(solegramPillFull, Path.Op.INTERSECT);
        } catch (Throwable e) {
            org.telegram.messenger.FileLog.e(e);
            return false;
        }
    }

    /** The first x right of the centre (0) where the grown shape covers row y (the shape's own top / bottom there). */
    private float solegramReach(int reach, int y) {
        for (int x = 0; x <= reach; x++) {
            if (solegramPillRegion.contains(x, y)) {
                return x;
            }
        }
        return 0;
    }

    /**
     * Solegram: the left end of the chat's title pill follows the avatar in it - its corners are the avatar's corners
     * grown by the gap round it, so an avatar of any shape (avatar corners) sits in the pill evenly and never sticks out
     * of it; a round avatar keeps the pill round. The right end stays round. Without the avatar, and while the search or
     * the selection takes the pill, it is round on both ends.
     */
    private void solegramFitTitlePill(float takenOver) {
        solegramPillForm = -1;
        final float round = dp(23);
        float target = round;
        float sgAvatarShown = 0f;
        // the chat's avatar: given to the bar in some modes (pinned, comments), in an ordinary chat only a child of it
        ChatAvatarContainer container = chatAvatarContainer;
        if (container == null) {
            for (int i = 0, n = getChildCount(); i < n; i++) {
                if (getChildAt(i) instanceof ChatAvatarContainer) {
                    container = (ChatAvatarContainer) getChildAt(i);
                    break;
                }
            }
        }
        if (container != null && container.getAvatarImageView() != null) {
            final float shown = chatAvatarContainer != null ? animatorAvatarContainerHasAvatar.getFloatValue()
                : container.getVisibility() == View.VISIBLE && container.hasVisibleAvatar() ? container.getAlpha() : 0f;
            sgAvatarShown = shown;
            final org.telegram.messenger.ImageReceiver receiver = container.getAvatarImageView().getImageReceiver();
            final int[] radii = receiver.getRoundRadius();
            final int base = radii != null && radii.length > 0 ? radii[0] : dp(21);
            final int percent = com.solegram.messenger.SolegramUi.avatarPercent(receiver.solegramShape);
            float avatar = percent >= 100 ? base : base * percent / 100f;
            // an avatar shape (the app's, or the one this person chose for their own avatar): the tightest rounding
            // that still holds the shape, so the pill's left end hugs it
            final int form = receiver.solegramAvatarForm();
            if (form >= 0) {
                avatar = 2f * base * com.solegram.messenger.SolegramAvatarShape.cornerFraction(form);
            }
            // the left end then follows the shape itself (cut along it when drawn): where the avatar is, in this bar
            solegramPillForm = -1;
            final float settled = shown * (1f - Math.min(1f, takenOver));
            if (form >= 0 && settled > 0.98f) {
                final View v = container.getAvatarImageView();
                float x = receiver.getImageWidth() > 0 ? receiver.getCenterX() : v.getWidth() / 2f;
                float y = receiver.getImageHeight() > 0 ? receiver.getCenterY() : v.getHeight() / 2f;
                View cur = v;
                while (cur != null && cur != this) {
                    x += cur.getX();
                    y += cur.getY();
                    cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
                }
                if (cur == this) {
                    solegramPillForm = form;
                    solegramPillCx = x;
                    solegramPillCy = y;
                    solegramPillHalf = (receiver.getImageWidth() > 0 ? receiver.getImageWidth() : v.getWidth()) / 2f;
                }
            }
            // the avatar (42 dp less a pixel) in the 46 dp pill: about 2.33 dp all round
            final float fitted = Math.min(round, avatar + dp(2.33f));
            target = lerp(round, fitted, shown * (1f - Math.min(1f, takenOver)));
        }
        // an avatar at the pill's end: no squircle (its narrower end let the avatar stick out of the glass)
        glassDrawable.solegramSetSquircleAllowed(sgAvatarShown < 0.01f && takenOver <= 0f);
        if (Math.abs(target - solegramTitleLeftRadius) > 0.25f) {
            solegramTitleLeftRadius = target;
            // the outline and the glass itself (its lens and rim take their own radii) both get the corners
            glassDrawable.setRadius(target, round, round, target, false);
        }
    }

    /** Solegram: the chat's avatar sitting in the menu's pill (the chat header with the avatar on the right). */
    public View solegramMenuAvatar;
    private float solegramMenuRadiusL = -1, solegramMenuRadiusR = -1;
    private boolean solegramMenuRadiusSwap;
    private Object solegramMenuRadiusOf;

    /**
     * Solegram: the menu's pill hugs the avatar in it as the title pill did (corners = the avatar's grown by the gap), so
     * an avatar with square-ish corners never sticks out of a round pill. Only the avatar's end follows it; with other
     * buttons beside it the far end stays round.
     */
    private final Path solegramMenuShape = new Path(), solegramMenuGrown = new Path(), solegramMenuBody = new Path(),
        solegramMenuOutline = new Path();
    private final float[] solegramMenuKey = new float[9], solegramMenuKeyNow = new float[9];
    private Object solegramMenuShapeOf;
    private boolean solegramMenuShapeFailed;
    private int solegramMenuForm = -1;
    private final RectF solegramMenuFormRect = new RectF();
    private boolean solegramMenuHasBody;
    private final RectF solegramMenuBodyRect = new RectF();
    private float solegramMenuBodyRadius;

    @Override
    public boolean solegramMenuBody(RectF out, float[] radius) {
        if (!solegramMenuHasBody || solegramMenuForm < 0) {
            return false;
        }
        out.set(solegramMenuBodyRect);
        radius[0] = solegramMenuBodyRadius;
        return true;
    }

    @Override
    public int solegramMenuShape(ActionBarMenuItem item, RectF out) {
        final View av = solegramMenuAvatar;
        if (solegramMenuForm < 0 || av == null || item == null || av.getParent() != item
                || glassDrawableMenu == null || !glassDrawableMenu.solegramHasShape()) {
            return -1; // (the bar's own shaped glass was not built: it is the plain pill)
        }
        out.set(solegramMenuFormRect);
        return solegramMenuForm;
    }

    /**
     * Solegram: an avatar with its own shape (heart, star…) in the menu's pill: the glass round it IS that shape grown by
     * the even gap (alone), or the shape joined to the pill's round left end (with the paperclip / other buttons). Set
     * on the glass itself, so blur, tint, shadow and light edge follow it. Null = the plain rounded pill.
     */
    private void solegramShapeMenuPill(View av, org.telegram.messenger.ImageReceiver receiver, int form, float growth) {
        final boolean alone = growth < 0.001f;
        final Rect v = glassDrawableMenu.getPaddedBounds();
        float cx = receiver.getImageWidth() > 0 ? receiver.getCenterX() : av.getWidth() / 2f;
        float cy = receiver.getImageHeight() > 0 ? receiver.getCenterY() : av.getHeight() / 2f;
        View cur = av;
        while (cur != null && cur != this) {
            cx += cur.getX();
            cy += cur.getY();
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        solegramMenuForm = -1;
        solegramMenuHasBody = false;
        if (form < 0 || cur != this || v.height() <= 0 || cx <= v.left || cx >= v.right) {
            if (glassDrawableMenu.solegramHasShape()) {
                glassDrawableMenu.solegramSetShape(null);
            }
            return;
        }
        final float half = (receiver.getImageWidth() > 0 ? receiver.getImageWidth() : av.getWidth()) / 2f;
        {
            // the menu opens out of / pours back into this outline (SimpleActionBarMenuOverlay): the shape, and with other
            // buttons beside it the body joined to it — the same numbers as the build below
            final float g = AndroidUtilities.dpf2(2.33f);
            solegramMenuForm = form;
            solegramMenuFormRect.set(cx - half - g, cy - half - g, cx + half + g, cy + half + g);
            if (!alone) {
                final float round = Math.min(dp(23), v.height() / 2f);
                final float top = lerp(cy, v.top, growth), bottom = lerp(cy, v.bottom, growth);
                solegramMenuBodyRadius = Math.min(round, (bottom - top) / 2f);
                if (solegramSwapLaid) {
                    solegramMenuBodyRect.set(cx, top, lerp(cx + half, v.right, growth), bottom);
                } else {
                    solegramMenuBodyRect.set(lerp(cx - half, v.left, growth), top, cx, bottom);
                }
                solegramMenuHasBody = true;
            }
        }
        final float[] key = solegramMenuKeyNow;
        key[0] = form;
        key[1] = Math.round(cx * 4);
        key[2] = Math.round(cy * 4);
        key[3] = Math.round(half * 4);
        key[4] = v.left;
        key[5] = v.top;
        key[6] = v.right;
        key[7] = v.bottom;
        key[8] = Math.round(growth * 200) * (solegramSwapLaid ? -1 : 1) + (solegramSwapLaid ? -1 : 0);
        if (solegramMenuShapeOf == glassDrawableMenu && java.util.Arrays.equals(key, solegramMenuKey)
                && (glassDrawableMenu.solegramHasShape() || solegramMenuShapeFailed)) {
            return;
        }
        System.arraycopy(key, 0, solegramMenuKey, 0, key.length);
        solegramMenuShapeOf = glassDrawableMenu;
        solegramMenuShapeFailed = true; // until it is built (a failing op is not retried every frame)
        try {
            if (solegramPillGrow == null) {
                solegramPillGrow = new Paint(Paint.ANTI_ALIAS_FLAG);
                solegramPillGrow.setStyle(Paint.Style.FILL_AND_STROKE);
                solegramPillGrow.setStrokeJoin(Paint.Join.ROUND);
                solegramPillGrow.setStrokeCap(Paint.Cap.ROUND);
                solegramPillRegion = new android.graphics.Region();
                solegramPillRegionClip = new android.graphics.Region();
            }
            AndroidUtilities.rectTmp.set(cx - half, cy - half, cx + half, cy + half);
            com.solegram.messenger.SolegramAvatarShape.fill(form, AndroidUtilities.rectTmp, solegramPillMatrix, solegramMenuShape);
            solegramPillGrow.setStrokeWidth(AndroidUtilities.dpf2(2.33f) * 2f);
            solegramMenuGrown.rewind();
            solegramPillGrow.getFillPath(solegramMenuShape, solegramMenuGrown);
            solegramMenuOutline.rewind();
            if (alone) {
                solegramMenuOutline.set(solegramMenuGrown);
            } else {
                // the other buttons on the left: the pill's round left end up to the avatar's centre, joined to the shape;
                // while the pill grows it comes out of the shape as a thin bar that thickens to the full height
                final float round = Math.min(dp(23), v.height() / 2f);
                final float top = lerp(cy, v.top, growth), bottom = lerp(cy, v.bottom, growth);
                final float rr = Math.min(round, (bottom - top) / 2f);
                solegramMenuBody.rewind();
                if (solegramSwapLaid) {
                    // the other buttons are on the right of the avatar (the pill is on the left): the round end there
                    AndroidUtilities.rectTmp.set(cx, top, lerp(cx + half, v.right, growth), bottom);
                    solegramMenuBody.addRoundRect(AndroidUtilities.rectTmp, new float[]{0, 0, rr, rr, rr, rr, 0, 0}, Path.Direction.CW);
                } else {
                    AndroidUtilities.rectTmp.set(lerp(cx - half, v.left, growth), top, cx, bottom);
                    solegramMenuBody.addRoundRect(AndroidUtilities.rectTmp, new float[]{rr, rr, 0, 0, 0, 0, rr, rr}, Path.Direction.CW);
                }
                if (!solegramMenuOutline.op(solegramMenuBody, solegramMenuGrown, Path.Op.UNION)) {
                    glassDrawableMenu.solegramSetShape(null);
                    return;
                }
            }
            // never past the pill's bounds (the glass's picture is clipped to them)
            solegramMenuBody.rewind();
            solegramMenuBody.addRect(v.left, v.top, v.right, v.bottom, Path.Direction.CW);
            if (!solegramMenuOutline.op(solegramMenuBody, Path.Op.INTERSECT)) {
                glassDrawableMenu.solegramSetShape(null);
                return;
            }
            glassDrawableMenu.solegramSetShape(solegramMenuOutline);
            solegramMenuShapeFailed = false;
        } catch (Throwable e) {
            org.telegram.messenger.FileLog.e(e);
            glassDrawableMenu.solegramSetShape(null);
        }
    }

    /** 0 = the avatar alone in the menu's pill … 1 = another button's width beside it (smooth with the animated width). */
    private float solegramMenuGrowth(int menuWidth) {
        final float u = org.telegram.messenger.Utilities.clamp01((menuWidth - dp(50)) / (float) dp(40));
        return u * u * (3f - 2f * u);
    }

    private void solegramFitMenuPill(int menuWidth) {
        if (solegramMenuAvatar == null && solegramMenuRadiusOf == null) {
            return; // other bars keep their pill as it was made
        }
        final float round = dp(23);
        float left = round, right = round;
        int sgForm = -1;
        View sgAv = null;
        org.telegram.messenger.ImageReceiver sgReceiver = null;
        final View av = solegramMenuAvatar;
        final View item = av != null && av.getParent() instanceof View ? (View) av.getParent() : null;
        if (av instanceof org.telegram.ui.Components.BackupImageView && item != null && item.getParent() == menu
                && item.getVisibility() == View.VISIBLE && av.getVisibility() == View.VISIBLE) {
            final org.telegram.messenger.ImageReceiver receiver = ((org.telegram.ui.Components.BackupImageView) av).getImageReceiver();
            final int[] radii = receiver.getRoundRadius();
            final int base = radii != null && radii.length > 0 ? radii[0] : dp(21);
            final int percent = com.solegram.messenger.SolegramUi.avatarPercent(receiver.solegramShape);
            float avatar = percent >= 100 ? base : base * percent / 100f;
            final int form = receiver.solegramAvatarForm();
            if (form >= 0) {
                avatar = 2f * base * com.solegram.messenger.SolegramAvatarShape.cornerFraction(form);
            }
            right = Math.min(round, avatar + dp(2.33f));
            // how far the pill has grown past the avatar (the paperclip coming in): its left end turns from the
            // avatar's corners into the round end smoothly, with the (animated) width
            final float k = solegramMenuGrowth(menuWidth);
            left = lerp(right, round, k);
            sgForm = form;
            sgAv = av;
            sgReceiver = receiver;
        }
        // the avatar at the pill's end: plain rounded ends, concentric with it (a squircle end is narrower)
        glassDrawableMenu.solegramSetSquircleAllowed(sgAv == null);
        if (sgAv != null) {
            solegramShapeMenuPill(sgAv, sgReceiver, sgForm, solegramMenuGrowth(menuWidth));
        } else {
            solegramMenuForm = -1;
            if (glassDrawableMenu.solegramHasShape()) {
                glassDrawableMenu.solegramSetShape(null);
            }
        }
        if (solegramMenuRadiusOf != glassDrawableMenu || Math.abs(left - solegramMenuRadiusL) > 0.25f || Math.abs(right - solegramMenuRadiusR) > 0.25f
                || solegramMenuRadiusSwap != solegramSwapLaid) {
            solegramMenuRadiusOf = glassDrawableMenu;
            solegramMenuRadiusL = left;
            solegramMenuRadiusR = right;
            solegramMenuRadiusSwap = solegramSwapLaid;
            if (solegramSwapLaid) {
                // the pill is on the left with the avatar at its outer (left) end: the corners mirrored
                glassDrawableMenu.setRadius(right, left, left, right, false);
            } else {
                glassDrawableMenu.setRadius(left, right, right, left, false);
            }
        }
    }

    /** Solegram (header settings): whether the last layout put the avatar's pill on the left and Back on the right. */
    private boolean solegramSwapLaid;


    /**
     * Solegram (header settings «Аватарка слева, назад справа»): only for the new chat header (avatar in the menu's pill),
     * not while searching or selecting (Telegram's own layouts for those keep Back on the left).
     */
    public boolean solegramSwapSides() {
        return chatAvatarContainer != null && chatAvatarContainer.sgAvatarRight && com.solegram.messenger.SolegramConfig.chatHeaderSwap
            && menu != null && !menu.searchFieldVisible() && !isActionModeShowed();
    }

    /** Solegram: the gap between the name pill and the side pills (back, avatar), in dp. */
    public static final int SOLEGRAM_PILL_GAP = 14;
    private int solegramPillLeft, solegramPillRight;
    private boolean solegramPillTap, solegramPillTracking, solegramPillForward;
    private float solegramPillTapX, solegramPillTapY;

    /**
     * Solegram: with the avatar on the right, a tap ANYWHERE on the short name pill opens the profile (the container's
     * own view may be narrower than its glass at the ends).
     */
    private boolean solegramPillTouch(MotionEvent ev) {
        final ChatAvatarContainer c = chatAvatarContainer;
        if (c == null || !c.sgAvatarRight || c.getVisibility() != VISIBLE || c.ignoreTouches || getActionModeFactor() > 0 || searchFactor > 0) {
            if (solegramPillForward && c != null) {
                // a gesture already handed to the pill must end there
                final MotionEvent cancel = MotionEvent.obtain(ev);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                solegramForwardToPill(c, cancel);
                cancel.recycle();
            }
            solegramPillTap = solegramPillTracking = solegramPillForward = false;
            return false;
        }
        final int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            final int s = dp(46), p = dp(6);
            final int t = solegramButtonsGlass
                ? (occupyStatusBar ? getStatusBarInset() : 0) + (getCurrentActionBarHeight() - s) / 2
                : getHeight() - extraHeight - (getCurrentActionBarHeight() + s) / 2;
            final float x = ev.getX(), y = ev.getY();
            final float cl = c.getX(), cr = c.getX() + c.getWidth();
            final boolean inPill = x >= solegramPillLeft && x <= solegramPillRight && y >= t && y <= t + s;
            // the whole gesture goes to the name pill: inside the title view it gets it itself (press, long press for
            // search, click), elsewhere on the glass a still tap opens the profile — nothing under the pill takes it
            solegramPillForward = inPill && x >= cl && x <= cr;
            solegramPillTap = inPill && !solegramPillForward;
            solegramPillTracking = inPill;
            solegramPillTapX = x;
            solegramPillTapY = y;
            if (solegramPillForward) {
                solegramForwardToPill(c, ev);
            }
            return inPill;
        }
        if (!solegramPillTracking) {
            return false;
        }
        if (solegramPillForward) {
            solegramForwardToPill(c, ev);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                solegramPillTracking = solegramPillForward = false;
            }
            return true;
        }
        // the whole gesture that started on the pill stays here (a moved finger just doesn't count as a tap)
        if (action == MotionEvent.ACTION_MOVE) {
            final float slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if (Math.abs(ev.getX() - solegramPillTapX) > slop || Math.abs(ev.getY() - solegramPillTapY) > slop) {
                solegramPillTap = false;
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            solegramPillTracking = false;
            if (action == MotionEvent.ACTION_UP && solegramPillTap) {
                c.performClick();
            }
            solegramPillTap = false;
        }
        return true;
    }

    private void solegramForwardToPill(ChatAvatarContainer c, MotionEvent ev) {
        final MotionEvent e = MotionEvent.obtain(ev);
        e.offsetLocation(-(c.getLeft() + c.getTranslationX()), -(c.getTop() + c.getTranslationY()));
        try {
            c.dispatchTouchEvent(e);
        } finally {
            e.recycle();
        }
    }

    public void checkAvatarContainerWidth(boolean animated) {
        if (chatAvatarContainer == null) {
            return;
        }

        final boolean hasAvatar = chatAvatarContainer.hasVisibleAvatar();
        int visualWidth = chatAvatarContainer.getVisualWidth();
        if (hasAvatar) {
            //visualWidth = Math.max(visualWidth, dp(168));
        }

        final int width = Math.min(getMeasuredWidth() - dp(6 + 46 + 6 + 6 + 46 + 6), visualWidth);
        if (animated) {
            if (animatorAvatarContainerWidth.getToFactor() != width) {
                animatorAvatarContainerWidth.animateTo(width);
            }
        } else {
            animatorAvatarContainerWidth.forceFactor(width);
        }
        animatorAvatarContainerHasAvatar.setValue(hasAvatar, animated);
    }

    private final FactorAnimator animatorAvatarContainerWidth = new FactorAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private final BoolAnimator animatorAvatarContainerHasAvatar = new BoolAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);

    private final FactorAnimator animatorMenuItemsWidth = new FactorAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320);
    private final BoolAnimator animatorHasMenuItems = new BoolAnimator(0, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320);

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        solegramInvalidateBubbles();
    }

    private int forcedMenuWidth;
    private int forcedMenuMinWidth;
    private boolean hasForcedMenuWidth;
    private boolean hasForcedMenuMinWidth;

    public void setForcedMenuWidth(int width) {
        hasForcedMenuWidth = true;
        if (forcedMenuWidth != width) {
            forcedMenuWidth = width;
            invalidate();
        }
    }

    public void setForcedMenuMinWidth(int width) {
        hasForcedMenuMinWidth = true;
        if (forcedMenuMinWidth != width) {
            forcedMenuMinWidth = width;
            invalidate();
        }
    }

    private boolean isAnimationsAllowed;

    public void checkMenuItemsWidth() {
        final int defaultMenuWidth;
        if (solegramButtonsGlass) {
            // the bubble hugs all visible buttons, plugin ones included
            defaultMenuWidth = solegramMenuExtent(solegramExtent) ? Math.max(0, (int) (solegramExtent[1] - solegramExtent[0]) - dp(SOLEGRAM_BUBBLE_INSET * 2)) : 0;
        } else {
            defaultMenuWidth = Math.max(0, menu != null ? (int) menu.getItemsWidth() - dp(1) - dp(1) : 0);
        }
        final int actionMenuWidth = Math.max(0, actionMode != null ? actionMode.getItemsWidth() - dp(1) - dp(1) : 0);
        final int searchMenuWidth = dp(46);
        // Solegram: the bubble of a plain header keeps the width of its own buttons while the selection bar takes over
        final int width = /*isSearchFieldVisible ? searchMenuWidth :*/ (actionModeVisible && !solegramButtonsGlass ? actionMenuWidth : defaultMenuWidth);

        animatorHasMenuItems.setValue(width > 0, isAnimationsAllowed);
        if (animatorMenuItemsWidth.getToFactor() != width) {
            if (isAnimationsAllowed) {
                animatorMenuItemsWidth.animateTo(width);
            } else {
                animatorMenuItemsWidth.forceFactor(width);
            }
        }
    }

    public boolean doNotDrawGlassMenu;
    private boolean drawGlassTitle = true;

    public void setDrawGlassTitle(boolean draw) {
        if (drawGlassTitle != draw) {
            drawGlassTitle = draw;
            invalidate();
        }
    }

    private Path sectionsPath;

    @Override
    public void draw(@NonNull Canvas canvas) {


        super.draw(canvas);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (drawSectionsBackground) {
            final int color = Theme.multAlpha(getThemedColor(Theme.key_windowBackgroundGray), customHeaderAlpha / 255f);

            final int t = getHeight() - extraHeight;
            final int s = dp(12) + dp(16);

            if (sectionsPath == null) {
                sectionsPath = new Path();
                sectionsPath.addRect(-s, -s, s, s, Path.Direction.CW);
                sectionsPath.addCircle(0, 0, dp(16), Path.Direction.CCW);
            }

            canvas.drawRect(0, 0, getWidth(), t, Theme.fillingPaint(color));
            canvas.save();
            canvas.translate(0, t);

            canvas.save();
            canvas.clipRect(0, 0, s, dp(16));
            canvas.translate(s, dp(16));
            canvas.drawPath(sectionsPath, Theme.fillingPaint(color));
            canvas.restore();

            canvas.save();
            canvas.clipRect(getWidth() - s, 0, getWidth(), dp(16));
            canvas.translate(getWidth() - s, dp(16));
            canvas.drawPath(sectionsPath, Theme.fillingPaint(color));
            canvas.restore();

            canvas.restore();
        }

        final int p = dp(6);
        final int s = dp(46);

        final float actionModeFactor = getActionModeFactor();
        final int menuWidthA = hasForcedMenuWidth ? forcedMenuWidth : (int) animatorMenuItemsWidth.getFactor();
        final int menuWidth = hasForcedMenuMinWidth ? Math.max((int) (forcedMenuMinWidth * (1f - searchFactor)), menuWidthA) : menuWidthA;

        final boolean hasBackButton = backButtonImageView != null && backButtonImageView.getVisibility() == View.VISIBLE;

        // Solegram: the bubbles of an ordinary header stay on its row of buttons, also when the bar is taller (tabs under it)
        final int t = solegramButtonsGlass
            ? (occupyStatusBar ? getStatusBarInset() : 0) + (getCurrentActionBarHeight() - s) / 2 - p
            : getHeight() - extraHeight - (getCurrentActionBarHeight() + s) / 2 - p;
        final int b = t + s + p * 2;

        if (glassDrawable != null && !glassOnlyBack && drawGlassTitle) {
            if (centerTitleAndGlass && titleTextView[0] != null && titleTextView[0].getVisibility() == View.VISIBLE) {
                int titleWidth = (int) Math.ceil(titleTextView[0].getTextWidth()) + p * 2 + dp(48);
                int titleLeft = (getWidth() - titleWidth) / 2 + Math.round(titleTextView[0].getTranslationX());
                glassDrawable.setBounds(titleLeft, t, titleLeft + titleWidth, b);
                glassDrawable.solegramSetShape(null);
                if (!doNotDrawCenterGlass) {
                    glassDrawable.draw(canvas);
                }
            } else {
                final int menuWidthWithPadding = menuWidth + ((hasForcedMenuWidth || hasForcedMenuMinWidth) ? (menuWidth > 0 ? p : 0) : (int) (p * animatorHasMenuItems.getFloatValue()));
                final int rightOffset = lerp(menuWidthWithPadding, Math.max(menuWidthWithPadding, p + s), chatAvatarContainer == null ? 0f : 1f - animatorAvatarContainerHasAvatar.getFloatValue());

                final int leftDefault0 = lerp(hasBackButton ? s + p : 0, s + p, chatAvatarContainer == null? 0f : 1f - animatorAvatarContainerHasAvatar.getFloatValue());
                // Solegram (header settings): the sides swapped — the menu's pill on the left, Back on the right
                final boolean sgSwapNow = solegramSwapLaid;
                final int leftDefault = sgSwapNow ? rightOffset : leftDefault0;
                final int rightDefault = sgSwapNow ? getWidth() - leftDefault0 : getWidth() - rightOffset;
                final int widthDefault = rightDefault - leftDefault;
                final int left, right;
                if (chatAvatarContainer != null && chatAvatarContainer.sgAvatarRight) {
                    // the text's drawn width settles after its layout: the pill follows it (animated; a no-op when equal)
                    checkAvatarContainerWidth(true);
                }
                if (chatAvatarContainer != null) {
                    // Solegram: with the avatar on the right the name pill keeps a clear gap to the side pills
                    final int sgGap = chatAvatarContainer.sgAvatarRight ? dp(SOLEGRAM_PILL_GAP) : 0;
                    if (chatAvatarContainer.sgAvatarRight) {
                        // the text knows the room the pill really has (a wider menu pill, e.g. with the paperclip)
                        chatAvatarContainer.sgBlockMax = Math.max(0, widthDefault - sgGap * 2 - p * 2 - dp(32));
                    }
                    // Solegram (header settings): a wide pill fills the room between the side pills
                    final int sgFit = chatAvatarContainer.sgAvatarRight && com.solegram.messenger.SolegramConfig.chatHeaderWide
                        ? widthDefault - sgGap * 2 : Math.min(widthDefault - sgGap * 2, (int) animatorAvatarContainerWidth.getFactor() + p * 2);
                    final int width = lerp(sgFit, widthDefault, Math.max(searchFactor, actionModeFactor));
                    if (chatAvatarContainer.sgAvatarRight) {
                        // Solegram: the short name pill sits in the middle of the SCREEN (not between the buttons),
                        // moved in only where it would come closer than the gap to a side pill; the search / selection
                        // stretch it as before. The header settings may put it by the back button or by the avatar.
                        final int pos = com.solegram.messenger.SolegramConfig.chatHeaderPillPos;
                        // «by the back button» / «by the avatar» follow the buttons when the sides are swapped
                        final int byLeft = leftDefault + sgGap, byRight = rightDefault - sgGap - width;
                        final int wanted = pos == 1 ? (sgSwapNow ? byRight : byLeft) : pos == 2 ? (sgSwapNow ? byLeft : byRight) : (getWidth() - width) / 2;
                        final int centred = Math.max(leftDefault + sgGap, Math.min(rightDefault - sgGap - width, wanted));
                        left = lerp(centred, (rightDefault + leftDefault - width) / 2, Math.max(searchFactor, actionModeFactor));
                    } else {
                        left = (rightDefault + leftDefault - width) / 2;
                    }
                    right = left + width;

                    final float translationX = left
                            - ((MarginLayoutParams)(chatAvatarContainer.getLayoutParams())).leftMargin
                            - chatAvatarContainer.getLeftPadding()
                            + p + dp(3);
                    chatAvatarContainer.setTranslationX(translationX);
                    chatAvatarContainer.setPivotX((chatAvatarContainer.getMeasuredWidth()) / 2f - translationX );
                    chatAvatarContainer.sgCentreText(width - p * 2 - dp(32)); // Solegram: avatar on the right
                    solegramPillLeft = left + p;
                    solegramPillRight = right - p;
                } else {
                    left = leftDefault;
                    right = rightDefault;
                }

                solegramFitTitlePill(Math.max(Math.max(searchFactor, actionModeFactor), searchFieldVisibleAlpha));
                glassDrawable.setBounds(left, t, right, b);
                if (!doNotDrawCenterGlass) {
                    solegramDrawTitleGlass(canvas, left, t, right, b);
                }
            }
        }
        // Solegram: the button bubbles of a plain header give way to the selection bar and the search field
        if (solegramSwapSides() != solegramSwapLaid) {
            requestLayout(); // the setting / search / selection changed which side is which
        }
        final int sgBackGlassLeft = solegramSwapLaid ? getWidth() - s - p * 2 : 0;
        if (glassDrawableBack != null && hasBackButton && !solegramButtonsGlass) {
            glassDrawableBack.setBounds(sgBackGlassLeft, t, sgBackGlassLeft + s + p * 2, b);
            solegramDrawFluid(canvas, glassDrawableBack, backButtonImageView); // fluid touch: the bubble follows its button
        }
        if (glassDrawableMenu != null && menuWidth > 0 && !glassOnlyBack && !doNotDrawGlassMenu && !isMenuPillInOverlay() && !solegramButtonsGlass) {
            if (solegramSwapLaid) {
                glassDrawableMenu.setBounds(0, t, Math.max(s, menuWidth) + p * 2, b);
            } else {
                glassDrawableMenu.setBounds(getWidth() - Math.max(s, menuWidth) - p * 2, t, getWidth(), b);
            }
            solegramFitMenuPill(menuWidth);
            glassDrawableMenu.setAlpha(hasForcedMenuWidth ? 255 : (int) (255 * animatorHasMenuItems.getFloatValue()));
            solegramDrawFluid(canvas, glassDrawableMenu, menu); // fluid touch: the bubble follows its buttons
        }

        if (blurredBackground && actionBarColor != Color.TRANSPARENT) {
            rectTmp.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
            blurScrimPaint.setColor(actionBarColor);
            blurredBackgroundDrawer.drawBlurRect(canvas, getY(), rectTmp, blurScrimPaint);
        }

        // Solegram: the back button's bubble, over the header's own panel; it gives way to the selection bar
        if (solegramButtonsGlass && glassDrawableBack != null && hasBackButton) {
            // it stays while the search is open: the search field's bubble stretches up to it
            final float alpha = (1f - solegramActionModeFactor()) * (solegramSearchFrame() != null ? 1f : 1f - searchFieldVisibleAlpha) * backButtonImageView.getAlpha();
            if (alpha > 0) {
                glassDrawableBack.setBounds(sgBackGlassLeft, t, sgBackGlassLeft + s + p * 2, b);
                if (solegramManualGlassOffset) {
                    glassDrawableBack.setSourceOffset(getX(), getY());
                }
                final int alpha255 = (int) (255 * alpha);
                if (glassDrawableBack.getAlpha() != alpha255) {
                    glassDrawableBack.setAlpha(alpha255);
                }
                // fluid touch: the bubble goes and stretches with its button
                solegramDrawFluid(canvas, glassDrawableBack, backButtonImageView);
            }
        }

        isAnimationsAllowed = true;
        if (doNotDrawChild) {
            // the back button stays until the header of the next screen comes in over it
            if (backButtonImageView != null && backButtonImageView.getVisibility() == VISIBLE) {
                drawChild(canvas, backButtonImageView, getDrawingTime());
            }
            return;
        }

        super.dispatchDraw(canvas);
    }

    private int customHeaderAlpha = 255;

    public void setGlassCenterAlpha(int alpha) {
        if (customHeaderAlpha != alpha) {
            customHeaderAlpha = alpha;
            invalidate();
        }

        if (glassDrawable != null && glassDrawable.getAlpha() != alpha) {
            glassDrawable.setAlpha(alpha);
            invalidate();
        }
    }

    public void setForceSkipTouches(boolean forceSkipTouches) {
        this.forceSkipTouches = forceSkipTouches;
    }

    public void setDrawBackButton(boolean b) {
        this.drawBackButton = b;
        if (backButtonImageView != null) {
            backButtonImageView.invalidate();
        }
    }

    public void setUseContainerForTitles() {
        this.useContainerForTitles = true;
        if (titlesContainer == null) {
            titlesContainer = new FrameLayout(getContext()) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
                }

                @Override
                protected void onLayout(boolean changed, int left, int top, int right, int bottom) {

                }
            };
            addView(titlesContainer);
        }
    }

    public FrameLayout getTitlesContainer() {
        return titlesContainer;
    }

    @Override
    public void updateColors() {
        adaptive_updateColor();
        if (glassDrawable != null) {
            glassDrawable.updateColors();
        }
        if (glassDrawableMenu != null) {
            glassDrawableMenu.updateColors();
        }
        if (glassDrawableBack != null) {
            glassDrawableBack.updateColors();
        }
        if (solegramButtonsGlass) {
            solegramInvalidateBubbles();
        }
        if (additionalSubTitleOverlayContainer != null) {
            additionalSubTitleOverlayContainer.updateColors();
        }
    }
    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(adaptive_lowerColorKey);
        colors.add(adaptive_topColorKey);
    }

    private ActionBarAnimatedSubtitleOverlayContainer additionalSubTitleOverlayContainer;
    public FrameLayout createAdditionalSubTitleOverlayContainer() {
        if (additionalSubTitleOverlayContainer == null) {
            additionalSubTitleOverlayContainer = new ActionBarAnimatedSubtitleOverlayContainer(getContext(), resourcesProvider, ellipsizeSpanAnimator) {
                @Override
                public void onItemChanged(ReplaceAnimator<?> animator) {
                    super.onItemChanged(animator);
                    final float overlayVisibility = getTotalVisibility();
                    if (titlesContainer != null) {
                        titlesContainer.setTranslationY(overlayVisibility * dp(-11));
                    }
                }
            };
            additionalSubTitleOverlayContainer.setClipChildren(false);
            addView(additionalSubTitleOverlayContainer);
        }
        return additionalSubTitleOverlayContainer;
    }
    public FrameLayout getAdditionalSubTitleOverlayContainer() {
        return additionalSubTitleOverlayContainer;
    }

    private boolean adaptiveBackground, adaptiveBackgroundHideTitle;
    // on tablets background stays in its top (gray) state regardless of scroll
    private boolean adaptiveBackgroundStatic;
    /**
     * Solegram: how frosted a blurred header is now: with an adaptive background it turns frosted as the list slides
     * under it (Telegram up to 13.4.1 passed this to its blur drawer; 13.4.6 dropped the argument).
     */
    public float solegramFrostedAmount() {
        // (the selection bar is always fully frosted, as before)
        return adaptiveBackground && !isActionModeShowed() ? 1.0f - adaptive_backgroundFactor() : 1f;
    }

    private float adaptive_backgroundFactor() {
        return adaptiveBackgroundStatic ? 1.0f : onTopAnimated;
    }
    private int adaptive_topColorKey;
    private int adaptive_lowerColorKey;
    private boolean onTop = true;
    private float onTopAnimated = 1.0f;
    private ValueAnimator adaptive_animator;
    public void setAdaptiveBackground(RecyclerView list) {
        setAdaptiveBackground(list, false, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault);
    }
    public void setAdaptiveBackground(RecyclerView list, boolean hideTitle) {
        setAdaptiveBackground(list, hideTitle, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault);
    }
    private void setAdaptiveBackground(RecyclerView list, boolean hideTitle, final int topColorKey, final int lowerColorKey) {
        this.adaptive_topColorKey = topColorKey;
        this.adaptive_lowerColorKey = lowerColorKey;
        this.adaptiveBackgroundStatic = AndroidUtilities.isTablet();
        final Runnable checkScroll = () -> {
            final boolean onTop = !list.canScrollVertically(-1);
            if (ActionBar.this.onTop == onTop) return;
            if (adaptive_animator != null)
                adaptive_animator.cancel();
            adaptive_animator = ValueAnimator.ofFloat(onTopAnimated, (ActionBar.this.onTop = onTop) ? 1.0f : 0.0f);
            adaptive_animator.addUpdateListener(anm -> {
                onTopAnimated = (float) anm.getAnimatedValue();
                adaptive_updateColor();
            });
            adaptive_animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    onTopAnimated = onTop ? 1.0f : 0.0f;
                    adaptive_updateColor();
                }
            });
            adaptive_animator.setDuration(320);
            adaptive_animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            adaptive_animator.start();
        };
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                checkScroll.run();
            }
        });
        this.adaptiveBackgroundHideTitle = hideTitle;
        if (this.adaptiveBackground) {
            checkScroll.run();
        } else {
            this.adaptiveBackground = true;
            this.onTopAnimated = (this.onTop = !list.canScrollVertically(-1)) ? 1 : 0;
            adaptive_updateColor();
        }
    }

    public void setAdaptiveBackground(SectionsScrollView list) {
        setAdaptiveBackground(list, Theme.key_windowBackgroundGray, Theme.key_actionBarDefault);
    }
    private void setAdaptiveBackground(SectionsScrollView list, final int topColorKey, final int lowerColorKey) {
        this.adaptive_topColorKey = topColorKey;
        this.adaptive_lowerColorKey = lowerColorKey;
        this.adaptiveBackgroundStatic = AndroidUtilities.isTablet();
        adaptive_updateColor();
        final Runnable checkScroll = () -> {
            final boolean onTop = !list.canScrollVertically(-1);
            if (ActionBar.this.onTop == onTop) return;
            if (adaptive_animator != null)
                adaptive_animator.cancel();
            adaptive_animator = ValueAnimator.ofFloat(onTopAnimated, (ActionBar.this.onTop = onTop) ? 1.0f : 0.0f);
            adaptive_animator.addUpdateListener(anm -> {
                onTopAnimated = (float) anm.getAnimatedValue();
                adaptive_updateColor();
            });
            adaptive_animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    onTopAnimated = onTop ? 1.0f : 0.0f;
                    adaptive_updateColor();
                }
            });
            adaptive_animator.setDuration(320);
            adaptive_animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            adaptive_animator.start();
        };
        list.onScroll(checkScroll);
        if (this.adaptiveBackground) {
            checkScroll.run();
        } else {
            this.adaptiveBackground = true;
            this.onTopAnimated = (this.onTop = !list.canScrollVertically(-1)) ? 1 : 0;
            adaptive_updateColor();
        }
    }
    private void adaptive_updateColor() {
        if (!adaptiveBackground) return;
        if (adaptiveBackgroundHideTitle) {
            if (titlesContainer != null) {
                titlesContainer.setAlpha(1.0f - onTopAnimated);
            } else if (titleTextView[0] != null) {
                titleTextView[0].setAlpha(1.0f - onTopAnimated);
            }
        }

        final float factor = adaptive_backgroundFactor();
        int lowerColor = adaptive_lowerColorKey == -1 ? 0 : Theme.getColor(adaptive_lowerColorKey, resourcesProvider);
        int topColor = adaptive_topColorKey == -1 ? 0 : Theme.getColor(adaptive_topColorKey, resourcesProvider);

        if (topColor == 0) {
            topColor = ColorUtils.setAlphaComponent(lowerColor, 0);
        }
        if (lowerColor == 0) {
            lowerColor = ColorUtils.setAlphaComponent(topColor, 0);
        }

        setBackgroundColor(ColorUtils.blendARGB(lowerColor, topColor, factor));
        setShadowAlpha((int) ((1.0f - factor) * 0xFF));
        if (blurredBackground) {
            invalidate();
        }
    }
}
