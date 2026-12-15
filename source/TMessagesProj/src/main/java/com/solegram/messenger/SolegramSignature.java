/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextUtils;
import android.util.Base64;
import android.util.LruCache;

import androidx.annotation.Nullable;

import org.telegram.messenger.UserConfig;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;

/**
 * A hand-drawn signature placed in the profile's header (over the banner / profile colour, under the avatar and name).
 *
 * It travels inside the shared profile style ({@link SolegramProfileCard#ownStyle()}, key {@code sg}) as base64url of
 * a tiny binary: version, placement (offset from the avatar's centre and the box's width, both in header widths, the
 * box's aspect), up to 8 opaque colours, up to 32 strokes of up to 256 points on a 0..255 grid inside the box, the
 * first point whole and the rest as zigzag varint steps. A typical signature is a few hundred bytes.
 *
 * Decoding refuses anything out of bounds (sizes, counts, steps leaving the grid, trailing bytes), so a crafted style
 * can only draw lines inside its box.
 */
public final class SolegramSignature {

    public static final String KEY_OWN = "ownSignature";
    static final String STYLE_KEY = "sg";

    private static final int VERSION = 1;
    public static final int MAX_COLORS = 8, MAX_STROKES = 32, MAX_POINTS_STROKE = 256, MAX_POINTS = 600;
    /** The encoded text's limit (the whole shared style must stay within 2048 characters). */
    public static final int MAX_CHARS = 1400;

    public static final class Stroke {
        public int color;
        /** Pen width step 0..31: width = (step + 1) / 300 of the box's width. */
        public int width;
        /** Points on the 0..255 grid of the box. */
        public int[] xs, ys;
    }

    public static final class Sig {
        /** The box's centre from the avatar's centre, in header widths. */
        public float dx, dy;
        /** The box's width in header widths. */
        public float size;
        /** The box's height / width. */
        public float aspect;
        public final ArrayList<Stroke> strokes = new ArrayList<>();
        Path[] paths;
        // the paths in pixels for the last box width drawn (before Android 9 a path drawn under a canvas scale is
        // rasterised at scale 1 and stretched: blurry or gone, so nothing here is drawn scaled)
        Path[] pxPaths;
        float pxWidth;

        public Sig copy() {
            final Sig s = new Sig();
            s.dx = dx;
            s.dy = dy;
            s.size = size;
            s.aspect = aspect;
            s.strokes.addAll(strokes);
            return s;
        }
    }

    private SolegramSignature() {
    }

    // region Encoding

