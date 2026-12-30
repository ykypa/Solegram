package com.solegram.messenger.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import static org.telegram.messenger.AndroidUtilities.dp;

/**
 * A button of the chats list header row: a glass pill with a word («Изм.») or an accent circle with an icon
 * (compose). As tall as the header row; the visible part sits 6dp inside (as the header's own glass buttons).
 */
public class SolegramHeaderButton extends View {

    private static final int INSET_DP = 6;

    private final Theme.ResourcesProvider resources;
    private final String text;
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable icon;
    private BlurredBackgroundDrawable glass;
    private final int wantedWidth;

    /** A glass pill with a word. */
    public SolegramHeaderButton(Context context, String text, Theme.ResourcesProvider resources) {
        super(context);
        this.resources = resources;
        this.text = text;
        this.icon = null;
        textPaint.setTextSize(dp(16));
        textPaint.setTypeface(AndroidUtilities.bold());
        wantedWidth = (int) Math.ceil(textPaint.measureText(text)) + dp(32) + 2 * dp(INSET_DP);
        setContentDescription(text);
    }

    /** An accent circle with an icon. */
    public SolegramHeaderButton(Context context, int iconRes, String description, Theme.ResourcesProvider resources) {
        super(context);
        this.resources = resources;
        this.text = null;
        final Drawable d = ContextCompat.getDrawable(context, iconRes);
        this.icon = d == null ? null : d.mutate();
        wantedWidth = ActionBar.getCurrentActionBarHeight();
        setContentDescription(description);
    }

    public void setGlass(BlurredBackgroundDrawable glass) {
        this.glass = glass;
        invalidate();
    }

    public int wantedWidth() {
        return wantedWidth;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(wantedWidth, ActionBar.getCurrentActionBarHeight());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight(), in = dp(INSET_DP);
        final float r = (h - 2f * in) / 2f;
        if (text != null) {
            if (glass != null) {
                glass.setRadius(r);
                glass.setPadding(in);
                glass.setBounds(0, 0, w, h);
                glass.draw(canvas);
            }
            textPaint.setColor(Theme.getColor(Theme.key_actionBarDefaultTitle, resources));
            final float tw = textPaint.measureText(text);
            final Paint.FontMetrics fm = textPaint.getFontMetrics();
            canvas.drawText(text, (w - tw) / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, textPaint);
        } else {
            fill.setColor(Theme.getColor(Theme.key_chats_actionBackground, resources));
            canvas.drawCircle(w / 2f, h / 2f, Math.min(r, w / 2f - in), fill);
            if (icon != null) {
                final int s = dp(24);
                icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chats_actionIcon, resources), PorterDuff.Mode.SRC_IN));
                icon.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2);
                icon.draw(canvas);
            }
        }
    }
}
