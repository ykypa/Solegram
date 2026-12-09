/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;

/**
 * A small chat on the chat's wallpaper, the way Telegram shows its text-size preview: a message from someone and an
 * answer, drawn with the font being looked at (not the app's current one), so a font can be seen before it is used.
 */
public class SolegramFontPreview extends View {

    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint time = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();

    private StaticLayout inLayout, outLayout, nameLayout;
    private int laidOutWidth = -1;
    private Typeface laidOutFace;
    private Typeface regular = Typeface.DEFAULT, medium = Typeface.DEFAULT_BOLD;

    /** The interface size to show (the chosen one ÷ the one the app runs at), 1 = as it is now. */
    private float zoom = 1f;

    public SolegramFontPreview(Context context) {
        super(context);
    }

    public void setZoom(float zoom) {
        zoom = Math.max(0.5f, Math.min(2f, zoom));
        if (Math.abs(this.zoom - zoom) < 0.001f) {
            return;
        }
        this.zoom = zoom;
        laidOutWidth = -1;
        requestLayout();
        invalidate();
    }

    /** The emoji font being looked at (null = Telegram's emoji pictures). */
    private Typeface emojiFace;

    public void setEmojiFace(Typeface face) {
        emojiFace = face;
        laidOutWidth = -1;
        requestLayout();
        invalidate();
    }

