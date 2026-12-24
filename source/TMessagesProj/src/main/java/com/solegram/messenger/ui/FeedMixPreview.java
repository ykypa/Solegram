/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import com.solegram.messenger.SolegramConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.ArrayList;

/**
 * A small picture of the Feed as the settings make it, drawn like the Feed itself: white rounded post cards on the
 * page, each with the channel's avatar, name and time, text lines, a photo (the first one a real picture), a repost
 * block, the views count. Posts of similar channels say «Similar channel» in their header, as in the Feed. Under it a
 * line with the shares of own and similar channels. A change cross-fades.
 */
public class FeedMixPreview extends View {

    private static final int HEIGHT_DP = 270;
    // res/drawable-nodpi/sg_feed_phone_top.webp: the top 1700 px of the Pixel 9 Pro emulator frame (1408 × 2974,
    // Android SDK device art, Apache 2.0) with its screen mask, scaled to 640 px wide; the screen's place in it
    private static final float FRAME_W = 640, FRAME_H = 773;
    private static final float SCREEN_L = 27.27f, SCREEN_T = 27.73f, SCREEN_R = 609.09f, SCREEN_RADIUS = 49.5f;
    private float scale = 0.55f;                          // the Feed drawn smaller in a phone-sized screen
    private static final int KIND_MEDIA = 0, KIND_TEXT = 1, KIND_REPOST = 2;
    // the kinds a typical channel posts, in a typical order
    private static final int[] OWN_PATTERN = {1, 0, 1, 2, 0, 0, 1, 0, 2, 1, 0, 1};
    private static final int[] REC_PATTERN = {0, 1, 2, 0, 1, 0};
    private static final int[] TONES = {0xFF5BA7F0, 0xFFF08A5B, 0xFF6CC77A, 0xFFB57BEA, 0xFFEFC15A, 0xFF59C5C9};

    /** One mini post: its kind, whether it comes from a similar channel, its avatar tone, and its look. */
    private static final class Slot {
        int kind;
        boolean rec;
        int tone;
        int seed;
        boolean cat;      // the first photo is the real picture
    }

    private ArrayList<Slot> now = new ArrayList<>(), before = new ArrayList<>();
    private int ownShare, beforeShare;
    private float fade = 1f;
    private ValueAnimator animator;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fadePaint = new Paint();
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint big = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint status = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF body = new RectF();
    private final RectF screen = new RectF();
    private Bitmap frame;
    private final float[] radii = new float[8];
    private final RectF rect = new RectF();
    private final RectF panel = new RectF();
    private final Path panelPath = new Path();
    private final Matrix matrix = new Matrix();
    private LinearGradient fadeShader;
    private int fadeColor, fadeH;
    private Bitmap cat;
    private BitmapShader catShader;

    public FeedMixPreview(Context context) {
        super(context);
        text.setTypeface(AndroidUtilities.bold());
        text.setTextSize(dp(13));
        small.setTextSize(dp(12.5f));
        big.setTypeface(AndroidUtilities.bold());
        big.setTextSize(dp(30));
        label.setTextSize(dp(14));
        status.setTypeface(AndroidUtilities.bold());
        status.setTextSize(dp(8.5f));
        try {
            frame = BitmapFactory.decodeResource(context.getResources(), R.drawable.sg_feed_phone_top);
        } catch (Throwable ignore) {
        }
        try {
            cat = BitmapFactory.decodeResource(context.getResources(), R.drawable.sg_feed_preview_cat);
            if (cat != null) {
                catShader = new BitmapShader(cat, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
        } catch (Throwable ignore) {
        }
        compute(now);
        ownShare = share(now);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(HEIGHT_DP), MeasureSpec.EXACTLY));
    }

    /** The settings changed: the new mix fades in over the old one. */
    public void refresh() {
        final ArrayList<Slot> next = new ArrayList<>();
        compute(next);
        if (same(next, now)) {
            return;
        }
        if (animator != null) {
            animator.cancel();
        }
        before = now;
        beforeShare = Math.round(beforeShare + (ownShare - beforeShare) * fade);
        now = next;
        ownShare = share(now);
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(240);
        animator.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        animator.addUpdateListener(a -> {
            fade = (float) a.getAnimatedValue();
            invalidate();
        });
        fade = 0f;
        animator.start();
    }