    private static void varint(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    private static int zig(int v) {
        return (v << 1) ^ (v >> 31);
    }

    private static int unzig(int v) {
        return (v >>> 1) ^ -(v & 1);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** The text for the style, or null when it can't be encoded (too many colours / strokes / points, or too long). */
    @Nullable
    public static String encode(Sig sig) {
        if (sig == null || sig.strokes.isEmpty() || sig.strokes.size() > MAX_STROKES) {
            return null;
        }
        final ArrayList<Integer> colors = new ArrayList<>();
        int total = 0;
        for (Stroke s : sig.strokes) {
            final int c = s.color | 0xFF000000;
            if (!colors.contains(c)) {
                colors.add(c);
            }
            if (s.xs == null || s.ys == null || s.xs.length != s.ys.length || s.xs.length == 0 || s.xs.length > MAX_POINTS_STROKE) {
                return null;
            }
            total += s.xs.length;
        }
        if (colors.size() > MAX_COLORS || total > MAX_POINTS) {
            return null;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        out.write(VERSION);
        out.write(0);
        final int dx = clamp(Math.round(sig.dx * 2048), -1024, 1024), dy = clamp(Math.round(sig.dy * 2048), -1024, 1024);
        out.write(dx >> 8 & 0xFF);
        out.write(dx & 0xFF);
        out.write(dy >> 8 & 0xFF);
        out.write(dy & 0xFF);
        out.write(clamp(Math.round(sig.size * 255), 20, 230));
        out.write(clamp(Math.round(sig.aspect * 64), 8, 255));
        out.write(colors.size());
        for (int c : colors) {
            out.write(c >> 16 & 0xFF);
            out.write(c >> 8 & 0xFF);
            out.write(c & 0xFF);
        }
        varint(out, sig.strokes.size());
        for (Stroke s : sig.strokes) {
            out.write(colors.indexOf(s.color | 0xFF000000) << 5 | clamp(s.width, 0, 31));
            varint(out, s.xs.length);
            int px = clamp(s.xs[0], 0, 255), py = clamp(s.ys[0], 0, 255);
            out.write(px);
            out.write(py);
            for (int i = 1; i < s.xs.length; i++) {
                final int x = clamp(s.xs[i], 0, 255), y = clamp(s.ys[i], 0, 255);
                varint(out, zig(x - px));
                varint(out, zig(y - py));
                px = x;
                py = y;
            }
        }
        final String text = Base64.encodeToString(out.toByteArray(), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return text.length() <= MAX_CHARS ? text : null;
    }

    private static final class Reader {
        final byte[] b;
        int p;

        Reader(byte[] b) {
            this.b = b;
        }

        int u8() {
            if (p >= b.length) {
                throw new IllegalArgumentException("end");
            }
            return b[p++] & 0xFF;
        }

        int i16() {
            final int hi = u8(), lo = u8();
            return (short) (hi << 8 | lo);
        }

        /** At most two bytes (0..16383): every number here is small. */
        int varint() {
            final int a = u8();
            if ((a & 0x80) == 0) {
                return a;
            }
            final int c = u8();
            if ((c & 0x80) != 0) {
                throw new IllegalArgumentException("varint");
            }
            return (a & 0x7F) | c << 7;
        }
    }

    @Nullable
    public static Sig decode(String text) {
        if (TextUtils.isEmpty(text) || text.length() > MAX_CHARS + 8) {
            return null;
        }
        try {
            final Reader r = new Reader(Base64.decode(text, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
            if (r.u8() != VERSION) {
                return null;
            }
            r.u8(); // flags (none yet)
            final Sig s = new Sig();
            s.dx = Math.max(-0.5f, Math.min(0.5f, r.i16() / 2048f));
            s.dy = Math.max(-0.5f, Math.min(0.5f, r.i16() / 2048f));
            s.size = clamp(r.u8(), 20, 230) / 255f;
            s.aspect = clamp(r.u8(), 8, 255) / 64f;
            final int nColors = r.u8();
            if (nColors < 1 || nColors > MAX_COLORS) {
                return null;
            }
            final int[] colors = new int[nColors];
            for (int i = 0; i < nColors; i++) {
                colors[i] = 0xFF000000 | r.u8() << 16 | r.u8() << 8 | r.u8();
            }
            final int nStrokes = r.varint();
            if (nStrokes < 1 || nStrokes > MAX_STROKES) {
                return null;
            }
            int total = 0;
            for (int k = 0; k < nStrokes; k++) {
                final int head = r.u8();
                final int ci = head >> 5;
                if (ci >= nColors) {
                    return null;
                }
                final int n = r.varint();
                total += n;
                if (n < 1 || n > MAX_POINTS_STROKE || total > MAX_POINTS) {
                    return null;
                }
                final Stroke st = new Stroke();
                st.color = colors[ci];
                st.width = head & 31;
                st.xs = new int[n];
                st.ys = new int[n];
                int x = r.u8(), y = r.u8();
                st.xs[0] = x;
                st.ys[0] = y;
                for (int i = 1; i < n; i++) {
                    x += unzig(r.varint());
                    y += unzig(r.varint());
                    if (x < 0 || x > 255 || y < 0 || y > 255) {
                        return null;
                    }
                    st.xs[i] = x;
                    st.ys[i] = y;
                }
                s.strokes.add(st);
            }
            if (r.p != r.b.length) {
                return null;
            }
            return s;
        } catch (Throwable e) {
            return null;
        }
    }

    /** The signature's part of a shared style ("|sg=…"), or null. */
    @Nullable
    static String fromStyle(String style) {
        if (style == null) {
            return null;
        }
        final int at = style.indexOf("|" + STYLE_KEY + "=");
        if (at < 0) {
            return null;
        }
        final int from = at + STYLE_KEY.length() + 2;
        final int end = style.indexOf('|', from);
        return style.substring(from, end < 0 ? style.length() : end);
    }
    // endregion

    // region Whose

    private static volatile String ownText;
    private static volatile Sig ownSig;
    private static final LruCache<String, Sig> parsed = new LruCache<>(48);

    public static String ownText() {
        String t = ownText;
        if (t == null) {
            t = SolegramConfig.prefs().getString(KEY_OWN, "");
            ownText = t;
        }
        return t;
    }

    /** The settings were reloaded (an import, a reset): the own signature is read again. */
    static void forgetOwn() {
        ownText = null;
        ownSig = null;
    }

    public static void setOwn(@Nullable String text) {
        ownText = text == null ? "" : text;
        ownSig = null;
        SolegramConfig.prefs().edit().putString(KEY_OWN, ownText).apply();
        SolegramNameEmojiShare.scheduleSync(); // → the shared style on Solegram's server
    }

    @Nullable
    public static Sig own() {
        Sig s = ownSig;
        if (s == null) {
            final String t = ownText();
            if (t.isEmpty()) {
                return null;
            }
            s = decode(t);
            ownSig = s;
        }
        return s;
    }

    /** Someone's signature: the own one from the settings, others' from their shared style (null: none / not shown). */
    @Nullable
    public static Sig of(int account, long userId) {
        if (userId == 0) {
            return null;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && UserConfig.getInstance(a).getClientUserId() == userId) {
                return a == account ? own() : null;
            }
        }
        if (!SolegramConfig.profileCards) {
            return null;
        }
        final String text = fromStyle(SolegramCloud.styleOf(userId));
        if (TextUtils.isEmpty(text)) {
            return null;
        }
        Sig s = parsed.get(text);
        if (s == null) {
            s = decode(text);
            if (s == null) {
                return null;
            }
            parsed.put(text, s);
        }
        return s;
    }
    // endregion

    // region Drawing

    private static Path[] paths(Sig s) {
        Path[] p = s.paths;
        if (p != null) {
            return p;
        }
        p = new Path[s.strokes.size()];
        for (int k = 0; k < p.length; k++) {
            final Stroke st = s.strokes.get(k);
            final Path path = new Path();
            final float a = s.aspect;
            float px = st.xs[0] / 255f, py = st.ys[0] / 255f * a;
            path.moveTo(px, py);
            if (st.xs.length == 1) {
                path.lineTo(px + 0.0001f, py); // a dot
            }
            // smooth: a curve through the middles of the steps, each point its control
            for (int i = 1; i < st.xs.length; i++) {
                final float x = st.xs[i] / 255f, y = st.ys[i] / 255f * a;
                if (i == st.xs.length - 1) {
                    path.quadTo(px, py, x, y);
                } else {
                    path.quadTo(px, py, (px + x) / 2f, (py + y) / 2f);
                }
                px = x;
                py = y;
            }
            p[k] = path;
        }
        s.paths = p;
        return p;
    }

    private static final android.graphics.Matrix pxMatrix = new android.graphics.Matrix();

    private static Path[] pxPaths(Sig s, float bw) {
        if (s.pxPaths != null && s.pxWidth == bw) {
            return s.pxPaths;
        }
        final Path[] unit = paths(s);
        final Path[] px = new Path[unit.length];
        pxMatrix.setScale(bw, bw);
        for (int k = 0; k < unit.length; k++) {
            px[k] = new Path();
            unit[k].transform(pxMatrix, px[k]);
        }
        s.pxPaths = px;
        s.pxWidth = bw;
        return px;
    }

    /**
     * Draws the signature for a header {@code width} wide whose avatar's centre is ({@code ax}, {@code ay}).
     * The paint is set up here (stroke, round ends); {@code alpha} 0..1.
     */
    public static void draw(Canvas canvas, Sig s, float width, float ax, float ay, float alpha, Paint paint) {
        if (s == null || alpha <= 0.01f || width <= 0) {
            return;
        }
        final float bw = s.size * width, bh = bw * s.aspect;
        final float left = ax + s.dx * width - bw / 2f, top = ay + s.dy * width - bh / 2f;
        final Path[] p = pxPaths(s, bw);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setShader(null);
        canvas.save();
        canvas.translate(left, top);
        for (int k = 0; k < p.length; k++) {
            final Stroke st = s.strokes.get(k);
            paint.setColor(st.color);
            paint.setAlpha((int) (255 * Math.min(1f, alpha)));
            paint.setStrokeWidth(Math.max(1f, (st.width + 1) / 300f * bw));
            canvas.drawPath(p[k], paint);
        }
        canvas.restore();
    }
    // endregion
}
