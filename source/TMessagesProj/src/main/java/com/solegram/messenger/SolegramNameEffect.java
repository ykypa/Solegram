/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.Layout;
import android.text.TextPaint;
import android.util.SparseArray;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.collection.LongSparseArray;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;

import java.util.Iterator;

/**
 * Effects on the own name in the profile, seen by other Solegram users too: a glow (steady, breathing, rainbow or
 * a neon flicker) in a chosen colour, a typing loop (the name is typed letter by letter, stays, is erased and typed
 * again), a light sweeping over it, a flowing gradient, a wave that now and then runs through the letters, or an
 * invisible sword that cuts the name in two from time to time (the letters then gather back). The effect travels in the same invisible bio mark as the
 * emoji next to the name (four more variation selectors: version, kind, mode, colour).
 */
public final class SolegramNameEffect {

    public static final int NONE = 0, GLOW = 1, TYPING = 2, SHIMMER = 3, GRADIENT = 4, WAVE = 5, SLASH = 6, FLAME = 7, ERROR = 8;
    public static final int KIND_COUNT = 9;

    /** Glow modes. */
    public static final int GLOW_STEADY = 0, GLOW_PULSE = 1, GLOW_RAINBOW = 2, GLOW_FLICKER = 3;
    /** Typing modes. */
    public static final int TYPING_CALM = 0, TYPING_FAST = 1;
    /** Gradient modes. */
    public static final int GRADIENT_TWO = 0, GRADIENT_RAINBOW = 1;

    public static final int[] PALETTE = {
        0xFFFFB443, 0xFFFF6B4A, 0xFFFF4F8B, 0xFFC86BFF, 0xFF8C6CFF, 0xFF4F8BFF,
        0xFF33C7FF, 0xFF2EE6C2, 0xFF5BE36B, 0xFFE6E14A, 0xFFFFFFFF, 0xFFFF9EC7
    };

    private static final String KEY_OWN = "nameEffect";
    private static final String KEY_KNOWN = "sharedNameEffect";
    private static LongSparseArray<Integer> known;

    private SolegramNameEffect() {
    }

    // region Values: kind, mode and colour packed in an int (0 = none)

    public static int pack(int kind, int mode, int color) {
        return kind <= NONE ? 0 : (kind & 0xF) << 8 | (mode & 0xF) << 4 | (color & 0xF);
    }

    public static int kindOf(int v) {
        return v >> 8 & 0xF;
    }

    public static int modeOf(int v) {
        return v >> 4 & 0xF;
    }

    public static int colorOf(int v) {
        return v & 0xF;
    }

    // read on every own name draw: kept in memory (-1 = not read yet)
    private static volatile int ownCached = -1;

    public static int own() {
        int v = ownCached;
        if (v < 0) {
            v = SolegramConfig.prefs().getInt(KEY_OWN, 0);
            ownCached = v;
        }
        return v;
    }

    /** The settings were reloaded (an import, a reset): the own effect is read again. */
    static void forgetOwn() {
        ownCached = -1;
    }

    /** Loads the effects others use off the UI thread before the first list asks for them. */
    public static void warm() {
        own();
        synchronized (SolegramNameEffect.class) {
            known();
        }
    }

    public static void setOwn(int v) {
        ownCached = v;
        SolegramConfig.prefs().edit().putInt(KEY_OWN, v).apply();
        SolegramNameEmojiShare.scheduleSync();
    }

    public static int nameOf(int kind) {
        switch (kind) {
            case GLOW: return R.string.SG_NameEffectGlow;
            case TYPING: return R.string.SG_NameEffectTyping;
            case SHIMMER: return R.string.SG_NameEffectShimmer;
            case GRADIENT: return R.string.SG_NameEffectGradient;
            case WAVE: return R.string.SG_NameEffectWave;
            case SLASH: return R.string.SG_NameEffectSlash;
            case FLAME: return R.string.SG_NameEffectFlame;
            case ERROR: return R.string.SG_NameEffectError;
            default: return R.string.SG_NameEffectNone;
        }
    }

    /** The modes of a kind (their names), or null when it has none. */
    @Nullable
    public static int[] modesOf(int kind) {
        switch (kind) {
            case GLOW: return new int[]{R.string.SG_NameEffectSteady, R.string.SG_NameEffectPulse, R.string.SG_NameEffectRainbow, R.string.SG_NameEffectFlicker};
            case TYPING: return new int[]{R.string.SG_NameEffectCalm, R.string.SG_NameEffectFast};
            case GRADIENT: return new int[]{R.string.SG_NameEffectTwoTone, R.string.SG_NameEffectRainbow};
            default: return null;
        }
    }

    /** Whether the kind (in this mode) uses the chosen colour. */
    public static boolean usesColor(int kind, int mode) {
        return kind == GLOW && mode != GLOW_RAINBOW || kind == SHIMMER || kind == GRADIENT && mode == GRADIENT_TWO || kind == TYPING || kind == SLASH || kind == FLAME;
    }
    // endregion

    // region In the bio mark (after the emoji's sixteen digits)

    static final int MARK_DIGITS = 4;
    private static final int MARK_VERSION = 1;

    /** The effect's digits for the mark, or "" for none. */
    static String markDigits(int v) {
        if (v == 0) {
            return "";
        }
        return new String(new char[]{
            (char) (0xFE00 + MARK_VERSION), (char) (0xFE00 + kindOf(v)), (char) (0xFE00 + modeOf(v)), (char) (0xFE00 + colorOf(v))
        });
    }

    /** The effect from the digits after the emoji's (0 when there is none or it is not understood). */
    static int readDigits(String about, int from) {
        if (about == null || from + MARK_DIGITS > about.length()) {
            return 0;
        }
        final int[] d = new int[MARK_DIGITS];
        for (int i = 0; i < MARK_DIGITS; i++) {
            final char c = about.charAt(from + i);
            if (c < 0xFE00 || c > 0xFE0F) {
                return 0;
            }
            d[i] = c - 0xFE00;
        }
        if (d[0] != MARK_VERSION || d[1] <= NONE || d[1] >= KIND_COUNT) {
            return 0;
        }
        return pack(d[1], d[2], d[3]);
    }