    private static boolean same(ArrayList<Slot> a, ArrayList<Slot> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).kind != b.get(i).kind || a.get(i).rec != b.get(i).rec || a.get(i).seed != b.get(i).seed) {
                return false;
            }
        }
        return true;
    }

    private static boolean wanted(int kind, int[] seen) {
        final int amount = kind == KIND_MEDIA ? SolegramConfig.feedMediaPosts : kind == KIND_TEXT ? SolegramConfig.feedTextPosts : SolegramConfig.feedReposts;
        seen[kind]++;
        if (amount == SolegramConfig.FEED_NONE) {
            return false;
        }
        return amount == SolegramConfig.FEED_ALL || (seen[kind] & 1) == 1;
    }

    /** The first posts of a Feed made by the same rule as FeedController.rebuild. */
    private static void compute(ArrayList<Slot> out) {
        final ArrayList<Slot> own = new ArrayList<>();
        final int[] seen = new int[3];
        for (int i = 0; own.size() < 30 && i < 400; i++) {
            final int kind = OWN_PATTERN[i % OWN_PATTERN.length];
            if (wanted(kind, seen)) {
                final Slot s = new Slot();
                s.kind = kind;
                s.tone = TONES[(i * 7 + 1) % TONES.length];
                s.seed = i * 2;
                own.add(s);
            }
        }
        final ArrayList<Slot> recs = new ArrayList<>();
        if (SolegramConfig.feedRecommendations) {
            final int[] recSeen = new int[3];
            final int total = SolegramConfig.feedRecChannels * SolegramConfig.feedRecPosts;
            for (int i = 0; recs.size() < Math.min(total, 30) && i < 400; i++) {
                final int kind = REC_PATTERN[i % REC_PATTERN.length];
                if (wanted(kind, recSeen)) {
                    final Slot s = new Slot();
                    s.kind = kind;
                    s.rec = true;
                    s.tone = TONES[(i * 5 + 3) % TONES.length];
                    s.seed = i * 2 + 1;
                    recs.add(s);
                }
            }
        }
        final int every = Math.max(1, SolegramConfig.feedRecEvery);
        int r = 0;
        for (int i = 0; i < own.size() && out.size() < 24; i++) {
            out.add(own.get(i));
            if ((i + 1) % every == 0 && r < recs.size() && out.size() < 24) {
                out.add(recs.get(r++));
            }
        }
        if (own.size() < every) {
            while (r < recs.size() && out.size() < 24) {
                out.add(recs.get(r++));
            }
        }
        for (Slot s : out) {
            if (s.kind == KIND_MEDIA) {
                s.cat = true; // the first photo of the Feed is the real one
                break;
            }
        }
    }

    private static int share(ArrayList<Slot> list) {
        if (list.isEmpty()) {
            return 100;
        }
        int own = 0;
        for (Slot s : list) {
            if (!s.rec) {
                own++;
            }
        }
        return Math.round(own * 100f / list.size());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        final int page = Theme.getColor(Theme.key_windowBackgroundGray);
        final int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        final int grey = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        final int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4);
        final int bg = Theme.getColor(Theme.key_windowBackgroundWhite);
        canvas.drawColor(bg);

        // the top of a real Pixel 9 Pro (the emulator's device frame, its screen + camera hole + bezel in one picture);
        // its lower part goes into the dark; phone + shares centred as one group
        final float phoneW = Math.min(dp(200), w * 0.5f);
        final String widest = "100%";
        final float numbersW = Math.max(big.measureText(widest), Math.max(label.measureText(getString(R.string.SG_FeedPreviewOwn)), label.measureText(getString(R.string.SG_FeedPreviewRec))));
        final float gap = dp(30);
        final float groupW = phoneW + gap + Math.min(numbersW, w - phoneW - gap - dp(40));
        final float left = Math.max(dp(20), (w - groupW) / 2f), top = dp(18);
        final float k = phoneW / FRAME_W;
        body.set(left, top, left + phoneW, top + FRAME_H * k);
        screen.set(left + SCREEN_L * k, top + SCREEN_T * k, left + SCREEN_R * k, top + FRAME_H * k);
        final float screenR = SCREEN_RADIUS * k;

        panelPath.rewind();
        radii[0] = radii[1] = radii[2] = radii[3] = screenR;
        panelPath.addRoundRect(screen, radii, Path.Direction.CW);
        paint.setShader(null);
        paint.setColor(page);
        canvas.drawPath(panelPath, paint);
        canvas.save();
        canvas.clipPath(panelPath);
        // the screen's own status bar, as the phone shows it: 12:30, signal, Wi-Fi, battery (sizes of a 1280 px screen)
        final float u = screen.width() / 1280f;
        final float statusH = 150 * u;
        panel.set(screen.left, screen.top + statusH, screen.right, Math.min(screen.bottom, h));
        scale = panel.width() / dp(400);
        if (fade < 1f && !before.isEmpty()) {
            // the old Feed stays almost whole under the new one fading in (two half-faded ones would dip)
            drawFeed(canvas, before, 1f - fade * fade * fade);
        }
        drawFeed(canvas, now, fade);
        paint.setColor(page);
        canvas.drawRect(screen.left, screen.top, screen.right, panel.top, paint);
        status.setTextSize(50 * u);
        status.setColor(textColor);
        canvas.drawText("12:30", screen.left + 100 * u, screen.top + 98 * u, status);
        paint.setColor(textColor);
        final float o = -77 * u, sx = screen.left;
        for (int i = 0; i < 4; i++) {
            final float x0 = sx + (1050 * u + o) + i * 16 * u;
            canvas.drawRect(x0, screen.top + (92 - i * 12) * u, x0 + 10 * u, screen.top + 100 * u, paint);
        }
        final float wx = sx + 1150 * u + o, wy = screen.top + 100 * u;
        rect.set(wx - 44 * u, wy - 44 * u, wx + 44 * u, wy + 44 * u);
        canvas.drawArc(rect, 225, 90, true, paint);
        rect.set(sx + 1196 * u + o, screen.top + 74 * u, sx + 1250 * u + o, screen.top + 100 * u);
        canvas.drawRoundRect(rect, 6 * u, 6 * u, paint);
        canvas.restore();

        // the phone itself over its screen: bezel, frame, buttons, the camera hole
        if (frame != null) {
            rect.set(body);
            canvas.drawBitmap(frame, null, rect, imagePaint);
        }

        // the phone's lower part goes into the dark of the page
        // (fully dark by the end of the frame picture, whichever comes first: the view's bottom or the picture's)
        final float fadeEnd = Math.min(h, body.bottom);
        final float fadeTop = fadeEnd - dp(120);
        paint.setShader(null);
        paint.setColor(bg);
        canvas.drawRect(0, fadeEnd, w, h, paint);
        if (fadeShader == null || fadeColor != bg || fadeH != (int) (fadeEnd - fadeTop)) {
            fadeColor = bg;
            fadeH = (int) (fadeEnd - fadeTop);
            fadeShader = new LinearGradient(0, 0, 0, fadeH, new int[]{ColorUtils.setAlphaComponent(bg, 0), ColorUtils.setAlphaComponent(bg, 200), bg},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        }
        canvas.save();
        canvas.translate(0, fadeTop);
        fadePaint.setShader(fadeShader);
        canvas.drawRect(0, 0, w, fadeH, fadePaint);
        canvas.restore();

        if (now.isEmpty()) {
            return; // every kind hidden: no shares to show
        }
        // the shares: big numbers with their names, centred in the row
        final int share = Math.round(beforeShare + (ownShare - beforeShare) * fade);
        final float lx = body.right + gap;
        final boolean both = share < 100;
        final float block = -big.ascent() + big.descent() + dp(4) - label.ascent() + label.descent();
        final float between = dp(18);
        float by = h / 2f - (both ? block + between / 2f : block / 2f);
        shareBlock(canvas, lx, by, share + "%", getString(R.string.SG_FeedPreviewOwn), textColor, grey, w - lx - dp(12));
        if (both) {
            shareBlock(canvas, lx, by + block + between, (100 - share) + "%", getString(R.string.SG_FeedPreviewRec), accent, grey, w - lx - dp(12));
        }
    }

    private void shareBlock(Canvas canvas, float x, float y, String number, String name, int numberColor, int nameColor, float room) {
        if (room < dp(40)) {
            return;
        }
        big.setColor(numberColor);
        canvas.drawText(number, x, y - big.ascent(), big);
        label.setColor(nameColor);
        final CharSequence n = android.text.TextUtils.ellipsize(name, label, room, android.text.TextUtils.TruncateAt.END);
        canvas.drawText(n, 0, n.length(), x, y - big.ascent() + big.descent() + dp(4) - label.ascent(), label);
    }

    /** The posts as the Feed draws them, at {@link #scale}, from the panel's top left. */
    private void drawFeed(Canvas canvas, ArrayList<Slot> list, float alpha) {
        if (alpha <= 0f) {
            return;
        }
        final int card = Theme.getColor(Theme.key_windowBackgroundWhite);
        final int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        final int grey = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        final int a = (int) (255 * Math.max(0f, Math.min(1f, alpha)));
        canvas.save();
        canvas.translate(panel.left, panel.top);
        canvas.scale(scale, scale);
        final float vw = panel.width() / scale, vh = panel.height() / scale;
        final float cardLeft = dp(12), cardRight = vw - dp(12), pad = dp(14);
        final float inner = cardRight - cardLeft - 2 * pad;
        float y = dp(12);
        for (Slot s : list) {
            if (y > vh) {
                break;
            }
            final float x = cardLeft + pad;
            // what the card holds, top to bottom (the Feed's own sizes: avatar 40, text 15sp lines, media radius 14)
            float cy = y + pad + dp(40) + dp(10);
            final int lines = s.kind == KIND_TEXT ? 3 : s.kind == KIND_REPOST ? 1 : (s.seed % 3 == 0 ? 0 : 1);
            final float textH = lines * dp(21);
            final float repostH = s.kind == KIND_REPOST ? dp(58) : 0;
            final float mediaH = s.kind == KIND_MEDIA ? (s.cat && cat != null ? inner * 0.5f : inner * (0.42f + 0.06f * (s.seed % 3))) : 0;
            final float bottom = cy + textH + (textH > 0 ? dp(8) : 0) + repostH + (repostH > 0 ? dp(10) : 0) + mediaH + (mediaH > 0 ? dp(10) : 0) + dp(22);

            rect.set(cardLeft, y, cardRight, bottom);
            cardPaint.setColor(card);
            cardPaint.setAlpha(a);
            canvas.drawRoundRect(rect, dp(18), dp(18), cardPaint);

            // header: avatar, name, time («Similar channel · time» for a similar one)
            paint.setShader(null);
            paint.setColor(s.tone);
            paint.setAlpha(a);
            canvas.drawCircle(x + dp(20), y + pad + dp(20), dp(20), paint);
            bar(canvas, x + dp(50), y + pad + dp(5), dp(84 + 30 * (s.seed % 3)), dp(11), textColor, 0.82f, a);
            if (s.rec) {
                small.setColor(ColorUtils.setAlphaComponent(grey, a));
                canvas.drawText(getString(R.string.SG_FeedRecommended) + " · 14:32", x + dp(50), y + pad + dp(34), small);
            } else {
                bar(canvas, x + dp(50), y + pad + dp(25), dp(46), dp(8), grey, 0.55f, a);
            }

            // text lines
            for (int i = 0; i < lines; i++) {
                final float lw = i == lines - 1 && lines > 1 ? inner * (0.45f + 0.08f * (s.seed % 4)) : inner * (0.92f - 0.05f * ((s.seed + i) % 3));
                bar(canvas, x, cy + i * dp(21) + dp(4), lw, dp(10), textColor, 0.36f, a);
            }
            cy += textH + (textH > 0 ? dp(8) : 0);

            // a repost: a coloured bar on the left, the original channel and its words
            if (repostH > 0) {
                final int rc = TONES[(s.seed + 2) % TONES.length];
                rect.set(x, cy, x + inner, cy + repostH);
                paint.setColor(ColorUtils.setAlphaComponent(rc, a * 26 / 255));
                canvas.drawRoundRect(rect, dp(8), dp(8), paint);
                rect.set(x, cy, x + dp(3), cy + repostH);
                paint.setColor(ColorUtils.setAlphaComponent(rc, a));
                canvas.drawRoundRect(rect, dp(1.5f), dp(1.5f), paint);
                bar(canvas, x + dp(12), cy + dp(10), dp(92), dp(9), rc, 0.9f, a);
                bar(canvas, x + dp(12), cy + dp(27), inner * 0.78f, dp(8), textColor, 0.3f, a);
                bar(canvas, x + dp(12), cy + dp(41), inner * 0.5f, dp(8), textColor, 0.3f, a);
                cy += repostH + dp(10);
            }

            // a photo: the real picture for the first one, soft gradient «photos» for the others
            if (mediaH > 0) {
                rect.set(x, cy, x + inner, cy + mediaH);
                if (s.cat && catShader != null) {
                    final float k = Math.max(rect.width() / cat.getWidth(), rect.height() / cat.getHeight());
                    matrix.setScale(k, k);
                    // the crop keeps the face (a little above the picture's middle) in view
                    final float fy = Math.max(rect.bottom - cat.getHeight() * k, Math.min(rect.top, rect.centerY() - cat.getHeight() * k * 0.38f));
                    matrix.postTranslate(rect.centerX() - cat.getWidth() * k / 2f, fy);
                    catShader.setLocalMatrix(matrix);
                    imagePaint.setShader(catShader);
                    imagePaint.setAlpha(a);
                    canvas.drawRoundRect(rect, dp(14), dp(14), imagePaint);
                } else {
                    final int c1 = ColorUtils.blendARGB(s.tone, 0xFFFFFFFF, 0.25f), c2 = ColorUtils.blendARGB(TONES[(s.seed + 3) % TONES.length], 0xFF000000, 0.15f);
                    paint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom, c1, c2, Shader.TileMode.CLAMP));
                    paint.setAlpha(a);
                    canvas.drawRoundRect(rect, dp(14), dp(14), paint);
                    paint.setShader(null);
                    // a sun and hills
                    paint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, a * 150 / 255));
                    canvas.drawCircle(rect.right - rect.width() * 0.22f, rect.top + rect.height() * 0.3f, rect.height() * 0.1f, paint);
                    paint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, a * 70 / 255));
                    canvas.save();
                    canvas.clipRect(rect);
                    canvas.drawCircle(rect.left + rect.width() * 0.3f, rect.bottom + rect.height() * 0.35f, rect.height() * 0.7f, paint);
                    canvas.drawCircle(rect.left + rect.width() * 0.8f, rect.bottom + rect.height() * 0.45f, rect.height() * 0.65f, paint);
                    canvas.restore();
                }
                cy += mediaH + dp(10);
            }

            // footer: the views count on the right
            bar(canvas, cardRight - pad - dp(40), cy + dp(4), dp(40), dp(8), grey, 0.45f, a);
            paint.setColor(ColorUtils.setAlphaComponent(grey, a * 115 / 255));
            canvas.drawCircle(cardRight - pad - dp(52), cy + dp(8), dp(4.5f), paint);

            y = bottom + dp(14);
        }
        canvas.restore();
    }

    private void bar(Canvas canvas, float x, float y, float w, float h, int color, float alpha, int a) {
        rect.set(x, y, x + w, y + h);
        paint.setShader(null);
        paint.setColor(ColorUtils.setAlphaComponent(color, (int) (a * alpha * (color >>> 24) / 255f)));
        canvas.drawRoundRect(rect, h / 2f, h / 2f, paint);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) {
            animator.end();
        }
    }
}
