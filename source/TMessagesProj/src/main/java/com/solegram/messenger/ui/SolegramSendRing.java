/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import java.util.ArrayList;

/**
 * The send button's long-press menu as a ring: an arc of glass around the send button (in the screen's bottom right
 * corner, so most of the ring lies past the screen's edges and does nothing), with the send actions on its visible part.
 * The finger that pressed the button slides onto an action and lets go to pick it; letting go elsewhere keeps the ring
 * open for a tap; a tap off the actions or Back closes it.
 */
public class SolegramSendRing extends View {

    public static final class Item {
        final int icon;
        final CharSequence label;
        final Runnable action;
        Drawable drawable;
        float x, y, angle;
        // 0..1 animated values: how far it has popped in, how much it is under the finger
        float hover;

        public Item(int icon, CharSequence label, Runnable action) {
            this.icon = icon;
            this.label = label;
            this.action = action;
        }

        public Item(Drawable icon, CharSequence label, Runnable action) {
            this.icon = 0;
            this.label = label;
            this.action = action;
            this.drawable = icon != null ? icon.mutate() : null;
        }
    }

    /** Where the glass comes from (the chat's own glass); null = a plain translucent band. */
    public interface GlassMaker {
        BlurredBackgroundDrawable make(View owner);
    }

    private static final float START = 184f, END = 266f;          // the visible arc the actions sit on, in degrees
    private static final float BAND_START = 140f, BAND_END = 310f; // the band runs past the screen's edges

    private final ArrayList<Item> items;
    private final float cx, cy;
    private final float radius, band, itemR;
    private final Theme.ResourcesProvider resources;
    private final Runnable onClosed;
    private BlurredBackgroundDrawable glass;
    /** Called when the ring starts to close (the button stops looking open). */
    public Runnable onCloseStart;

    private float open;          // 0..1 opening
    private ValueAnimator openAnimator;
    private ValueAnimator hoverAnimator;
    private boolean closing, dragging = true, picked;
    private int hovered = -1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path bandPath = new Path();
    private final RectF rect = new RectF();
    private float builtFor = -1;

    /**
     * @param cx,cy the send button's centre in this view's coordinates
     */
    public SolegramSendRing(Context context, ArrayList<Item> items, float cx, float cy, GlassMaker glassMaker,
                            Theme.ResourcesProvider resources, Runnable onClosed) {
        super(context);
        this.items = items;
        this.cx = cx;
        this.cy = cy;
        this.resources = resources;
        this.onClosed = onClosed;
        itemR = dp(23);
        band = dp(62);
        // the actions are 56dp apart along the arc: the ring grows with their count
        final float span = (float) Math.toRadians(END - START);
        // never past the screen's top or left edge (the ring is around a button in the bottom right corner)
        radius = Math.min(Math.max(dp(104), items.size() > 1 ? dp(56) * (items.size() - 1) / span : 0), Math.max(dp(80), Math.min(cx, cy) - dp(34)));
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            it.angle = items.size() == 1 ? (START + END) / 2f : START + (END - START) * i / (items.size() - 1);
            final double a = Math.toRadians(it.angle);
            it.x = cx + (float) Math.cos(a) * radius;
            it.y = cy + (float) Math.sin(a) * radius;
            if (it.drawable == null && it.icon != 0) {
                try {
                    it.drawable = context.getResources().getDrawable(it.icon).mutate();
                } catch (Throwable ignore) {
                }
            }
        }
        text.setTypeface(AndroidUtilities.bold());
        text.setTextSize(dp(14));
        bandPaint.setStyle(Paint.Style.STROKE);
        bandPaint.setStrokeCap(Paint.Cap.ROUND);
        if (glassMaker != null) {
            try {
                glass = glassMaker.make(this);
            } catch (Throwable e) {
                glass = null;
            }
        }
        setLayerType(LAYER_TYPE_NONE, null);
        setClickable(true);

