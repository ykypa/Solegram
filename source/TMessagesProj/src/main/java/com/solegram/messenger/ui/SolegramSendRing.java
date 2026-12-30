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
import android.graphics.Color;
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
        // 0..1 animated value: how much it is under the finger
        float hover;
        PorterDuffColorFilter filter;
        int filterColor;
        /** This action's own round piece of the chat's glass (null = a plain button). */
        BlurredBackgroundDrawable glass;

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

    /** Where the send button's centre is now, in this view's coordinates; false = the button is gone (the ring closes). */
    public interface Anchor {
        boolean where(float[] out);
    }

    /** The ring follows the send button (it moves when the keyboard goes away, the input grows, …). */
    public void setAnchor(Anchor anchor) {
        this.anchor = anchor;
    }

    private final android.view.ViewTreeObserver.OnPreDrawListener follow = () -> {
        followAnchor();
        return true;
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(follow);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(follow);
        super.onDetachedFromWindow();
    }

    private void followAnchor() {
        if (anchor == null || closing && open <= 0f) {
            return;
        }
        boolean there;
        try {
            there = anchor.where(anchorAt);
        } catch (Throwable e) {
            there = false;
        }
        if (!there) {
            close();
            return;
        }
        if (Math.abs(anchorAt[0] - cx) < 0.5f && Math.abs(anchorAt[1] - cy) < 0.5f) {
            return;
        }
        cx = anchorAt[0];
        cy = anchorAt[1];
        for (Item it : items) {
            final double a = Math.toRadians(it.angle);
            it.x = cx + (float) Math.cos(a) * radius;
            it.y = cy + (float) Math.sin(a) * radius;
        }
        builtR = -1; // the band (and its glass) is rebuilt at the new place
        glassShaped = false;
        invalidate();
    }

    /** Where the glass comes from (the chat's own glass); null = a plain translucent band. */
    public interface GlassMaker {
        BlurredBackgroundDrawable make(View owner);
    }

    private static final float START = 184f, END = 266f;          // the visible arc the actions sit on, in degrees
    private static final float BAND_START = 140f, BAND_END = 310f; // the band runs past the screen's edges

    private final ArrayList<Item> items;
    private float cx, cy;
    private Anchor anchor;
    private final float[] anchorAt = new float[2];
    private final android.graphics.Matrix shaderMatrix = new android.graphics.Matrix();
    private android.graphics.Shader sheenShader, rimShader, glowShader, hoverShader;
    private int shadersFor = 0;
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
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path bandPath = new Path();
    private final RectF rect = new RectF();
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokeMaker = new Paint();
    private final Path arcPath = new Path();
    private float builtR = -1, builtW = -1;
    private boolean glassShaped;

    private static final long OPEN_MS = 560, CLOSE_MS = 280;
    /** Part of the timeline the band takes to grow out of the button; each action's own part and the gap between them. */
    private static final float BAND_PART = 0.62f, ITEM_START = 0.1f, ITEM_PART = 0.5f;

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
        itemR = dp(22);
        band = dp(58);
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
        // every action is a round piece of the chat's own glass (owner: «из стекла, как и всё остальное»); no band
        glass = null;
        if (glassMaker != null) {
            for (Item it : items) {
                try {
                    it.glass = glassMaker.make(this);
                    if (it.glass != null) {
                        it.glass.sgSetPressable(false); // the ring swells its actions itself
                    }
                } catch (Throwable e) {
                    it.glass = null;
                }
            }
        }
        setLayerType(LAYER_TYPE_NONE, null);
        setClickable(true);

        openAnimator = ValueAnimator.ofFloat(0f, 1f);
        openAnimator.setDuration(OPEN_MS);
        openAnimator.setInterpolator(null); // linear: the band and every action ease on their own part of it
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

    /** The ring's band of radius r and width w, as one outline (rebuilt only when it changes by a pixel). */
    private boolean buildBand(float r, float w) {
        r = Math.round(r);
        w = Math.round(w);
        if (builtR == r && builtW == w) {
            return false;
        }
        builtR = r;
        builtW = w;
        arcPath.rewind();
        rect.set(cx - r, cy - r, cx + r, cy + r);
        arcPath.addArc(rect, BAND_START, BAND_END - BAND_START);
        strokeMaker.setStyle(Paint.Style.STROKE);
        strokeMaker.setStrokeCap(Paint.Cap.ROUND);
        strokeMaker.setStrokeWidth(w);
        bandPath.rewind();
        strokeMaker.getFillPath(arcPath, bandPath);
        return true;
    }

    private static float part(float p, float start, float length) {
        return Math.max(0f, Math.min(1f, (p - start) / length));
    }

    /** Where the action i starts on the timeline (they come out one after another along the arc). */
    private float itemStart(int i) {
        final int n = items.size();
        final float step = n > 1 ? Math.min(0.075f, (1f - ITEM_START - ITEM_PART) / (n - 1)) : 0f;
        return ITEM_START + step * i;
    }

    /** Whether the action i has come out far enough to be picked (none can be picked before it is seen). */
    private boolean shown(int i) {
        return part(open, itemStart(i), ITEM_PART) >= 0.3f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float p = open;
        final boolean dark = Theme.isCurrentThemeDark();
        // a soft dim over the chat, so the ring stands out
        canvas.drawColor(ColorUtils.setAlphaComponent(0xFF000000, (int) ((dark ? 96 : 60) * CubicBezierInterpolator.EASE_OUT.getInterpolation(p))));

        // the band grows out of the button like a ripple: radius and width ease out, no overshoot
        final float bp = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(part(p, 0f, BAND_PART));
        final float r = dp(24) + (radius - dp(24)) * bp;
        final float w = dp(18) + (band - dp(18)) * bp;
        // (owner: no glass band — the actions are plain buttons laid out on the arc)

        final int accent = Theme.getColor(Theme.key_chat_messagePanelSend, resources);
        final int glassIconColor = Theme.getColor(Theme.key_chat_messagePanelIcons, resources);
        final int plainIconColor = Theme.getColor(Theme.key_actionBarDefaultSubmenuItemIcon, resources);
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            // each action flies out of the button along its own ray, one after another, and settles with a small spring
            final float t = part(p, itemStart(i), ITEM_PART);
            if (t <= 0f) {
                continue;
            }
            final float move = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(t);
            final float pop = CubicBezierInterpolator.EASE_OUT_BACK.getInterpolation(t);
            final float alpha = Math.min(1f, t * 2.4f);
            final double a = Math.toRadians(it.angle);
            final float dist = r * move;
            final float x = cx + (float) Math.cos(a) * dist, y = cy + (float) Math.sin(a) * dist;
            final float s = (0.35f + 0.65f * pop) * (1f + 0.14f * it.hover);
            final float rr = itemR * s;
            if (it.glass != null) {
                drawGlassButton(canvas, it.glass, x, y, rr, alpha, it.hover, accent, dark);
            } else {
                drawButton(canvas, x, y, rr, alpha, it.hover, accent, dark);
            }
            if (it.drawable != null) {
                final int ic = ColorUtils.blendARGB(it.glass != null ? glassIconColor : plainIconColor, 0xFFFFFFFF, it.hover);
                if (it.filter == null || it.filterColor != ic) {
                    it.filterColor = ic;
                    it.filter = new PorterDuffColorFilter(ic, PorterDuff.Mode.SRC_IN);
                    it.drawable.setColorFilter(it.filter);
                }
                final int half = (int) (dp(12) * s);
                it.drawable.setBounds((int) (x - half), (int) (y - half), (int) (x + half), (int) (y + half));
                it.drawable.setAlpha((int) (255 * alpha * (0.92f + 0.08f * it.hover)));
                it.drawable.draw(canvas);
            }
        }

        // the name of the action under the finger, in a pill just outside the ring (toward the screen's middle)
        CharSequence label = null;
        float lx = 0, ly = 0, la = 0;
        for (Item it : items) {
            if (it.hover > la) {
                la = it.hover;
                label = it.label;
                final double a = Math.toRadians(it.angle);
                final float out = r + itemR + dp(24); // just outside the button it names
                lx = cx + (float) Math.cos(a) * out;
                ly = cy + (float) Math.sin(a) * out;
            }
        }
        if (label != null && la > 0.01f) {
            drawLabel(canvas, label, lx, ly, la * Math.min(1f, p * 2f), dark);
        }
    }

    /**
     * One action as a liquid-glass drop: a light body, a sheen from the top, a light rim fading down; under the finger it
     * fills with the accent (lighter at the top) and glows. The shaders are made once (unit size) and placed by a matrix.
     */
    private void drawDrop(Canvas canvas, float x, float y, float rr, float alpha, float hover, int accent, boolean dark) {
        final int key = (dark ? 1 : 2) ^ (accent * 31);
        if (sheenShader == null || shadersFor != key) {
            shadersFor = key;
            sheenShader = new android.graphics.LinearGradient(0, -1, 0, 1,
                new int[]{dark ? 0x40FFFFFF : 0x99FFFFFF, dark ? 0x0CFFFFFF : 0x22FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.48f, 1f}, android.graphics.Shader.TileMode.CLAMP);
            rimShader = new android.graphics.LinearGradient(0, -1, 0, 1,
                dark ? 0x80FFFFFF : 0xE6FFFFFF, dark ? 0x14FFFFFF : 0x33FFFFFF, android.graphics.Shader.TileMode.CLAMP);
            glowShader = new android.graphics.RadialGradient(0, 0, 1,
                new int[]{ColorUtils.setAlphaComponent(accent, 0x80), ColorUtils.setAlphaComponent(accent, 0x30), ColorUtils.setAlphaComponent(accent, 0)},
                new float[]{0.45f, 0.7f, 1f}, android.graphics.Shader.TileMode.CLAMP);
            hoverShader = new android.graphics.LinearGradient(0, -1, 0, 1,
                ColorUtils.blendARGB(accent, 0xFFFFFFFF, 0.22f), ColorUtils.blendARGB(accent, 0xFF000000, 0.06f), android.graphics.Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        if (hover > 0.01f) {
            final float gr = rr * 1.8f;
            shaderMatrix.setScale(gr, gr);
            shaderMatrix.postTranslate(x, y);
            glowShader.setLocalMatrix(shaderMatrix);
            paint.setShader(glowShader);
            paint.setAlpha((int) (255 * alpha * hover));
            canvas.drawCircle(x, y, gr, paint);
        }
        shaderMatrix.setScale(rr, rr);
        shaderMatrix.postTranslate(x, y);
        // the body
        paint.setShader(null);
        paint.setColor(dark ? 0x26FFFFFF : 0x40FFFFFF);
        paint.setAlpha((int) (Color.alpha(paint.getColor()) * alpha));
        canvas.drawCircle(x, y, rr, paint);
        if (hover > 0.01f) {
            hoverShader.setLocalMatrix(shaderMatrix);
            paint.setShader(hoverShader);
            paint.setAlpha((int) (255 * alpha * hover));
            canvas.drawCircle(x, y, rr, paint);
        }
        // the sheen from the top
        sheenShader.setLocalMatrix(shaderMatrix);
        paint.setShader(sheenShader);
        paint.setAlpha((int) (255 * alpha));
        canvas.drawCircle(x, y, rr * 0.96f, paint);
        paint.setShader(null);
        // the rim, bright at the top
        rimShader.setLocalMatrix(shaderMatrix);
        rimPaint.setShader(rimShader);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(Math.max(1f, dp(1f)));
        rimPaint.setAlpha((int) (255 * alpha));
        canvas.drawCircle(x, y, rr - dp(0.5f), rimPaint);
        rimPaint.setShader(null);
    }

    private final Paint buttonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * One action as a plain round button in the app's own colours (like Telegram's menus): the popup surface colour with a
     * soft shadow, a thin divider-coloured edge in the dark theme; under the finger it fills with the accent.
     */
    private void drawButton(Canvas canvas, float x, float y, float rr, float alpha, float hover, int accent, boolean dark) {
        final int surface = Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resources);
        buttonPaint.setStyle(Paint.Style.FILL);
        buttonPaint.setColor(ColorUtils.blendARGB(surface, accent, hover));
        buttonPaint.setAlpha((int) (255 * alpha));
        buttonPaint.setShadowLayer(dp(10), 0, dp(3), dark ? 0x70000000 : 0x38000000); // (the paint's alpha fades it in)
        canvas.drawCircle(x, y, rr, buttonPaint);
        buttonPaint.clearShadowLayer();
        if (dark && hover < 0.99f) {
            rimPaint.setShader(null);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, dp(0.66f)));
            rimPaint.setColor(ColorUtils.setAlphaComponent(0xFFFFFFFF, (int) (0x14 * alpha * (1f - hover))));
            canvas.drawCircle(x, y, rr - dp(0.33f), rimPaint);
        }
    }

    private final android.graphics.Rect glassPad = new android.graphics.Rect();

    /**
     * One action as a round piece of the chat's glass (its blur, lens, tint and rim come from the glass settings); under
     * the finger the accent fills it.
     */
    private void drawGlassButton(Canvas canvas, BlurredBackgroundDrawable g, float x, float y, float rr, float alpha, float hover,
                                 int accent, boolean dark) {
        g.getPadding(glassPad);
        final int pad = glassPad.left;
        final int l = Math.round(x - rr) - pad, t = Math.round(y - rr) - pad;
        final int size = Math.round(rr * 2f) + pad * 2;
        final android.graphics.Rect b = g.getBounds();
        if (b.left != l || b.top != t || b.width() != size || b.height() != size) {
            g.setRadius(rr);
            g.setBounds(l, t, l + size, t + size);
        }
        g.setAlpha((int) (255 * alpha));
        g.draw(canvas);
        if (hover > 0.01f) {
            buttonPaint.setStyle(Paint.Style.FILL);
            buttonPaint.setColor(accent);
            buttonPaint.setAlpha((int) (0xE0 * alpha * hover));
            canvas.drawCircle(x, y, rr, buttonPaint);
        }
    }

    private void drawLabel(Canvas canvas, CharSequence label, float x, float y, float alpha, boolean dark) {
        final String s = TextUtils.ellipsize(label, text, getWidth() - dp(48), TextUtils.TruncateAt.END).toString();
        final float w = text.measureText(s) + dp(24), h = dp(32);
        // kept on the screen
        float left = Math.max(dp(8), Math.min(getWidth() - dp(8) - w, x - w / 2f));
        float top = Math.max(dp(8), Math.min(getHeight() - dp(8) - h, y - h / 2f));
        rect.set(left, top, left + w, top + h);
        // the label grows in a little (Telegram's tooltip feel)
        final float sc = 0.9f + 0.1f * alpha;
        canvas.save();
        canvas.scale(sc, sc, rect.centerX(), rect.centerY());
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resources), (int) (0xFF * alpha)));
        paint.setShadowLayer(dp(8), 0, dp(2), dark ? 0x60000000 : 0x30000000);
        canvas.drawRoundRect(rect, h / 2f, h / 2f, paint);
        paint.clearShadowLayer();
        text.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resources), (int) (255 * alpha)));
        canvas.drawText(s, left + dp(12), rect.centerY() - (text.descent() + text.ascent()) / 2f, text);
        canvas.restore();
    }

    private int itemAt(float x, float y) {
        int best = -1;
        float bestD = dp(46);
        for (int i = 0; i < items.size(); i++) {
            if (!shown(i)) {
                continue;
            }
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
            if (Math.abs(d - radius) < itemR + dp(12)) { // only near the buttons (no band is drawn)
                final float ang = (float) ((Math.toDegrees(Math.atan2(y - cy, x - cx)) + 360) % 360);
                float bestA = items.size() > 1 ? (END - START) / (items.size() - 1) / 2f + 2f : 30f;
                for (int i = 0; i < items.size(); i++) {
                    if (!shown(i)) {
                        continue;
                    }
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

    /** Every piece of glass the ring made (to be forgotten by the chat's glass when the ring goes). */
    public ArrayList<BlurredBackgroundDrawable> getGlasses() {
        final ArrayList<BlurredBackgroundDrawable> out = new ArrayList<>();
        for (Item it : items) {
            if (it.glass != null) {
                out.add(it.glass);
            }
        }
        if (glass != null) {
            out.add(glass);
        }
        return out;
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
        openAnimator.setDuration((long) (CLOSE_MS * Math.max(0.3f, from)));
        openAnimator.setInterpolator(null); // the same timeline backwards: actions fly back into the button, then the band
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
