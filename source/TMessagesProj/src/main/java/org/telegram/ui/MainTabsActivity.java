package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.Premium.LimitReachedBottomSheet.TYPE_ACCOUNTS;

import org.telegram.messenger.FileLog;
import android.animation.Animator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ShapeDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.math.MathUtils;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.EdgeToEdgeSupportMode;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FolderDrawable;
import org.telegram.ui.Components.HintsController;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.BlurredBackgroundWithFadeDrawable;
import org.telegram.ui.Components.blur3.RenderNodeWithHash;
import org.telegram.ui.Components.blur3.capture.IBlur3Hash;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.GlassEngine;
import org.telegram.utils.glass.GlassSettings;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.ui.Components.glass.GlassTabView;
import org.telegram.ui.Stories.recorder.HintView2;
import org.telegram.ui.Wallet.WalletActivity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

public class MainTabsActivity extends ViewPagerActivity implements NotificationCenter.NotificationCenterDelegate, FactorAnimator.Target {

    public static final int TABS_COUNT = 4;
    private static final int POSITION_CHATS = 0;
    // Solegram: the pages of the bar, left to right (com.solegram.messenger.SolegramTabs), fixed for the life of the screen
    private final java.util.List<String> sgPages = com.solegram.messenger.SolegramTabs.pages();
    private final int POSITION_CALLS_OR_SETTINGS = sgPages.indexOf(com.solegram.messenger.SolegramTabs.CALLS_OR_SETTINGS);
    private final int POSITION_PROFILE = sgPages.indexOf(com.solegram.messenger.SolegramTabs.PROFILE);
    /** Per tab view: what it is and the page it opens (Telegram's Calls and Settings share one page). */
    private String[] sgTabKinds;
    private int[] sgTabPositions;

    private int indexToPosition(int index) {
        return sgTabPositions[index];
    }

    /** The tab view of a kind, or null when the bar has none. */
    private GlassTabView tabOf(String kind) {
        if (tabs == null || sgTabKinds == null) {
            return null;
        }
        for (int i = 0; i < tabs.length; i++) {
            if (kind.equals(sgTabKinds[i])) {
                return tabs[i];
            }
        }
        return null;
    }

    private static final int ANIMATOR_ID_TABS_VISIBLE = 0;
    private final BoolAnimator animatorTabsVisible = new BoolAnimator(ANIMATOR_ID_TABS_VISIBLE,
        this, CubicBezierInterpolator.EASE_OUT_QUINT, 380, true);


    private IUpdateLayout updateLayout;
    private boolean dropCallsFragmentAfterPageScroll;

    private UpdateLayoutWrapper updateLayoutWrapper;
    private FrameLayout tabsViewWrapper;
    private MainTabsLayout tabsView;
    private BlurredBackgroundDrawable tabsViewBackground;
    private View fadeView;

    public MainTabsActivity() {
        super();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            iBlur3SourceTabGlass = createTabSource(false);
            iBlur3SourceTabFrosted = createTabSource(true);
        } else {
            iBlur3SourceTabGlass = null;
            iBlur3SourceTabFrosted = null;
        }

        iBlur3SourceColor = new GlassSourceColor();

