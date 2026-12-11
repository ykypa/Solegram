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

    public static final int NONE = 0, GLOW = 1, TYPING = 2, SHIMMER = 3, GRADIENT = 4, WAVE = 5, SLASH = 6;
    public static final int KIND_COUNT = 7;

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

    public static int own() {
        return SolegramConfig.prefs().getInt(KEY_OWN, 0);
    }

    public static void setOwn(int v) {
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
        return kind == GLOW && mode != GLOW_RAINBOW || kind == SHIMMER || kind == GRADIENT && mode == GRADIENT_TWO || kind == TYPING || kind == SLASH;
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
            return kind == GLOW ? AndroidUtilities.dp(14) : kind == WAVE || kind == SLASH ? AndroidUtilities.dp(8) : 0;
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
                        c = Color.HSVToColor(new float[]{(now / 14f) % 360f, 0.75f, 1f});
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
                    if (gradient == null || gradientWidth != band || gradientColor != fx) {
                        gradientWidth = band;
                        gradientColor = fx;
                        gradient = new LinearGradient(0, 0, band, 0,
                            new int[]{0x00FFFFFF & fx, fx, 0x00FFFFFF & fx}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
                    }
                    final long cycle = 2400;
                    final float t = animate ? (now % cycle) / (float) cycle : 0.5f;
                    final float x = lineLeft - band + (width + band * 2) * Math.min(1f, t / 0.6f);
                    matrix.setTranslate(x, 0);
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
                    if (gradient == null || gradientWidth != width || gradientColor != second2) {
                        gradientWidth = width;
                        gradientColor = second2;
                        final int[] colors;
                        if (mode == GRADIENT_RAINBOW) {
                            colors = new int[]{0xFFFF5E5E, 0xFFFFC14D, 0xFF6BE36B, 0xFF4FB7FF, 0xFFB46BFF, 0xFFFF5E5E};
                        } else {
                            colors = new int[]{color, second2, color};
                        }
                        gradient = new LinearGradient(0, 0, width, 0, colors, null, Shader.TileMode.MIRROR);
                    }
                    final float shift = animate ? (now % 3000) / 3000f * width * 2 : 0;
                    matrix.setTranslate(shift, 0);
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
        private static final float SLASH_SLOPE_MAX = 0.2f;

        private final Path cutTop = new Path(), cutBottom = new Path();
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

        /**
         * Every few seconds an invisible blade cuts through the name along a slight diagonal (a thin streak of light in
         * the colour shows its path), the upper halves slide along the cut and the letters loosen, then they snap back
         * together one after another.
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
            final float cx = (left + right) / 2f;
            final float cy = (layout.getLineTop(0) + layout.getLineBaseline(0)) / 2f + AndroidUtilities.dp(1);
            // the cut stays inside the letters' band across the whole name (a long name gets a flatter blade)
            final float lineH = layout.getLineBottom(0) - layout.getLineTop(0);
            final float slope = -Math.min(SLASH_SLOPE_MAX, 0.3f * lineH / Math.max(1f, (right - left) / 2f));
            final float far = AndroidUtilities.dp(40);
            final float x0 = left - far, x1 = right + far;
            final float y0 = cy + slope * (x0 - cx), y1 = cy + slope * (x1 - cx);
            cutTop.rewind();
            cutTop.moveTo(x0, -far * 2);
            cutTop.lineTo(x1, -far * 2);
            cutTop.lineTo(x1, y1);
            cutTop.lineTo(x0, y0);
            cutTop.close();
            cutBottom.rewind();
            cutBottom.moveTo(x0, y0);
            cutBottom.lineTo(x1, y1);
            cutBottom.lineTo(x1, layout.getHeight() + far * 2);
            cutBottom.lineTo(x0, layout.getHeight() + far * 2);
            cutBottom.close();

            // the blade's direction and its upward normal
            final float norm = (float) Math.sqrt(1 + slope * slope);
            final float ux = 1f / norm, uy = slope / norm;
            final float nx = slope / norm, ny = -1f / norm;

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
                    final float along = AndroidUtilities.dp(4f + 2f * jitter(i, 1));
                    final float apart = AndroidUtilities.dp(1.8f + 1.2f * Math.abs(jitter(i, 2)));
                    final float turn = 7f * jitter(i, 3);
                    // the upper half slides along the blade and lifts off, the lower one drops back a little
                    drawHalf(canvas, layout, cutTop, sep * (ux * along + nx * apart), sep * (uy * along + ny * apart), sep * turn, lx, cy);
                    drawHalf(canvas, layout, cutBottom, -sep * (ux * along * 0.35f + nx * apart * 0.6f), -sep * (uy * along * 0.35f + ny * apart * 0.6f), -sep * turn * 0.5f, lx, cy);
                }
            }

            // the streak: a thin light runs along the cut, then fades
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
                    canvas.drawLine(tx, cy + slope * (tx - cx), hx, cy + slope * (hx - cx), streakPaint);
                    streakPaint.setShader(null);
                }
            }
            if (animate) {
                later(view, 16);
            }
        }

        private void drawHalf(Canvas canvas, Layout layout, Path half, float dx, float dy, float degrees, float px, float py) {
            canvas.save();
            canvas.translate(dx, dy);
            if (degrees != 0f) {
                canvas.rotate(degrees, px, py);
            }
            canvas.clipRect(slice);
            canvas.clipPath(half);
            layout.draw(canvas);
            canvas.restore();
        }
        // endregion
    }
    // endregion
}
