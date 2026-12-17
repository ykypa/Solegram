/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Bitmap;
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

    public static final int NONE = 0, GLOW = 1, TYPING = 2, SHIMMER = 3, GRADIENT = 4, WAVE = 5, SLASH = 6, ERROR = 8, STRIKE = 9; // (was the pixel «Бластер» in beta8–9; the same number, so a picked one becomes the strike)
    /** Kind 7 was «Пламя» (3.6.1-beta4), removed on request: a value with it reads as no effect. */
    static final int RETIRED_FLAME = 7;
    public static final int KIND_COUNT = 10;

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
            if (kindOf(v) == RETIRED_FLAME) {
                v = 0;
            }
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
            case ERROR: return R.string.SG_NameEffectError;
            case STRIKE: return R.string.SG_NameEffectStrike;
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

    /** Whether the kind is offered in the effect picker (a removed kind keeps its number but is not listed). */
    public static boolean listed(int kind) {
        return kind >= 0 && kind < KIND_COUNT && kind != RETIRED_FLAME;
    }

    /** Whether the kind (in this mode) uses the chosen colour. */
    public static boolean usesColor(int kind, int mode) {
        return kind == GLOW && mode != GLOW_RAINBOW || kind == SHIMMER || kind == GRADIENT && mode == GRADIENT_TWO || kind == TYPING || kind == SLASH || kind == STRIKE;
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
        if (d[0] != MARK_VERSION || d[1] <= NONE || d[1] >= KIND_COUNT || d[1] == RETIRED_FLAME) {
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
        if (effect == 0 || kindOf(effect) == RETIRED_FLAME) {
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
            return kind == GLOW ? AndroidUtilities.dp(14) : kind == ERROR ? AndroidUtilities.dp(14) : kind == STRIKE ? AndroidUtilities.dp(24) : kind == WAVE || kind == SLASH ? AndroidUtilities.dp(8) : 0;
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
                case ERROR: {
                    drawError(view, canvas, layout, paint, animate, now);
                    return;
                }
                case STRIKE: {
                    drawStrike(view, canvas, layout, paint, animate, now, fx);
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


        // region Strike: a blade cuts across the name, a big damage number pops up, the letters crumble and come back

        private static final long ST_SLASH = 230, ST_SLASH_OUT = 180, ST_SHAKE = 380, ST_NUM_IN = 260, ST_NUM_HOLD = 950,
            ST_NUM_OUT = 360, ST_DUST_AT = 430, ST_DUST_ROW = 260, ST_DUST_FLY = 820, ST_BACK_GAP = 300,
            ST_BACK_SPREAD = 760, ST_BACK_FLY = 460, ST_CYCLE = 6800;
        private static final String ST_DAMAGE = "99999";

        private final Paint blPaint = new Paint();
        private final Paint blGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Rect blSrc = new android.graphics.Rect();
        private final android.graphics.RectF blDst = new android.graphics.RectF();

        /** The name drawn once into a picture, and the cells of it that hold ink (they fly as dust), per layout. */
        private static final class BlasterInk {
            Bitmap bitmap;
            int color;
            float left;
            int cell;
            int[] cells; // x, y pairs (cell coordinates)
            int rows;
        }

        private static final java.util.WeakHashMap<Layout, BlasterInk> inkOf = new java.util.WeakHashMap<>();

        @Nullable
        private static BlasterInk ink(Layout layout, float left, float right, float textSize) {
            final TextPaint lp = layout.getPaint();
            // keyed by the colour without its alpha (a fading name keeps its picture; the alpha is applied when drawing)
            final int color = lp.getColor() | 0xFF000000;
            BlasterInk k = inkOf.get(layout);
            if (k != null && k.color == color && k.left == left) {
                return k; // (a failed one too: bitmap null, the plain name is drawn — never retried every frame)
            }
            final int w = (int) Math.ceil(right - left) + 2, h = layout.getHeight();
            final BlasterInk failed = new BlasterInk();
            failed.color = color;
            failed.left = left;
            if (w <= 2 || h <= 0 || w > 4096 || h > 1024) {
                inkOf.put(layout, failed);
                return failed;
            }
            final int wasAlpha = lp.getAlpha();
            try {
                final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                final Canvas c = new Canvas(b);
                c.translate(-left + 1, 0);
                lp.setAlpha(255);
                try {
                    layout.draw(c);
                } finally {
                    lp.setAlpha(wasAlpha);
                }
                // cells about a tenth of the letters' size; never more than ~700 of them (a long name gets bigger dust)
                int cell = Math.max(AndroidUtilities.dp(1.5f), Math.round(textSize / 10f));
                final int[] px = new int[w * h];
                b.getPixels(px, 0, w, 0, 0, w, h);
                int[] cells;
                int n;
                while (true) {
                    final int cw = (w + cell - 1) / cell, ch = (h + cell - 1) / cell;
                    cells = new int[cw * ch * 2];
                    n = 0;
                    for (int cy = 0; cy < ch; cy++) {
                        for (int cx = 0; cx < cw; cx++) {
                            boolean inked = false;
                            final int x1 = Math.min(w, (cx + 1) * cell), y1 = Math.min(h, (cy + 1) * cell);
                            for (int y = cy * cell; y < y1 && !inked; y++) {
                                for (int x = cx * cell; x < x1; x++) {
                                    if ((px[y * w + x] >>> 24) > 40) {
                                        inked = true;
                                        break;
                                    }
                                }
                            }
                            if (inked) {
                                cells[n * 2] = cx;
                                cells[n * 2 + 1] = cy;
                                n++;
                            }
                        }
                    }
                    if (n <= 700 || cell > AndroidUtilities.dp(6)) {
                        break;
                    }
                    cell++;
                }
                k = new BlasterInk();
                k.bitmap = b;
                k.color = color;
                k.left = left;
                k.cell = cell;
                k.cells = java.util.Arrays.copyOf(cells, n * 2);
                k.rows = Math.max(1, (h + cell - 1) / cell);
                inkOf.put(layout, k);
                return k;
            } catch (Throwable e) {
                inkOf.put(layout, failed);
                return failed;
            }
        }

        private final Paint stNumFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stNumStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path stSlash = new Path();
        private final Paint stKnifePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Matrix stKnifeMatrix = new Matrix();
        /** The knife picture the owner gave (res/drawable-nodpi/sg_strike_knife), decoded once; null if it can't be. */
        private static Bitmap stKnife;
        private static boolean stKnifeTried;
        /** The damage number picture the owner gave (res/drawable-nodpi/sg_strike_damage), decoded once. */
        private static Bitmap stDamage;
        private static boolean stDamageTried;
        private final android.graphics.RectF stDamageDst = new android.graphics.RectF();

        @Nullable
        private static Bitmap damagePicture() {
            if (!stDamageTried) {
                stDamageTried = true;
                try {
                    stDamage = android.graphics.BitmapFactory.decodeResource(
                        org.telegram.messenger.ApplicationLoader.applicationContext.getResources(), R.drawable.sg_strike_damage);
                    if (stDamage != null) {
                        stDamage.setHasMipMap(true);
                    }
                } catch (Throwable ignore) {
                }
            }
            return stDamage;
        }

        @Nullable
        private static Bitmap knife() {
            if (!stKnifeTried) {
                stKnifeTried = true;
                try {
                    stKnife = android.graphics.BitmapFactory.decodeResource(
                        org.telegram.messenger.ApplicationLoader.applicationContext.getResources(), R.drawable.sg_strike_knife);
                    if (stKnife != null) {
                        stKnife.setHasMipMap(true); // drawn 2–3× smaller and turning: no shimmer on the pixel edges
                    }
                } catch (Throwable ignore) {
                }
            }
            return stKnife;
        }

        private static float ease3(float x) {
            final float y = 1f - Math.max(0f, Math.min(1f, x));
            return 1f - y * y * y;
        }

        /**
         * Every few seconds a bright blade stroke in the effect's colour cuts across the name, the name jolts, a big red
         * damage number pops up over it, and the letters crumble into dust (top rows first) that drifts up and away;
         * then the dust flies back piece by piece and the name is whole again.
         */
        private void drawStrike(View view, Canvas canvas, Layout layout, TextPaint paint, boolean animate, long now, int fx) {
            if (layout.getLineCount() != 1) {
                layout.draw(canvas);
                return;
            }
            final float left = layout.getLineLeft(0), right = layout.getLineRight(0);
            final float width = right - left;
            if (width <= 0) {
                layout.draw(canvas);
                return;
            }
            if (!animate) {
                layout.draw(canvas); // still: the plain name (no number or dust left standing on it)
                return;
            }
            final float pa = paint.getAlpha() / 255f;
            if (pa <= 0.01f) {
                return;
            }
            final float size = paint.getTextSize();
            final float base = layout.getLineBaseline(0);
            final float top = base - size * 0.75f;
            final long tDustEnd = ST_DUST_AT + ST_DUST_ROW + 60 + ST_DUST_FLY;
            final long tBack = tDustEnd + ST_BACK_GAP, tBackEnd = tBack + ST_BACK_SPREAD + ST_BACK_FLY;
            final long tNumEnd = ST_SLASH + ST_NUM_IN + ST_NUM_HOLD + ST_NUM_OUT;
            final long cycleNo = animate ? now / ST_CYCLE : 0;
            // still (no animations): the name whole with the number over it
            final long t = animate ? now % ST_CYCLE : ST_SLASH + ST_NUM_IN;

            // the name jolts sideways when the blade hits
            float shake = 0f;
            if (animate && t >= ST_SLASH * 0.5f && t < ST_SLASH * 0.5f + ST_SHAKE) {
                final float q = (t - ST_SLASH * 0.5f) / ST_SHAKE;
                shake = AndroidUtilities.dp(3) * (1f - q) * (1f - q) * (float) Math.sin(q * Math.PI * 7);
            }
            final BlasterInk k = t >= ST_DUST_AT && t < tBackEnd ? ink(layout, left, right, size) : null;
            canvas.save();
            canvas.translate(shake, 0);
            if (k == null || k.bitmap == null) {
                layout.draw(canvas);
            } else {
                drawStrikeDust(canvas, k, t, tBack, width, fx, (int) (cycleNo % 997), pa);
            }
            canvas.restore();

            // the blade: the slash sprite's phases (the owner's picture, turned to lie along the name, slightly
            // slanted down to the right through the letters' middle); the knife rides its growing end
            if (t < ST_SLASH + ST_SLASH_OUT) {
                final float head = slashHead(t); // the knife stays on the drawn phase's tip
                // grows in 5 phases, then shrinks in 4 steps the same way (the tail runs after the tip to the right end)
                final int phase = t < ST_SLASH ? (int) Math.min(4, t / (ST_SLASH / 5f)) : 4;
                final int keepRows = t < ST_SLASH ? ST_SPRITE_H
                    : ST_SHRINK[(int) Math.min(ST_SHRINK.length - 1, (t - ST_SLASH) / (ST_SLASH_OUT / (float) ST_SHRINK.length))];
                final float fade = t < ST_SLASH ? 1f : 1f - (t - ST_SLASH) / (float) ST_SLASH_OUT;
                final float midY = base - size * 0.36f;
                drawSlashSprite(canvas, left - AndroidUtilities.dp(6), right + AndroidUtilities.dp(6), midY, size, phase, keepRows, head, pa);
                final Bitmap kb = knife();
                if (kb != null) {
                    final float ks = Math.max(AndroidUtilities.dp(20), Math.min(AndroidUtilities.dp(26), size * 1.6f)); // (turned, it stays inside the 24dp room past the name's ends)
                    final float kx = stHeadX; // on the slash's growing end, kept inside the room the slash was fitted to
                    final float ky = Math.max(stTopLimit + ks * 0.45f, Math.min(stBottomLimit - ks * 0.45f, stHeadY));
                    final float ka = Math.min(1f, t / 60f) * fade * pa;
                    stKnifeMatrix.reset();
                    stKnifeMatrix.postTranslate(-kb.getWidth() / 2f, -kb.getHeight() / 2f);
                    stKnifeMatrix.postScale(ks / kb.getWidth(), ks / kb.getHeight());
                    stKnifeMatrix.postRotate(-35f + 70f * head);
                    stKnifeMatrix.postTranslate(kx, ky);
                    stKnifePaint.setAlpha((int) (255 * ka));
                    canvas.drawBitmap(kb, stKnifeMatrix, stKnifePaint);
                }
            }

            // the damage number
            if (t >= ST_SLASH * 0.6f && t < tNumEnd) {
                final float tn = t - ST_SLASH * 0.6f;
                float scale, alpha, rise;
                if (tn < ST_NUM_IN) {
                    final float q = tn / ST_NUM_IN;
                    scale = 0.35f + 0.65f * easeOutBack(q);
                    alpha = Math.min(1f, q * 2.5f);
                    rise = 0f;
                } else if (tn < ST_NUM_IN + ST_NUM_HOLD) {
                    scale = 1f;
                    alpha = 1f;
                    rise = 0f;
                } else {
                    final float q = Math.min(1f, (tn - ST_NUM_IN - ST_NUM_HOLD) / ST_NUM_OUT);
                    scale = 1f;
                    alpha = 1f - q;
                    rise = q * AndroidUtilities.dp(8);
                }
                drawDamage(canvas, left, right, base - size * 0.5f - rise, size, scale, alpha * pa);
            }

            if (animate) {
                final long frame = preview.containsKey(view) ? 16 : MOVING_FRAME;
                final long busyEnd = Math.max(tNumEnd, tDustEnd);
                later(view, t < busyEnd ? frame : t < tBack ? tBack - t : t < tBackEnd ? frame : ST_CYCLE - t);
            }
        }

        /**
         * The slash: 5 phases cut from the owner's picture, on one grid of ST_SPRITE_W × ST_SPRITE_H cells ('#' = lit).
         * In the picture the slash stands upright and grows from the bottom up (phases 0–4). Drawn lying along the name
         * it grows left to right, then shrinks the same way (its tail runs after the tip: `keepRows` of the full one).
         */
        private static final String[] ST_SPRITE = {
            "..................................................................................................................................................................................................................................#.....................",
            "...................................................................................................................................................................................................................#......#.......#.....................",
            "...........................................................................................................................................#.......#.......#.......#......##......##......##......##......##......#.......#.......#.....................",
            "...........................................................................#.......#.......#......##......##......##......##......##......#......##......##......##......##......##......##.......#.......#.......#.......#.......#.....................",
            "..#.......#.......#..............#.......#.......#.......#.......#......##......##......##......##......##......##......##......##......##......###.....###......##......##......##......##......##......##......##.......#.......#.......#........#....",
        };
        private static final int ST_SPRITE_W = 8, ST_SPRITE_H = 31;
        /** The slash's slant from the horizontal, degrees (a "\\" from the top left to the bottom right). */
        private static final float ST_SLASH_ANGLE = 45f;
        /** Rows of the full slash left while it shrinks (from the right end). */
        private static final int[] ST_SHRINK = {24, 17, 10, 4};
        private static final int ST_SLASH_COLOR = 0xFFFB7171; // the picture's own colour
        /** Per phase: lit runs of cells as {col0, row, col1} triples (a run = neighbouring cells in one row). */
        private static int[][] stRuns;
        /** The full slash's middle column per row (phase 4), for the knife's path. */
        private static float[] stSpine;
        /** The full slash's lit cells' box {x0, y0, x1, y1} in grid cells. */
        private static float[] stBox;
        /** How far along (0..1, left to right) each growing phase (0–4) has reached. */
        private static float[] stTips;

        private static boolean slashSprite() {
            if (stRuns != null) {
                return true;
            }
            final int[][] runs = new int[ST_SPRITE.length][];
            for (int f = 0; f < ST_SPRITE.length; f++) {
                final String s = ST_SPRITE[f];
                final int[] tmp = new int[ST_SPRITE_W * ST_SPRITE_H * 3];
                int n = 0;
                for (int y = 0; y < ST_SPRITE_H; y++) {
                    int x = 0;
                    while (x < ST_SPRITE_W) {
                        if (s.charAt(y * ST_SPRITE_W + x) != '#') {
                            x++;
                            continue;
                        }
                        final int x0 = x;
                        while (x < ST_SPRITE_W && s.charAt(y * ST_SPRITE_W + x) == '#') {
                            x++;
                        }
                        tmp[n++] = x0;
                        tmp[n++] = y;
                        tmp[n++] = x;
                    }
                }
                runs[f] = java.util.Arrays.copyOf(tmp, n);
            }
            final float[] tips = new float[5];
            for (int f = 0; f < 5; f++) {
                final String s = ST_SPRITE[f];
                int top = ST_SPRITE_H;
                for (int i = 0; i < s.length(); i++) {
                    if (s.charAt(i) == '#') {
                        top = i / ST_SPRITE_W;
                        break;
                    }
                }
                tips[f] = (ST_SPRITE_H - top) / (float) ST_SPRITE_H;
            }
            final float[] spine = new float[ST_SPRITE_H];
            final String full = ST_SPRITE[4];
            for (int y = 0; y < ST_SPRITE_H; y++) {
                float sum = 0;
                int n = 0;
                for (int x = 0; x < ST_SPRITE_W; x++) {
                    if (full.charAt(y * ST_SPRITE_W + x) == '#') {
                        sum += x + 0.5f;
                        n++;
                    }
                }
                spine[y] = n > 0 ? sum / n : -1;
            }
            for (int y = 0; y < ST_SPRITE_H; y++) { // empty rows: from the nearest lit ones
                if (spine[y] < 0) {
                    final float up = y > 0 ? spine[y - 1] : -1;
                    float down = -1;
                    for (int k = y + 1; k < ST_SPRITE_H && down < 0; k++) {
                        down = spine[k];
                    }
                    spine[y] = up >= 0 && down >= 0 ? (up + down) / 2f : up >= 0 ? up : down >= 0 ? down : 1f;
                }
            }
            float bx0 = ST_SPRITE_W, by0 = ST_SPRITE_H, bx1 = 0, by1 = 0;
            for (int i = 0; i < full.length(); i++) {
                if (full.charAt(i) == '#') {
                    final int x = i % ST_SPRITE_W, y = i / ST_SPRITE_W;
                    bx0 = Math.min(bx0, x);
                    by0 = Math.min(by0, y);
                    bx1 = Math.max(bx1, x + 1);
                    by1 = Math.max(by1, y + 1);
                }
            }
            stBox = bx1 > bx0 ? new float[] {bx0, by0, bx1, by1} : new float[] {0, 0, ST_SPRITE_W, ST_SPRITE_H};
            stSpine = spine;
            stTips = tips;
            stRuns = runs;
            return true;
        }

        /** How far the slash has grown at time t of its growing part (0..1): from one phase's tip to the next one's. */
        private static float slashHead(long t) {
            if (!slashSprite()) {
                return Math.min(1f, t / (float) ST_SLASH);
            }
            if (t >= ST_SLASH) {
                return 1f;
            }
            final float pos = t / (ST_SLASH / 5f);
            final int p = Math.min(4, (int) pos);
            final float from = p == 0 ? 0f : stTips[p - 1];
            return from + (stTips[p] - from) * ease3(pos - p);
        }

        /** Where the knife is this frame (on the slash's growing end). */
        private float stHeadX, stHeadY;
        /** The room the slash was fitted into this frame (the knife is kept inside it too). */
        private float stTopLimit, stBottomLimit;
        private final Paint stSpritePaint = new Paint(); // no anti-aliasing: the cells stay hard pixels
        private final Matrix stSpriteMatrix = new Matrix();
        private final float[] stPoint = new float[2];

        /**
         * Draws one phase of the slash centred between x0 and x1 on midY: the picture turned right side up (it grows
         * from the top) and slanted ST_SLASH_ANGLE° as a "\\" from the top left to the bottom right, square cells.
         * The cells are drawn as rects under the matrix (crisp on every Android: a scaled bitmap would be smoothed).
         * Sets the knife's place (the end grown so far, `head` 0..1 along the full slash's spine).
         */
        private void drawSlashSprite(Canvas canvas, float x0, float x1, float midY, float size, int phase, int keepRows, float head, float alpha) {
            stHeadX = x0;
            stHeadY = midY; // (the knife's place even when nothing is drawn; the renderer is shared, never stale)
            stTopLimit = stBottomLimit = midY;
            if (!slashSprite()) {
                return;
            }
            // square cells like the picture, the full slash's box centred between the room above the name (a chat row
            // has only ~5–14dp over the name's line) and the room below it, small enough to fit both
            final float up = size * 0.64f + AndroidUtilities.dp(4), down = size * 0.61f + AndroidUtilities.dp(20);
            stTopLimit = midY - up;
            stBottomLimit = midY + down;
            final double sinA = Math.sin(Math.toRadians(ST_SLASH_ANGLE)), cosA = Math.cos(Math.toRadians(ST_SLASH_ANGLE));
            final float boxW = stBox[2] - stBox[0], boxH = stBox[3] - stBox[1];
            final float cell = Math.max(AndroidUtilities.dp(1f), Math.min(size * 0.14f,
                (float) ((up + down) / (boxH * sinA + boxW * cosA))));
            final Matrix m = stSpriteMatrix;
            m.reset();
            m.postTranslate(-(stBox[0] + stBox[2]) / 2f, -(stBox[1] + stBox[3]) / 2f); // the full slash's box centre
            m.postScale(cell, -cell);                  // the picture was upside down: it grows from the top
            m.postRotate(-(90f - ST_SLASH_ANGLE));     // upright → a "\\" slash, its top end on the left
            m.postTranslate((x0 + x1) / 2f, midY + (down - up) / 2f);
            // the knife: along the full slash's spine, from where it starts (top left) to its tip (bottom right)
            final float row = Math.max(0f, Math.min(ST_SPRITE_H, ST_SPRITE_H * (1f - head)));
            final float rf = Math.max(0f, Math.min(ST_SPRITE_H - 1, row - 0.5f)); // between row centres
            final int ra = (int) rf, rb = Math.min(ST_SPRITE_H - 1, ra + 1);
            stPoint[0] = stSpine[ra] + (stSpine[rb] - stSpine[ra]) * (rf - ra);
            stPoint[1] = row;
            m.mapPoints(stPoint);
            stHeadX = stPoint[0];
            stHeadY = stPoint[1];
            if (alpha <= 0.01f || phase < 0 || phase >= stRuns.length) {
                return;
            }
            stSpritePaint.setColor(ST_SLASH_COLOR);
            stSpritePaint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
            final int[] runs = stRuns[phase];
            canvas.save();
            canvas.concat(m);
            for (int i = 0; i + 2 < runs.length; i += 3) {
                if (runs[i + 1] >= keepRows) {
                    continue; // (row 0 is the right end: the tail's rows go first)
                }
                canvas.drawRect(runs[i], runs[i + 1], runs[i + 2], runs[i + 1] + 1, stSpritePaint);
            }
            canvas.restore();
        }

        private void drawDamage(Canvas canvas, float left, float right, float bottom, float size, float scale, float alpha) {
            if (alpha <= 0.01f) {
                return;
            }
            // over the upper half of the letters (it stays inside the room the clips keep), never past the name's ends
            final float ts = Math.min(AndroidUtilities.dp(16), Math.max(AndroidUtilities.dp(11), size * 0.8f));
            final Bitmap pic = damagePicture();
            if (pic != null && pic.getHeight() > 0) {
                // about the old text's size; a short name keeps it within the room the clips leave past its ends
                final float aspect = pic.getWidth() / (float) pic.getHeight();
                final float pw = Math.min(ts * 0.8f * aspect, ((right - left) + 2f * AndroidUtilities.dp(21)) / 1.07f);
                final float ph = pw / aspect, phalf = pw / 2f;
                float pcx = left + (right - left) * 0.62f;
                if (right - left >= pw) {
                    pcx = Math.max(left + phalf, Math.min(right - phalf, pcx));
                } else {
                    pcx = (left + right) / 2f;
                }
                stDamageDst.set(pcx - phalf, bottom - ph, pcx + phalf, bottom);
                stKnifePaint.setAlpha((int) (255 * alpha));
                canvas.save();
                canvas.scale(scale, scale, pcx, bottom - ph / 2f);
                canvas.drawBitmap(pic, null, stDamageDst, stKnifePaint);
                canvas.restore();
                stKnifePaint.setAlpha(255);
                return;
            }
            stNumFill.setTypeface(AndroidUtilities.bold());
            stNumFill.setTextSize(ts);
            stNumFill.setTextAlign(Paint.Align.CENTER);
            stNumStroke.setTypeface(AndroidUtilities.bold());
            stNumStroke.setTextSize(ts);
            stNumStroke.setTextAlign(Paint.Align.CENTER);
            stNumStroke.setStyle(Paint.Style.STROKE);
            stNumStroke.setStrokeJoin(Paint.Join.ROUND);
            stNumStroke.setStrokeWidth(Math.max(AndroidUtilities.dp(2.4f), ts * 0.22f));
            stNumStroke.setColor(0xFFFF2A2A); // red outline
            stNumStroke.setAlpha(255);
            stNumFill.setColor(0xFF000000); // black digits
            stNumFill.setAlpha(255);
            final float half = stNumFill.measureText(ST_DAMAGE) / 2f + stNumStroke.getStrokeWidth() / 2f;
            float cx = left + (right - left) * 0.62f;
            if (right - left >= half * 2f) {
                cx = Math.max(left + half, Math.min(right - half, cx));
            } else {
                cx = (left + right) / 2f;
            }
            // one layer for both passes: while fading, the black digits don't let the red outline's inner half through
            canvas.saveLayerAlpha(cx - half * 1.2f - ts, bottom - ts * 1.5f, cx + half * 1.2f + ts, bottom + ts * 0.6f, (int) (255 * alpha));
            canvas.scale(scale, scale, cx, bottom);
            canvas.drawText(ST_DAMAGE, cx, bottom, stNumStroke);
            canvas.drawText(ST_DAMAGE, cx, bottom, stNumFill);
            canvas.restore();
        }

        /** The name as cells: in place, crumbling top rows first (drifting up and apart), or flying back home. */
        private void drawStrikeDust(Canvas canvas, BlasterInk k, long t, long tBack, float width, int fx, int salt, float pa) {
            final int cell = k.cell, n = k.cells.length / 2;
            final float ox = k.left - 1;
            final int dust = blendColors(k.color | 0xFF000000, 0xFFFFFFFF, 0.25f);
            final float drift = AndroidUtilities.dp(16), lift = AndroidUtilities.dp(18);
            for (int i = 0; i < n; i++) {
                final int cx = k.cells[i * 2], cy = k.cells[i * 2 + 1];
                final float hx = ox + cx * cell, hy = cy * cell;
                final float rowF = cy / (float) k.rows;
                final float xf = Math.max(0f, Math.min(1f, (hx - k.left) / width));
                final float j1 = jitter(i, salt * 7 + 1), j2 = jitter(i, salt * 7 + 2), j3 = jitter(i, salt * 7 + 3);
                final long hit = ST_DUST_AT + (long) (ST_DUST_ROW * rowF) + (long) (60 * xf) + (long) (30 + 30 * j3);
                final float ex = hx + drift * j1, ey = hy - lift * (0.4f + 0.6f * Math.abs(j2));
                if (t < hit) {
                    drawCell(canvas, k, cx, cy, hx, hy, (int) (255 * pa), 1f);
                } else if (t < tBack) {
                    final float q = Math.min(1f, (t - hit) / (float) ST_DUST_FLY);
                    if (q >= 1f) {
                        continue;
                    }
                    final float e = ease3(q);
                    final float sx = hx + (ex - hx) * e + AndroidUtilities.dp(1.5f) * (float) Math.sin(q * 6 + i);
                    final float sy = hy + (ey - hy) * e;
                    final float sz = cell * (1f - 0.45f * q);
                    blPaint.setColor(dust);
                    blPaint.setAlpha((int) (255 * pa * (1f - q) * (1f - q * 0.3f)));
                    canvas.drawRect(sx, sy, sx + sz, sy + sz, blPaint);
                } else {
                    final long start = tBack + (long) (ST_BACK_SPREAD * (0.5f + 0.5f * jitter(i, salt * 7 + 4)));
                    if (t < start) {
                        continue;
                    }
                    final float q = Math.min(1f, (t - start) / (float) ST_BACK_FLY);
                    final float e = ease3(q);
                    drawCell(canvas, k, cx, cy, ex + (hx - ex) * e, ey + (hy - ey) * e, (int) (255 * pa * Math.min(1f, q * 1.6f)), 0.6f + 0.4f * e);
                }
            }
            blPaint.setAlpha(255);
        }

        private void drawCell(Canvas canvas, BlasterInk k, int cx, int cy, float x, float y, int alpha, float scale) {
            final int cell = k.cell;
            blSrc.set(cx * cell, cy * cell, Math.min(k.bitmap.getWidth(), (cx + 1) * cell), Math.min(k.bitmap.getHeight(), (cy + 1) * cell));
            final float w = blSrc.width() * scale, h = blSrc.height() * scale;
            final float ix = x + (blSrc.width() - w) / 2f, iy = y + (blSrc.height() - h) / 2f;
            blDst.set(ix, iy, ix + w, iy + h);
            blPaint.setColor(0xFFFFFFFF);
            blPaint.setAlpha(alpha);
            canvas.drawBitmap(k.bitmap, blSrc, blDst, blPaint);
        }

        private static int blendColors(int a, int b, float f) {
            return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
        }
        // endregion

        // region Error: old-style error windows pile up on the name, then vanish

        private static final long ERR_CYCLE = 6400, ERR_GAP = 75, ERR_HOLD = 1400, ERR_OUT = 40;
        private static final int ERR_MAX = 18;
        private final Paint errFill = new Paint();
        private final Paint errAa = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF errRect = new android.graphics.RectF();
        private LinearGradient errTitle;
        private final Matrix errMatrix = new Matrix();

        private final int[] errOrder = new int[ERR_MAX];

        /**
         * Small error windows pile up along the name's edges (its ends, above and below the letters), in a random
         * order and at random places along the outline each time, stay a moment, then close last-first.
         */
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
            final float size = paint.getTextSize();
            final float base = layout.getLineBaseline(0);
            // the letters' band: its outline is where the windows sit (half over the letters, half outside)
            final float top = base - size * 0.72f, bottom = base;
            final float h = Math.max(AndroidUtilities.dp(7), Math.min(AndroidUtilities.dp(11), size * 0.48f));
            final float w = h * 1.7f;
            final float perimeter = 2f * (width + (bottom - top));
            final int count = Math.max(6, Math.min(ERR_MAX, Math.round(perimeter / (w * 0.95f))));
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
            if (shown > 0) {
                final int salt = (int) (cycleNo % 997);
                // the places: spread evenly round the outline from a random start, each nudged; they come in a shuffled order
                for (int k = 0; k < count; k++) {
                    errOrder[k] = k;
                }
                for (int k = count - 1; k > 0; k--) {
                    final int r = (int) ((jitter(salt * 31 + k, 41) * 0.5f + 0.5f) * (k + 1)) % (k + 1);
                    final int tmp = errOrder[k];
                    errOrder[k] = errOrder[r];
                    errOrder[r] = tmp;
                }
                final float start = (jitter(salt, 42) * 0.5f + 0.5f) * perimeter;
                final float bandH = bottom - top;
                for (int k = 0; k < shown; k++) {
                    final int slot = errOrder[k];
                    float d = (start + perimeter * (slot + 0.5f + 0.35f * jitter(salt * 13 + slot, 43)) / count) % perimeter;
                    if (d < 0) {
                        d += perimeter;
                    }
                    // a point on the outline: top edge → right end → bottom edge → left end
                    float px, py;
                    if (d < width) {
                        px = left + d;
                        py = top;
                    } else if (d < width + bandH) {
                        px = right;
                        py = top + (d - width);
                    } else if (d < 2 * width + bandH) {
                        px = right - (d - width - bandH);
                        py = bottom;
                    } else {
                        px = left;
                        py = bottom - (d - 2 * width - bandH);
                    }
                    // centred on the edge, pushed a little outward or inward
                    px += w * 0.22f * jitter(salt * 17 + slot, 44);
                    py += h * 0.25f * jitter(salt * 19 + slot, 45);
                    drawErrorWindow(canvas, px - w / 2f, py - h / 2f, w, h);
                }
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
