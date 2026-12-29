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
import android.text.TextPaint;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import com.solegram.messenger.SolegramConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

/**
 * A drawn chat header for the header settings: the back button, the name pill and the avatar / menu pill as the current
 * settings place them (the new look), or Telegram's own (avatar in the wide pill, call and ⋮ on the right).
 */
public class SolegramChatHeaderPreview extends View {

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), glass = new Paint(Paint.ANTI_ALIAS_FLAG),
        rim = new Paint(Paint.ANTI_ALIAS_FLAG), avatar = new Paint(Paint.ANTI_ALIAS_FLAG), icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint name = new TextPaint(Paint.ANTI_ALIAS_FLAG), status = new TextPaint(Paint.ANTI_ALIAS_FLAG),
        letter = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    public SolegramChatHeaderPreview(Context context) {
        super(context);
        rim.setStyle(Paint.Style.STROKE);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        name.setTypeface(AndroidUtilities.bold());
        letter.setTypeface(AndroidUtilities.bold());
        letter.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(108), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        final boolean dark = Theme.isCurrentThemeDark();
        final int accent = Theme.getColor(Theme.key_chats_actionBackground) | 0xFF000000;
        // a little chat under the header: wallpaper-like gradient and two bubbles
        bg.setColor(ColorUtils.blendARGB(Theme.getColor(Theme.key_windowBackgroundGray), accent, dark ? 0.12f : 0.08f));
        r.set(dp(12), dp(8), w - dp(12), h - dp(8));
        canvas.drawRoundRect(r, dp(18), dp(18), bg);
        bg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_chat_inBubble), 0xE6));
        canvas.drawRoundRect(dp(24), h - dp(38), w * 0.55f, h - dp(18), dp(10), dp(10), bg);
        bg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_chat_outBubble), 0xE6));
        canvas.drawRoundRect(w * 0.5f, h - dp(64), w - dp(24), h - dp(44), dp(10), dp(10), bg);

        final int glassColor = dark ? 0xCC26262B : 0xE6FFFFFF;
        glass.setColor(glassColor);
        rim.setColor(dark ? 0x33FFFFFF : 0x1F000000);
        rim.setStrokeWidth(AndroidUtilities.dpf2(0.8f));
        final int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        final int sub = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        icon.setColor(text);
        icon.setStrokeWidth(AndroidUtilities.dpf2(1.8f));
        name.setColor(text);
        name.setTextSize(dp(14));
        status.setColor(sub);
        status.setTextSize(dp(11.5f));
        letter.setColor(0xFFFFFFFF);
        letter.setTextSize(dp(13));
        avatar.setColor(accent);

        final float top = dp(18), size = dp(40), cy = top + size / 2f;
        final float left = dp(22), right = w - dp(22);
        final String nm = LocaleController.getString(R.string.SG_ChatHeaderPreviewName);
        final String st = LocaleController.getString(R.string.Online);

        // back
        r.set(left, top, left + size, top + size);
        pill(canvas, r);
        drawBack(canvas, r.centerX(), cy);

        if (!SolegramConfig.chatHeaderAvatar) {
            // Telegram's own: the wide pill with the avatar, the call and ⋮ on the right
            final float menuW = size * 2f - dp(4);
            r.set(right - menuW, top, right, top + size);
            pill(canvas, r);
            drawCall(canvas, r.left + size / 2f, cy);
            drawDots(canvas, r.right - size / 2f, cy);
            r.set(left + size + dp(8), top, right - menuW - dp(8), top + size);
            pill(canvas, r);
            final float ar = dp(14);
            canvas.drawCircle(r.left + dp(6) + ar, cy, ar, avatar);
            canvas.drawText(nm.substring(0, 1), r.left + dp(6) + ar, cy + dp(4.5f), letter);
            drawTexts(canvas, nm, st, r.left + dp(6) + ar * 2 + dp(8), r.right - dp(10), cy, false);
            return;
        }

        // the new look: avatar (and the call) in the right pill
        final boolean call = SolegramConfig.chatHeaderCall;
        final float menuW = call ? size * 2f - dp(4) : size;
        r.set(right - menuW, top, right, top + size);
        pill(canvas, r);
        if (call) {
            drawCall(canvas, r.left + size / 2f, cy);
        }
        final float ar = dp(15), ax = r.right - size / 2f;
        canvas.drawCircle(ax, cy, ar, avatar);
        canvas.drawText(nm.substring(0, 1), ax, cy + dp(4.5f), letter);

        final float gap = dp(10);
        final float roomL = left + size + gap, roomR = right - menuW - gap;
        final float textW = Math.max(name.measureText(nm), status.measureText(st));
        final float pw = SolegramConfig.chatHeaderWide ? roomR - roomL : Math.min(roomR - roomL, textW + dp(32));
        final int pos = SolegramConfig.chatHeaderPillPos;
        float pl = pos == 1 ? roomL : pos == 2 ? roomR - pw : (w - pw) / 2f;
        pl = Math.max(roomL, Math.min(roomR - pw, pl));
        r.set(pl, top, pl + pw, top + size);
        pill(canvas, r);
        drawTexts(canvas, nm, st, r.left + dp(16), r.right - dp(16), cy, !SolegramConfig.chatHeaderTextStart);
    }

    private void pill(Canvas canvas, RectF rect) {
        final float rad = rect.height() / 2f;
        canvas.drawRoundRect(rect, rad, rad, glass);
        canvas.drawRoundRect(rect, rad, rad, rim);
    }

    private void drawTexts(Canvas canvas, String nm, String st, float l, float rr, float cy, boolean centred) {
        final float room = rr - l;
        final float nw = Math.min(room, name.measureText(nm)), sw = Math.min(room, status.measureText(st));
        canvas.drawText(nm, centred ? l + (room - nw) / 2f : l, cy - dp(1.5f), name);
        canvas.drawText(st, centred ? l + (room - sw) / 2f : l, cy + dp(12.5f), status);
    }

    private void drawBack(Canvas canvas, float x, float y) {
        path.rewind();
        path.moveTo(x + dp(6), y);
        path.lineTo(x - dp(6), y);
        path.moveTo(x - dp(1), y - dp(5));
        path.lineTo(x - dp(6), y);
        path.lineTo(x - dp(1), y + dp(5));
        canvas.drawPath(path, icon);
    }

    private void drawDots(Canvas canvas, float x, float y) {
        icon.setStyle(Paint.Style.FILL);
        for (int i = -1; i <= 1; i++) {
            canvas.drawCircle(x, y + i * dp(5), dp(1.6f), icon);
        }
        icon.setStyle(Paint.Style.STROKE);
    }

    private void drawCall(Canvas canvas, float x, float y) {
        // a simple handset
        path.rewind();
        path.moveTo(x - dp(5), y - dp(6));
        path.quadTo(x - dp(7), y + dp(1), x + dp(1), y + dp(6));
        path.quadTo(x + dp(4), y + dp(7), x + dp(6), y + dp(4));
        canvas.drawPath(path, icon);
    }
}
