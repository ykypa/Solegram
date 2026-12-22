/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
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
 * A small picture of the Feed as the settings make it: a column of mini posts (photo / text / repost, similar channels
 * outlined in the accent with a «similar channel» label) on a page, fading out at the bottom, and a line saying how
 * much of the Feed is own channels and how much similar ones. Changes cross-fade.
 */
public class FeedMixPreview extends View {

    private static final int HEIGHT_DP = 232;
    private static final int KIND_MEDIA = 0, KIND_TEXT = 1, KIND_REPOST = 2;
    // the kinds a typical channel posts, in a typical order
    private static final int[] OWN_PATTERN = {0, 1, 0, 0, 2, 1, 0, 1, 2, 0, 0, 1};
    private static final int[] REC_PATTERN = {0, 1, 2, 0, 1, 0};

    /** One mini post: its kind, whether it comes from a similar channel, and its avatar tone. */
    private static final class Slot {
        int kind;
        boolean rec;
        int tone;
    }

    private ArrayList<Slot> now = new ArrayList<>(), before = new ArrayList<>();
    private int ownShare, beforeShare;
    private float fade = 1f;
    private ValueAnimator animator;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fadePaint = new Paint();
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF panel = new RectF();
    private final android.graphics.Path panelPath = new android.graphics.Path();
    private LinearGradient fadeShader;
    private int fadeColor, fadeH;

    private static final int[] TONES = {0xFF5BA7F0, 0xFFF08A5B, 0xFF6CC77A, 0xFFB57BEA, 0xFFEFC15A, 0xFF59C5C9};