    /** Emoji in the emoji font (only their own characters take it: the font may have no letters). */
    private CharSequence emojiText(CharSequence s) {
        if (emojiFace == null) {
            return Emoji.replaceEmoji(s, text.getFontMetricsInt(), false);
        }
        final android.text.SpannableString out = new android.text.SpannableString(s);
        final Typeface face = emojiFace;
        for (Emoji.EmojiSpanRange r : Emoji.parseEmojis(s)) {
            out.setSpan(new android.text.style.MetricAffectingSpan() {
                @Override
                public void updateMeasureState(android.text.TextPaint p) {
                    p.setTypeface(face);
                }

                @Override
                public void updateDrawState(android.text.TextPaint p) {
                    p.setTypeface(face);
                }
            }, r.start, r.end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }

    /** The faces to show; the preview is laid out again with them (a cross-fade makes the change soft). */
    public void setFaces(Typeface regular, Typeface medium) {
        if (regular == null) {
            return;
        }
        this.regular = regular;
        this.medium = medium != null ? medium : regular;
        laidOutWidth = -1;
        if (isAttachedToWindow()) {
            setAlpha(0.35f);
            animate().alpha(1f).setDuration(220).start();
        }
        requestLayout();
        invalidate();
    }

    private void layout(int width) {
        if (width == laidOutWidth && laidOutFace == regular) {
            return;
        }
        laidOutWidth = width;
        laidOutFace = regular;
        final float size = dp(SharedConfig.fontSize);
        text.setTextSize(size);
        text.setTypeface(regular);
        name.setTextSize(dp(Math.max(13, SharedConfig.fontSize - 1)));
        name.setTypeface(medium);
        time.setTextSize(dp(12));
        time.setTypeface(regular);
        final int max = (int) (width * 0.72f) - dp(24);
        final CharSequence in = emojiText(LocaleController.getString(R.string.SG_FontPreviewIn));
        final CharSequence out = emojiText(LocaleController.getString(R.string.SG_FontPreviewOut));
        inLayout = make(in, text, max);
        outLayout = make(out, text, max);
        nameLayout = make(LocaleController.getString(R.string.SG_FontPreviewName), name, max);
    }

    private static StaticLayout make(CharSequence s, TextPaint paint, int max) {
        final int w = Math.max(1, Math.min(max, (int) Math.ceil(Layout.getDesiredWidth(s, paint))));
        return new StaticLayout(s, paint, w, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int fullWidth = MeasureSpec.getSize(widthMeasureSpec);
        final int width = Math.round(fullWidth / zoom);
        layout(width);
        final int inH = nameLayout.getHeight() + dp(2) + inLayout.getHeight() + dp(18);
        final int outH = outLayout.getHeight() + dp(18);
        setMeasuredDimension(fullWidth, (int) Math.ceil((dp(14) + inH + dp(8) + outH + dp(14)) * zoom));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        drawWallpaper(canvas, getWidth(), getHeight());
        canvas.save();
        canvas.scale(zoom, zoom);
        final int w = Math.round(getWidth() / zoom);
        layout(w);
        final float radius = dp(Math.max(6, Math.min(SharedConfig.bubbleRadius, 17)));
        final String inTime = "12:30", outTime = "12:31";

        // the message from someone
        float y = dp(14);
        final float inW = Math.max(Math.max(nameLayout.getWidth(), inLayout.getWidth()), lastLine(inLayout) + time.measureText(inTime) + dp(10));
        rect.set(dp(12), y, dp(12) + inW + dp(22), y + nameLayout.getHeight() + dp(2) + inLayout.getHeight() + dp(18));
        bubble.setColor(Theme.getColor(Theme.key_chat_inBubble));
        canvas.drawRoundRect(rect, radius, radius, bubble);
        canvas.save();
        canvas.translate(rect.left + dp(11), rect.top + dp(7));
        name.setColor(Theme.getColor(Theme.key_chat_inReplyNameText));
        nameLayout.draw(canvas);
        canvas.translate(0, nameLayout.getHeight() + dp(2));
        text.setColor(Theme.getColor(Theme.key_chat_messageTextIn));
        inLayout.draw(canvas);
        canvas.restore();
        time.setColor(Theme.getColor(Theme.key_chat_inTimeText));
        canvas.drawText(inTime, rect.right - dp(9) - time.measureText(inTime), rect.bottom - dp(6), time);

        // the answer
        y = rect.bottom + dp(8);
        final float checks = dp(16);
        final float outW = Math.max(outLayout.getWidth(), lastLine(outLayout) + time.measureText(outTime) + checks + dp(10));
        rect.set(w - dp(12) - outW - dp(22), y, w - dp(12), y + outLayout.getHeight() + dp(18));
        bubble.setColor(Theme.getColor(Theme.key_chat_outBubble));
        canvas.drawRoundRect(rect, radius, radius, bubble);
        canvas.save();
        canvas.translate(rect.left + dp(11), rect.top + dp(7));
        text.setColor(Theme.getColor(Theme.key_chat_messageTextOut));
        outLayout.draw(canvas);
        canvas.restore();
        time.setColor(Theme.getColor(Theme.key_chat_outTimeText));
        final float tx = rect.right - dp(9) - checks - time.measureText(outTime);
        canvas.drawText(outTime, tx, rect.bottom - dp(6), time);
        // two read ticks after the time
        bubble.setColor(Theme.getColor(Theme.key_chat_outSentCheckRead));
        bubble.setStyle(Paint.Style.STROKE);
        bubble.setStrokeWidth(dp(1.4f));
        bubble.setStrokeCap(Paint.Cap.ROUND);
        bubble.setStrokeJoin(Paint.Join.ROUND);
        final float cy = rect.bottom - dp(9.5f), cx = rect.right - dp(9) - checks + dp(3);
        for (int i = 0; i < 2; i++) {
            final float ox = cx + i * dp(4);
            clip.rewind();
            clip.moveTo(ox, cy);
            clip.lineTo(ox + dp(2.6f), cy + dp(2.6f));
            clip.lineTo(ox + dp(7.4f), cy - dp(3.2f));
            canvas.drawPath(clip, bubble);
        }
        bubble.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    private static float lastLine(StaticLayout l) {
        return l.getLineWidth(l.getLineCount() - 1);
    }

    private void drawWallpaper(Canvas canvas, int w, int h) {
        final Drawable wallpaper = Theme.getCachedWallpaperNonBlocking();
        if (wallpaper == null) {
            canvas.drawColor(Theme.getColor(Theme.key_windowBackgroundGray));
            return;
        }
        if (wallpaper instanceof BitmapDrawable && ((BitmapDrawable) wallpaper).getBitmap() != null) {
            // centre-cropped, as a chat shows it
            final float iw = wallpaper.getIntrinsicWidth(), ih = wallpaper.getIntrinsicHeight();
            final float scale = Math.max(w / Math.max(1f, iw), h / Math.max(1f, ih));
            final int dw = (int) Math.ceil(iw * scale), dh = (int) Math.ceil(ih * scale);
            wallpaper.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh);
        } else {
            wallpaper.setBounds(0, 0, w, h);
        }
        canvas.save();
        canvas.clipRect(0, 0, w, h);
        wallpaper.draw(canvas);
        canvas.restore();
    }
}