        openAnimator = ValueAnimator.ofFloat(0f, 1f);
        openAnimator.setDuration(380);
        openAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        openAnimator.addUpdateListener(a -> {
            open = (float) a.getAnimatedValue();
            invalidate();
        });
        openAnimator.start();
        try {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } catch (Throwable ignore) {
        }
    }

    /** The ring's band at its current size, as one outline. */
    private void buildBand(float scale) {
        if (builtFor == scale) {
            return;
        }
        builtFor = scale;
        final float r = radius * scale;
        bandPath.rewind();
        final Path arc = new Path();
        rect.set(cx - r, cy - r, cx + r, cy + r);
        arc.addArc(rect, BAND_START, BAND_END - BAND_START);
        final Paint stroke = new Paint();
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(band * (0.6f + 0.4f * scale));
        stroke.getFillPath(arc, bandPath);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float p = closing ? open : Math.min(1f, open);
        final boolean dark = Theme.isCurrentThemeDark();
        // a light dim over the chat, so the ring stands out
        canvas.drawColor(ColorUtils.setAlphaComponent(0xFF000000, (int) ((dark ? 70 : 46) * p)));

        final float scale = 0.55f + 0.45f * p;
        buildBand(Math.round(scale * 200f) / 200f);
        final float r = radius * scale;
        if (glass != null) {
            rect.set(cx - r - band, cy - r - band, cx + r + band, cy + r + band);
            glass.setBounds((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom);
            glass.solegramSetShape(bandPath);
            glass.setAlpha((int) (255 * Math.min(1f, p * 1.4f)));
            glass.draw(canvas);
        } else {
            paint.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogBackground, resources), (int) (0xE6 * p)));
            canvas.drawPath(bandPath, paint);
        }
        // a faint line along the middle of the band: the ring's track
        bandPaint.setStrokeWidth(dp(1));
        bandPaint.setColor(ColorUtils.setAlphaComponent(dark ? 0xFFFFFFFF : 0xFF000000, (int) (22 * p)));
        rect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(rect, START - 10, END - START + 20, false, bandPaint);

        final int accent = Theme.getColor(Theme.key_chat_messagePanelSend, resources);
        final int iconColor = Theme.getColor(Theme.key_chat_messagePanelIcons, resources);
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            // each action pops in a little after the one before it, along the arc
            final float d = Math.max(0f, Math.min(1f, (p - 0.08f * i / Math.max(1, items.size() - 1)) / 0.85f));
            final float k = CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(d);
            if (k <= 0f) {
                continue;
            }
            final double a = Math.toRadians(it.angle);
            final float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
            final float s = k * (1f + 0.22f * it.hover);
            final float rr = itemR * s;
            // the circle: faint at rest, the accent under the finger
            paint.setColor(ColorUtils.blendARGB(ColorUtils.setAlphaComponent(dark ? 0xFFFFFFFF : 0xFF000000, dark ? 0x22 : 0x12), accent, it.hover));
            paint.setAlpha((int) (paint.getAlpha() * Math.min(1f, d * 1.5f)));
            canvas.drawCircle(x, y, rr, paint);
            if (it.drawable != null) {
                final int ic = ColorUtils.blendARGB(iconColor, 0xFFFFFFFF, it.hover);
                it.drawable.setColorFilter(new PorterDuffColorFilter(ic, PorterDuff.Mode.SRC_IN));
                final int half = (int) (dp(12) * s);
                it.drawable.setBounds((int) (x - half), (int) (y - half), (int) (x + half), (int) (y + half));
                it.drawable.setAlpha((int) (255 * Math.min(1f, d * 1.5f)));
                it.drawable.draw(canvas);
            }
        }

        // the name of the action under the finger, in a pill just outside the ring (or a hint before any)
        CharSequence label = null;
        float lx = 0, ly = 0, la = 0;
        for (Item it : items) {
            if (it.hover > la) {
                la = it.hover;
                label = it.label;
                final double a = Math.toRadians(it.angle);
                final float out = r + band / 2f + dp(26);
                lx = cx + (float) Math.cos(a) * out;
                ly = cy + (float) Math.sin(a) * out;
            }
        }
        if (label != null && la > 0.01f) {
            drawLabel(canvas, label, lx, ly, la * p, dark);
        }
    }

    private void drawLabel(Canvas canvas, CharSequence label, float x, float y, float alpha, boolean dark) {
        final String s = TextUtils.ellipsize(label, text, getWidth() - dp(48), TextUtils.TruncateAt.END).toString();
        final float w = text.measureText(s) + dp(24), h = dp(32);
        // kept on the screen
        float left = Math.max(dp(8), Math.min(getWidth() - dp(8) - w, x - w / 2f));
        float top = Math.max(dp(8), Math.min(getHeight() - dp(8) - h, y - h / 2f));
        rect.set(left, top, left + w, top + h);
        paint.setColor(ColorUtils.setAlphaComponent(dark ? 0xFF2A2D33 : 0xFF1F2227, (int) (0xEE * alpha)));
        canvas.drawRoundRect(rect, h / 2f, h / 2f, paint);
        text.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, (int) (255 * alpha)));
        canvas.drawText(s, left + dp(12), rect.centerY() - (text.descent() + text.ascent()) / 2f, text);
    }

    private int itemAt(float x, float y) {
        int best = -1;
        float bestD = dp(46);
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            final float d = (float) Math.hypot(x - it.x, y - it.y);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        if (best < 0) {
            // anywhere in the band near an action counts too (by its angle)
            final float d = (float) Math.hypot(x - cx, y - cy);
            if (Math.abs(d - radius) < band / 2f + dp(14)) {
                final float ang = (float) ((Math.toDegrees(Math.atan2(y - cy, x - cx)) + 360) % 360);
                float bestA = items.size() > 1 ? (END - START) / (items.size() - 1) / 2f + 2f : 30f;
                for (int i = 0; i < items.size(); i++) {
                    final float da = Math.abs(ang - items.get(i).angle);
                    if (da < bestA) {
                        bestA = da;
                        best = i;
                    }
                }
            }
        }
        return best;
    }

    private void setHovered(int index) {
        if (index == hovered) {
            return;
        }
        hovered = index;
        if (index >= 0) {
            try {
                performHapticFeedback(Build.VERSION.SDK_INT >= 27 ? HapticFeedbackConstants.TEXT_HANDLE_MOVE : HapticFeedbackConstants.CLOCK_TICK);
            } catch (Throwable ignore) {
            }
        }
        if (hoverAnimator != null) {
            hoverAnimator.cancel();
        }
        final float[] from = new float[items.size()];
        for (int i = 0; i < items.size(); i++) {
            from[i] = items.get(i).hover;
        }
        hoverAnimator = ValueAnimator.ofFloat(0f, 1f);
        hoverAnimator.setDuration(180);
        hoverAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        hoverAnimator.addUpdateListener(a -> {
            final float t = (float) a.getAnimatedValue();
            for (int i = 0; i < items.size(); i++) {
                items.get(i).hover = from[i] + ((i == hovered ? 1f : 0f) - from[i]) * t;
            }
            invalidate();
        });
        hoverAnimator.start();
    }

    /** The finger that opened the ring moved (this view's coordinates). */
    public void dragTo(float x, float y) {
        if (closing || !dragging) {
            return;
        }
        setHovered(itemAt(x, y));
    }

    /** The finger that opened the ring was lifted: picks the action under it, or leaves the ring open for a tap. */
    public void release() {
        if (closing) {
            return;
        }
        dragging = false;
        if (hovered >= 0) {
            pick(hovered);
        }
    }

    /** The finger's gesture was cancelled: nothing is picked, the ring stays open for a tap. */
    public void cancelDrag() {
        setHovered(-1);
        dragging = false;
    }

    /** The glass the ring made (to be forgotten by the chat's glass when the ring goes). */
    public BlurredBackgroundDrawable getGlass() {
        return glass;
    }

    /** Whether the ring still follows the finger that opened it. */
    public boolean isDragging() {
        return dragging && !closing;
    }

    private void pick(int index) {
        if (picked || index < 0 || index >= items.size()) {
            return;
        }
        picked = true;
        try {
            performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.KEYBOARD_TAP);
        } catch (Throwable ignore) {
        }
        final Runnable action = items.get(index).action;
        close();
        if (action != null) {
            action.run();
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (closing) {
            return true;
        }
        if (dragging) {
            // the finger is the send button's: a new touch while it follows can only be a second finger
            return true;
        }
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            setHovered(itemAt(event.getX(), event.getY()));
        } else if (action == MotionEvent.ACTION_UP) {
            final int at = itemAt(event.getX(), event.getY());
            if (at >= 0) {
                pick(at);
            } else {
                close();
            }
        } else if (action == MotionEvent.ACTION_CANCEL) {
            setHovered(-1);
        }
        return true;
    }

    public boolean isClosing() {
        return closing;
    }

    /** Folds the ring back into the button and takes it away. */
    public void close() {
        if (closing) {
            return;
        }
        closing = true;
        dragging = false;
        if (onCloseStart != null) {
            onCloseStart.run();
        }
        if (openAnimator != null) {
            openAnimator.cancel();
        }
        final float from = open;
        openAnimator = ValueAnimator.ofFloat(from, 0f);
        openAnimator.setDuration(220);
        openAnimator.setInterpolator(CubicBezierInterpolator.EASE_IN);
        openAnimator.addUpdateListener(a -> {
            open = (float) a.getAnimatedValue();
            invalidate();
        });
        openAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                AndroidUtilities.removeFromParent(SolegramSendRing.this);
                if (onClosed != null) {
                    onClosed.run();
                }
            }
        });
        openAnimator.start();
    }
}