    public FeedMixPreview(Context context) {
        super(context);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTypeface(AndroidUtilities.bold());
        text.setTextSize(dp(13));
        small.setTextSize(dp(9));
        small.setTypeface(AndroidUtilities.bold());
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
        before = now;
        beforeShare = ownShare;
        now = next;
        ownShare = share(now);
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(260);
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
            if (a.get(i).kind != b.get(i).kind || a.get(i).rec != b.get(i).rec) {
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

    /** The first 30 posts of a Feed made by the same rule as FeedController.rebuild. */
    private static void compute(ArrayList<Slot> out) {
        final ArrayList<Slot> own = new ArrayList<>();
        final int[] seen = new int[3];
        for (int i = 0; own.size() < 40 && i < 400; i++) {
            final int kind = OWN_PATTERN[i % OWN_PATTERN.length];
            if (wanted(kind, seen)) {
                final Slot s = new Slot();
                s.kind = kind;
                s.tone = TONES[(i * 7 + 1) % TONES.length];
                own.add(s);
            }
        }
        final ArrayList<Slot> recs = new ArrayList<>();
        if (SolegramConfig.feedRecommendations) {
            final int[] recSeen = new int[3];
            final int total = SolegramConfig.feedRecChannels * SolegramConfig.feedRecPosts;
            for (int i = 0; recs.size() < Math.min(total, 40) && i < 400; i++) {
                final int kind = REC_PATTERN[i % REC_PATTERN.length];
                if (wanted(kind, recSeen)) {
                    final Slot s = new Slot();
                    s.kind = kind;
                    s.rec = true;
                    s.tone = TONES[(i * 5 + 3) % TONES.length];
                    recs.add(s);
                }
            }
        }
        final int every = Math.max(1, SolegramConfig.feedRecEvery);
        int r = 0;
        for (int i = 0; i < own.size() && out.size() < 30; i++) {
            out.add(own.get(i));
            if ((i + 1) % every == 0 && r < recs.size() && out.size() < 30) {
                out.add(recs.get(r++));
            }
        }
        if (own.size() < every) {
            // few own posts: the similar ones follow them (as the Feed does)
            while (r < recs.size() && out.size() < 30) {
                out.add(recs.get(r++));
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

    private static float heightOf(Slot s) {
        return s.kind == KIND_MEDIA ? 72 : s.kind == KIND_REPOST ? 46 : 42;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        final int page = Theme.getColor(Theme.key_windowBackgroundGray);
        final int card = Theme.getColor(Theme.key_windowBackgroundWhite);
        final int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4);
        final int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        final int grey = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);

        // the page the posts lie on: a rounded panel with the legend under it
        final float side = dp(16), top = dp(14), legend = dp(34);
        rect.set(side, top, w - side, h - legend);
        paint.setColor(page);
        canvas.drawRoundRect(rect, dp(18), dp(18), paint);

        panelPath.rewind();
        panelPath.addRoundRect(rect, dp(18), dp(18), android.graphics.Path.Direction.CW);
        final float panelBottom = rect.bottom, panelLeft = rect.left, panelRight = rect.right;
        panel.set(rect);
        canvas.save();
        canvas.clipPath(panelPath);
        if (fade < 1f && !before.isEmpty()) {
            // the old column stays almost whole under the new one fading in (two half-faded columns would dip)
            drawColumn(canvas, before, 1f - fade * fade * fade, panel, card, accent, grey, textColor);
        }
        drawColumn(canvas, now, fade, panel, card, accent, grey, textColor);

        // the column fades into the page at the bottom
        final int fh = dp(46);
        if (fadeShader == null || fadeColor != page || fadeH != fh) {
            fadeColor = page;
            fadeH = fh;
            fadeShader = new LinearGradient(0, 0, 0, fh, ColorUtils.setAlphaComponent(page, 0), page, Shader.TileMode.CLAMP);
        }
        canvas.translate(0, panelBottom - fh);
        fadePaint.setShader(fadeShader);
        canvas.drawRect(panelLeft, 0, panelRight, fh, fadePaint);
        canvas.restore();

        // the legend: own channels and similar ones, with their shares
        if (now.isEmpty()) {
            return; // every kind hidden: no shares to show
        }
        final int share = Math.round(beforeShare + (ownShare - beforeShare) * fade);
        final float ly = h - legend / 2f;
        float x = side + dp(6);
        x = legendItem(canvas, x, ly, grey, getString(R.string.SG_FeedPreviewOwn) + " · " + share + "%", textColor);
        if (share < 100) {
            legendItem(canvas, x + dp(18), ly, accent, getString(R.string.SG_FeedPreviewRec) + " · " + (100 - share) + "%", textColor);
        }
    }

    private float legendItem(Canvas canvas, float x, float cy, int dot, String label, int textColor) {
        paint.setColor(dot);
        canvas.drawCircle(x + dp(4), cy, dp(4), paint);
        text.setColor(textColor);
        final float tx = x + dp(14);
        canvas.drawText(label, tx, cy - (text.descent() + text.ascent()) / 2f, text);
        return tx + text.measureText(label);
    }

    private void drawColumn(Canvas canvas, ArrayList<Slot> list, float alpha, RectF area, int card, int accent, int grey, int textColor) {
        if (alpha <= 0f) {
            return;
        }
        final float pad = dp(10), gap = dp(7);
        float y = area.top + pad;
        final float left = area.left + pad, right = area.right - pad;
        for (Slot s : list) {
            if (y > area.bottom) {
                break;
            }
            final float ch = dp(heightOf(s));
            rect.set(left, y, right, y + ch);
            paint.setColor(card);
            paint.setAlpha((int) (255 * alpha));
            canvas.drawRoundRect(rect, dp(12), dp(12), paint);
            if (s.rec) {
                stroke.setStrokeWidth(dp(1.5f));
                stroke.setColor(ColorUtils.setAlphaComponent(accent, (int) (200 * alpha)));
                rect.inset(dp(0.75f), dp(0.75f));
                canvas.drawRoundRect(rect, dp(11.25f), dp(11.25f), stroke);
                rect.inset(-dp(0.75f), -dp(0.75f));
            }
            // avatar + name line (+ the «similar channel» label)
            final float ax = left + dp(10), ay = y + dp(10);
            paint.setColor(s.tone);
            paint.setAlpha((int) (255 * alpha));
            canvas.drawCircle(ax + dp(7), ay + dp(7), dp(7), paint);
            line(canvas, ax + dp(20), ay + dp(4), dp(54), dp(6), textColor, 0.55f * alpha);
            if (s.rec) {
                final String label = getString(R.string.SG_FeedRecommended);
                small.setColor(ColorUtils.setAlphaComponent(accent, (int) (255 * alpha)));
                final float lw = small.measureText(label);
                final float lx = right - dp(10) - lw - dp(12);
                rect.set(lx, ay, lx + lw + dp(12), ay + dp(14));
                paint.setColor(ColorUtils.setAlphaComponent(accent, (int) (36 * alpha)));
                canvas.drawRoundRect(rect, dp(7), dp(7), paint);
                canvas.drawText(label, lx + dp(6), rect.centerY() - (small.descent() + small.ascent()) / 2f, small);
            }
            float by = ay + dp(20);
            if (s.kind == KIND_MEDIA) {
                // a photo: a soft gradient block with a little mountain
                rect.set(ax, by, right - dp(10), by + dp(26));
                paint.setColor(ColorUtils.blendARGB(s.tone, card, 0.55f));
                paint.setAlpha((int) (255 * alpha));
                canvas.drawRoundRect(rect, dp(7), dp(7), paint);
                paint.setColor(ColorUtils.blendARGB(s.tone, card, 0.25f));
                paint.setAlpha((int) (255 * alpha));
                canvas.drawCircle(rect.right - dp(16), rect.top + dp(9), dp(4), paint);
                by = rect.bottom + dp(6);
            } else if (s.kind == KIND_REPOST) {
                // a repost: a bar on the left and the quoted lines
                paint.setColor(ColorUtils.setAlphaComponent(grey, (int) (150 * alpha)));
                rect.set(ax, by - dp(2), ax + dp(2.5f), by + dp(12));
                canvas.drawRoundRect(rect, dp(1.25f), dp(1.25f), paint);
                line(canvas, ax + dp(8), by, (right - ax) * 0.45f, dp(5), grey, 0.7f * alpha);
                line(canvas, ax + dp(8), by + dp(8), (right - ax) * 0.62f, dp(5), grey, 0.45f * alpha);
                y += ch + gap;
                continue;
            }
            line(canvas, ax, by, (right - ax) * (s.kind == KIND_MEDIA ? 0.5f : 0.78f) - dp(10), dp(5), grey, 0.5f * alpha);
            y += ch + gap;
        }
    }

    private void line(Canvas canvas, float x, float y, float w, float h, int color, float alpha) {
        rect.set(x, y, x + w, y + h);
        paint.setColor(color);
        paint.setAlpha((int) (Math.max(0f, Math.min(1f, alpha)) * (color >>> 24)));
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