        Bulletin.Delegate delegate = new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                return navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_MARGIN + DialogsActivity.MAIN_TABS_LIFT);
            }
        };

        Bulletin.addDelegate(this, delegate);
        Bulletin.addDelegate(contentView, delegate);
    }

    /** The pages under the tabs: an intermediate node over one or two of them, their glass or their frosted glass. */
    @RequiresApi(api = Build.VERSION_CODES.S)
    private GlassSourceRenderNode createTabSource(boolean frosted) {
        final GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        source.setupRenderer(new RenderNodeWithHash.Renderer() {
            @Override
            public void renderNodeCalculateHash(IBlur3Hash hash) {
                hash.add(getThemedColor(Theme.key_windowBackgroundWhite));
                hash.add(SharedConfig.chatBlurEnabled());

                for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
                    final FragmentState state = fragmentsArr.valueAt(a);
                    final BaseFragment fragment = state.fragment;
                    if (fragment.fragmentView == null) {
                        continue;
                    }
                    if (!ViewPositionWatcher.computeRectInParent(fragment.fragmentView, contentView, fragmentPosition)) {
                        continue;
                    }
                    if (fragmentPosition.right <= 0 || fragmentPosition.left >= fragmentView.getMeasuredWidth()) {
                        continue;
                    }

                    if (fragment instanceof TabFragmentDelegate) {
                        TabFragmentDelegate delegate = (TabFragmentDelegate) fragment;
                        final GlassSourceRenderNode pageSource = frosted ? delegate.getFrostedGlassSource() : delegate.getGlassSource();
                        if (pageSource != null) {
                            hash.addF(fragmentPosition.left);
                            hash.addF(fragmentPosition.top);
                            hash.add(fragment.getClassGuid());
                        }
                    }
                }
            }

            @Override
            public void renderNodeUpdateDisplayList(Canvas canvas) {
                final int width = fragmentView.getMeasuredWidth();
                final int height = fragmentView.getMeasuredHeight();

                canvas.drawColor(getThemedColor(Theme.key_windowBackgroundWhite));

                for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
                    final FragmentState state = fragmentsArr.valueAt(a);
                    final BaseFragment fragment = state.fragment;
                    if (fragment.fragmentView == null) {
                        continue;
                    }
                    if (!ViewPositionWatcher.computeRectInParent(fragment.fragmentView, contentView, fragmentPosition)) {
                        continue;
                    }
                    if (fragmentPosition.right <= 0 || fragmentPosition.left >= fragmentView.getMeasuredWidth()) {
                        continue;
                    }

                    if (fragment instanceof TabFragmentDelegate) {
                        TabFragmentDelegate delegate = (TabFragmentDelegate) fragment;
                        final GlassSourceRenderNode pageSource = frosted ? delegate.getFrostedGlassSource() : delegate.getGlassSource();
                        if (pageSource != null) {
                            canvas.save();
                            canvas.translate(fragmentPosition.left, fragmentPosition.top);
                            pageSource.draw(canvas, 0, 0, width, height);
                            canvas.restore();
                        }
                    }
                }
            }
        });
        return source;
    }

    @Override
    protected FrameLayout createContentView(Context context) {
        return new FrameLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                // Solegram: the tabs' room beside the liquid «+» depends on the width
                solegramApplyTabsRoom(MeasureSpec.getSize(widthMeasureSpec));
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                checkUi_tabsPosition();
                checkUi_fadeView();
                if (createChain != null) {
                    createChain.onHostLayout();
                }
                blur3_updateFragmentsGlass();
            }

            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                final int color = getEstBackgroundColor();
                if (insetLeft != 0) {
                    canvas.drawRect(0, 0, insetLeft, getHeight(), Theme.fillingPaint(color));
                }
                if (insetRight != 0) {
                    canvas.drawRect(getWidth() - insetRight, 0, getWidth(), getHeight(), Theme.fillingPaint(color));
                }

                super.dispatchDraw(canvas);
                blur3_invalidateBlur();
                blur3_updateFadeColors();
            }
        };
    }

    private int getEstBackgroundColor() {
        return ColorUtils.blendARGB(
                getThemedColor(Theme.key_windowBackgroundGray),
                getThemedColor(Theme.key_windowBackgroundWhite),
                viewPager != null ? viewPager.getPositionVisibility(0) : 1);
    }

    private boolean tabletLayout;
    public void updateLayout() {
//        if (tabletLayout == AndroidUtilities.isTablet()) return;
//        tabletLayout = AndroidUtilities.isTablet();
//
//        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
//        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
//        int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
//        if (tabletLayout) {
//            bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
//        }
//        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL);
//        if (tabletLayout) {
//            lp.leftMargin = dp(6);
//            lp.rightMargin = dp(6);
//            lp.topMargin = dp(6);
//        }
//        lp.bottomMargin = bottomMargin;
//
//        viewPager.setLayoutParams(lp);
//        viewPager.setTabletLayout(tabletLayout);
//        checkUi_fadeView();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateLayout();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewPager != null) {
            viewPager.solegramSettle(); // a tab transition cut short while the screen was away
        }
        solegramCheckLiquid();
        blur3_updateColors();
        checkContactsTabBadge();
        checkUnreadCount(true);

        showAccountChangeHint();
    }


    private void checkContactsTabBadge() {
        final GlassTabView contactsTab = tabOf(com.solegram.messenger.SolegramTabs.CONTACTS);
        if (tabsView != null && contactsTab != null) {
            final boolean hasPermission = Build.VERSION.SDK_INT >= 23 && ContactsController.hasContactsPermission();
            if (hasPermission) {
                MessagesController.getGlobalNotificationsSettings().edit().putBoolean("askAboutContacts2", true).apply();
            }
            if (Build.VERSION.SDK_INT >= 23 && UserConfig.getInstance(currentAccount).syncContacts && !hasPermission && MessagesController.getGlobalNotificationsSettings().getBoolean("askAboutContacts2", true)) {
                contactsTab.setCounter("!", true, true);
            } else {
                contactsTab.setCounter(null, true, true);
            }
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (accountSwitchHint != null) {
            accountSwitchHint.hide();
        }
        if (createChain != null) {
            createChain.close();
        }
    }

    @Override
    public void onBecomeFullyHidden() {
        super.onBecomeFullyHidden();
        if (createChain != null) {
            createChain.finishAnimations();
        }
    }

    @Override
    public View createView(Context context) {
        super.createView(context);
        tabletLayout = false;

        tabsView = new MainTabsLayout(context, resourceProvider);
        tabsView.sgNewYearDecor = true;
        tabsView.setClipChildren(false);
        tabsView.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4));
        // Solegram: a narrower capsule (iOS-like) instead of one that spans the screen
        tabsView.setMaxWidth(dp(308 + (DialogsActivity.MAIN_TABS_MARGIN + 4) * 2));
        tabsView.setMinTabsWidth(dp(288));

        // Solegram: the bar's tabs as laid out (com.solegram.messenger.SolegramTabs); Telegram's Calls/Settings slot has both, one shown
        final java.util.ArrayList<GlassTabView> tabViews = new java.util.ArrayList<>();
        final java.util.ArrayList<String> kinds = new java.util.ArrayList<>();
        final java.util.ArrayList<Integer> positions = new java.util.ArrayList<>();
        for (int position = 0; position < sgPages.size(); position++) {
            final String kind = sgPages.get(position);
            if (com.solegram.messenger.SolegramTabs.CALLS_OR_SETTINGS.equals(kind)) {
                tabViews.add(createSolegramTab(context, com.solegram.messenger.SolegramTabs.SETTINGS));
                kinds.add(com.solegram.messenger.SolegramTabs.SETTINGS);
                positions.add(position);
                tabViews.add(createSolegramTab(context, com.solegram.messenger.SolegramTabs.CALLS));
                kinds.add(com.solegram.messenger.SolegramTabs.CALLS);
                positions.add(position);
            } else {
                tabViews.add(createSolegramTab(context, kind));
                kinds.add(kind);
                positions.add(position);
            }
        }
        tabs = tabViews.toArray(new GlassTabView[0]);
        sgTabKinds = kinds.toArray(new String[0]);
        sgTabPositions = new int[positions.size()];
        for (int i = 0; i < sgTabPositions.length; i++) {
            sgTabPositions[i] = positions.get(i);
        }

        for (int index = 0; index < tabs.length; index++) {
            final GlassTabView view = tabs[index];
            if (!com.solegram.messenger.SolegramTabs.SETTINGS.equals(sgTabKinds[index])) {
                tabsView.addTabToIgnoreClick(view);
            }

            final int position = indexToPosition(index);
            tabs[index].setOnClickListener(v -> {
                if (viewPager.isManualScrolling() || viewPager.isTouch() || viewPager.checkTabsAnimationInProgress()) {
                    // Solegram: never ignore a tab: whatever is left of a drag or a transition is finished now
                    viewPager.solegramForceIdle();
                }

                viewPager.solegramSettle(); // a transition left unfinished is finished before the next one
                if (viewPager.getCurrentPosition() != position) {
                    com.solegram.messenger.SolegramHaptics.event(com.solegram.messenger.SolegramHaptics.EVENT_TAB);
                }
                if (viewPager.getCurrentPosition() == position) {
                    final BaseFragment fragment = getCurrentVisibleFragment();
                    if (fragment instanceof MainTabsActivity.TabFragmentDelegate) {
                        ((MainTabsActivity.TabFragmentDelegate) fragment).onParentScrollToTop();
                    }
                    return;
                }

                selectTab(position, true);
                viewPager.solegramGoTo(position);
            });

            tabs[index].setIconOnly(DialogsActivity.MAIN_TABS_COMPACT); // Solegram: no labels on the small bar
            tabsView.addView(tabs[index]);
            tabsView.setViewVisible(view, true, false);
        }
        checkUi_callTabVisible(getUserConfig().showCallsTab, false);
        // Solegram: Telegram's layout with the options to hide a tab (an own layout simply leaves it out)
        if (!com.solegram.messenger.SolegramTabs.isCustom()) {
            if (com.solegram.messenger.SolegramConfig.hideContactsTab) {
                final GlassTabView second = tabs.length > 1 ? tabs[1] : null;
                if (second != null) {
                    tabsView.setViewVisible(second, false, false);
                }
            }
            if (com.solegram.messenger.SolegramConfig.hideProfileTab && tabOf(com.solegram.messenger.SolegramTabs.PROFILE) != null) {
                tabsView.setViewVisible(tabOf(com.solegram.messenger.SolegramTabs.PROFILE), false, false);
            }
        }

        selectTab(viewPager.getCurrentPosition(), false);

        iBlur3SourceColor.setColor(getThemedColor(Theme.key_windowBackgroundWhite));

        final ViewPositionWatcher viewPositionWatcher = new ViewPositionWatcher(contentView);

        BlurredBackgroundDrawableViewFactory iBlur3FactoryGlass = new BlurredBackgroundDrawableViewFactory(
            iBlur3SourceTabGlass != null ? iBlur3SourceTabGlass : iBlur3SourceColor,
            iBlur3SourceTabFrosted != null ? iBlur3SourceTabFrosted : iBlur3SourceColor,
            iBlur3SourceColor);
        iBlur3FactoryGlass.setSourceRootView(viewPositionWatcher, contentView);
        iBlur3FactoryGlass.setLiquidGlassEffectAllowed(true);

        tabsViewBackground = iBlur3FactoryGlass.create(tabsView, BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
        tabsViewBackground.setRadius(dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f));
        tabsViewBackground.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f));
        tabsView.setBackground(tabsViewBackground);

        BlurredBackgroundDrawableViewFactory iBlur3FactoryFade = new BlurredBackgroundDrawableViewFactory(iBlur3SourceColor);
        iBlur3FactoryFade.setSourceRootView(viewPositionWatcher, contentView);

        // Solegram: nothing above the tab bar - no blur and no fade at the bottom of the screen (only under the header)
        fadeView = new View(context) {
            @Override
            public void draw(Canvas canvas) {
            }
        };
        BlurredBackgroundWithFadeDrawable fadeDrawable = new BlurredBackgroundWithFadeDrawable(iBlur3FactoryFade.create(fadeView, null));
        fadeDrawable.setFadeHeight(dp(60), true);
        fadeView.setBackground(fadeDrawable);

        contentView.addView(fadeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.BOTTOM));

        tabsViewWrapper = new FrameLayout(context);
        tabsViewWrapper.setOnClickListener(v -> {});
        tabsViewWrapper.addView(tabsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, DialogsActivity.MAIN_TABS_BAR_HEIGHT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, 0, 0, DialogsActivity.MAIN_TABS_LIFT));
        tabsViewWrapper.setClipToPadding(false);
        if (DialogsActivity.MAIN_TABS_SCALE != 1f) {
            tabsView.sgSetScale(DialogsActivity.MAIN_TABS_SCALE);
            // the part of a bigger bar above its laid-out top still takes touches
            tabsViewWrapper.setPadding(0, dp(DialogsActivity.MAIN_TABS_EXTRA), 0, 0);
        }
        // Solegram: the glass lens of the selection may reach a little past the tabs' bounds
        tabsViewWrapper.setClipChildren(false);
        // Solegram: the lens shows the screen behind the bar where it reaches past the bar's glass
        // (the pages themselves: the glass source keeps only the strip right under the bar's glass)
        tabsView.solegramLensBackdrop = c -> {
            if (viewPager == null || contentView == null || viewPager.getParent() != contentView
                    || !ViewPositionWatcher.computeRectInParent(tabsView, contentView, sgLensRect)) {
                return;
            }
            c.save();
            c.translate(viewPager.getX() - sgLensRect.left, viewPager.getY() - sgLensRect.top);
            try {
                viewPager.draw(c);
            } catch (Throwable e) {
                org.telegram.messenger.FileLog.e(e);
            }
            c.restore();
        };
        if (com.solegram.messenger.SolegramConfig.tabsSearchButton) {
            sgCreateSearchButton(context, iBlur3FactoryGlass);
        }
        contentView.addView(tabsViewWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        // Solegram: the new-chat «+» flows out of the tab bar (liquid glass under the tabs, its content over them)
        createChain = new com.solegram.messenger.ui.SolegramCreateChain(context, new CreateChainDelegate(), resourceProvider, iBlur3SourceTabGlass, iBlur3SourceColor);
        contentView.addView(createChain.glassLayer, contentView.indexOfChild(tabsViewWrapper), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        contentView.addView(createChain.contentLayer, contentView.indexOfChild(tabsViewWrapper) + 1, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        tabsView.solegramOnScaleChanged = createChain::invalidate;
        solegramCheckLiquid();

        contactsPullView = new com.solegram.messenger.ui.PullHintView(context, R.drawable.msg_contacts);
        contentView.addView(contactsPullView, LayoutHelper.createFrame(96, 96, Gravity.LEFT | Gravity.CENTER_VERTICAL));

        updateLayoutWrapper = new UpdateLayoutWrapper(context);
        contentView.addView(updateLayoutWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateLayout = ApplicationLoader.applicationLoaderInstance.takeUpdateLayout(getParentActivity(), updateLayoutWrapper);
        if (updateLayout != null) {
            updateLayout.updateAppUpdateViews(currentAccount, false);
        }

        updateLayout();
        checkUnreadCount(false);
        return contentView;
    }

    // Solegram: a round glass search button beside the tab bar (iOS style), when turned on in the settings

    private FrameLayout sgSearchButton;
    private android.widget.ImageView sgSearchIcon;
    private BlurredBackgroundDrawable sgSearchBackground;
    private final RectF sgLensRect = new RectF();

    private void sgCreateSearchButton(Context context, BlurredBackgroundDrawableViewFactory factory) {
        sgSearchButton = new FrameLayout(context);
        sgSearchBackground = factory.create(sgSearchButton, BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
        sgSearchBackground.setRadius(dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f));
        sgSearchBackground.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f));
        sgSearchButton.setBackground(sgSearchBackground);
        // the press light of Telegram's other buttons, inside the glass circle
        sgSearchButton.setForeground(new android.graphics.drawable.InsetDrawable(
            Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 6, dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f)),
            dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f)));
        sgSearchIcon = new android.widget.ImageView(context);
        sgSearchIcon.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        sgSearchIcon.setImageResource(R.drawable.outline_header_search);
        sgSearchIcon.setColorFilter(new android.graphics.PorterDuffColorFilter(getThemedColor(Theme.key_glass_tabUnselected), android.graphics.PorterDuff.Mode.SRC_IN));
        sgSearchButton.addView(sgSearchIcon, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        sgSearchButton.setContentDescription(LocaleController.getString(R.string.Search));
        sgSearchButton.setOnClickListener(v -> sgOpenSearch());
        com.solegram.messenger.ui.SolegramMotion.pressable(sgSearchButton, com.solegram.messenger.ui.SolegramMotion.PRESS_CARD);
        tabsViewWrapper.addView(sgSearchButton, LayoutHelper.createFrame(DialogsActivity.MAIN_TABS_BAR_HEIGHT, DialogsActivity.MAIN_TABS_BAR_HEIGHT, Gravity.BOTTOM | Gravity.LEFT, 0, 0, 0, DialogsActivity.MAIN_TABS_LIFT));
        // the capsule and the round button side by side, centred together
        final View.OnLayoutChangeListener place = (v, l, t, r, b, ol, ot, or, ob) -> sgPlaceSearchButton();
        tabsView.addOnLayoutChangeListener(place);
        sgSearchButton.addOnLayoutChangeListener(place);
    }

    private void sgPlaceSearchButton() {
        if (sgSearchButton == null || tabsViewWrapper == null || tabsViewWrapper.getWidth() <= 0 || tabsView.getWidth() <= 0) {
            return;
        }
        final int pad = dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f);
        final float gap = dp(8);
        // both are drawn at the bar's size (s) from their bottom centre: place them by their drawn edges
        final float s = DialogsActivity.MAIN_TABS_SCALE;
        if (sgSearchButton.getScaleX() != s) {
            sgSearchButton.setPivotX(sgSearchButton.getWidth() / 2f);
            sgSearchButton.setPivotY(sgSearchButton.getHeight());
            sgSearchButton.setScaleX(s);
            sgSearchButton.setScaleY(s);
        }
        final float tw = tabsView.getWidth(), cw = sgSearchButton.getWidth();
        final float capsule = (tw - pad * 2) * s, circle = (cw - pad * 2) * s;
        final float left = (tabsViewWrapper.getWidth() - (capsule + gap + circle)) / 2f;
        final boolean rtl = LocaleController.isRTL;
        final float capsuleLeft = rtl ? left + circle + gap : left;
        final float circleLeft = rtl ? left : left + capsule + gap;
        tabsView.setTranslationX(capsuleLeft - (tabsView.getLeft() + tw / 2f - s * (tw / 2f - pad)));
        sgSearchButton.setTranslationX(circleLeft - (sgSearchButton.getLeft() + cw / 2f - s * (cw / 2f - pad)));
    }

    private void sgOpenSearch() {
        if (viewPager == null || dialogsActivity == null) {
            return;
        }
        if (viewPager.getCurrentPosition() != POSITION_CHATS) {
            selectTab(POSITION_CHATS, true);
            viewPager.solegramGoTo(POSITION_CHATS);
            AndroidUtilities.runOnUIThread(() -> {
                if (dialogsActivity != null) {
                    dialogsActivity.solegramOpenSearch();
                }
            }, 320);
        } else {
            dialogsActivity.solegramOpenSearch();
        }
    }

    /** Solegram: one tab of the bar, with its long press. */
    private GlassTabView createSolegramTab(Context context, String kind) {
        final GlassTabView tab;
        switch (kind) {
            case com.solegram.messenger.SolegramTabs.CHATS:
                tab = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CHATS, R.string.MainTabsChats);
                tab.setOnLongClickListener(this::openFoldersSelector);
                break;
            case com.solegram.messenger.SolegramTabs.FEED:
                tab = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.FEED, R.string.SG_Feed);
                tab.setOnLongClickListener(v -> {
                    com.solegram.messenger.ui.FeedActivity.openContacts(this);
                    return true;
                });
                break;
            case com.solegram.messenger.SolegramTabs.CONTACTS:
                tab = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CONTACTS, R.string.MainTabsContacts);
                tab.setOnLongClickListener(this::openContactsSelector);
                break;
            case com.solegram.messenger.SolegramTabs.MUSIC:
                tab = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.SG_MUSIC, R.string.SG_PlayerMusic);
                break;
            case com.solegram.messenger.SolegramTabs.CALLS:
                tab = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CALLS, R.string.MainTabsCalls);
                tab.setOnLongClickListener(this::openCallsSelector);
                break;
            case com.solegram.messenger.SolegramTabs.SETTINGS:
                tab = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.SETTINGS, R.string.Settings);
                break;
            default:
                tab = GlassTabView.createAvatar(context, resourceProvider, currentAccount, R.string.MainTabsProfile);
                tab.setOnLongClickListener(this::openAccountSelector);
        }
        return tab;
    }

    private void checkUnreadCount(boolean animated) {
        if (tabsView == null) {
            return;
        }

        final int unreadCount = MessagesStorage.getInstance(currentAccount).getMainUnreadCount();
        if (unreadCount > 0) {
            final String unreadCountFmt = LocaleController.formatNumber(unreadCount, ',');
            tabs[0].setCounter(unreadCountFmt, false, animated);
        } else {
            tabs[0].setCounter(null, false, animated);
        }
        final GlassTabView feedTabView = tabOf(com.solegram.messenger.SolegramTabs.FEED);
        if (feedTabView != null) {
            // Solegram: how many channels posted since the Feed was last opened
            final int fresh = com.solegram.messenger.FeedController.getInstance(currentAccount).countFreshChannels();
            feedTabView.setCounter(fresh > 0 ? (fresh > 99 ? "99+" : String.valueOf(fresh)) : null, false, animated);
        }
    }

    public boolean openContactsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(R.drawable.msg_contact_add, getString(R.string.NewContact), () -> {
            new NewContactBottomSheet(this, getContext()).show();
        });
        o.add(R.drawable.msg_calls, getString(R.string.VoipChatRecentCalls), () -> {
            Bundle args = new Bundle();
            args.putBoolean("needFinishFragment", false);
            presentFragment(new CallLogActivity(args));
        });
        // Solegram: no blur or dim behind the menu: its liquid glass refracts the screen itself
        o.setBlur(false);
        o.setDimAlpha(0);
        o.translate(0, -dp(4));
        o.setGravity(Gravity.LEFT);
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    public boolean openCallsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(R.drawable.menu_call_create, getString(R.string.GroupCallCreate2), () -> CallLogActivity.openCreateCall(this));
        if (getUserConfig().showCallsTab) {
            o.add(R.drawable.msg_archive_hide, getString(R.string.HideCallTab), () -> {
                getUserConfig().setShowCallsTab(false);
                checkUi_callTabVisible(false, true);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.callTabsVisibleToggled);
            });
        } else {
            o.add(R.drawable.menu_add_tab_24, getString(R.string.GroupCallShowInMainTabs), () -> {
                getUserConfig().setShowCallsTab(true);
                checkUi_callTabVisible(true, true);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.callTabsVisibleToggled);
            });
        }
        // Solegram: no blur or dim behind the menu: its liquid glass refracts the screen itself
        o.setBlur(false);
        o.setDimAlpha(0);
        o.translate(0, -dp(4));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    private Integer pendingFolderId;

    private boolean openFoldersSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (filters == null || filters.size() <= 1) return false;

        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        for (int i = 0; i < filters.size(); i++) {
            final MessagesController.DialogFilter folder = filters.get(i);
            final ActionBarMenuSubItem folderItem = new ActionBarMenuSubItem(getParentActivity(), 2, false, false, getResourceProvider());
            folderItem.setPadding(dp(18), 0, dp(18), 0);
            CharSequence title = folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name;
            title = Emoji.replaceEmoji(title, folderItem.getTextView().getPaint().getFontMetricsInt(), false);
            if (!folder.isDefault()) {
                title = MessageObject.replaceAnimatedEmoji(title, folder.entities, folderItem.getTextView().getPaint().getFontMetricsInt());
            }
            final int unreadCount = folder.isDefault()
                    ? MessagesStorage.getInstance(currentAccount).getMainUnreadCount()
                    : folder.unreadCount;
            if (unreadCount > 0) {
                final SpannableStringBuilder titleWithCounter = new SpannableStringBuilder(title);
                final int counterStart = titleWithCounter.length();
                titleWithCounter.append(String.valueOf(unreadCount));
                titleWithCounter.setSpan(
                        new FolderCounterSpan(unreadCount, hasUnmutedUnreadDialogs(folder)),
                        counterStart,
                        titleWithCounter.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                title = titleWithCounter;
                folderItem.setContentDescription(
                        TextUtils.concat(
                                folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name,
                                "\n",
                                LocaleController.formatPluralString("AccDescrUnreadCount", unreadCount)
                        )
                );
            }
            folderItem.setEmojiCacheType(folder.title_noanimate ? AnimatedEmojiDrawable.CACHE_TYPE_NOANIMATE_FOLDER : AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES);
            final int color = getMessagesController().folderTags ? folder.color : -1;
            folderItem.setTextAndIcon(title, 0, new FolderDrawable(getContext(), R.drawable.msg_folders, color));
            folderItem.getTextView().setEmojiColor(getThemedColor(Theme.key_featuredStickers_addButton));
            folderItem.setMinimumWidth(160);
            folderItem.setOnClickListener(e -> {
                o.dismiss();
                openFolder(folder.id);
            });
            o.addView(folderItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
//        o.setBlur(true); (Telegram's)
        o.setDimAlpha(0); // Solegram: as the other tab menus, the screen stays as it is under the glass
        o.translate(-dp(8), -dp(4));
        o.setMaxHeight(dp(400));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.setGravity(Gravity.LEFT);
        o.show();

        return true;
    }

    private boolean hasUnmutedUnreadDialogs(MessagesController.DialogFilter folder) {
        final MessagesController messagesController = getMessagesController();
        final ArrayList<TLGen_Dialog> dialogs = folder.isDefault()
                ? messagesController.getDialogs(0)
                : messagesController.getAllDialogs();
        for (int i = 0; i < dialogs.size(); i++) {
            final TLGen_Dialog dialog = dialogs.get(i);
            if (!folder.isDefault()) {
                long dialogId = dialog.id;
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    final TLRPC.EncryptedChat encryptedChat = messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
                    if (encryptedChat != null) {
                        dialogId = encryptedChat.user_id;
                    }
                }
                if (!folder.includesDialog(getAccountInstance(), dialogId, dialog)) {
                    continue;
                }
            }
            if ((messagesController.getDialogUnreadCount(dialog) > 0 || dialog.unread_mark)
                    && !messagesController.isDialogMuted(dialog.id, 0)) {
                return true;
            }
        }
        return false;
    }

    private class FolderCounterSpan extends ReplacementSpan {

        private static final float HEIGHT_DP = 17.333f;
        private final String count;
        private final boolean hasUnmutedUnreadDialogs;
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float counterWidth;

        FolderCounterSpan(int count, boolean hasUnmutedUnreadDialogs) {
            this.count = String.valueOf(count);
            this.hasUnmutedUnreadDialogs = hasUnmutedUnreadDialogs;
            textPaint.setTextSize(AndroidUtilities.dpf2(11));
            textPaint.setTypeface(AndroidUtilities.bold());
            counterWidth = Math.max(dp(HEIGHT_DP - 10), textPaint.measureText(this.count)) + dp(10);
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
            return (int) Math.ceil(dp(5) + counterWidth);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {
            final float left = x + dp(5);
            final float centerY = (top + bottom) / 2f + dp(1);
            final float halfHeight = dp(HEIGHT_DP) / 2f;
            backgroundPaint.setColor(getThemedColor(
                hasUnmutedUnreadDialogs ?
                    Theme.key_featuredStickers_addButton :
                    Theme.key_chats_tabUnreadUnactiveBackground
            ));
            textPaint.setColor(getThemedColor(Theme.key_actionBarDefault));
            AndroidUtilities.rectTmp.set(left, centerY - halfHeight, left + counterWidth, centerY + halfHeight);
            canvas.drawRoundRect(AndroidUtilities.rectTmp, halfHeight, halfHeight, backgroundPaint);
            final Paint.FontMetrics fontMetrics = textPaint.getFontMetrics();
            final float baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f;
            canvas.drawText(count, left + (counterWidth - textPaint.measureText(count)) / 2f, baseline, textPaint);
        }
    }

    /** Solegram Studio: goes to a page by its SolegramTabs name; false when that page isn't in the bar. */
    public boolean solegramOpenPage(String name) {
        final int position = sgPages.indexOf(name);
        if (position < 0 || viewPager == null) {
            return false;
        }
        viewPager.solegramSettle();
        selectTab(position, true);
        viewPager.solegramGoTo(position);
        return true;
    }

    /** Solegram Studio: the chats tab, showing a folder (its filter id; 0 = all chats). */
    public void solegramShowChatsFolder(int folderId) {
        openFolder(folderId);
    }

    private void openFolder(int folderId) {
        if (viewPager.getCurrentPosition() == POSITION_CHATS && dialogsActivity != null) {
            dialogsActivity.scrollToFolder(folderId);
        } else {
            if (dialogsActivity == null) {
                prepareDialogsActivity(null);
            }
            pendingFolderId = folderId;
            selectTab(POSITION_CHATS, true);
            viewPager.solegramGoTo(POSITION_CHATS);
        }
    }

    public boolean openAccountSelector(View button) {
        final ArrayList<Integer> accountNumbers = new ArrayList<>();

        accountNumbers.clear();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                accountNumbers.add(a);
            }
        }
        Collections.sort(accountNumbers, (o1, o2) -> {
            long l1 = UserConfig.getInstance(o1).loginTime;
            long l2 = UserConfig.getInstance(o2).loginTime;
            if (l1 > l2) {
                return 1;
            } else if (l1 < l2) {
                return -1;
            }
            return 0;
        });

        ItemOptions o = ItemOptions.makeOptions(this, button);
        if (UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT) {
            o.add(R.drawable.msg_addbot, getString(R.string.AddAccount), () -> {
                // Solegram: up to MAX_ACCOUNT_COUNT (16) accounts for free, no Premium limit sheet
                final int availableAccount = UserConfig.getFreeAccountSlot();
                if (availableAccount >= 0) {
                    presentFragment(new LoginActivity(availableAccount));
                }
            });
        }

        if (BuildConfig.DEBUG_PRIVATE_VERSION) {
            o.add(R.drawable.menu_download_round, "Dump Canvas", () -> AndroidUtilities.runOnUIThread(this::dumpCanvas, 1000));
        }

        if (accountNumbers.size() > 0) {
            // Solegram: no grey gap band between "Add account" and the accounts
            for (int acc : accountNumbers) {
                final int account = acc;
                final View btn = accountView(acc, currentAccount == acc);
                btn.setOnClickListener(v -> {
                    if (currentAccount == account) return;
                    o.dismiss();
                    if (LaunchActivity.instance != null) {
                        LaunchActivity.instance.switchToAccount(account, true);
                    }
                });
                o.addView(btn, LayoutHelper.createLinear(230, 48));
            }
        }

        // Solegram: no blur or dim behind the menu: its liquid glass refracts the screen itself
        o.setBlur(false);
        o.setDimAlpha(0);
        o.translate(0, -dp(4));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.setMaxHeight(dp(400)); // Solegram: up to 16 accounts, scroll instead of covering the screen (like the folders menu)
        o.show();

        HintsController.Hint.AccountSwitchHint.doNotShowAgain();

        return true;
    }

    public LinearLayout accountView(int account, boolean selected) {
        final LinearLayout btn = new LinearLayout(getContext());
        btn.setOrientation(LinearLayout.HORIZONTAL);
        ThemeBind.selectorBackground(btn, Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 0, 0), null, ThemeBind.of(Theme.key_listSelector), getResourceProvider());

        final TLGen_User user = UserConfig.getInstance(account).getCurrentUser();

        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        avatarDrawable.setInfo(user);

        final FrameLayout avatarContainer = new FrameLayout(getContext()) {
            private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path sgFormPath = new android.graphics.Path();
            private final android.graphics.Matrix sgFormMatrix = new android.graphics.Matrix();
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                if (selected) {
                    selectedPaint.setStyle(Paint.Style.STROKE);
                    selectedPaint.setStrokeWidth(dp(1.33f));
                    selectedPaint.setColor(getThemedColor(Theme.key_featuredStickers_addButton));
                    // Solegram: the ring follows the avatar's shape (the avatar corners option), not always a circle
                    final float half = dp(16);
                    final float r = half * com.solegram.messenger.SolegramUi.avatarPercent(com.solegram.messenger.SolegramUi.SHAPE_DEFAULT) / 100f;
                    final float cx = getWidth() / 2.0f, cy = getHeight() / 2.0f;
                    // the own avatar: its own shape (apart from the app's shape for everyone)
                    final int form = com.solegram.messenger.SolegramAvatarShape.forPeer(com.solegram.messenger.SolegramUi.SHAPE_DEFAULT,
                        UserConfig.getInstance(currentAccount).getClientUserId());
                    if (form >= 0) {
                        AndroidUtilities.rectTmp.set(cx - half, cy - half, cx + half, cy + half);
                        com.solegram.messenger.SolegramAvatarShape.fill(form, AndroidUtilities.rectTmp, sgFormMatrix, sgFormPath);
                        canvas.drawPath(sgFormPath, selectedPaint);
                    } else {
                        canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, r, r, selectedPaint);
                    }
                }
                super.dispatchDraw(canvas);
            }
        };
        btn.addView(avatarContainer, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));

        final BackupImageView avatarView = new BackupImageView(getContext());
        if (selected) {
            avatarView.setScaleX(0.833f);
            avatarView.setScaleY(0.833f);
        }
        avatarView.setRoundRadius(dp(16));
        avatarView.getImageReceiver().setCurrentAccount(account);
        avatarView.setForUserOrChat(user, avatarDrawable);
        avatarContainer.addView(avatarView, LayoutHelper.createLinear(32, 32, Gravity.CENTER, 1, 1, 1, 1));

        final TextView textView = new TextView(getContext());
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.textColor(textView, Theme.key_dialogTextBlack, getResourceProvider());
        textView.setText(UserObject.getUserName(user));
        textView.setMaxLines(2);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        btn.addView(textView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 13, 0, 14, 0));

        return btn;
    }

    @Override
    protected void onViewPagerScrollEnd() {
        if (tabsView != null) {
            selectTab(viewPager.getCurrentPosition(), true);
            setGestureSelectedOverride(0, false);
        }
        blur3_invalidateBlur();

        if (viewPager != null) {
            final int currentPosition = viewPager.getCurrentPosition();
            if (POSITION_CALLS_OR_SETTINGS >= 0 && currentPosition != POSITION_CALLS_OR_SETTINGS && dropCallsFragmentAfterPageScroll) {
                dropFragmentAtPosition(POSITION_CALLS_OR_SETTINGS);
                dropCallsFragmentAfterPageScroll = false;
            }
            if (POSITION_PROFILE >= 0 && currentPosition != POSITION_PROFILE) {
                dropFragmentAtPosition(POSITION_PROFILE);
            }
            if (pendingFolderId != null && currentPosition == POSITION_CHATS && dialogsActivity != null) {
                dialogsActivity.scrollToFolder(pendingFolderId);
                pendingFolderId = null;
            }
        }
        solegramUpdatePlus();
    }

    /* Solegram: contacts open with a swipe right on the first chat folder */

    private com.solegram.messenger.ui.PullHintView contactsPullView;
    private float contactsPull;

    @Override
    protected boolean onViewPagerBackProgress(float progress) {
        if (!com.solegram.messenger.SolegramConfig.contactsSwipe || viewPager.getCurrentPosition() != POSITION_CHATS
                || dialogsActivity == null || !dialogsActivity.solegramCanPullContacts()) {
            return false;
        }
        final boolean wasArmed = contactsPull >= com.solegram.messenger.ui.PullHintView.COMMIT;
        contactsPull = progress;
        if (!wasArmed && progress >= com.solegram.messenger.ui.PullHintView.COMMIT && viewPager.isTouch()) {
            try {
                contactsPullView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            } catch (Exception ignore) {
            }
        }
        if (contactsPullView != null) {
            contactsPullView.setProgress(progress);
        }
        return true;
    }

    @Override
    protected void onViewPagerBack() {
        final boolean open = contactsPull >= 0.99f;
        contactsPull = 0;
        if (contactsPullView != null) {
            contactsPullView.setProgress(0);
        }
        if (open) {
            com.solegram.messenger.ui.FeedActivity.openContacts(this);
        }
    }

    @Override
    protected void onViewPagerTabAnimationUpdate(boolean manual) {
        final boolean isDragByGesture = !manual;

        if (contactsPull != 0 && viewPager.getNextPosition() != -1) {
            // the drag turned towards the next tab
            contactsPull = 0;
            if (contactsPullView != null) {
                contactsPullView.setProgress(0);
            }
        }

        if (tabsView != null) {
            final float position = viewPager.getPositionAnimated();
            setGestureSelectedOverride(position, isDragByGesture);
            if (isDragByGesture) {
                selectTab(Math.round(position), true);
            }
        }

        checkUi_fadeView();
        blur3_invalidateBlur();
        contentView.invalidate();
        solegramUpdatePlus();
    }


    @Override
    protected int getFragmentsCount() {
        return sgPages.size();
    }

    @Override
    protected int getStartPosition() {
        return POSITION_CHATS;
    }

    private DialogsActivity dialogsActivity;

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (createChain != null && createChain.isOpen()) {
            // Solegram: back flows the create chain back into the «+»
            if (invoked) {
                createChain.close();
            }
            return false;
        }
        final boolean result = super.onBackPressed(invoked);
        if (result) {
            final int startPosition = getStartPosition();
            if (viewPager.getCurrentPosition() != startPosition) {
                if (invoked) {
                    viewPager.solegramGoTo(startPosition);
                }
                return false;
            }
        }
        return result;
    }

    public DialogsActivity prepareDialogsActivity(Bundle bundle) {
        if (bundle == null) {
            bundle = new Bundle();
        }

        bundle.putBoolean("hasMainTabs", true);
        dialogsActivity = new DialogsActivity(bundle);
        dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl());
        putFragmentAtPosition(POSITION_CHATS, dialogsActivity);
        return dialogsActivity;
    }

    @Override
    protected BaseFragment createBaseFragmentAt(int position) {
        final String kind = position >= 0 && position < sgPages.size() ? sgPages.get(position) : null;
        if (kind == null) {
            return null;
        }
        final Bundle args = new Bundle();
        args.putBoolean("hasMainTabs", true);
        switch (kind) {
            case com.solegram.messenger.SolegramTabs.CHATS:
                dialogsActivity = new DialogsActivity(args);
                dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl());
                return dialogsActivity;
            case com.solegram.messenger.SolegramTabs.FEED:
                return new com.solegram.messenger.ui.FeedActivity(args);
            case com.solegram.messenger.SolegramTabs.CONTACTS:
                args.putBoolean("needPhonebook", true);
                args.putBoolean("needFinishFragment", false);
                return new ContactsActivity(args);
            case com.solegram.messenger.SolegramTabs.MUSIC:
                return new com.solegram.messenger.ui.SolegramMusicActivity(args);
            case com.solegram.messenger.SolegramTabs.CALLS:
                args.putBoolean("needFinishFragment", false);
                return new CallLogActivity(args);
            case com.solegram.messenger.SolegramTabs.SETTINGS:
                return new SettingsActivity(args);
            case com.solegram.messenger.SolegramTabs.CALLS_OR_SETTINGS:
                if (getUserConfig().showCallsTab) {
                    args.putBoolean("needFinishFragment", false);
                    return new CallLogActivity(args);
                }
                return new SettingsActivity(args);
            case com.solegram.messenger.SolegramTabs.PROFILE:
                args.putLong("user_id", UserConfig.getInstance(currentAccount).getClientUserId());
                args.putBoolean("my_profile", true);
                return new ProfileActivity(args);
        }
        return null;
    }

    public DialogsActivity getDialogsActivity() {
        return dialogsActivity;
    }

    /* */

    public GlassTabView[] tabs;

    public void selectTab(int position, boolean animated) {
        for (int a = 0; a < tabs.length; a++) {
            GlassTabView tab = tabs[a];
            tab.setSelected(indexToPosition(a) == position, animated);
        }
    }

    public void setGestureSelectedOverride(float animatedPosition, boolean allow) {
        for (int index = 0; index < tabs.length; index++) {
            final int position = indexToPosition(index);
            final float visibility = Math.max(0, 1f - Math.abs(position - animatedPosition));
            tabs[index].setGestureSelectedOverride(visibility, allow);
        }
        tabsView.invalidate();
    }


    /* * */

    /** A page shows or hides the tab bar itself (13.4's pages, e.g. while a full-screen view is open). */
    public void setTabsVisibleByTab(boolean visible) {
        animatorTabsVisible.setValue(visible, true);
    }

    public interface TabFragmentDelegate {
        default boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
            return false;
        }

        /** The page came to the front of the tabs (13.4's pages use it; Solegram's tabs call it on a page change). */
        default void onParentTabAppear() {

        }

        default void onParentScrollToTop() {

        }

        default GlassSourceRenderNode getGlassSource() {
            return null;
        }

        default GlassSourceRenderNode getFrostedGlassSource() {
            return null;
        }
    }

    @Override
    protected boolean canScrollForward(MotionEvent ev) {
        return canScrollInternal(ev, true);
    }

    @Override
    protected boolean canScrollBackward(MotionEvent ev) {
        return canScrollInternal(ev, false);
    }

    private boolean canScrollInternal(MotionEvent ev, boolean forward) {
        // Solegram: never swipe onto a hidden tab's page
        final int target = viewPager.getCurrentPosition() + (forward ? 1 : -1);
        if (!com.solegram.messenger.SolegramTabs.isCustom() && (target == 1 && com.solegram.messenger.SolegramConfig.hideContactsTab
                || target == POSITION_PROFILE && com.solegram.messenger.SolegramConfig.hideProfileTab)) {
            return false;
        }
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment instanceof TabFragmentDelegate) {
            final TabFragmentDelegate delegate = (TabFragmentDelegate) fragment;
            return delegate.canParentTabsSlide(ev, forward);

        }

        return false;
    }


    /* * */

    private int navigationBarHeight;
    private int insetLeft;
    private int insetRight;

    @NonNull
    @Override
    protected WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(insets, false);

        insetLeft = systemInsets.left;
        insetRight = systemInsets.right;

        navigationBarHeight = systemInsets.bottom;
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        updateLayoutWrapper.setPadding(0, 0, 0, navigationBarHeight);

        ViewGroup.MarginLayoutParams lp;
        {
            final int height = navigationBarHeight + updateLayoutHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
            lp = (ViewGroup.MarginLayoutParams) fadeView.getLayoutParams();
            if (lp.height != height) {
                lp.height = height;
                fadeView.setLayoutParams(lp);
            }
        }
        {
            int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
            if (tabletLayout) {
                bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
            }
            lp = (ViewGroup.MarginLayoutParams) viewPager.getLayoutParams();
            if (lp.bottomMargin != bottomMargin || lp.leftMargin != systemInsets.left || lp.rightMargin != systemInsets.right) {
                lp.leftMargin = systemInsets.left;
                lp.rightMargin = systemInsets.right;
                lp.bottomMargin = bottomMargin;
                viewPager.setLayoutParams(lp);
            }
        }

        tabsViewWrapper.setPadding(systemInsets.left, dp(DialogsActivity.MAIN_TABS_EXTRA), systemInsets.right, navigationBarHeight);

        final WindowInsetsCompat consumed = isUpdateLayoutVisible ?
            insets.inset(0, 0, 0, navigationBarHeight) : insets;

        checkUi_tabsPosition();
        checkUi_fadeView();

        return super.onApplyWindowInsets(v, consumed);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.notificationsCountUpdated || id == NotificationCenter.updateInterfaces || id == NotificationCenter.solegramFeedSeen) {
            checkUnreadCount(fragmentView != null && fragmentView.isAttachedToWindow());
        } else if (id == NotificationCenter.appUpdateLoading) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(null);
                updateLayout.updateAppUpdateViews(currentAccount, true);
            }
        } else if (id == NotificationCenter.fileLoaded) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadFailed) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadProgressChanged) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(args);
            }
        } else if (id == NotificationCenter.appUpdateAvailable) {
            if (updateLayout != null && LaunchActivity.instance != null) {
                updateLayout.updateAppUpdateViews(currentAccount, LaunchActivity.instance.getMainFragmentsStackSize() == 1);
            }
        } else if (id == NotificationCenter.needSetDayNightTheme) {
            clearAllHiddenFragments();
        } else if (id == NotificationCenter.callTabsVisibleToggled) {
            final boolean callTabsVisible = getUserConfig().showCallsTab;
            checkUi_callTabVisible(callTabsVisible, true);
            if (POSITION_CALLS_OR_SETTINGS < 0) {
                // Solegram: an own layout has no shared Calls/Settings page
            } else if (viewPager != null && viewPager.getCurrentPosition() == POSITION_CALLS_OR_SETTINGS) {
                viewPager.solegramGoTo(POSITION_CHATS);
                selectTab(POSITION_CHATS, true);
                dropCallsFragmentAfterPageScroll = true;
            } else {
                dropFragmentAtPosition(POSITION_CALLS_OR_SETTINGS);
            }
        } else if (id == NotificationCenter.mainUserInfoChanged) {
            if (tabOf(com.solegram.messenger.SolegramTabs.PROFILE) != null) {
                tabOf(com.solegram.messenger.SolegramTabs.PROFILE).updateUserAvatar(currentAccount);
            }
        } else if (id == NotificationCenter.contactsPermissionBadgeCheck) {
            checkContactsTabBadge();
        }
    }

    private NotificationCenter.ObserversGroup observersGroup;

    @Override
    public boolean onFragmentCreate() {
        observersGroup = NotificationCenter.getInstance(currentAccount)
            .createObserversGroup(this)
            .add(NotificationCenter.fileLoaded)
            .add(NotificationCenter.fileLoadProgressChanged)
            .add(NotificationCenter.fileLoadFailed)
            .add(NotificationCenter.notificationsCountUpdated)
            .add(NotificationCenter.updateInterfaces)
            .add(NotificationCenter.solegramFeedSeen)
            .add(NotificationCenter.callTabsVisibleToggled)
            .add(NotificationCenter.mainUserInfoChanged)
            .add(NotificationCenter.contactsPermissionBadgeCheck)
            .addGlobal(NotificationCenter.appUpdateAvailable)
            .addGlobal(NotificationCenter.appUpdateLoading)
            .addGlobal(NotificationCenter.needSetDayNightTheme);

        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        Bulletin.removeDelegate(this);
        Bulletin.removeDelegate(contentView);

        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }

        super.onFragmentDestroy();
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_TABS_VISIBLE) {
            checkUi_tabsPosition();
            checkUi_fadeView();
        }
    }

    private void checkUi_fadeView() {
        if (viewPager == null || fadeView == null) {
            return;
        }

        final float animatedPosition = viewPager.getPositionAnimated();
        final float isProfile = 1f - MathUtils.clamp(Math.abs(POSITION_PROFILE - animatedPosition), 0, 1);
        final float hide = 1f - AndroidUtilities.getNavigationBarThirdButtonsFactor(0, 1f, navigationBarHeight);
        float alpha = (1f - isProfile * hide) * animatorTabsVisible.getFloatValue();
        if (tabletLayout) {
            alpha = 0.0f;
        }

        fadeView.setAlpha(alpha);
        fadeView.setTranslationY(isProfile * dp(48));
        fadeView.setVisibility(alpha > 0 ? View.VISIBLE : View.GONE);
    }

    private void checkUi_tabsPosition() {
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int normalY = -(updateLayoutHeight);
        final int hiddenY = normalY + dp(40);

        final float factor = animatorTabsVisible.getFloatValue();
        final float scale = lerp(0.85f, 1f, factor);

        tabsViewWrapper.setTranslationY(lerp(hiddenY, normalY, factor));
        tabsView.setClickable(factor > 1);
        tabsView.setEnabled(factor > 1);
        tabsView.setAlpha(factor);
        tabsView.setVisibility(factor > 0 ? View.VISIBLE : View.GONE);
        if (sgSearchButton != null) {
            // Solegram: the round search button leaves with the tabs (while searching, in a chat's selection...)
            sgSearchButton.setAlpha(factor);
            sgSearchButton.setScaleX(scale);
            sgSearchButton.setScaleY(scale);
            sgSearchButton.setClickable(factor >= 1f);
            sgSearchButton.setVisibility(factor > 0 ? View.VISIBLE : View.GONE);
        }
        if (createChain != null) {
            // Solegram: the liquid glass of the bar moves and fades with it
            createChain.invalidate();
        }
    }

    private void checkUi_callTabVisible(boolean callTabsVisible, boolean animated) {
        if (tabsView != null && POSITION_CALLS_OR_SETTINGS >= 0 && tabOf(com.solegram.messenger.SolegramTabs.SETTINGS) != null && tabOf(com.solegram.messenger.SolegramTabs.CALLS) != null) {
            tabsView.setViewVisible(tabOf(com.solegram.messenger.SolegramTabs.SETTINGS), !callTabsVisible, animated);
            tabsView.setViewVisible(tabOf(com.solegram.messenger.SolegramTabs.CALLS), callTabsVisible, animated);
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = super.getThemeDescriptions();

        ThemeDescription.ThemeDescriptionDelegate cellDelegate = this::blur3_updateColors;

        return themeDescriptions;
    }

    /* * */

    private class MainTabsActivityControllerImpl implements MainTabsActivityController {
        @Override
        public void setTabsVisible(boolean visible) {
            animatorTabsVisible.setValue(visible, true);
            solegramUpdatePlus();
        }

        @Override
        public boolean solegramLiquidPlus() {
            return com.solegram.messenger.ui.SolegramLiquid.enabled() && !tabletLayout;
        }

        @Override
        public void solegramSetPlusVisible(boolean visible, float lift) {
            if (solegramPlusVisible != visible || solegramPlusLift != lift) {
                solegramPlusVisible = visible;
                solegramPlusLift = lift;
                solegramUpdatePlus();
            }
        }

        @Override
        public boolean solegramGetStoriesAnchor(float[] xy) {
            if (createChain == null || dialogsActivity == null || dialogsActivity.fragmentView == null || !createChain.getStoriesCenter(xy)) {
                return false;
            }
            if (!ViewPositionWatcher.computeRectInParent(dialogsActivity.fragmentView, contentView, solegramPageRect)) {
                return false;
            }
            xy[0] -= solegramPageRect.left;
            xy[1] -= solegramPageRect.top;
            return true;
        }
    }

    /* Solegram: the new-chat «+» as a liquid drop beside the tab bar */

    private com.solegram.messenger.ui.SolegramCreateChain createChain;
    /** The chat list would show its floating buttons now (and how high over a bulletin). */
    private boolean solegramPlusVisible;
    private float solegramPlusLift;
    /** The tabs make room for the «+» beside them. */
    private boolean solegramPlusRoom;
    private final RectF solegramPageRect = new RectF();

    /** Liquid motion on: the tab bar's glass is drawn by the create chain, which can melt the «+» out of it. */
    private void solegramCheckLiquid() {
        if (createChain == null || tabsView == null) {
            return;
        }
        final boolean liquid = com.solegram.messenger.ui.SolegramLiquid.enabled() && !tabletLayout;
        if (createChain.isActive() != liquid) {
            createChain.setActive(liquid);
            tabsView.setBackground(liquid ? null : tabsViewBackground);
            if (!liquid) {
                tabsView.setTranslationX(0);
            }
            tabsView.requestLayout();
            if (dialogsActivity != null) {
                // the chat list shows or hides its own buttons
                dialogsActivity.solegramRefreshFloatingButton();
            }
        }
        solegramUpdatePlus();
    }

    /** The «+» is out where Telegram showed its button: on the chats tab, with the bar shown. */
    private void solegramUpdatePlus() {
        if (createChain == null || viewPager == null) {
            return;
        }
        final boolean onChats = Math.abs(viewPager.getPositionAnimated() - POSITION_CHATS) < 0.1f;
        final boolean room = onChats && animatorTabsVisible.getValue();
        final boolean visible = solegramPlusVisible && room;
        createChain.setPlusWanted(visible, visible, room, solegramPlusLift);
    }

    /** With the «+» out the tabs get narrower (down to smaller paddings and text on small screens). */
    private void solegramApplyTabsRoom(int contentWidth) {
        if (tabsView == null) {
            return;
        }
        final int normalMax = dp(308 + (DialogsActivity.MAIN_TABS_MARGIN + 4) * 2);
        final int normalMin = dp(288);
        final boolean room = createChain != null && createChain.isActive() && (solegramPlusRoom || createChain.wantsRoomAtStart());
        if (!room && sgSearchButton != null && contentWidth > 0) {
            // the search button beside the capsule: the capsule narrows to leave room for it
            final int glassPad = dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f);
            final int circle = dp(DialogsActivity.MAIN_TABS_BAR_HEIGHT) - glassPad * 2;
            final int avail = contentWidth - insetLeft - insetRight;
            final int capsule = avail - dp(10) * 2 - dp(8) - circle;
            final int max = Math.max(dp(120), Math.min(normalMax, capsule + glassPad * 2));
            tabsView.setMaxWidth(max);
            tabsView.setMinTabsWidth(Math.max(0, Math.min(normalMin, max - dp(DialogsActivity.MAIN_TABS_MARGIN + 4) * 2)));
            return;
        }
        if (!room || contentWidth <= 0) {
            tabsView.setMaxWidth(normalMax);
            tabsView.setMinTabsWidth(normalMin);
            return;
        }
        final int pad = dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f);
        final int plus = dp(DialogsActivity.MAIN_TABS_BAR_HEIGHT) - pad * 2;
        final int avail = contentWidth - insetLeft - insetRight;
        final int capsule = avail - dp(com.solegram.messenger.ui.SolegramCreateChain.SIDE_DP) * 2 - dp(com.solegram.messenger.ui.SolegramCreateChain.GAP_DP) - plus;
        final int max = Math.max(dp(120), Math.min(normalMax, capsule + pad * 2));
        tabsView.setMaxWidth(max);
        tabsView.setMinTabsWidth(Math.max(0, Math.min(normalMin, max - dp(DialogsActivity.MAIN_TABS_MARGIN + 4) * 2)));
    }

    private class CreateChainDelegate implements com.solegram.messenger.ui.SolegramCreateChain.Delegate {
        @Override
        public View getTabsView() {
            return tabsView;
        }

        @Override
        public View getTabsWrapper() {
            return tabsViewWrapper;
        }

        @Override
        public int getGlassPadding() {
            return dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f);
        }

        @Override
        public void onTabsShift(float dx) {
            tabsView.setTranslationX(dx);
        }

        @Override
        public void onPlusRoom(boolean out) {
            solegramPlusRoom = out;
            solegramApplyTabsRoom(contentView.getMeasuredWidth());
            tabsView.requestLayout();
        }

        @Override
        public void onAction(int action) {
            if (dialogsActivity != null) {
                dialogsActivity.solegramCreate(action);
            }
        }

        @Override
        public void onStories() {
            if (dialogsActivity != null) {
                dialogsActivity.solegramOpenStories();
            }
        }

        @Override
        public void onGlassRegion(@Nullable RectF region) {
            if (dialogsActivity == null) {
                return;
            }
            if (region != null && dialogsActivity.fragmentView != null
                    && ViewPositionWatcher.computeRectInParent(dialogsActivity.fragmentView, contentView, solegramPageRect)) {
                region.offset(-solegramPageRect.left, -solegramPageRect.top);
                dialogsActivity.solegramSetLiquidGlassRect(region);
            } else {
                dialogsActivity.solegramSetLiquidGlassRect(null);
            }
        }
    }


    /* Slide */

    @Override
    public boolean canBeginSlide() {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null && fragment.canBeginSlide();
    }

    @Override
    public void onBeginSlide() {
        super.onBeginSlide();
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onBeginSlide();
        }
    }

    @Override
    public void onSlideProgress(boolean isOpen, float progress) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onSlideProgress(isOpen, progress);
        }
    }

    @Override
    public Animator getCustomSlideTransition(boolean topFragment, boolean backAnimation, float distanceToMove) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null ? fragment.getCustomSlideTransition(topFragment, backAnimation, distanceToMove) : null;
    }

    @Override
    public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.prepareFragmentToSlide(topFragment, beginSlide);
        }
    }


    private HintView2 accountSwitchHint;
    private boolean accountSwitchHintShown;

    private void showAccountChangeHint() {
        if (accountSwitchHintShown || UserConfig.getActivatedAccountsCount() < 2) return;

        if (accountSwitchHint == null && HintsController.Hint.AccountSwitchHint.show()) {
            AndroidUtilities.runOnUIThread(() -> {
                if (getContext() == null || tabs == null || tabOf(com.solegram.messenger.SolegramTabs.PROFILE) == null) return;

                final View v = tabOf(com.solegram.messenger.SolegramTabs.PROFILE);
                final float translate = (contentView.getWidth() - ((tabsView.getX() + v.getX()) + v.getWidth()) + v.getWidth() / 2f) / AndroidUtilities.density;

                accountSwitchHint = new HintView2(getContext(), HintView2.DIRECTION_BOTTOM);
                accountSwitchHint.setTranslationY(-navigationBarHeight + dp(4));
                accountSwitchHint.setPadding(dp(7.33f), 0, dp(7.33f), 0);
                accountSwitchHint.setMultilineText(false);
                accountSwitchHint.setCloseButton(true);
                accountSwitchHint.setText(getString(R.string.SwitchAccountHint));
                accountSwitchHint.setJoint(1, -translate + 7.33f);
                contentView.addView(accountSwitchHint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 100, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL, 0, 0, 0, DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
                accountSwitchHint.setOnHiddenListener(() -> AndroidUtilities.removeFromParent(accountSwitchHint));
                accountSwitchHint.setDuration(8000);
                accountSwitchHint.show();

                HintsController.Hint.AccountSwitchHint.increment();
            }, 1500);
        }

        accountSwitchHintShown = true;
    }


    /* * */

    private final @NonNull GlassSourceColor iBlur3SourceColor;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabGlass;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabFrosted;

    /** The one the tabs draw now; null with the blur off, they are on the color then. */
    @Nullable
    private GlassSourceRenderNode getActiveTabSource() {
        final GlassSettings settings = GlassEngine.getCurrentGlassSettings();
        if (!settings.isBlurEnabled) {
            return null;
        }
        return settings.isLiquidGlassEnabled && Build.VERSION.SDK_INT >= 33 ? iBlur3SourceTabGlass : iBlur3SourceTabFrosted;
    }

    private final RectF fragmentPosition = new RectF();
    private final RectF tabsCapturePosition = new RectF();
    private final Runnable onFragmentGlassCaptured = this::blur3_onFragmentGlassCaptured;

    private final java.util.Set<View> solegramGlassWatched = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /**
     * Solegram: the tab bar's glass is given the page's capture once the page is laid out. At the app's start the pages
     * are laid out after the tabs' container: they were skipped then (no width yet) and the bar stayed without glass
     * until something else moved; now each page's first layout (and its size changes) brings the glass in.
     */
    @Override
    protected void onFragmentViewBound(BaseFragment fragment, View fragmentView) {
        if (fragmentView == null || !solegramGlassWatched.add(fragmentView)) {
            return;
        }
        fragmentView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                blur3_updateFragmentsGlass();
                blur3_onFragmentGlassCaptured();
                // and once more after its first frame: its own capture is there by then
                v.post(this::blur3_onFragmentGlassCaptured);
            }
        });
    }

    private void blur3_onFragmentGlassCaptured() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && iBlur3SourceTabGlass != null) {
            iBlur3SourceTabGlass.invalidateRenderer();
            iBlur3SourceTabFrosted.invalidateRenderer();
            blur3_invalidateBlur();
        }
    }

    /** The tabs go to the capture of the page under them: the full width, the place of the shown tabs whatever they do. */
    private void blur3_updateFragmentsGlass() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || contentView == null) {
            return;
        }

        final int updateLayoutHeight = updateLayoutWrapper != null && updateLayoutWrapper.isUpdateLayoutVisible() ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        // Solegram: its tab bar is lifted, and the selection's liquid drop bulges past it: the capture under the bar
        // covers all of that (it ended under Telegram's lower bar, and the top of Solegram's showed empty, black)
        final int bottom = contentView.getHeight() - navigationBarHeight - updateLayoutHeight - dp(DialogsActivity.MAIN_TABS_MARGIN);
        final int top = bottom - dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_LIFT + 12);

        for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
            final BaseFragment fragment = fragmentsArr.valueAt(a).fragment;
            final View view = fragment.fragmentView;
            if (view == null || view.getWidth() <= 0 || !(fragment instanceof TabFragmentDelegate)) {
                continue;
            }
            if (top >= view.getHeight()) {
                fragment.setParentGlass(null, null);
            } else {
                tabsCapturePosition.set(0, top - dp(1), view.getWidth(), bottom + dp(1));
                fragment.setParentGlass(tabsCapturePosition, onFragmentGlassCaptured);
            }
        }
    }

    private void blur3_invalidateBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || fragmentView == null) {
            return;
        }

        final int width = fragmentView.getMeasuredWidth();
        final int height = fragmentView.getMeasuredHeight();

        blur3_updateFragmentsGlass();
        final GlassSourceRenderNode source = getActiveTabSource();
        if (source != null) {
            source.setSize(width, height);
            source.updateDisplayListIfNeeded();
            if (fadeView != null) {
                fadeView.invalidate(); // Solegram: the blur above the tab bar follows the list
            }
        }
    }

    private void blur3_updateFadeColors() {
        iBlur3SourceColor.setColor(getEstBackgroundColor());
        if (fadeView != null) {
            fadeView.invalidate();
        }
    }

    private void blur3_updateColors() {
        blur3_updateFadeColors();
        if (tabsViewBackground != null) {
            tabsViewBackground.updateColors();
        }
        if (sgSearchBackground != null) {
            sgSearchBackground.updateColors();
            sgSearchIcon.setColorFilter(new android.graphics.PorterDuffColorFilter(getThemedColor(Theme.key_glass_tabUnselected), android.graphics.PorterDuff.Mode.SRC_IN));
        }
        if (createChain != null) {
            createChain.updateColors();
        }
        blur3_invalidateBlur();
        if (fadeView != null) {
            fadeView.invalidate();
        }
        if (tabsView != null) {
            tabsView.invalidate();
        }
        if (tabs != null) {
            for (GlassTabView tabView : tabs) {
                tabView.updateColorsLottie();
            }
        }
    }

    @Override
    public EdgeToEdgeSupportMode getEdgeToEdgeSupportMode() {
        return EdgeToEdgeSupportMode.FULL;
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            super.onThemeColorsChanged();
            blur3_updateColors();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** theme editor: colors this page shows (former ThemeDescription keys) */
    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_dialogBackground);
        keys.add(Theme.key_windowBackgroundWhite);
    }
}
