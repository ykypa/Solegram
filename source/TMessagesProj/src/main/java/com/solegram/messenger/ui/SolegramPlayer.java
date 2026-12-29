/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import com.solegram.messenger.SolegramConfig;
import com.solegram.messenger.SolegramLyrics;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.audioinfo.AudioInfo;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AudioPlayerAlert;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.PlayPauseDrawable;

import java.util.ArrayList;
import java.util.List;

/**
 * Solegram's music player: the whole screen in the colours of the cover, the cover (square, round or a spinning
 * record), a comet progress line, synced lyrics from LRCLIB, the queue, and its look set in its own menu.
 */
public class SolegramPlayer extends Dialog implements NotificationCenter.NotificationCenterDelegate {

    // ------------------------------------------------------------------ entry

    /** Opens the player: Solegram's, or Telegram's when that one is chosen in the settings. */
    public static void open(Context context, Theme.ResourcesProvider rp) {
        if (context == null) {
            return;
        }
        if (!SolegramConfig.newPlayer || !(context instanceof Activity) || MediaController.getInstance().getPlayingMessageObject() == null) {
            new AudioPlayerAlert(context, rp).show();
            return;
        }
        new SolegramPlayer((Activity) context).show();
    }

    // ------------------------------------------------------------------ look

    public static final int BG_COVER = 0, BG_GRADIENT = 1, BG_DARK = 2;
    public static final int COVER_SQUARE = 0, COVER_ROUND = 1, COVER_VINYL = 2;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("solegram_player", Context.MODE_PRIVATE);
    }

    private int bgStyle = prefs().getInt("bg", BG_COVER);
    private int coverStyle = prefs().getInt("cover", COVER_SQUARE);
    // the wave is the player's only progress line now
    private final int progressStyle = SolegramCometProgress.STYLE_WAVE;
    private boolean lyricsFirst = prefs().getBoolean("lyricsFirst", false);

    private void saveLook() {
        prefs().edit().putInt("bg", bgStyle).putInt("cover", coverStyle).putBoolean("lyricsFirst", lyricsFirst).apply();
    }

    // ------------------------------------------------------------------ state

    private final Activity activity;
    private final int account;
    private MessageObject current;
    private Bitmap coverBitmap, blurred;
    private int tint = 0xFF2A2A35, tint2 = 0xFF111118;
    private boolean showingLyrics;
    private SolegramLyrics.Lyrics lyrics;
    private String lyricsFor;

    private FrameLayout root;
    private BackgroundView background;
    private LinearLayout content;
    private CoverView cover;
    private LyricsView lyricsView;
    private TextView titleView, artistView, timeLeft, timeRight, sourceView;
    private SolegramCometProgress progress;
    private ImageView shuffleButton, repeatButton, lyricsButton, queueButton;
    private MaterialControls sgControlsView;
    private PlayPauseDrawable playDrawable;

    private SolegramPlayer(Activity activity) {
        super(activity, R.style.TransparentDialogNoAnimation);
        this.activity = activity;
        final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
        this.account = mo != null ? mo.currentAccount : UserConfig.selectedAccount;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setStatusBarColor(0);
            w.setNavigationBarColor(0);
            AndroidUtilities.setLightStatusBar(w, false);
            AndroidUtilities.setLightNavigationBar(w.getDecorView(), false);
            w.setWindowAnimations(0);
        }
        setContentView(build(activity), new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        showingLyrics = lyricsFirst;
        bindTrack(MediaController.getInstance().getPlayingMessageObject(), false);
        applyLyricsVisibility(false);
        animateIn();
    }

    @Override
    public void show() {
        super.show();
        final NotificationCenter nc = NotificationCenter.getInstance(account);
        nc.addObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
        nc.addObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
        nc.addObserver(this, NotificationCenter.messagePlayingDidStart);
        nc.addObserver(this, NotificationCenter.messagePlayingDidReset);
    }

    @Override
    public void dismiss() {
        final NotificationCenter nc = NotificationCenter.getInstance(account);
        nc.removeObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
        nc.removeObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
        nc.removeObserver(this, NotificationCenter.messagePlayingDidStart);
        nc.removeObserver(this, NotificationCenter.messagePlayingDidReset);
        if (cover != null) {
            cover.image.onDetachedFromWindow();
        }
        super.dismiss();
    }

    @Override
    public void onBackPressed() {
        animateOut();
    }

    @Override
    public void didReceivedNotification(int id, int acc, Object... args) {
        final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
        if (id == NotificationCenter.messagePlayingDidReset) {
            if (mo == null) {
                animateOut();
            }
            return;
        }
        if (id == NotificationCenter.messagePlayingDidStart) {
            bindTrack(mo, true);
            return;
        }
        if (id == NotificationCenter.messagePlayingPlayStateChanged) {
            updatePlayState(true);
            return;
        }
        if (id == NotificationCenter.messagePlayingProgressDidChanged) {
            updateProgress();
        }
    }

    // ------------------------------------------------------------------ building

    @SuppressLint("ClickableViewAccessibility")
    private View build(Context context) {
        root = new FrameLayout(context) {
            // the player drawn through a live source: the glass of the sheets and menus over it shows the player
            // (its cover, its background), with the glass settings of the rest of the app
            private final SolegramLiveGlass.Host glassSource = new SolegramLiveGlass.Host(this, c -> super.draw(c));

            {
                setWillNotDraw(false); // draw() must run for the source to record
            }

            @Override
            public void draw(android.graphics.Canvas canvas) {
                if (!glassSource.draw(canvas)) {
                    super.draw(canvas);
                }
            }

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                // Solegram: a wide screen gets the two-column player (cover on the right, controls on the left)
                final boolean landscape = MeasureSpec.getSize(widthMeasureSpec) > MeasureSpec.getSize(heightMeasureSpec);
                if (content != null) {
                    arrange(landscape);
                    applyInsets(landscape);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }

            private float downY, downX;
            private boolean draggingSheet;
            private VelocityTracker velocity;
            private final int slop = ViewConfiguration.get(context).getScaledTouchSlop();

            @Override
            public boolean onInterceptTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = e.getX();
                    downY = e.getY();
                    draggingSheet = false;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !draggingSheet) {
                    final float dy = e.getY() - downY, dx = e.getX() - downX;
                    final boolean lyricsAtTop = !showingLyrics || lyricsView == null || !lyricsView.canScrollVertically(-1);
                    if (dy > slop * 1.5f && dy > Math.abs(dx) * 1.4f && lyricsAtTop && (progress == null || !progress.isDragging())) {
                        draggingSheet = true;
                        downY = e.getY();
                        return true;
                    }
                }
                return super.onInterceptTouchEvent(e);
            }

            @Override
            public boolean onTouchEvent(MotionEvent e) {
                if (!draggingSheet) {
                    return super.onTouchEvent(e) || e.getActionMasked() == MotionEvent.ACTION_DOWN;
                }
                if (velocity == null) {
                    velocity = VelocityTracker.obtain();
                }
                velocity.addMovement(e);
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE:
                        final float dy = Math.max(0, e.getY() - downY);
                        content.setTranslationY(dy);
                        background.setAlpha(1f - Math.min(1f, dy / getHeight()) * 0.6f);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        velocity.computeCurrentVelocity(1000);
                        final float vy = velocity.getYVelocity();
                        velocity.recycle();
                        velocity = null;
                        draggingSheet = false;
                        if (content.getTranslationY() > getHeight() * 0.22f || vy > dp(900)) {
                            animateOut();
                        } else {
                            content.animate().translationY(0).setDuration(260).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                            background.animate().alpha(1f).setDuration(260).start();
                        }
                        return true;
                }
                return true;
            }
        };

        background = new BackgroundView(context);
        root.addView(background, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        content = new LinearLayout(context);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), AndroidUtilities.statusBarHeight + dp(6), dp(24), AndroidUtilities.navigationBarHeight + dp(18));
        root.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        // top: close, where it plays from, the look menu
        final FrameLayout top = new FrameLayout(context);
        top.setClipChildren(false);
        top.setClipToPadding(false);
        final ImageView close = iconButton(context, R.drawable.arrow_more, 32);
        close.setOnClickListener(v -> animateOut());
        top.addView(close, LayoutHelper.createFrame(44, 44, Gravity.LEFT | Gravity.CENTER_VERTICAL, -10, 0, 0, 0));
        final LinearLayout heading = new LinearLayout(context);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setGravity(Gravity.CENTER_HORIZONTAL);
        final TextView nowPlaying = new TextView(context);
        nowPlaying.setText(getString(R.string.SG_PlayerNowPlaying).toUpperCase());
        nowPlaying.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        nowPlaying.setLetterSpacing(0.08f);
        nowPlaying.setTextColor(0xB3FFFFFF);
        heading.addView(nowPlaying);
        sourceView = new TextView(context);
        sourceView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        sourceView.setTypeface(AndroidUtilities.bold());
        sourceView.setTextColor(Color.WHITE);
        sourceView.setSingleLine();
        sourceView.setEllipsize(TextUtils.TruncateAt.END);
        heading.addView(sourceView);
        top.addView(heading, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 50, 0, 50, 0));
        final ImageView more = iconButton(context, R.drawable.ic_ab_other, 24);
        more.setOnClickListener(v -> {
            SolegramIconMotion.play(more, SolegramIconMotion.DOTS);
            AndroidUtilities.runOnUIThread(this::showLookMenu, SolegramIconMotion.MENU_DELAY);
        });
        top.addView(more, LayoutHelper.createFrame(44, 44, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, -10, 0));
        content.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));

        // the middle: the cover, or the lyrics over it
        final FrameLayout middle = new FrameLayout(context);
        middle.setClipChildren(false);
        middle.setClipToPadding(false);
        cover = new CoverView(context);
        middle.addView(cover, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER, 0, 12, 0, 12));
        lyricsView = new LyricsView(context);
        middle.addView(lyricsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        content.addView(middle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 23);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextColor(Color.WHITE);
        titleView.setSingleLine();
        titleView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        titleView.setMarqueeRepeatLimit(-1);
        titleView.setSelected(true);
        content.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 14, 0, 0));
        artistView = new TextView(context);
        artistView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        artistView.setTextColor(0xB3FFFFFF);
        artistView.setSingleLine();
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        content.addView(artistView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        progress = new SolegramCometProgress(context);
        progress.setStyle(progressStyle);
        progress.setDelegate((p, done) -> {
            final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
            if (mo == null) {
                return;
            }
            timeLeft.setText(AndroidUtilities.formatShortDuration((int) (mo.getDuration() * p)));
            if (done) {
                MediaController.getInstance().seekToProgress(mo, p);
            }
        });
        content.addView(progress, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, -10, 14, -10, 0));
        final FrameLayout times = new FrameLayout(context);
        timeLeft = timeText(context);
        timeRight = timeText(context);
        times.addView(timeLeft, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT));
        times.addView(timeRight, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT));
        content.addView(times, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // controls
        final LinearLayout controls = new LinearLayout(context);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        shuffleButton = iconButton(context, R.drawable.player_new_shuffle, 24);
        repeatButton = iconButton(context, R.drawable.player_new_repeatall, 24);
        playDrawable = new PlayPauseDrawable(28);
        playDrawable.setColor(Color.WHITE);
        // prev / play / next: Material glass buttons that swell and change shape under the finger
        sgControlsView = new MaterialControls(context);
        controls.addView(shuffleButton, LayoutHelper.createLinear(44, 44, Gravity.CENTER_VERTICAL));
        controls.addView(sgControlsView, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 6, 0, 6, 0));
        controls.addView(repeatButton, LayoutHelper.createLinear(44, 44, Gravity.CENTER_VERTICAL));
        content.addView(controls, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 80, 0, 10, 0, 0));

        shuffleButton.setOnClickListener(v -> {
            SolegramIconMotion.play(v, SolegramIconMotion.POP);
            MediaController.getInstance().setPlaybackOrderType(SharedConfig.shuffleMusic ? 0 : 2);
            updateModes();
        });
        repeatButton.setOnClickListener(v -> {
            SolegramIconMotion.play(v, SolegramIconMotion.SPIN);
            SharedConfig.setRepeatMode(SharedConfig.repeatMode == 0 ? 1 : SharedConfig.repeatMode == 1 ? 2 : 0);
            updateModes();
        });

        // bottom: lyrics and the queue
        final FrameLayout bottom = new FrameLayout(context);
        bottom.setClipChildren(false);
        bottom.setClipToPadding(false);
        lyricsButton = iconButton(context, R.drawable.msg_photo_text_framed, 24);
        lyricsButton.setContentDescription(getString(R.string.SG_PlayerLyrics));
        lyricsButton.setOnClickListener(v -> {
            SolegramIconMotion.play(v, SolegramIconMotion.POP);
            showingLyrics = !showingLyrics;
            applyLyricsVisibility(true);
        });
        bottom.addView(lyricsButton, LayoutHelper.createFrame(44, 44, Gravity.LEFT | Gravity.CENTER_VERTICAL, -10, 0, 0, 0));
        queueButton = iconButton(context, R.drawable.msg_list, 24);
        queueButton.setContentDescription(getString(R.string.SG_PlayerQueue));
        queueButton.setOnClickListener(v -> {
            SolegramIconMotion.play(v, SolegramIconMotion.NUDGE_UP);
            AndroidUtilities.runOnUIThread(this::showQueue, SolegramIconMotion.MENU_DELAY);
        });
        bottom.addView(queueButton, LayoutHelper.createFrame(44, 44, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, -10, 0));
        final ImageView addButton = iconButton(context, R.drawable.msg_add, 24);
        addButton.setContentDescription(getString(R.string.SG_MusicAddTo));
        addButton.setOnClickListener(v -> {
            SolegramIconMotion.play(v, SolegramIconMotion.POP);
            final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
            AndroidUtilities.runOnUIThread(() -> SolegramMusicActivity.addToPlaylist(org.telegram.ui.LaunchActivity.getLastFragment(), getContext(), mo), SolegramIconMotion.MENU_DELAY);
        });
        bottom.addView(addButton, LayoutHelper.createFrame(44, 44, Gravity.CENTER, 0, 0, 30, 0));
        // pins the track to the own profile: first in its music, so the profile shows it
        final ImageView pinButton = iconButton(context, R.drawable.msg_pin, 24);
        pinButton.setContentDescription(getString(R.string.SG_PlayerPinToProfile));
        pinButton.setOnClickListener(v -> {
            SolegramIconMotion.play(v, SolegramIconMotion.POP);
            final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
            final int account = mo != null ? mo.currentAccount : org.telegram.messenger.UserConfig.selectedAccount;
            pinButton.setEnabled(false);
            com.solegram.messenger.SolegramProfileMusicPin.pin(account, mo, error -> {
                pinButton.setEnabled(true);
                if (root == null) {
                    return;
                }
                if (error == null) {
                    org.telegram.ui.Components.BulletinFactory.of(root, null)
                        .createSimpleBulletin(R.raw.contact_check, getString(R.string.SG_PlayerPinnedToProfile)).show();
                } else {
                    org.telegram.ui.Components.BulletinFactory.of(root, null)
                        .createErrorBulletin(getString(R.string.SG_PlayerPinFailed)).show();
                }
            });
        });
        bottom.addView(pinButton, LayoutHelper.createFrame(44, 44, Gravity.CENTER, 30, 0, 0, 0));
        content.addView(bottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 6, 0, 0));

        sgTop = top;
        sgMiddle = middle;
        sgTimes = times;
        sgControls = controls;
        sgBottom = bottom;
        updateModes();
        return root;
    }

    // ------------------------------------------------------------------ landscape

    private View sgTop, sgMiddle, sgTimes, sgControls, sgBottom;
    private LinearLayout sgLeft, sgRight;
    private View sgSpaceTop, sgSpaceBottom;
    /** 0 portrait (one column, as built), 1 landscape (two columns). */
    private int sgArranged;

    /**
     * Landscape: two columns, as a wide screen wants them. On the right the cover (or the lyrics) with the track's
     * name under it; on the left where it plays from, the progress, the controls and the bottom buttons, centred.
     * Portrait keeps the one column. Measured each time, so turning the phone with the player open re-arranges it.
     */
    private void arrange(boolean landscape) {
        final int want = landscape ? 1 : 0;
        if (want == sgArranged || sgTop == null) {
            return;
        }
        sgArranged = want;
        final Context context = content.getContext();
        if (sgLeft == null) {
            sgLeft = new LinearLayout(context);
            sgLeft.setOrientation(LinearLayout.VERTICAL);
            sgLeft.setClipChildren(false);
            sgLeft.setClipToPadding(false);
            sgRight = new LinearLayout(context);
            sgRight.setOrientation(LinearLayout.VERTICAL);
            sgRight.setClipChildren(false);
            sgRight.setClipToPadding(false);
            sgSpaceTop = new View(context);
            sgSpaceBottom = new View(context);
        }
        final View[] all = {sgTop, sgMiddle, titleView, artistView, progress, sgTimes, sgControls, sgBottom, sgSpaceTop, sgSpaceBottom, sgLeft, sgRight};
        for (View v : all) {
            if (v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
        }
        if (!landscape) {
            content.setOrientation(LinearLayout.VERTICAL);
            content.addView(sgTop, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));
            content.addView(sgMiddle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
            content.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 14, 0, 0));
            content.addView(artistView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
            content.addView(progress, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, -10, 14, -10, 0));
            content.addView(sgTimes, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            content.addView(sgControls, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 80, 0, 10, 0, 0));
            content.addView(sgBottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 6, 0, 0));
            titleView.setGravity(Gravity.START);
            artistView.setGravity(Gravity.START);
        } else {
            content.setOrientation(LinearLayout.HORIZONTAL);
            sgLeft.addView(sgTop, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 52));
            sgLeft.addView(sgSpaceTop, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
            sgLeft.addView(progress, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 36, -10, 0, -10, 0));
            sgLeft.addView(sgTimes, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            sgLeft.addView(sgControls, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 80, 0, 6, 0, 0));
            sgLeft.addView(sgBottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 4, 0, 0));
            sgLeft.addView(sgSpaceBottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 0.6f));
            sgRight.addView(sgMiddle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
            sgRight.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
            sgRight.addView(artistView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
            content.addView(sgLeft, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 0, 0, 20, 0));
            content.addView(sgRight, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, 20, 0, 0, 0));
            titleView.setGravity(Gravity.CENTER_HORIZONTAL);
            artistView.setGravity(Gravity.CENTER_HORIZONTAL);
        }
    }

    /** The padding of the player: the system bars and, in landscape, the camera cutout and a side navigation bar. */
    private void applyInsets(boolean landscape) {
        int left = 0, top = AndroidUtilities.statusBarHeight, right = 0, bottom = AndroidUtilities.navigationBarHeight;
        if (Build.VERSION.SDK_INT >= 23 && root != null && root.getRootWindowInsets() != null) {
            final android.view.WindowInsets wi = root.getRootWindowInsets();
            left = wi.getSystemWindowInsetLeft();
            top = Math.max(wi.getSystemWindowInsetTop(), landscape ? 0 : top);
            right = wi.getSystemWindowInsetRight();
            bottom = wi.getSystemWindowInsetBottom();
            // the side strip of a small camera hole is used, as on the other screens (AndroidUtilities.getDefaultWindowInsets)
            final androidx.core.graphics.Insets def = AndroidUtilities.getDefaultWindowInsets(androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(wi, root), false);
            left = def.left;
            right = def.right;
            top = Math.max(top, def.top);
        }
        if (landscape) {
            content.setPadding(dp(24) + left, top + dp(4), dp(24) + right, bottom + dp(12));
        } else {
            content.setPadding(dp(24), AndroidUtilities.statusBarHeight + dp(6), dp(24), AndroidUtilities.navigationBarHeight + dp(18));
        }
    }

    private ImageView iconButton(Context context, int res, int sizeDp) {
        final ImageView v = new ImageView(context);
        v.setScaleType(ImageView.ScaleType.CENTER);
        final android.graphics.drawable.Drawable d = context.getResources().getDrawable(res).mutate();
        d.setColorFilter(new android.graphics.PorterDuffColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN));
        final int s = dp(sizeDp);
        final float k = Math.min(1f, s / (float) Math.max(1, Math.max(d.getIntrinsicWidth(), d.getIntrinsicHeight())));
        v.setImageDrawable(d);
        if (d.getIntrinsicWidth() > s) {
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            v.setPadding((int) ((dp(44) - s) / 2f), (int) ((dp(44) - s) / 2f), (int) ((dp(44) - s) / 2f), (int) ((dp(44) - s) / 2f));
        }
        final GlassChip chip = new GlassChip(v);
        v.setBackground(chip);
        sgChips.add(chip);
        // the chip swells under the finger by itself (the icon's own motions keep the view's scale)
        v.setOnTouchListener((view, e) -> {
            final int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                chip.press(true);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                chip.press(false);
            }
            return false;
        });
        return v;
    }

    private TextView timeText(Context context) {
        final TextView t = new TextView(context);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        t.setTextColor(0xA6FFFFFF);
        t.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MONO));
        return t;
    }

    private static void nudge(View v, int dir) {
        v.animate().cancel();
        v.animate().translationX(dp(7) * dir).setDuration(110).setInterpolator(CubicBezierInterpolator.EASE_OUT).withEndAction(() ->
            v.animate().translationX(0).setDuration(320).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start()).start();
    }

    // ------------------------------------------------------------------ open / close

    private void animateIn() {
        // hidden before the first frame (no flash of the player before it slides), then it comes up softly: the
        // background fades in, the content rises a third of the way and grows a little, its rows follow one by one
        content.setAlpha(0f);
        background.setAlpha(0f);
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                final float h = root.getHeight() > 0 ? root.getHeight() : AndroidUtilities.displaySize.y;
                content.setTranslationY(h * 0.28f);
                content.setScaleX(0.94f);
                content.setScaleY(0.94f);
                content.animate().translationY(0).alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(560).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                background.animate().alpha(1f).setDuration(380).setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
                for (int i = 0; i < content.getChildCount(); i++) {
                    final View child = content.getChildAt(i);
                    child.setAlpha(0f);
                    child.setTranslationY(dp(28));
                    child.animate().alpha(1f).translationY(0).setStartDelay(90 + i * 40L).setDuration(460)
                        .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                }
                return true;
            }
        });
    }

    private boolean closing;

    private void animateOut() {
        if (closing) {
            return;
        }
        closing = true;
        // goes away as it came: sinks a little, shrinks and fades (not a hard drop)
        content.animate().translationY(content.getTranslationY() + root.getHeight() * 0.22f).alpha(0f).scaleX(0.95f).scaleY(0.95f)
            .setDuration(300).setInterpolator(CubicBezierInterpolator.EASE_BOTH).start();
        background.animate().alpha(0f).setDuration(300).setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                try {
                    dismiss();
                } catch (Exception ignore) {
                }
            }
        }).start();
    }

    // ------------------------------------------------------------------ the track

    private void bindTrack(MessageObject mo, boolean animated) {
        if (mo == null) {
            return;
        }
        final boolean changed = current == null || current.getId() != mo.getId() || current.getDialogId() != mo.getDialogId();
        current = mo;
        titleView.setText(mo.getMusicTitle());
        artistView.setText(mo.getMusicAuthor());
        final List<MessageObject> list = MediaController.getInstance().getPlaylist();
        final int at = MediaController.getInstance().getPlayingMessageObjectNum();
        sourceView.setText(list != null && list.size() > 1 ? LocaleController.formatString(R.string.SG_PlayerOf, at + 1, list.size()) : getString(R.string.SG_PlayerMusic));
        if (changed) {
            if (animated) {
                if (showingLyrics) {
                    // the lyrics are open: the cover stays hidden under them, only its picture changes
                    cover.animate().cancel();
                    loadCover(mo);
                    cover.setAlpha(0f);
                } else {
                    cover.animate().scaleX(0.92f).scaleY(0.92f).alpha(0.4f).setDuration(120).withEndAction(() -> {
                        loadCover(mo);
                        final boolean lyricsNow = showingLyrics;
                        cover.animate().scaleX(lyricsNow ? 0.9f : 1f).scaleY(lyricsNow ? 0.9f : 1f).alpha(lyricsNow ? 0f : 1f)
                            .setDuration(320).setInterpolator(CubicBezierInterpolator.EASE_OUT_BACK).start();
                    }).start();
                }
            } else {
                loadCover(mo);
            }
            lyrics = null;
            lyricsFor = null;
            if (showingLyrics) {
                loadLyrics();
            }
        }
        updatePlayState(false);
        updateProgress();
        updateModes();
    }

    private void loadCover(MessageObject mo) {
        final AudioInfo info = MediaController.getInstance().getAudioInfo();
        coverBitmap = null;
        if (info != null && info.getCover() != null) {
            cover.image.setImageBitmap(info.getCover());
            setCoverBitmap(info.getCover());
            return;
        }
        final TLRPC.Document document = mo.getDocument();
        TLRPC.PhotoSize thumb = document != null ? FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 360) : null;
        if (!(thumb instanceof TLRPC.TL_photoSize) && !(thumb instanceof TLRPC.TL_photoSizeProgressive)) {
            thumb = null;
        }
        final ImageLocation thumbLocation = thumb != null ? ImageLocation.getForDocument(thumb, document)
            : mo.getArtworkUrl(true) != null ? ImageLocation.getForPath(mo.getArtworkUrl(true)) : null;
        final String artwork = mo.getArtworkUrl(false);
        if (!TextUtils.isEmpty(artwork)) {
            cover.image.setImage(ImageLocation.getForPath(artwork), null, thumbLocation, null, 0, null, mo, 1);
        } else if (thumbLocation != null) {
            cover.image.setImage(thumbLocation, null, null, null, 0, null, mo, 1);
        } else {
            cover.image.clearImage();
            setCoverBitmap(null);
        }
        cover.invalidate();
    }

    /** The cover's colours: a blurred copy for the background, and two tones for the gradient. */
    private void setCoverBitmap(Bitmap bitmap) {
        if (bitmap == coverBitmap && bitmap != null) {
            return;
        }
        coverBitmap = bitmap;
        if (bitmap == null || bitmap.isRecycled()) {
            blurred = null;
            tint = 0xFF2A2A35;
            tint2 = 0xFF111118;
            background.invalidate();
            sgGlassChanged();
            return;
        }
        try {
            final Bitmap small = Bitmap.createScaledBitmap(bitmap, 48, 48, true);
            final Bitmap copy = small.copy(Bitmap.Config.ARGB_8888, true);
            Utilities.stackBlurBitmap(copy, 6);
            blurred = copy;
            final int avg = AndroidUtilities.calcBitmapColor(small);
            final float[] hsv = new float[3];
            Color.colorToHSV(avg, hsv);
            hsv[1] = Math.min(1f, hsv[1] * 1.15f);
            hsv[2] = Math.min(0.55f, Math.max(0.28f, hsv[2]));
            tint = Color.HSVToColor(hsv);
            hsv[2] = Math.max(0.08f, hsv[2] * 0.35f);
            tint2 = Color.HSVToColor(hsv);
            progress.setGlowColor(ColorUtils.blendARGB(tint, Color.WHITE, 0.7f)); // the comet glows in the cover's light
        } catch (Throwable t) {
            blurred = null;
        }
        background.invalidate();
        sgGlassChanged();
    }

    private void updatePlayState(boolean animated) {
        final boolean paused = MediaController.getInstance().isMessagePaused();
        playDrawable.setPause(!paused, animated);
        if (sgControlsView != null) {
            sgControlsView.setPaused(paused, animated);
        }
        progress.setPlaying(!paused);
        cover.setPlaying(!paused);
    }

    private void updateProgress() {
        final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
        if (mo == null) {
            return;
        }
        final double duration = mo.getDuration();
        progress.setProgress(mo.audioProgress, mo.bufferedProgress);
        if (!progress.isDragging()) {
            timeLeft.setText(AndroidUtilities.formatShortDuration(mo.audioProgressSec));
        }
        timeRight.setText(duration > 0 ? "-" + AndroidUtilities.formatShortDuration((int) Math.max(0, duration - mo.audioProgressSec)) : "");
        if (showingLyrics && lyrics != null && lyrics.synced) {
            // the player's exact position (the progress × the track's length rounded to seconds drifted behind)
            // (only while it agrees with the progress: after a repeat or a replay it is left from the last play for a moment)
            final long byProgress = (long) (mo.audioProgress * duration * 1000);
            lyricsView.setTime(mo.audioPositionMs > 0 && Math.abs(mo.audioPositionMs - byProgress) < 2000 ? mo.audioPositionMs : byProgress);
        }
    }

    private void updateModes() {
        if (shuffleButton == null) {
            return;
        }
        shuffleButton.setImageAlpha(SharedConfig.shuffleMusic ? 255 : 110);
        sgChip(shuffleButton, SharedConfig.shuffleMusic);
        final int mode = SharedConfig.repeatMode;
        repeatButton.setImageAlpha(mode == 0 ? 110 : 255);
        sgChip(repeatButton, mode != 0);
        final android.graphics.drawable.Drawable d = getContext().getResources().getDrawable(mode == 2 ? R.drawable.player_new_repeatone : R.drawable.player_new_repeatall).mutate();
        d.setColorFilter(new android.graphics.PorterDuffColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN));
        repeatButton.setImageDrawable(d);
        lyricsButton.setImageAlpha(showingLyrics ? 255 : 150);
        sgChip(lyricsButton, showingLyrics);
    }

    // ------------------------------------------------------------------ lyrics

    private void applyLyricsVisibility(boolean animated) {
        updateModes();
        if (showingLyrics) {
            loadLyrics();
        }
        final float coverAlpha = showingLyrics ? 0f : 1f;
        if (animated) {
            cover.animate().alpha(coverAlpha).scaleX(showingLyrics ? 0.9f : 1f).scaleY(showingLyrics ? 0.9f : 1f).setDuration(260).start();
            lyricsView.setVisibility(View.VISIBLE);
            lyricsView.animate().alpha(showingLyrics ? 1f : 0f).setDuration(260).withEndAction(() -> lyricsView.setVisibility(showingLyrics ? View.VISIBLE : View.GONE)).start();
        } else {
            cover.setAlpha(coverAlpha);
            lyricsView.setAlpha(showingLyrics ? 1f : 0f);
            lyricsView.setVisibility(showingLyrics ? View.VISIBLE : View.GONE);
        }
    }

    private void loadLyrics() {
        final MessageObject mo = current;
        if (mo == null) {
            return;
        }
        final String title = mo.getMusicTitle(false);
        final String artist = mo.getMusicAuthor(false);
        final int seconds = (int) Math.round(mo.getDuration());
        final String forKey = artist + "\n" + title + "\n" + seconds;
        if (forKey.equals(lyricsFor)) {
            return;
        }
        lyricsFor = forKey;
        lyricsView.showMessage(getString(R.string.SG_PlayerLyricsLoading));
        SolegramLyrics.load(title, artist, seconds, l -> {
            if (!forKey.equals(lyricsFor)) {
                return;
            }
            lyrics = l;
            if (l == null) {
                lyricsView.showMessage(getString(R.string.SG_PlayerLyricsNone));
            } else if (l.instrumental && l.lines.isEmpty()) {
                lyricsView.showMessage(getString(R.string.SG_PlayerLyricsInstrumental));
            } else {
                lyricsView.setLyrics(l);
                updateProgress();
            }
        });
    }

    // ------------------------------------------------------------------ menus

    private void showQueue() {
        final List<MessageObject> list = new ArrayList<>(MediaController.getInstance().getPlaylist());
        final BottomSheet sheet = new BottomSheet(getContext(), false);
        final LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, dp(8), 0, dp(12));
        final TextView head = new TextView(getContext());
        head.setText(getString(R.string.SG_PlayerQueue));
        head.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        head.setTypeface(AndroidUtilities.bold());
        head.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        column.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 8, 20, 8));
        final MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
        final int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        for (MessageObject m : list) {
            final LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(20), dp(10), dp(20), dp(10));
            row.setBackground(Theme.getSelectorDrawable(false));
            final boolean isPlaying = playing != null && playing.getId() == m.getId() && playing.getDialogId() == m.getDialogId();
            final TextView t = new TextView(getContext());
            t.setText(m.getMusicTitle());
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            t.setTextColor(isPlaying ? accent : Theme.getColor(Theme.key_dialogTextBlack));
            t.setTypeface(isPlaying ? AndroidUtilities.bold() : null);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(t);
            final TextView a = new TextView(getContext());
            a.setText(m.getMusicAuthor());
            a.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            a.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            a.setSingleLine();
            a.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(a);
            row.setOnClickListener(v -> {
                MediaController.getInstance().playMessage(m);
                sheet.dismiss();
            });
            column.addView(row);
        }
        final ScrollView scroll = new ScrollView(getContext());
        scroll.addView(column);
        sheet.setCustomView(scroll);
        sheet.show();
    }

    private void showLookMenu() {
        final Context context = getContext();
        final BottomSheet sheet = new BottomSheet(context, false);
        final LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, dp(8), 0, dp(16));
        final TextView head = new TextView(context);
        head.setText(getString(R.string.SG_PlayerLook));
        head.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        head.setTypeface(AndroidUtilities.bold());
        head.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        column.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 8, 20, 4));
        chipRow(column, R.string.SG_PlayerBackground, new int[]{R.string.SG_PlayerBgCover, R.string.SG_PlayerBgGradient, R.string.SG_PlayerBgDark}, () -> bgStyle, i -> {
            bgStyle = i;
            background.invalidate();
            sgGlassChanged();
        });
        chipRow(column, R.string.SG_PlayerCover, new int[]{R.string.SG_PlayerCoverSquare, R.string.SG_PlayerCoverRound, R.string.SG_PlayerCoverVinyl}, () -> coverStyle, i -> {
            coverStyle = i;
            cover.invalidate();
        });
        chipRow(column, R.string.SG_PlayerOpenWith, new int[]{R.string.SG_PlayerOpenCover, R.string.SG_PlayerOpenLyrics}, () -> lyricsFirst ? 1 : 0, i -> lyricsFirst = i == 1);
        final ScrollView scroll = new ScrollView(context);
        scroll.addView(column);
        sheet.setCustomView(scroll);
        sheet.show();
    }

    private interface IntGetter {
        int get();
    }

    private void chipRow(LinearLayout column, int title, int[] names, IntGetter selected, Utilities.Callback<Integer> pick) {
        final Context context = column.getContext();
        final TextView label = new TextView(context);
        label.setText(getString(title));
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        label.setTypeface(AndroidUtilities.bold());
        label.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        column.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 14, 20, 8));
        final HorizontalScrollView h = new HorizontalScrollView(context);
        h.setHorizontalScrollBarEnabled(false);
        h.setClipToPadding(false);
        h.setPadding(dp(16), 0, dp(16), 0);
        final LinearLayout row = new LinearLayout(context);
        h.addView(row);
        column.addView(h);
        final Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            row.removeAllViews();
            final int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
            final int text = Theme.getColor(Theme.key_dialogTextBlack);
            for (int i = 0; i < names.length; i++) {
                final int index = i;
                final TextView chip = new TextView(context);
                chip.setText(getString(names[i]));
                chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(14), 0, dp(14), 0);
                final GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(18));
                final boolean on = selected.get() == i;
                bg.setColor(on ? accent : Theme.multAlpha(text, 0.07f));
                chip.setTextColor(on ? Color.WHITE : text);
                chip.setTypeface(on ? AndroidUtilities.bold() : null);
                chip.setBackground(bg);
                chip.setOnClickListener(v -> {
                    pick.run(index);
                    saveLook();
                    fill[0].run();
                });
                row.addView(chip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 36, 3, 0, 3, 0));
            }
        };
        fill[0].run();
    }

    // ------------------------------------------------------------------ views

    private class BackgroundView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint shade = new Paint();
        private final android.graphics.Matrix matrix = new android.graphics.Matrix();

        BackgroundView(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            paintBackground(canvas, getWidth(), getHeight());
        }

        /** The background as drawn on the screen (also what the glass buttons refract). */
        // shaders made once per size / colours / style (the glass buttons paint this many times a frame)
        private Shader shaderMain, shaderShade;
        private long shaderKey = Long.MIN_VALUE;

        private void ensureShaders(int w, int h) {
            final long key = ((long) w * 31 + h) * 31 * 31 * 31 + ((long) tint * 31 + tint2) * 31 + bgStyle;
            if (key == shaderKey && shaderMain != null) {
                return;
            }
            shaderKey = key;
            if (bgStyle == BG_DARK) {
                shaderMain = new RadialGradient(w / 2f, h * 0.3f, Math.max(1, w), ColorUtils.setAlphaComponent(tint, 0x55), 0, Shader.TileMode.CLAMP);
            } else {
                shaderMain = new LinearGradient(0, 0, w * 0.4f, Math.max(1, h), tint, tint2, Shader.TileMode.CLAMP);
            }
            shaderShade = new LinearGradient(0, 0, 0, Math.max(1, h), new int[]{0x59000000, 0x40000000, 0xB3000000}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }

        void paintBackground(Canvas canvas, int w, int h) {
            ensureShaders(w, h);
            if (bgStyle == BG_DARK) {
                canvas.drawColor(0xFF0E0E12);
                paint.setShader(shaderMain);
                canvas.drawRect(0, 0, w, h, paint);
                paint.setShader(null);
                return;
            }
            if (bgStyle == BG_COVER && blurred != null && !blurred.isRecycled()) {
                final float s = Math.max(w, h) / (float) blurred.getWidth() * 1.25f;
                matrix.reset();
                matrix.postScale(s, s);
                matrix.postTranslate((w - blurred.getWidth() * s) / 2f, (h - blurred.getHeight() * s) / 2f);
                canvas.drawBitmap(blurred, matrix, paint);
                shade.setShader(shaderShade);
                canvas.drawRect(0, 0, w, h, shade);
                return;
            }
            paint.setShader(shaderMain);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
    }

    private class CoverView extends View {
        final ImageReceiver image = new ImageReceiver(this);
        private android.graphics.drawable.Drawable noteIcon;
        private LinearGradient recordLight;
        private final android.graphics.Matrix recordLightMatrix = new android.graphics.Matrix();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private boolean playing;
        private float spin;
        private float lift = 1f;
        private long last;

        CoverView(Context context) {
            super(context);
            image.setRoundRadius(dp(14));
            image.setDelegate((receiver, set, thumb, memCache) -> {
                if (set && receiver.getBitmap() != null) {
                    setCoverBitmap(receiver.getBitmap());
                }
            });
            image.onAttachedToWindow();
        }

        void setPlaying(boolean playing) {
            this.playing = playing;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final long now = SystemClock.elapsedRealtime();
            final float dt = last == 0 ? 16 : Math.min(64, now - last);
            last = now;
            // the cover sits a little smaller while paused, and the record turns while playing
            final float targetLift = playing ? 1f : 0.88f;
            boolean again = false;
            if (Math.abs(lift - targetLift) > 0.001f) {
                lift += (targetLift - lift) * Math.min(1f, dt / 140f);
                again = true;
            }
            final float size = Math.min(getWidth(), getHeight()) * lift;
            final float cx = getWidth() / 2f, cy = getHeight() / 2f;
            rect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);

            if (coverStyle == COVER_VINYL) {
                if (playing) {
                    spin = (spin + dt * 0.03f) % 360f;
                    again = true;
                }
                paint.setColor(0xFF121214);
                canvas.drawCircle(cx, cy, size / 2f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1, dp(0.6f)));
                for (int i = 0; i < 9; i++) {
                    paint.setColor(i % 2 == 0 ? 0x22FFFFFF : 0x14FFFFFF);
                    canvas.drawCircle(cx, cy, size / 2f * (0.52f + i * 0.052f), paint);
                }
                paint.setStyle(Paint.Style.FILL);
                // the light on the record
                if (recordLight == null) {
                    // one shader over the unit square, placed by its matrix (the record turns every frame)
                    recordLight = new LinearGradient(0, 0, 1, 1,
                        new int[]{0x00FFFFFF, 0x1AFFFFFF, 0x00FFFFFF, 0x14FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
                }
                recordLightMatrix.reset();
                recordLightMatrix.postScale(rect.width(), rect.height());
                recordLightMatrix.postTranslate(rect.left, rect.top);
                recordLight.setLocalMatrix(recordLightMatrix);
                paint.setShader(recordLight);
                canvas.drawCircle(cx, cy, size / 2f, paint);
                paint.setShader(null);
                canvas.save();
                canvas.rotate(spin, cx, cy);
                final float label = size * 0.46f;
                image.setRoundRadius((int) (label / 2f));
                image.setImageCoords(cx - label / 2f, cy - label / 2f, label, label);
                image.draw(canvas);
                canvas.restore();
                paint.setColor(0xFF121214);
                canvas.drawCircle(cx, cy, size * 0.025f, paint);
            } else {
                image.setRoundRadius(coverStyle == COVER_ROUND ? (int) (size / 2f) : dp(18));
                image.setImageCoords(rect.left, rect.top, rect.width(), rect.height());
                if (!image.hasImageSet()) {
                    paint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom, ColorUtils.blendARGB(tint, Color.WHITE, 0.2f), tint2, Shader.TileMode.CLAMP));
                    if (coverStyle == COVER_ROUND) {
                        canvas.drawCircle(cx, cy, size / 2f, paint);
                    } else {
                        canvas.drawRoundRect(rect, dp(18), dp(18), paint);
                    }
                    paint.setShader(null);
                    if (noteIcon == null) {
                        // made once: the record turns every frame while playing
                        noteIcon = getContext().getResources().getDrawable(R.drawable.files_music).mutate();
                        noteIcon.setColorFilter(new android.graphics.PorterDuffColorFilter(0x99FFFFFF, android.graphics.PorterDuff.Mode.SRC_IN));
                    }
                    final android.graphics.drawable.Drawable note = noteIcon;
                    final int ns = (int) (size * 0.3f);
                    note.setBounds((int) (cx - ns / 2f), (int) (cy - ns / 2f), (int) (cx + ns / 2f), (int) (cy + ns / 2f));
                    note.draw(canvas);
                } else {
                    image.draw(canvas);
                }
            }
            if (again) {
                com.solegram.messenger.SolegramPower.nextFrame(this);
            } else {
                last = 0;
            }
        }
    }

    /**
     * A lyrics line that lights up letter by letter as it is sung (karaoke). The letters' times come from
     * {@link SolegramLyrics.Line#letterStart}: the source's own word timing where it has one (spread over the letters
     * as they are sung: short consonants, held vowels), else the line's time spread by syllables. The song's position
     * runs on between the player's reports (smooth at the screen's rate) and never steps back except on a seek.
     */
    private class KaraokeText extends TextView {
        SolegramLyrics.Line timing;
        private boolean active;
        private LinearGradient head;
        private final android.graphics.Matrix headMatrix = new android.graphics.Matrix();
        /** The light's place in letters, eased toward the song (no jumps from a short consonant to a long vowel). */
        private float smooth = -1;
        private long smoothAt;

        KaraokeText(Context context) {
            super(context);
        }

        void setActive(boolean on) {
            if (active != on) {
                active = on;
                smooth = -1;
                invalidate();
            }
        }

        /** The light runs a little ahead of the reported position: seen in step with the voice, not after it. */
        private static final long LEAD_MS = 140;
        /** How fast the light follows the song (ms): soft without lagging. */
        private static final float FOLLOW_MS = 55f;

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            final LyricsView owner = lyricsView;
            final android.text.Layout layout = getLayout();
            if (!active || timing == null || layout == null || owner == null || owner.baseMs < 0) {
                super.onDraw(canvas);
                return;
            }
            final boolean playing = !MediaController.getInstance().isMessagePaused();
            long ms = owner.baseMs + (playing ? Math.min(1500, SystemClock.uptimeMillis() - owner.baseAt) : 0);
            // the reports jitter a little: never step back unless it is a real jump (a seek)
            if (owner.shownMs >= 0 && ms < owner.shownMs && owner.shownMs - ms < 400) {
                ms = owner.shownMs;
            }
            owner.shownMs = ms;
            final float target = timing.sungAt(ms + LEAD_MS);
            final long nowUp = SystemClock.uptimeMillis();
            if (smooth < 0 || target < smooth - 1.5f || target > smooth + 12f || !playing) {
                smooth = target; // first frame, a seek or a pause: no gliding
            } else {
                final float dt = Math.min(64, Math.max(0, nowUp - smoothAt));
                smooth += (target - smooth) * (1f - (float) Math.exp(-dt / FOLLOW_MS));
                if (Math.abs(target - smooth) < 0.02f) {
                    smooth = target; // arrived (an endless approach would keep redrawing and never light the last letter)
                }
            }
            smoothAt = nowUp;
            final float sung = smooth;
            final int n = layout.getText().length();
            final android.text.TextPaint paint = getPaint();
            final int was = paint.getColor();
            canvas.save();
            canvas.translate(getCompoundPaddingLeft(), getExtendedPaddingTop());
            // the line in a dim white, then what is sung in full white with a soft edge right at the letter being sung
            paint.setColor(0x6BFFFFFF);
            layout.draw(canvas);
            paint.setColor(Color.WHITE);
            if (sung > 0) {
                final int k = Math.min(n - 1, (int) sung);
                final float f = sung >= n ? 1f : sung - k;
                final int lineK = layout.getLineForOffset(k);
                final boolean rtl = layout.getParagraphDirection(lineK) < 0;
                final float x0 = layout.getPrimaryHorizontal(k);
                final float x1 = k + 1 < layout.getLineEnd(lineK) ? layout.getPrimaryHorizontal(k + 1) : (rtl ? layout.getLineLeft(lineK) : layout.getLineRight(lineK));
                final float hx = x0 + (x1 - x0) * f;
                final int w = getWidth();
                // lines above the one being sung: all lit
                if (lineK > 0) {
                    canvas.save();
                    canvas.clipRect(-dp(8), -dp(8), w + dp(8), layout.getLineTop(lineK));
                    layout.draw(canvas);
                    canvas.restore();
                }
                canvas.save();
                canvas.clipRect(-dp(8), layout.getLineTop(lineK), w + dp(8), layout.getLineBottom(lineK));
                if (sung >= n) {
                    layout.draw(canvas);
                } else {
                    // a wide soft edge, most of it already lit: the letter being sung brightens gradually
                    final float feather = dp(26);
                    if (head == null) {
                        head = new LinearGradient(0, 0, 1, 0, new int[]{Color.WHITE, 0xB3FFFFFF, 0x00FFFFFF},
                            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
                    }
                    headMatrix.setScale(rtl ? -feather : feather, 1f);
                    headMatrix.postTranslate(rtl ? hx + feather * 0.65f : hx - feather * 0.65f, 0);
                    head.setLocalMatrix(headMatrix);
                    paint.setShader(head);
                    layout.draw(canvas);
                    paint.setShader(null);
                }
                canvas.restore();
            }
            paint.setColor(was);
            canvas.restore();
            if (playing && (sung < n || Math.abs(target - smooth) > 0.01f)) {
                postInvalidateOnAnimation();
            }
        }
    }

    /** Lyrics, Spotify-like: big lines, the one being sung bright and kept in the middle; tap a line to jump to it. */
    private class LyricsView extends ScrollView {
        private final LinearLayout column;
        private final ArrayList<TextView> lines = new ArrayList<>();
        /** The song's position as last reported, and when (uptime): the karaoke runs on between the reports. */
        private long baseMs = -1, baseAt;
        private long shownMs = -1;
        private SolegramLyrics.Lyrics shown;
        private int currentLine = -2;
        private long userScrolledAt;

        LyricsView(Context context) {
            super(context);
            setVerticalScrollBarEnabled(false);
            setVerticalFadingEdgeEnabled(true);
            setFadingEdgeLength(dp(48));
            column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(0, dp(40), 0, dp(120));
            addView(column);
        }

        // the middle of the player doesn't clip its children (so buttons' glow isn't cut), so the lyrics clip
        // themselves to their own area: they scroll under the cover's place, never over the title and controls
        @Override
        public void draw(android.graphics.Canvas canvas) {
            canvas.save();
            canvas.clipRect(getScrollX(), getScrollY(), getScrollX() + getWidth(), getScrollY() + getHeight());
            super.draw(canvas);
            canvas.restore();
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_MOVE) {
                userScrolledAt = SystemClock.elapsedRealtime();
            }
            return super.onTouchEvent(ev);
        }

        void showMessage(String text) {
            if (glide != null) {
                glide.cancel();
            }
            shown = null;
            lines.clear();
            column.removeAllViews();
            final TextView t = line(text);
            t.setAlpha(0.7f);
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
            column.addView(t, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, dp(30), 0, 0));
        }

        void setLyrics(SolegramLyrics.Lyrics l) {
            if (glide != null) {
                glide.cancel(); // a glide of the last song's lyrics must not scroll the new ones
            }
            shown = l;
            lines.clear();
            column.removeAllViews();
            currentLine = -2;
            baseMs = shownMs = -1;
            for (SolegramLyrics.Line ln : l.lines) {
                final TextView t = line(TextUtils.isEmpty(ln.text) ? "♪" : ln.text);
                if (t instanceof KaraokeText && !TextUtils.isEmpty(ln.text) && ln.letterStart != null) {
                    ((KaraokeText) t).timing = ln;
                }
                t.setAlpha(l.synced ? 0.38f : 0.9f);
                if (l.synced && ln.time >= 0) {
                    t.setOnClickListener(v -> {
                        final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
                        if (mo != null && mo.getDuration() > 0) {
                            MediaController.getInstance().seekToProgress(mo, (float) Math.min(1.0, ln.time / 1000.0 / mo.getDuration()));
                            userScrolledAt = 0;
                        }
                    });
                }
                lines.add(t);
                column.addView(t, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 7, 0, 7));
            }
            final TextView source = new TextView(getContext());
            source.setText(getString(l.synced ? R.string.SG_PlayerLyricsSource : R.string.SG_PlayerLyricsPlain));
            source.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            source.setTextColor(0x80FFFFFF);
            column.addView(source, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 0, 0));
            scrollTo(0, 0);
        }

        private TextView line(String text) {
            final TextView t = new KaraokeText(getContext());
            t.setText(text);
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 25);
            t.setTypeface(AndroidUtilities.bold());
            t.setTextColor(Color.WHITE);
            t.setLineSpacing(dp(2), 1f);
            t.setPivotX(0);
            return t;
        }

        private android.animation.ValueAnimator glide;

        /** A long, soft scroll to the line being sung (ScrollView's own smooth scroll is short and abrupt). */
        private void glideTo(int target) {
            if (glide != null) {
                glide.cancel();
            }
            final int from = getScrollY();
            if (Math.abs(target - from) < 2) {
                return;
            }
            glide = android.animation.ValueAnimator.ofFloat(0f, 1f);
            glide.setDuration(Math.min(900, 420 + Math.abs(target - from) / 3));
            glide.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            glide.addUpdateListener(a -> {
                if (SystemClock.elapsedRealtime() - userScrolledAt < 3500) {
                    a.cancel(); // the person scrolls: leave them be
                    return;
                }
                scrollTo(0, (int) (from + (target - from) * (float) a.getAnimatedValue()));
            });
            glide.start();
        }

        void setTime(long ms) {
            if (shown == null || !shown.synced) {
                return;
            }
            baseMs = ms;
            baseAt = SystemClock.uptimeMillis();
            final int at = shown.lineAt(ms);
            if (at >= 0 && at < lines.size()) {
                lines.get(at).invalidate();
            }
            if (at == currentLine) {
                return;
            }
            currentLine = at;
            for (int i = 0; i < lines.size(); i++) {
                final TextView t = lines.get(i);
                final boolean on = i == at;
                if (t instanceof KaraokeText) {
                    ((KaraokeText) t).setActive(on);
                }
                t.animate().alpha(on ? 1f : i < at ? 0.32f : 0.42f).scaleX(on ? 1.035f : 1f).scaleY(on ? 1.035f : 1f)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).setDuration(520).start();
            }
            if (at >= 0 && at < lines.size() && SystemClock.elapsedRealtime() - userScrolledAt > 3500) {
                final TextView t = lines.get(at);
                final int target = Math.max(0, t.getTop() + column.getTop() - getHeight() / 3);
                glideTo(target);
            }
        }
    }

    // ------------------------------------------------------------------ Material glass (buttons of the player)

    private final int[] sgLocA = new int[2], sgLocB = new int[2];
    private final Path sgGlassPath = new Path();
    private final Paint sgFill = new Paint(Paint.ANTI_ALIAS_FLAG), sgRim = new Paint(Paint.ANTI_ALIAS_FLAG), sgLight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LinearGradient sgTopGlow, sgBottomShade, sgRimGrad, sgStreak;
    private RadialGradient sgLightGrad;
    private final android.graphics.Matrix sgM = new android.graphics.Matrix();

    private final java.util.ArrayList<GlassChip> sgChips = new java.util.ArrayList<>();

    private void sgGlassChanged() {
        if (sgControlsView != null) {
            sgControlsView.invalidate();
        }
        for (GlassChip c : sgChips) {
            c.invalidateSelf();
            c.host.invalidate();
        }
    }

    private void sgChip(ImageView v, boolean on) {
        if (v.getBackground() instanceof GlassChip) {
            ((GlassChip) v.getBackground()).setOn(on);
        }
    }

    /** The glass's tone: the cover's colour as a light container (deep = the strong one under white icons). */
    private int sgTone(boolean deep) {
        return deep ? ColorUtils.blendARGB(tint, Color.WHITE, 0.24f) : ColorUtils.blendARGB(tint, Color.WHITE, 0.66f);
    }

    /** A dark icon for light glass, in the cover's hue. */
    private int sgIconOnLight() {
        return ColorUtils.blendARGB(tint, Color.BLACK, 0.45f);
    }

    /**
     * One piece of Material glass: what is behind (the player's background) a little magnified, the tone over it, a soft
     * light at the top, a shade at the bottom, a faint streak, a light rim, and the finger's light.
     */
    private void sgDrawGlass(Canvas canvas, View host, RectF r, float radius, boolean deep, float alpha, float lx, float ly, float light) {
        if (r.width() < 1 || r.height() < 1) {
            return;
        }
        sgGlassPath.rewind();
        sgGlassPath.addRoundRect(r, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(sgGlassPath);
        // the refraction: the background under the glass, magnified about its centre (a thick lens)
        if (background != null && background.getWidth() > 0) {
            host.getLocationInWindow(sgLocA);
            background.getLocationInWindow(sgLocB);
            final float dx = sgLocA[0] - sgLocB[0], dy = sgLocA[1] - sgLocB[1];
            canvas.save();
            canvas.scale(1.12f, 1.12f, r.centerX(), r.centerY());
            canvas.translate(-dx, -dy);
            background.paintBackground(canvas, background.getWidth(), background.getHeight());
            canvas.restore();
        }
        final int tone = sgTone(deep);
        sgFill.setShader(null);
        sgFill.setColor(ColorUtils.setAlphaComponent(tone, Math.round((deep ? 0xC4 : 0x9E) * alpha)));
        canvas.drawRect(r, sgFill);
        if (sgTopGlow == null) {
            sgTopGlow = new LinearGradient(0, 0, 0, 1, new int[]{0x38FFFFFF, 0x0CFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.35f, 0.6f}, Shader.TileMode.CLAMP);
            sgBottomShade = new LinearGradient(0, 0, 0, 1, new int[]{0x00000000, 0x00000000, 0x1C000000}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
            sgRimGrad = new LinearGradient(0, 0, 0, 1, new int[]{0xA6FFFFFF, 0x30FFFFFF, 0x1AFFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            sgStreak = new LinearGradient(0, 0, 1, 1, new int[]{0x00FFFFFF, 0x10FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x0AFFFFFF, 0x00FFFFFF},
                new float[]{0.12f, 0.24f, 0.36f, 0.56f, 0.64f, 0.72f}, Shader.TileMode.CLAMP);
            sgLightGrad = new RadialGradient(0, 0, 1, new int[]{0x70FFFFFF, 0x24FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        sgM.setScale(1, r.height());
        sgM.postTranslate(r.left, r.top);
        sgTopGlow.setLocalMatrix(sgM);
        sgFill.setColor(Color.WHITE);
        sgFill.setAlpha(Math.round(255 * alpha));
        sgFill.setShader(sgTopGlow);
        canvas.drawRect(r, sgFill);
        sgBottomShade.setLocalMatrix(sgM);
        sgFill.setShader(sgBottomShade);
        canvas.drawRect(r, sgFill);
        sgM.setScale(r.width(), r.height());
        sgM.postTranslate(r.left, r.top);
        sgStreak.setLocalMatrix(sgM);
        sgFill.setShader(sgStreak);
        canvas.drawRect(r, sgFill);
        sgFill.setShader(null);
        if (light > 0.004f) {
            final float lr = Math.max(r.width(), r.height()) * 0.6f;
            sgM.setScale(lr, lr);
            sgM.postTranslate(lx, ly);
            sgLightGrad.setLocalMatrix(sgM);
            sgLight.setShader(sgLightGrad);
            sgLight.setAlpha(Math.round(255 * light * alpha));
            canvas.drawCircle(lx, ly, lr, sgLight);
        }
        canvas.restore();
        // the rim: bright at the top, faint at the bottom
        final float sw = AndroidUtilities.dpf2(1.1f);
        sgM.setScale(1, r.height());
        sgM.postTranslate(r.left, r.top);
        sgRimGrad.setLocalMatrix(sgM);
        sgRim.setStyle(Paint.Style.STROKE);
        sgRim.setStrokeWidth(sw);
        sgRim.setShader(sgRimGrad);
        sgRim.setAlpha(Math.round(255 * alpha));
        final float in = sw / 2f;
        final float rr = Math.max(0, radius - in);
        canvas.drawRoundRect(r.left + in, r.top + in, r.right - in, r.bottom - in, rr, rr, sgRim);
    }

    /** A round glass chip behind an icon button (light glass; brighter when its mode is on). */
    private class GlassChip extends android.graphics.drawable.Drawable {
        final View host;
        private final RectF rect = new RectF();
        private boolean on;
        private float scale = 1f;
        private ValueAnimator anim;

        void press(boolean down) {
            if (anim != null) {
                anim.cancel();
            }
            anim = ValueAnimator.ofFloat(scale, down ? 1.1f : 1f);
            anim.setDuration(down ? 140 : 420);
            anim.setInterpolator(down ? CubicBezierInterpolator.EASE_OUT : new android.view.animation.OvershootInterpolator(2.6f));
            anim.addUpdateListener(a -> {
                scale = (float) a.getAnimatedValue();
                invalidateSelf();
                host.invalidate();
            });
            anim.start();
        }

        GlassChip(View host) {
            this.host = host;
        }

        void setOn(boolean on) {
            if (this.on != on) {
                this.on = on;
                invalidateSelf();
            }
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            final android.graphics.Rect b = getBounds();
            final float d = (Math.min(b.width(), b.height()) - dp(4)) * scale;
            rect.set(b.centerX() - d / 2f, b.centerY() - d / 2f, b.centerX() + d / 2f, b.centerY() + d / 2f);
            sgDrawGlass(canvas, host, rect, d / 2f, false, on ? 0.62f : 0.4f, 0, 0, 0);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Previous / play-pause / next as Material glass: side pills and a rounded square in the middle (a wide pill while
     * paused). Under the finger a button swells on a spring and changes its shape (a pill gets squarer, the square
     * rounds into a pill), its neighbours make room, a soft light follows the finger; released, it springs back.
     */
    private class MaterialControls extends View {
        private static final float SIDE = 0.66f, MID_PLAY = 1.3f, MID_PAUSED = 1.6f;
        private final float[] wv = {SIDE, MID_PLAY, SIDE}, wvel = new float[3];
        private final float[] cv = {1f, 0.46f, 1f}, cvel = new float[3];
        private final float[] hv = {1f, 1f, 1f}, hvel = new float[3];
        private final RectF[] rects = {new RectF(), new RectF(), new RectF()};
        private final android.graphics.drawable.Drawable prevIcon, nextIcon;
        private boolean paused;
        private int pressed = -1;
        private float lightX, lightY, light, lightVel;
        private long lastFrame;
        private boolean moving;

        MaterialControls(Context context) {
            super(context);
            prevIcon = context.getResources().getDrawable(R.drawable.sg_player_prev).mutate();
            nextIcon = context.getResources().getDrawable(R.drawable.sg_player_next).mutate();
            playDrawable.setCallback(this);
            setContentDescription(getString(R.string.SG_PlayerNowPlaying));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setFocusable(true);
            // TalkBack: previous / play-pause / next as actions of this one view
            setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.sg_player_prev_action, getString(R.string.AccDescrPrevious)));
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
                        getString(paused ? R.string.AccActionPlay : R.string.AccActionPause)));
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.sg_player_next_action, getString(R.string.Next)));
                }

                @Override
                public boolean performAccessibilityAction(View host, int action, Bundle args) {
                    if (action == R.id.sg_player_prev_action) {
                        click(0);
                        return true;
                    }
                    if (action == R.id.sg_player_next_action) {
                        click(2);
                        return true;
                    }
                    if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK) {
                        click(1);
                        return true;
                    }
                    return super.performAccessibilityAction(host, action, args);
                }
            });
        }

        @Override
        protected boolean verifyDrawable(@NonNull android.graphics.drawable.Drawable who) {
            return who == playDrawable || super.verifyDrawable(who);
        }

        void setPaused(boolean paused, boolean animated) {
            this.paused = paused;
            if (!animated) {
                for (int i = 0; i < 3; i++) {
                    wv[i] = targetW(i);
                    cv[i] = targetC(i);
                    wvel[i] = cvel[i] = 0;
                }
            }
            kick();
        }

        private float targetW(int i) {
            float w = i == 1 ? (paused ? MID_PAUSED : MID_PLAY) : SIDE;
            if (pressed >= 0) {
                w *= i == pressed ? 1.24f : 0.88f;
            }
            return w;
        }

        private float targetC(int i) {
            final boolean round = i != 1 || paused;  // pills; the playing middle is a rounded square
            if (i == pressed) {
                return round ? 0.6f : 1f;            // the shape turns: a pill squarer, the square into a pill
            }
            return round ? 1f : 0.46f;
        }

        private void kick() {
            if (!moving) {
                lastFrame = 0; // a new motion from rest (while moving, the frame clock goes on)
            }
            moving = true;
            invalidate();
        }

        private float spring(float[] v, float[] vel, int i, float target, float dt, float k, float ratio) {
            final float d = 2f * ratio * (float) Math.sqrt(k);
            final float a = k * (target - v[i]) - d * vel[i];
            vel[i] += a * dt;
            v[i] += vel[i] * dt;
            return Math.abs(target - v[i]) + Math.abs(vel[i]) * 0.02f;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final long now = SystemClock.uptimeMillis();
            float dt = lastFrame == 0 ? 0.016f : Math.min(0.032f, (now - lastFrame) / 1000f);
            lastFrame = now;
            float rest = dt <= 0 && moving ? 1f : 0f; // two draws in one millisecond: the motion goes on
            // physics in small steps: steady on any refresh rate
            while (dt > 0) {
                final float step = Math.min(dt, 1 / 120f);
                dt -= step;
                rest = 0;
                for (int i = 0; i < 3; i++) {
                    final boolean in = i == pressed;
                    rest += spring(wv, wvel, i, targetW(i), step, in ? 620f : 340f, in ? 0.62f : 0.48f);
                    rest += spring(cv, cvel, i, targetC(i), step, in ? 520f : 300f, 0.55f);
                    rest += spring(hv, hvel, i, in ? 1.05f : 1f, step, in ? 620f : 340f, 0.5f);
                }
                final float lt = pressed >= 0 ? 1f : 0f;
                final float lk = pressed >= 0 ? 900f : 90f;
                lightVel += (lk * (lt - light) - 2f * (float) Math.sqrt(lk) * lightVel) * step;
                light = Math.max(0f, Math.min(1f, light + lightVel * step));
                if (pressed < 0 && light < 0.01f) {
                    light = 0;
                    lightVel = 0;
                }
                rest += Math.abs(lt - light) * (pressed >= 0 ? 1 : 0.2f) + (pressed < 0 && light > 0 ? 1 : 0);
            }
            layoutRects();
            for (int i = 0; i < 3; i++) {
                final RectF r = rects[i];
                final float radius = Math.min(r.width(), r.height()) / 2f * cv[i];
                final boolean deep = i == 1;
                final boolean lit = i == pressed || (pressed < 0 && light > 0.004f && i == lastPressed);
                sgDrawGlass(canvas, this, r, radius, deep, 1f, lightX, lightY, lit ? light : 0f);
                if (i == 1) {
                    final int s = dp(28);
                    playDrawable.setBounds((int) (r.centerX() - s / 2f), (int) (r.centerY() - s / 2f), (int) (r.centerX() + s / 2f), (int) (r.centerY() + s / 2f));
                    playDrawable.draw(canvas);
                } else {
                    final android.graphics.drawable.Drawable icon = i == 0 ? prevIcon : nextIcon;
                    final int ic = sgIconOnLight();
                    if (iconFilter == null || iconFilterColor != ic) {
                        iconFilterColor = ic;
                        iconFilter = new android.graphics.PorterDuffColorFilter(ic, android.graphics.PorterDuff.Mode.SRC_IN);
                    }
                    icon.setColorFilter(iconFilter);
                    final int s = Math.min(dp(30), (int) (Math.min(r.width(), r.height()) * 0.62f));
                    icon.setBounds((int) (r.centerX() - s / 2f), (int) (r.centerY() - s / 2f), (int) (r.centerX() + s / 2f), (int) (r.centerY() + s / 2f));
                    icon.draw(canvas);
                }
            }
            moving = rest > 0.002f;
            if (moving) {
                postInvalidateOnAnimation();
            } else {
                lastFrame = 0;
            }
        }

        private int lastPressed = -1;
        private android.graphics.ColorFilter iconFilter;
        private int iconFilterColor;

        private void layoutRects() {
            final float h = getHeight() - dp(6);
            final float gap = dp(8);
            float sum = wv[0] + wv[1] + wv[2];
            float unit = h;
            final float avail = getWidth() - 2 * gap;
            if (sum * unit > avail) {
                unit = avail / sum;
            }
            float x = (getWidth() - (sum * unit + 2 * gap)) / 2f;
            final float cy = getHeight() / 2f;
            // a narrow row: the buttons get lower too (half as much as narrower), so the side pills stay pills
            final float hk = h > 0 ? 0.5f + 0.5f * Math.min(1f, unit / h) : 1f;
            for (int i = 0; i < 3; i++) {
                final float w = wv[i] * unit;
                final float hh = h * hk * hv[i] / 2f;
                rects[i].set(x, cy - hh, x + w, cy + hh);
                x += w + gap;
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    layoutRects();
                    pressed = -1;
                    for (int i = 0; i < 3; i++) {
                        final RectF r = rects[i];
                        if (e.getX() >= r.left - dp(4) && e.getX() <= r.right + dp(4) && e.getY() >= r.top - dp(8) && e.getY() <= r.bottom + dp(8)) {
                            pressed = i;
                        }
                    }
                    if (pressed < 0) {
                        return false;
                    }
                    lastPressed = pressed;
                    lightX = e.getX();
                    lightY = e.getY();
                    getParent().requestDisallowInterceptTouchEvent(true);
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    kick();
                    return true;
                }
                case MotionEvent.ACTION_MOVE:
                    if (pressed >= 0) {
                        lightX = e.getX();
                        lightY = e.getY();
                        final RectF r = rects[pressed];
                        if (e.getX() < r.left - dp(24) || e.getX() > r.right + dp(24) || e.getY() < r.top - dp(32) || e.getY() > r.bottom + dp(32)) {
                            pressed = -1; // slid away: nothing happens
                        }
                        kick();
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    final int which = pressed;
                    pressed = -1;
                    kick();
                    if (which >= 0) {
                        click(which);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    pressed = -1;
                    kick();
                    return true;
            }
            return super.onTouchEvent(e);
        }

        private void click(int which) {
            final MessageObject mo = MediaController.getInstance().getPlayingMessageObject();
            if (which == 0) {
                MediaController.getInstance().playPreviousMessage();
            } else if (which == 2) {
                MediaController.getInstance().playNextMessage();
            } else if (mo != null) {
                if (MediaController.getInstance().isMessagePaused()) {
                    MediaController.getInstance().playMessage(mo);
                } else {
                    MediaController.getInstance().pauseMessage(mo);
                }
            }
        }
    }
}