    private static synchronized LongSparseArray<Integer> known() {
        if (known == null) {
            known = new LongSparseArray<>();
            try {
                final JSONObject o = new JSONObject(SolegramConfig.prefs().getString(KEY_KNOWN, "{}"));
                final Iterator<String> keys = o.keys();
                while (keys.hasNext()) {
                    final String k = keys.next();
                    known.put(Long.parseLong(k), o.getInt(k));
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        return known;
    }

    /** Someone's bio was read: their effect (or that they have none) is noted. */
    static boolean onRead(long userId, int effect) {
        synchronized (SolegramNameEffect.class) {
            final Integer was = known().get(userId);
            if (was == null && effect == 0 || was != null && was == effect) {
                return false;
            }
            known().put(userId, effect);
        }
        // written once a burst of reads is over (a chat full of new names used to rewrite the settings file per name)
        org.telegram.messenger.AndroidUtilities.cancelRunOnUIThread(SAVE_KNOWN);
        org.telegram.messenger.AndroidUtilities.runOnUIThread(SAVE_KNOWN, 3000);
        return true;
    }

    private static final Runnable SAVE_KNOWN = () -> org.telegram.messenger.Utilities.globalQueue.postRunnable(SolegramNameEffect::saveKnown);

    private static void saveKnown() {
        final String json;
        synchronized (SolegramNameEffect.class) {
            try {
                final JSONObject o = new JSONObject();
                final LongSparseArray<Integer> map = known();
                for (int i = Math.max(0, map.size() - 3000); i < map.size(); i++) {
                    if (map.valueAt(i) != 0) {
                        o.put(String.valueOf(map.keyAt(i)), (int) map.valueAt(i));
                    }
                }
                json = o.toString();
            } catch (Throwable e) {
                FileLog.e(e);
                return;
            }
        }
        SolegramConfig.prefs().edit().putString(KEY_KNOWN, json).apply();
    }

    /** The effect on a user's name: the own one from the settings, others' as their bio says. */
    public static int of(int account, long userId) {
        if (userId == 0) {
            return 0;
        }
        if (userId == UserConfig.getInstance(account).getClientUserId()) {
            return own();
        }
        synchronized (SolegramNameEffect.class) {
            final Integer v = known().get(userId);
            return v == null ? 0 : v;
        }
    }
    // endregion

    // region Drawing

    private static final SparseArray<Renderer> renderers = new SparseArray<>();

    /** A renderer for an effect (shared: it keeps no state of a view), or null for none. */
    @Nullable
    public static Renderer renderer(int effect) {
        if (effect == 0) {
            return null;
        }
        Renderer r = renderers.get(effect);
        if (r == null) {
            r = new Renderer(effect);
            renderers.put(effect, r);
        }
        return r;
    }

    /** The view previews effects (the effect screen): it always animates, from the start, whatever the power saving. */
    public static void markPreview(View view) {
        if (view != null) {
            Renderer.preview.put(view, Boolean.TRUE);
        }
    }

    public static final class Renderer {
        private final int kind, mode, color, colorIndex;
        private final Matrix matrix = new Matrix();
        private final float[] hsvTmp = new float[3];
        private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private LinearGradient gradient;
        private float gradientWidth;
        private int gradientColor;

        private static boolean nearWhite(int c) {
            final float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            return hsv[1] < 0.15f && hsv[2] > 0.85f;
        }

        private static boolean darkText(int textColor) {
            return (0.299 * Color.red(textColor) + 0.587 * Color.green(textColor) + 0.114 * Color.blue(textColor)) < 128;
        }

        /** The effect's colour as drawn: white on a light theme (dark text) would not show, a grey-blue stands in. */
        private static int visible(int c, int textColor) {
            return nearWhite(c) && darkText(textColor) ? 0xFF8E9DB8 : c;
        }

        /** The gradient's second colour: the hue turned 50°; for white (no hue to turn) the name's own colour. */
        private static int secondColor(int c, int textColor) {
            final float[] hsv = new float[3];
            Color.colorToHSV(c, hsv);
            if (hsv[1] < 0.15f) {
                return darkText(textColor) ? 0xFF8E9DB8 : (textColor | 0xFF000000) == 0xFFFFFFFF ? 0xFFB8C4D8 : textColor | 0xFF000000;
            }
            hsv[0] = (hsv[0] + 50f) % 360f;
            return Color.HSVToColor(hsv);
        }

        Renderer(int effect) {
            kind = kindOf(effect);
            mode = modeOf(effect);
            colorIndex = Math.min(PALETTE.length - 1, colorOf(effect));
            color = PALETTE[colorIndex];
        }

        /** How far the effect draws outside the text (the glow's halo): clips round the name keep this much room. */
        public int overflow() {
            return kind == GLOW || kind == FLAME ? AndroidUtilities.dp(14) : kind == WAVE || kind == SLASH || kind == ERROR ? AndroidUtilities.dp(8) : 0;
        }

        /**
         * Whether the effects move. Telegram's own animated-emoji switches decide (the raw bits: its «premium» mapping
         * turned them off for every non-Premium user on a weaker phone), and Battery Saver stops them; a preview
         * ({@link #markPreview}) always moves — that is where the person chooses.
         */
        private static boolean animate(View view) {
            if (view != null && preview.containsKey(view)) {
                return true;
            }
            return (LiteMode.getValue() & LiteMode.FLAGS_ANIMATED_EMOJI) != 0 && !SolegramPower.saving();
        }

        /** Views where an effect is being chosen: always animated, each effect starting the moment it is picked. */
        private static final java.util.WeakHashMap<View, Boolean> preview = new java.util.WeakHashMap<>();

        /**
         * When each view began showing each effect (a cell can draw two names with different effects — the sender and a
         * mention — so it is per effect); in a preview a newly picked effect starts over.
         */
        private static final java.util.WeakHashMap<View, android.util.SparseLongArray> started = new java.util.WeakHashMap<>();
        private static final java.util.WeakHashMap<View, Integer> previewShowing = new java.util.WeakHashMap<>();

        /** Milliseconds since this view began showing this effect (so a just-picked effect plays at once). */
        private long clock(View view, long now) {
            if (view == null) {
                return now;
            }
            final int effect = pack(kind, mode, colorIndex);
            android.util.SparseLongArray s = started.get(view);
            if (s == null) {
                s = new android.util.SparseLongArray(2);
                started.put(view, s);
            }
            if (preview.containsKey(view)) {
                final Integer was = previewShowing.get(view);
                if (was == null || was != effect) {
                    previewShowing.put(view, effect);
                    s.put(effect, now);
                }
            }
            final int i = s.indexOfKey(effect);
            if (i < 0) {
                s.put(effect, now);
                return 0;
            }
            return now - s.valueAt(i);
        }

        /** A pending delayed redraw is dropped when its view leaves the window: forget it then (else none comes back). */
        private static final java.util.WeakHashMap<View, Boolean> watched = new java.util.WeakHashMap<>();
        private static final View.OnAttachStateChangeListener FORGET = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                due.remove(v);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                due.remove(v);
            }
        };

        // Slow effects (pulse, rainbow, the gradient's 3 s loop) look the same at ~20 redraws a second; the moving
        // shimmer band at ~30. The host is a whole row (a chat in the list, a message), so it is not redrawn at the
        // screen's 60-120 Hz for a name.
        private static final long SLOW_FRAME = 50, MOVING_FRAME = 33; // 20 and 30 redraws a second (battery)
        private static final long[] FLICKER_STEPS = {2000, 2080, 2160, 2210, 2300, 2330};

        /** When each host's next redraw is already asked for (UI thread): one pending redraw per view, never a pile. */
        private static final java.util.WeakHashMap<View, Long> due = new java.util.WeakHashMap<>();

        private static void later(View view, long ms) {
            // exact times (beta10 put these on a shared grid; the effects' own wake-ups — flicker steps, typing, the
            // shimmer's rest — then came up to 1.5 steps late and the effects broke)
            if (!watched.containsKey(view)) {
                watched.put(view, Boolean.TRUE);
                view.addOnAttachStateChangeListener(FORGET);
            }
            if (!view.isAttachedToWindow()) {
                return; // drawn again when it comes back
            }
            final long nowMs = SystemClock.uptimeMillis(), at = nowMs + ms;
            if (ms <= 16) {
                // the next frame (on a 90/120 Hz screen it comes sooner than 16 ms: a "due" time would swallow it)
                due.put(view, nowMs);
                view.postInvalidateOnAnimation();
                return;
            }
            final Long was = due.get(view);
            if (was != null && was > nowMs && was <= at + 4) {
                return; // a redraw no later than this one is coming
            }
            due.put(view, at);
            view.postInvalidateDelayed(ms);
        }

        /** Draws the name's layout with the effect; the paint is left as it was. */
        public void draw(View view, Canvas canvas, Layout layout, TextPaint paint) {
            final boolean animate = animate(view);
            final long now = animate ? clock(view, SystemClock.uptimeMillis()) : 0;
            final float width = layout.getLineCount() > 0 ? layout.getLineWidth(0) : 0;
            final float lineLeft = layout.getLineCount() > 0 ? layout.getLineLeft(0) : 0;
            final float lineRight = layout.getLineCount() > 0 ? layout.getLineRight(0) : 0;
            final boolean rtl = layout.getLineCount() > 0 && layout.getParagraphDirection(0) < 0;
            // a near-white colour on a light background (dark text) would vanish: a soft grey-blue there instead
            final int fx = visible(color, paint.getColor());
            switch (kind) {
                case GLOW: {
                    final float base = AndroidUtilities.dp(8);
                    float radius = base;
                    int c = fx;
                    if (mode == GLOW_PULSE) {
                        radius = base * (0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(now / 520.0)));
                    } else if (mode == GLOW_RAINBOW) {
                        hsvTmp[0] = (now / 14f) % 360f;
                        hsvTmp[1] = 0.75f;
                        hsvTmp[2] = 1f;
                        c = Color.HSVToColor(hsvTmp);
                    } else if (mode == GLOW_FLICKER) {
                        // a neon sign: mostly on, now and then a short dip
                        final long t = now % 2600;
                        final boolean dip = t > 2000 && t < 2080 || t > 2160 && t < 2210 || t > 2300 && t < 2330;
                        radius = dip ? base * 0.15f : base;
                    }
                    paint.setShadowLayer(radius, 0, 0, c);
                    layout.draw(canvas);
                    // a second pass makes the halo fuller round thin letters
                    paint.setShadowLayer(radius * 0.5f, 0, 0, c);
                    layout.draw(canvas);
                    paint.clearShadowLayer();
                    if (animate && mode != GLOW_STEADY) {
                        if (mode == GLOW_FLICKER) {
                            // nothing moves between the dips: the next redraw at the next change
                            final long t = now % 2600;
                            long next = 2600;
                            for (long b : FLICKER_STEPS) {
                                if (b > t) {
                                    next = b;
                                    break;
                                }
                            }
                            later(view, next - t);
                        } else {
                            later(view, SLOW_FRAME);
                        }
                    }
                    return;
                }
                case TYPING: {
                    final CharSequence text = layout.getText();
                    final int n = text.length();
                    if (n == 0) {
                        layout.draw(canvas);
                        return;
                    }
                    if (!animate) {
                        // still: the whole name with its caret, so the effect is still seen
                        layout.draw(canvas);
                        caretPaint.setColor(fx);
                        final float top = layout.getLineTop(0) + AndroidUtilities.dp(2), bottom = layout.getLineBottom(0) - AndroidUtilities.dp(1);
                        final float cx = rtl ? lineLeft - AndroidUtilities.dp(3.5f) : lineRight + AndroidUtilities.dp(1.5f);
                        canvas.drawRect(cx, top, cx + AndroidUtilities.dp(2), bottom, caretPaint);
                        return;
                    }
                    final long perChar = mode == TYPING_FAST ? 70 : 140;
                    final long type = n * perChar, hold = 2600, erase = n * 45L, pause = 700;
                    final long t = now % (type + hold + erase + pause);
                    int shown;
                    if (t < type) {
                        shown = (int) (t / perChar) + 1;
                    } else if (t < type + hold) {
                        shown = n;
                    } else if (t < type + hold + erase) {
                        shown = n - (int) ((t - type - hold) / 45) - 1;
                    } else {
                        shown = 0;
                    }
                    shown = Math.max(0, Math.min(n, shown));
                    final float x = shown >= n ? (rtl ? lineLeft : lineRight) : shown <= 0 ? (rtl ? lineRight : lineLeft) : layout.getPrimaryHorizontal(shown);
                    canvas.save();
                    if (rtl) {
                        canvas.clipRect(x, -AndroidUtilities.dp(8), lineRight + AndroidUtilities.dp(4), layout.getHeight() + AndroidUtilities.dp(8));
                    } else {
                        canvas.clipRect(lineLeft - AndroidUtilities.dp(4), -AndroidUtilities.dp(8), x, layout.getHeight() + AndroidUtilities.dp(8));
                    }
                    layout.draw(canvas);
                    canvas.restore();
                    // the caret blinks while it waits, stays while it types
                    final boolean typing = t < type || t >= type + hold && t < type + hold + erase;
                    if (typing || now / 450 % 2 == 0) {
                        caretPaint.setColor(fx);
                        final float top = layout.getLineTop(0) + AndroidUtilities.dp(2), bottom = layout.getLineBottom(0) - AndroidUtilities.dp(1);
                        final float cx = rtl ? x - AndroidUtilities.dp(3.5f) : x + AndroidUtilities.dp(1.5f);
                        canvas.drawRect(cx, top, cx + AndroidUtilities.dp(2), bottom, caretPaint);
                    }
                    // redrawn only when a letter comes or goes, or the caret blinks
                    final long blink = 450 - now % 450;
                    long wait;
                    if (t < type) {
                        wait = perChar - t % perChar;
                    } else if (t < type + hold) {
                        wait = Math.min(type + hold - t, blink);
                    } else if (t < type + hold + erase) {
                        wait = 45 - (t - type - hold) % 45;
                    } else {
                        wait = Math.min(type + hold + erase + pause - t, blink);
                    }
                    later(view, wait);
                    return;
                }
                case SHIMMER: {
                    layout.draw(canvas);
                    if (width <= 0) {
                        return;
                    }
                    // a soft band of light in the colour crosses the name, then rests
                    final float band = Math.max(AndroidUtilities.dp(40), width * 0.35f);
                    // made once per colour over a width of 1 and stretched by the matrix: names of other widths in the
                    // same list (the renderer is shared) no longer make a new gradient per row and frame
                    if (gradient == null || gradientWidth != -1 || gradientColor != fx) {
                        gradientWidth = -1;
                        gradientColor = fx;
                        gradient = new LinearGradient(0, 0, 1, 0,
                            new int[]{0x00FFFFFF & fx, fx, 0x00FFFFFF & fx}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
                    }
                    final long cycle = 2400;
                    final float t = animate ? (now % cycle) / (float) cycle : 0.5f;
                    final float x = lineLeft - band + (width + band * 2) * Math.min(1f, t / 0.6f);
                    matrix.setScale(band, 1f);
                    matrix.postTranslate(x, 0);
                    gradient.setLocalMatrix(matrix);
                    final Shader was = paint.getShader();
                    final int wasColor = paint.getColor();
                    paint.setShader(gradient);
                    layout.draw(canvas);
                    paint.setShader(was);
                    paint.setColor(wasColor);
                    if (animate) {
                        // the band moves for 60% of the cycle, then the name rests until the next one
                        final long inCycle = now % cycle;
                        later(view, inCycle < cycle * 0.6f ? MOVING_FRAME : cycle - inCycle);
                    }
                    return;
                }
                case GRADIENT: {
                    if (width <= 0) {
                        layout.draw(canvas);
                        return;
                    }
                    final int second2 = mode == GRADIENT_RAINBOW ? 0 : secondColor(color, paint.getColor());
                    if (gradient == null || gradientWidth != -2 || gradientColor != second2) {
                        gradientWidth = -2;
                        gradientColor = second2;
                        final int[] colors;
                        if (mode == GRADIENT_RAINBOW) {
                            colors = new int[]{0xFFFF5E5E, 0xFFFFC14D, 0xFF6BE36B, 0xFF4FB7FF, 0xFFB46BFF, 0xFFFF5E5E};
                        } else {
                            colors = new int[]{color, second2, color};
                        }
                        gradient = new LinearGradient(0, 0, 1, 0, colors, null, Shader.TileMode.MIRROR);
                    }
                    final float shift = animate ? (now % 3000) / 3000f * width * 2 : 0;
                    matrix.setScale(width, 1f);
                    matrix.postTranslate(shift, 0);
                    gradient.setLocalMatrix(matrix);
                    final Shader was = paint.getShader();
                    paint.setShader(gradient);
                    layout.draw(canvas);
                    paint.setShader(was);
                    if (animate) {
                        later(view, SLOW_FRAME);
                    }
                    return;
                }
                case WAVE: {
                    drawWave(view, canvas, layout, paint, animate, now);
                    return;
                }
                case SLASH: {
                    drawSlash(view, canvas, layout, animate, now, width, fx);
                    return;
                }
                case FLAME: {
                    drawFlame(view, canvas, layout, paint, animate, now, fx);
                    return;
                }
                case ERROR: {
                    drawError(view, canvas, layout, paint, animate, now);
                    return;
                }
                default:
                    layout.draw(canvas);
            }
        }

        // region Letters one by one (the wave and the slash move each letter on its own)

        /**
         * Letter boundaries (graphemes, so an emoji or an accented letter stays whole) per layout: the renderer is shared
         * by every view with this effect, so they are kept per layout (the starts, then the count last).
         */
        private static final java.util.WeakHashMap<Layout, int[]> piecesOf = new java.util.WeakHashMap<>();
        private static java.text.BreakIterator graphemes;
        private int[] pieceStart = new int[0];
        private int pieceCount;

        /** Splits the single-line layout's text into letters; false when it can't be done letter by letter. */
        private boolean pieces(Layout layout) {
            if (layout.getLineCount() != 1) {
                return false;
            }
            final CharSequence text = layout.getText();
            if (text == null || text.length() == 0) {
                return false;
            }
            int[] cached = piecesOf.get(layout);
            if (cached == null || cached.length < 2 || cached[cached.length - 2] != text.length()) {
                final String str = text.toString();
                if (graphemes == null) {
                    graphemes = java.text.BreakIterator.getCharacterInstance();
                }
                graphemes.setText(str);
                final int[] starts = new int[str.length() + 2];
                int count = 0;
                for (int b = graphemes.first(); b != java.text.BreakIterator.DONE && b < str.length(); b = graphemes.next()) {
                    starts[count++] = b;
                }
                starts[count] = str.length();
                cached = java.util.Arrays.copyOf(starts, count + 3);
                cached[count + 1] = str.length(); // (the text's length: a layout re-used for another text is noticed)
                cached[count + 2] = count;
                piecesOf.put(layout, cached);
            }
            pieceStart = cached;
            pieceCount = cached[cached.length - 1];
            return pieceCount > 0 && pieceCount <= 64;
        }

        private final android.graphics.RectF slice = new android.graphics.RectF();

        /** The horizontal room of letter i (in the layout's coordinates), a little wider at the name's ends. */
        private void sliceOf(Layout layout, int i) {
            final int end = layout.getLineEnd(0);
            final int a = Math.min(pieceStart[i], end), b = Math.min(pieceStart[i + 1], end);
            float x0 = layout.getPrimaryHorizontal(a);
            float x1 = b >= end ? (layout.getParagraphDirection(0) < 0 ? layout.getLineLeft(0) : layout.getLineRight(0)) : layout.getPrimaryHorizontal(b);
            if (x1 < x0) {
                final float t = x0;
                x0 = x1;
                x1 = t;
            }
            final float pad = AndroidUtilities.dp(10);
            final float edge = AndroidUtilities.dp(6);
            // only the name's outer edges get room (in a right-to-left name letter 0 is on the right)
            slice.set(x0 <= layout.getLineLeft(0) + 0.5f ? x0 - edge : x0,
                -pad, x1 >= layout.getLineRight(0) - 0.5f ? x1 + edge : x1, layout.getHeight() + pad);
        }

        private static final long WAVE_BUMP = 460, WAVE_STAGGER = 55, WAVE_REST = 1500, WAVE_CYCLE = 2800;

        /** Now and then a smooth wave runs through the name: each letter hops up and settles, one after another. */
        private void drawWave(View view, Canvas canvas, Layout layout, TextPaint paint, boolean animate, long now) {
            if (!pieces(layout)) {
                layout.draw(canvas);
                return;
            }
            final int n = pieceCount;
            final long stagger = Math.min(WAVE_STAGGER, 900 / Math.max(1, n));
            final long run = WAVE_BUMP + (n - 1) * stagger;
            final long cycle = Math.max(WAVE_CYCLE, run + WAVE_REST);
            // still (no animations): the wave caught half-way, so it is still seen
            final long t = animate ? now % cycle : run / 2;
            if (t >= run) {
                layout.draw(canvas);
                later(view, cycle - t);
                return;
            }
            final float lift = Math.min(AndroidUtilities.dp(5), paint.getTextSize() * 0.28f);
            final float base = layout.getLineBaseline(0);
            for (int i = 0; i < n; i++) {
                final float p = (t - i * stagger) / (float) WAVE_BUMP;
                sliceOf(layout, i);
                canvas.save();
                if (p > 0f && p < 1f) {
                    // sin² of the phase: the letter leaves and lands with no jolt
                    final float s = (float) Math.sin(Math.PI * p);
                    final float bump = s * s;
                    final float cx = (slice.left + slice.right) / 2f;
                    canvas.translate(0, -lift * bump);
                    canvas.scale(1f + 0.06f * bump, 1f + 0.06f * bump, cx, base);
                }
                canvas.clipRect(slice);
                layout.draw(canvas);
                canvas.restore();
            }
            if (animate) {
                later(view, 16);
            }
        }

        private static final long SLASH_STREAK = 150, SLASH_SPLIT = 380, SLASH_HOLD = 300, SLASH_JOIN = 560, SLASH_CYCLE = 5200;

        private final Paint streakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private LinearGradient streakGradient;
        private int streakColor;
        private final Matrix streakMatrix = new Matrix();

        /** Deterministic jitter in [-1, 1] for letter i (so every redraw of a frame agrees). */
        private static float jitter(int i, int salt) {
            int h = i * 0x9E3779B1 + salt * 0x85EBCA6B;
            h ^= h >>> 15;
            h *= 0x2C1B3C6D;
            h ^= h >>> 12;
            return ((h & 0xFFFF) / 32767.5f) - 1f;
        }

        private static float easeOutBack(float x) {
            final float c1 = 1.70158f, c3 = c1 + 1f;
            final float y = x - 1f;
            return 1f + c3 * y * y * y + c1 * y * y;
        }

        /** Each letter's middle (between its top and the baseline, descenders left out), per layout; then the blade's height. */
        private static final java.util.WeakHashMap<Layout, float[]> middlesOf = new java.util.WeakHashMap<>();
        private final android.graphics.Rect inkTmp = new android.graphics.Rect();

        private float[] middles(Layout layout) {
            float[] m = middlesOf.get(layout);
            if (m != null && m.length == pieceCount + 1) {
                return m;
            }
            m = new float[pieceCount + 1];
            final TextPaint p = layout.getPaint();
            final float base = layout.getLineBaseline(0), size = p.getTextSize();
            final CharSequence text = layout.getText();
            final float[] sorted = new float[pieceCount];
            for (int i = 0; i < pieceCount; i++) {
                float mid = base - size * 0.33f;
                try {
                    final int a = pieceStart[i], b = Math.min(pieceStart[i + 1], text.length());
                    if (b > a) {
                        p.getTextBounds(text.toString(), a, b, inkTmp); // (the CharSequence overload is API 29+)
                        if (inkTmp.height() > 0) {
                            mid = base + (inkTmp.top + Math.min(inkTmp.bottom, 0)) / 2f;
                        }
                    }
                } catch (Throwable ignore) {
                }
                // an emoji or a space measures oddly: kept inside the letters' band
                mid = Math.max(base - size * 0.6f, Math.min(base - size * 0.15f, mid));
                m[i] = mid;
                sorted[i] = mid;
            }
            java.util.Arrays.sort(sorted);
            m[pieceCount] = sorted[pieceCount / 2];
            middlesOf.put(layout, m);
            return m;
        }

        /**
         * Every few seconds an invisible blade cuts the name straight across, each letter exactly through its middle (a
         * thin streak of light in the colour shows the blade's path), the upper halves slide along the cut and the
         * letters loosen, then they snap back together one after another.
         */
        private void drawSlash(View view, Canvas canvas, Layout layout, boolean animate, long now, float width, int fx) {
            if (width <= 0 || !pieces(layout)) {
                layout.draw(canvas);
                return;
            }
            final int n = pieceCount;
            final long stagger = Math.min(32, 320 / Math.max(1, n));
            final long joinAt = SLASH_STREAK + SLASH_SPLIT + SLASH_HOLD;
            final long run = joinAt + SLASH_JOIN + (n - 1) * stagger;
            // still (no animations): the name held cut apart
            final long t = animate ? now % SLASH_CYCLE : joinAt - 1;
            if (t >= run) {
                layout.draw(canvas);
                later(view, SLASH_CYCLE - t);
                return;
            }
            final float left = layout.getLineLeft(0), right = layout.getLineRight(0);
            final float[] mids = middles(layout);
            final float bladeY = mids[n];

            if (t < SLASH_STREAK) {
                layout.draw(canvas);
            } else {
                for (int i = 0; i < n; i++) {
                    float sep;
                    if (t < SLASH_STREAK + SLASH_SPLIT) {
                        final float p = (t - SLASH_STREAK) / (float) SLASH_SPLIT;
                        sep = 1f - (1f - p) * (1f - p) * (1f - p);
                    } else if (t < joinAt) {
                        sep = 1f;
                    } else {
                        final float p = Math.max(0f, Math.min(1f, (t - joinAt - i * stagger) / (float) SLASH_JOIN));
                        sep = 1f - easeOutBack(p);
                    }
                    sliceOf(layout, i);
                    final float lx = (slice.left + slice.right) / 2f;
                    final float mid = mids[i];
                    final float along = AndroidUtilities.dp(4f + 2f * jitter(i, 1));
                    final float apart = AndroidUtilities.dp(1.8f + 1.2f * Math.abs(jitter(i, 2)));
                    final float turn = 5f * jitter(i, 3);
                    // the upper half slides along the blade and lifts off, the lower one drops back a little
                    drawHalf(canvas, layout, true, mid, sep * along, -sep * apart, sep * turn, lx);
                    drawHalf(canvas, layout, false, mid, -sep * along * 0.35f, sep * apart * 0.6f, -sep * turn * 0.5f, lx);
                }
            }

            // the streak: a thin light runs straight along the cut, then fades
            final float streakEnd = SLASH_STREAK + SLASH_SPLIT * 0.6f;
            if (t < streakEnd) {
                final float head = Math.min(1f, t / (float) SLASH_STREAK);
                final float fade = t < SLASH_STREAK ? 1f : 1f - (t - SLASH_STREAK) / (streakEnd - SLASH_STREAK);
                final float sx = left - AndroidUtilities.dp(6), ex = right + AndroidUtilities.dp(6);
                final float hx = sx + (ex - sx) * head;
                final float tx = Math.max(sx, hx - Math.max(AndroidUtilities.dp(30), (ex - sx) * 0.6f));
                if (hx > tx) {
                    if (streakGradient == null || streakColor != fx) {
                        streakColor = fx;
                        streakGradient = new LinearGradient(0, 0, 1, 0, new int[]{0x00FFFFFF & fx, fx, nearWhite(fx) ? fx : 0xFFFFFFFF},
                            new float[]{0f, 0.75f, 1f}, Shader.TileMode.CLAMP);
                    }
                    streakMatrix.setScale(hx - tx, 1f);
                    streakMatrix.postTranslate(tx, 0);
                    streakGradient.setLocalMatrix(streakMatrix);
                    streakPaint.setShader(streakGradient);
                    streakPaint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, fade))));
                    streakPaint.setStrokeWidth(AndroidUtilities.dp(1.6f));
                    streakPaint.setStrokeCap(Paint.Cap.ROUND);
                    canvas.drawLine(tx, bladeY, hx, bladeY, streakPaint);
                    streakPaint.setShader(null);
                }
            }
            if (animate) {
                later(view, 16);
            }
        }

        private void drawHalf(Canvas canvas, Layout layout, boolean upper, float cutY, float dx, float dy, float degrees, float px) {
            canvas.save();
            canvas.translate(dx, dy);
            if (degrees != 0f) {
                canvas.rotate(degrees, px, cutY);
            }
            if (upper) {
                canvas.clipRect(slice.left, slice.top, slice.right, cutY);
            } else {
                canvas.clipRect(slice.left, cutY, slice.right, slice.bottom);
            }
            layout.draw(canvas);
            canvas.restore();
        }

        // region Flame: the letters burn in the colour

        private final Paint flamePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Path tongue;
        private LinearGradient flameText;
        private int flameTextColor;
        private final Matrix flameMatrix = new Matrix();

        private static int mix(int a, int b, float t) {
            final float u = 1f - t;
            return 0xFF000000
                | (int) (Color.red(a) * u + Color.red(b) * t) << 16
                | (int) (Color.green(a) * u + Color.green(b) * t) << 8
                | (int) (Color.blue(a) * u + Color.blue(b) * t);
        }

        private float tongueW, tongueH;

        /**
         * A flame's tongue {@code w} × {@code h} pixels: the tip at (0, -h), the round bottom round y = 0.3h. Made in
         * pixels for the text size (before Android 9 a tiny path drawn under a big canvas scale came out blurred).
         */
        private Path tongue(float w, float h) {
            if (tongue == null || tongueW != w || tongueH != h) {
                final Path p = new Path();
                p.moveTo(0f, -h);
                p.cubicTo(0.18f * w, -0.55f * h, 0.5f * w, -0.25f * h, 0.5f * w, 0.18f * h);
                p.cubicTo(0.5f * w, 0.62f * h, -0.5f * w, 0.62f * h, -0.5f * w, 0.18f * h);
                p.cubicTo(-0.5f * w, -0.25f * h, -0.18f * w, -0.55f * h, 0f, -h);
                p.close();
                tongue = p;
                tongueW = w;
                tongueH = h;
            }
            return tongue;
        }

        /**
         * The name burns: tongues of fire in the colour lick up from the letters (each rises, sways, shrinks and fades,
         * hot at its root), the letters glow from below with a flickering halo.
         */
        private void drawFlame(View view, Canvas canvas, Layout layout, TextPaint paint, boolean animate, long now, int fx) {
            if (layout.getLineCount() < 1) {
                layout.draw(canvas);
                return;
            }
            final long t = animate ? now : 420;
            final float size = paint.getTextSize();
            final float left = layout.getLineLeft(0), right = layout.getLineRight(0);
            final float base = layout.getLineBaseline(0);
            final float capTop = base - size * 0.7f;
            final int hot = mix(fx, 0xFFFFFFFF, 0.55f);
            final int deep = mix(fx, 0xFF000000, 0.25f);
            final float w = right - left;

            // the tongues, behind the letters
            if (w > 0) {
                final float baseH = size * 0.5f, baseW = baseH * 0.58f;
                final Path path = tongue(baseW, baseH);
                // (at most 16 spots: a list with several burning names stays light)
                final float spacing = Math.max(size * 0.42f, w / 16f);
                final int spots = Math.max(2, Math.min(16, (int) (w / spacing)));
                final float step = w / spots;
                for (int i = 0; i < spots; i++) {
                    for (int k = 0; k < 2; k++) {
                        final int id = i * 2 + k;
                        final long period = 780 + (long) (220 * jitter(id, 11));
                        final long offset = (long) ((jitter(id, 12) * 0.5f + 0.5f) * period);
                        final float p = ((t + offset) % period) / (float) period;
                        final float cx = left + step * (i + 0.5f) + step * 0.4f * jitter(id, 13)
                            + AndroidUtilities.dp(1.2f) * (float) Math.sin(t / 170.0 + id);
                        final float rise = size * (0.45f + 0.15f * jitter(id, 14)) * p;
                        final float cy = capTop + size * 0.3f - rise;
                        final float h = size * (0.42f + 0.08f * jitter(id, 15)) * (1f - 0.55f * p);
                        final float tw = h * 0.58f;
                        final float alpha = (float) Math.sin(Math.PI * Math.min(1f, p * 1.15f));
                        if (alpha <= 0.02f || h <= 0) {
                            continue;
                        }
                        // hot at the root, the colour as it rises, darker at its end
                        final int c = p < 0.35f ? mix(hot, fx, p / 0.35f) : mix(fx, deep, (p - 0.35f) / 0.65f);
                        flamePaint.setColor(c);
                        flamePaint.setAlpha((int) (255 * 0.85f * alpha));
                        canvas.save();
                        canvas.translate(cx, cy);
                        canvas.rotate(10f * (float) Math.sin(t / 230.0 + id * 1.7));
                        canvas.scale(tw / baseW, h / baseH);
                        canvas.drawPath(path, flamePaint);
                        canvas.restore();
                    }
                }
            }

            // the letters: the colour, hot at their foot, with a flickering halo
            if (flameText == null || flameTextColor != fx) {
                flameTextColor = fx;
                flameText = new LinearGradient(0, 0, 0, 1, new int[]{fx, fx, hot}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
            }
            flameMatrix.setScale(1f, Math.max(1f, base - capTop));
            flameMatrix.postTranslate(0, capTop);
            flameText.setLocalMatrix(flameMatrix);
            final double flicker = 0.5 * Math.sin(t / 61.0) + 0.3 * Math.sin(t / 37.0 + 1.3) + 0.2 * Math.sin(t / 97.0 + 2.1);
            final float radius = AndroidUtilities.dp(5.5f) * (0.82f + 0.18f * (float) flicker);
            final Shader was = paint.getShader();
            paint.setShader(flameText);
            paint.setShadowLayer(radius, 0, -AndroidUtilities.dp(0.8f), fx);
            layout.draw(canvas);
            paint.clearShadowLayer();
            paint.setShader(was);
            if (animate) {
                later(view, preview.containsKey(view) ? 16 : MOVING_FRAME);
            }
        }
        // endregion

        // region Error: old-style error windows pile up on the name, then vanish

        private static final long ERR_CYCLE = 6400, ERR_GAP = 190, ERR_HOLD = 1500, ERR_OUT = 70;
        private final Paint errFill = new Paint();
        private final Paint errAa = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF errRect = new android.graphics.RectF();
        private LinearGradient errTitle;
        private final Matrix errMatrix = new Matrix();

        private void drawError(View view, Canvas canvas, Layout layout, TextPaint paint, boolean animate, long now) {
            layout.draw(canvas);
            if (layout.getLineCount() < 1) {
                return;
            }
            final float left = layout.getLineLeft(0), right = layout.getLineRight(0);
            final float width = right - left;
            if (width <= 0) {
                return;
            }
            final float lineTop = layout.getLineTop(0), lineBottom = layout.getLineBottom(0);
            final float lineH = lineBottom - lineTop;
            final float h = Math.max(AndroidUtilities.dp(10), Math.min(lineH * 0.92f, paint.getTextSize() * 1.05f));
            final float w = h * 1.75f;
            final int count = Math.max(2, Math.min(5, Math.round(width / (h * 1.5f))));
            // still (no animations): the windows all on the name
            final long cycleNo = animate ? now / ERR_CYCLE : 0;
            final long t = animate ? now % ERR_CYCLE : (count - 1) * ERR_GAP + 1;
            final long appearEnd = (count - 1) * ERR_GAP;
            final long outAt = appearEnd + ERR_HOLD;
            final long outEnd = outAt + count * ERR_OUT;
            int shown;
            if (t < appearEnd) {
                shown = (int) (t / ERR_GAP) + 1;
            } else if (t < outAt) {
                shown = count;
            } else if (t < outEnd) {
                shown = count - (int) ((t - outAt) / ERR_OUT) - 1; // the last one goes first, the way they were closed
            } else {
                shown = 0;
            }
            final int salt = (int) (cycleNo % 997);
            final float room = Math.max(0f, width - w);
            final float midY = (lineTop + lineBottom) / 2f;
            for (int k = 0; k < shown; k++) {
                // a few spread over the name, each a little down-right of the last, like the old error spam
                final float fx = left + room * (0.5f + 0.5f * jitter(salt * 7 + k, 21));
                final float fy = midY - h / 2f + h * 0.28f * jitter(salt * 7 + k, 22);
                drawErrorWindow(canvas, fx, fy, w, h);
            }
            if (animate) {
                long next;
                if (t < appearEnd) {
                    next = ERR_GAP - t % ERR_GAP;
                } else if (t < outAt) {
                    next = outAt - t;
                } else if (t < outEnd) {
                    next = ERR_OUT - (t - outAt) % ERR_OUT;
                } else {
                    next = ERR_CYCLE - t;
                }
                later(view, Math.max(16, next));
            }
        }

        /** One generic old desktop error window (grey bevelled box, blue title bar, red stop sign, two lines, a button). */
        private void drawErrorWindow(Canvas canvas, float x, float y, float w, float h) {
            final float u = h / 20f;
            final float px = Math.max(1f, u * 0.75f);
            // the box with its raised edge
            errFill.setShader(null);
            errFill.setColor(0xFFC0C0C0);
            canvas.drawRect(x, y, x + w, y + h, errFill);
            bevel(canvas, x, y, x + w, y + h, px, 0xFFFFFFFF, 0xFF404040, 0xFF808080);
            // the title bar
            final float tl = x + 1.6f * u, tt = y + 1.6f * u, tr = x + w - 1.6f * u, tb = tt + 4.6f * u;
            if (errTitle == null) {
                errTitle = new LinearGradient(0, 0, 1, 0, 0xFF000080, 0xFF1084D0, Shader.TileMode.CLAMP);
            }
            errMatrix.setScale(tr - tl, 1f);
            errMatrix.postTranslate(tl, 0);
            errTitle.setLocalMatrix(errMatrix);
            errFill.setShader(errTitle);
            canvas.drawRect(tl, tt, tr, tb, errFill);
            errFill.setShader(null);
            // its caption (a bar of white for the text) and the close box
            errFill.setColor(0xFFFFFFFF);
            canvas.drawRect(tl + 1.4f * u, tt + 1.7f * u, tl + Math.min(10f * u, (tr - tl) * 0.45f), tt + 2.9f * u, errFill);
            final float cs = 3.4f * u, cr = tr - 0.6f * u, cl = cr - cs, ct = tt + 0.6f * u, cb = ct + cs;
            errFill.setColor(0xFFC0C0C0);
            canvas.drawRect(cl, ct, cr, cb, errFill);
            bevel(canvas, cl, ct, cr, cb, Math.max(1f, px * 0.6f), 0xFFFFFFFF, 0xFF404040, 0xFF808080);
            errAa.setStyle(Paint.Style.STROKE);
            errAa.setStrokeWidth(Math.max(1f, u * 0.7f));
            errAa.setColor(0xFF000000);
            final float ci = cs * 0.3f;
            canvas.drawLine(cl + ci, ct + ci, cr - ci, cb - ci, errAa);
            canvas.drawLine(cr - ci, ct + ci, cl + ci, cb - ci, errAa);
            // the red stop sign with its white cross
            final float sx = x + 5.2f * u, sy = y + 11.4f * u, sr = 3f * u;
            errAa.setStyle(Paint.Style.FILL);
            errAa.setColor(0xFFE01010);
            canvas.drawCircle(sx, sy, sr, errAa);
            errAa.setStyle(Paint.Style.STROKE);
            errAa.setStrokeWidth(Math.max(1f, u * 0.9f));
            errAa.setColor(0xFFFFFFFF);
            final float xi = sr * 0.45f;
            canvas.drawLine(sx - xi, sy - xi, sx + xi, sy + xi, errAa);
            canvas.drawLine(sx + xi, sy - xi, sx - xi, sy + xi, errAa);
            errAa.setStyle(Paint.Style.FILL);
            // two lines of message
            errFill.setColor(0xFF202020);
            final float lx = x + 10f * u, lr = x + w - 2.6f * u;
            canvas.drawRect(lx, y + 9.4f * u, lr, y + 10.4f * u, errFill);
            canvas.drawRect(lx, y + 12.2f * u, lx + (lr - lx) * 0.62f, y + 13.2f * u, errFill);
            // the button
            final float bw = 8f * u, bl = x + (w - bw) / 2f, bt = y + 15.2f * u, bb = y + 18.4f * u;
            errFill.setColor(0xFFC0C0C0);
            canvas.drawRect(bl, bt, bl + bw, bb, errFill);
            bevel(canvas, bl, bt, bl + bw, bb, Math.max(1f, px * 0.6f), 0xFFFFFFFF, 0xFF404040, 0xFF808080);
        }

        /** A raised edge: light on the top and left, dark on the bottom and right (an outer dark and inner grey line). */
        private void bevel(Canvas canvas, float l, float t, float r, float b, float px, int light, int dark, int shade) {
            errFill.setShader(null);
            errFill.setColor(light);
            canvas.drawRect(l, t, r - px, t + px, errFill);
            canvas.drawRect(l, t, l + px, b - px, errFill);
            errFill.setColor(dark);
            canvas.drawRect(l, b - px, r, b, errFill);
            canvas.drawRect(r - px, t, r, b, errFill);
            errFill.setColor(shade);
            canvas.drawRect(l + px, b - 2 * px, r - px, b - px, errFill);
            canvas.drawRect(r - 2 * px, t + px, r - px, b - px, errFill);
        }
        // endregion
        // endregion
    }
    // endregion
}
