/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.media.MediaPlayer;
import android.os.Build;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.solegram.messenger.SolegramLaunchMedia;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;

import java.io.File;

/**
 * Plays the user's own launch animation over the app as it opens: a GIF / animated WebP (Android's own decoder, played
 * once) or a short video (no sound), in the middle of the screen or over all of it (cropped to fill). It ends with the
 * animation, after {@link SolegramLaunchMedia#MAX_SHOW_MS} at the latest, or at a tap, and fades away. When it can't
 * be played the logo animation is shown instead ({@code fallback}).
 */
final class SolegramLaunchMediaView extends FrameLayout {

    private boolean finishing;
    private MediaPlayer player;
    private Surface surface;

    /** @return the view to add, or null when the file can't be played here (then the default animation runs). */
    static View create(Context context, int background) {
        final File file = SolegramLaunchMedia.file();
        final int mode = SolegramLaunchMedia.mode();
        if (file == null || mode == SolegramLaunchMedia.MODE_DEFAULT) {
            return null;
        }
        final SolegramLaunchMediaView view = new SolegramLaunchMediaView(context, background);
        return view.load(file, mode == SolegramLaunchMedia.MODE_FULLSCREEN) ? view : null;
    }

    private SolegramLaunchMediaView(Context context, int background) {
        super(context);
        setBackgroundColor(background);
        setClickable(true);
        setOnClickListener(v -> finish()); // a tap skips it
        postDelayed(this::finish, SolegramLaunchMedia.MAX_SHOW_MS);
    }

    private boolean load(File file, boolean fullscreen) {
        final int size = Math.round(Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y) * 0.62f);
        final LayoutParams lp = fullscreen
            ? new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            : new LayoutParams(size, size, Gravity.CENTER);
        if (SolegramLaunchMedia.isVideo()) {
            return loadVideo(file, fullscreen, lp);
        }
        if (Build.VERSION.SDK_INT < 28) {
            return false; // animated images need Android 9's decoder; older phones show the logo animation
        }
        try {
            // decoded no bigger than the screen (a huge picture would be too large to draw and crash every start)
            final int maxW = Math.max(1, AndroidUtilities.displaySize.x), maxH = Math.max(1, AndroidUtilities.displaySize.y);
            final Drawable d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file), (dec, info, src) -> {
                final int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                final float k = Math.min(1f, Math.min(maxW / (float) Math.max(1, w), maxH / (float) Math.max(1, h)));
                if (k < 1f) {
                    dec.setTargetSize(Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)));
                }
            });
            final ImageView image = new ImageView(getContext());
            image.setScaleType(fullscreen ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
            image.setImageDrawable(d);
            addView(image, lp);
            if (d instanceof android.graphics.drawable.AnimatedImageDrawable) {
                final android.graphics.drawable.AnimatedImageDrawable a = (android.graphics.drawable.AnimatedImageDrawable) d;
                a.setRepeatCount(0); // once
                a.registerAnimationCallback(new android.graphics.drawable.Animatable2.AnimationCallback() {
                    @Override
                    public void onAnimationEnd(Drawable drawable) {
                        postDelayed(SolegramLaunchMediaView.this::finish, 120);
                    }
                });
                a.start();
            } else {
                postDelayed(this::finish, 1200); // a still picture: a moment, then the app
            }
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        }
    }

    private boolean loadVideo(File file, boolean fullscreen, LayoutParams lp) {
        final TextureView texture = new TextureView(getContext());
        addView(texture, lp);
        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                try {
                    surface = new Surface(st);
                    player = new MediaPlayer();
                    player.setDataSource(file.getAbsolutePath());
                    player.setSurface(surface);
                    player.setVolume(0f, 0f);
                    player.setOnVideoSizeChangedListener((mp, vw, vh) -> fit(texture, vw, vh, fullscreen));
                    player.setOnCompletionListener(mp -> finish());
                    player.setOnErrorListener((mp, what, extra) -> {
                        finish();
                        return true;
                    });
                    player.setOnPreparedListener(MediaPlayer::start);
                    player.prepareAsync();
                } catch (Throwable e) {
                    FileLog.e(e);
                    finish();
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                release();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
            }
        });
        return true;
    }

    /** Scales the video in its view: cropped to fill (full screen) or fitted inside (in the middle). */
    private static void fit(TextureView view, int vw, int vh, boolean crop) {
        if (vw <= 0 || vh <= 0 || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }
        final float w = view.getWidth(), h = view.getHeight();
        final float s = crop ? Math.max(w / vw, h / vh) : Math.min(w / vw, h / vh);
        final android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(vw * s / w, vh * s / h, w / 2f, h / 2f);
        view.setTransform(m);
        view.invalidate();
    }

    private void finish() {
        if (finishing) {
            return;
        }
        finishing = true;
        setClickable(false); // the app takes the touches back while it fades
        animate().alpha(0f).setDuration(260).withEndAction(() -> {
            release();
            if (getParent() instanceof ViewGroup) {
                ((ViewGroup) getParent()).removeView(this);
            }
        }).start();
    }

    private void release() {
        try {
            if (player != null) {
                player.release();
            }
        } catch (Throwable ignore) {
        }
        player = null;
        if (surface != null) {
            surface.release();
            surface = null;
        }
        for (int i = 0; i < getChildCount(); i++) {
            final View c = getChildAt(i);
            if (c instanceof ImageView && ((ImageView) c).getDrawable() instanceof Animatable) {
                ((Animatable) ((ImageView) c).getDrawable()).stop();
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        release();
    }
}
