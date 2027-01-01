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
 * It travels inside the shared profile style ({@link SolegramProfileCard#ownStyle(long)}, key {@code sg}) as base64url of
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
    /** Who drew the own signature when it came from someone else: "" own drawing, "a" anonymous, "id:name64". */
    public static final String KEY_FROM = "ownSignatureFrom";
    /** Style keys for that author: "sga" = user id or "a" (anonymous), "sgn" = their name (base64url, ≤ 48 bytes). */
    static final String STYLE_FROM = "sga", STYLE_FROM_NAME = "sgn";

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

    /** How many signatures a profile can hold (own drawings and ones received in chats). */
    public static final int MAX_OWN = 6;
    /** The own signatures: a JSON array of {"s": encoded signature, "f": author pref ("" own drawing)}. */
    public static final String KEY_LIST = "ownSignatures";

    /** One of the own signatures: its text, its parsed form and who drew it (null: the person themselves). */
    public static final class Own {
        public final String text;
        public final Sig sig;
        @Nullable
        public final Author author;

        Own(String text, Sig sig, @Nullable Author author) {
            this.text = text;
            this.sig = sig;
            this.author = author;
        }
    }

    /** A signature shown on someone's header, with who drew it (null: the profile's owner). */
    public static final class Shown {
        public final Sig sig;
        @Nullable
        public final Author author;

        Shown(Sig sig, @Nullable Author author) {
            this.sig = sig;
            this.author = author;
        }
    }

    /** The own signatures read so far, by the account's user id (each account has its own). */
    private static final androidx.collection.LongSparseArray<ArrayList<Own>> ownLists = new androidx.collection.LongSparseArray<>();
    private static final LruCache<String, ArrayList<Shown>> parsedLists = new LruCache<>(48);

    /** The signatures of the account in this slot, first = the one older versions show. */
    public static ArrayList<Own> ownAll(int account) {
        return ownOf(UserConfig.getInstance(account).getClientUserId());
    }

    /** An own account's signatures by its USER ID (read once; a single old signature is taken over). */
    static synchronized ArrayList<Own> ownOf(long userId) {
        ArrayList<Own> l = ownLists.get(userId);
        if (l != null) {
            return l;
        }
        l = new ArrayList<>();
        if (userId == 0) {
            return l;
        }
        final android.content.SharedPreferences p = SolegramConfig.prefs();
        final String json = p.getString(SolegramOwnProfile.key(KEY_LIST, userId), null);
        if (json != null) {
            try {
                final org.json.JSONArray a = new org.json.JSONArray(json);
                for (int i = 0; i < a.length() && l.size() < MAX_OWN; i++) {
                    final org.json.JSONObject o = a.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    final String t = o.optString("s", "");
                    final Sig sig = t.isEmpty() || t.length() > MAX_CHARS ? null : decode(t);
                    if (sig != null) {
                        l.add(new Own(t, sig, Author.decodePref(o.optString("f", ""))));
                    }
                }
            } catch (Throwable ignore) {
            }
        } else {
            // 3.6.1 – 3.6.2-beta2 kept one signature
            final String t = p.getString(SolegramOwnProfile.key(KEY_OWN, userId), "");
            final Sig sig = t.isEmpty() ? null : decode(t);
            if (sig != null) {
                l.add(new Own(t, sig, Author.decodePref(p.getString(SolegramOwnProfile.key(KEY_FROM, userId), ""))));
            }
        }
        ownLists.put(userId, l);
        return l;
    }

    /** Saves the account's own signatures (≤ MAX_OWN) and shares them. */
    public static void setOwnAll(int account, java.util.List<Own> list) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        if (self == 0) {
            return;
        }
        setOwnAllLocked(self, list);
        SolegramNameEmojiShare.scheduleSync(); // → the shared style on Solegram's server
    }

    // (one lock with ownAll: a sync thread reading the list for the first time can't put back a stale one)
    private static synchronized void setOwnAllLocked(long userId, java.util.List<Own> list) {
        final ArrayList<Own> l = new ArrayList<>();
        for (Own o : list) {
            if (o != null && o.sig != null && !TextUtils.isEmpty(o.text) && l.size() < MAX_OWN) {
                l.add(o);
            }
        }
        final org.json.JSONArray a = new org.json.JSONArray();
        try {
            for (Own o : l) {
                final org.json.JSONObject j = new org.json.JSONObject();
                j.put("s", o.text);
                j.put("f", o.author == null ? "" : o.author.encodePref());
                a.put(j);
            }
        } catch (Throwable ignore) {
        }
        ownLists.put(userId, l);
        // the first one is also kept under the old names (a settings export carries them for older versions)
        SolegramConfig.prefs().edit()
            .putString(SolegramOwnProfile.key(KEY_LIST, userId), a.toString())
            .putString(SolegramOwnProfile.key(KEY_OWN, userId), l.isEmpty() ? "" : l.get(0).text)
            .putString(SolegramOwnProfile.key(KEY_FROM, userId), l.isEmpty() || l.get(0).author == null ? "" : l.get(0).author.encodePref())
            .apply();
    }

    /** Adds a signature (drawn here, or received; {@code from} null = the person's own drawing). False: the list is full. */
    public static boolean addOwn(int account, String text, @Nullable Author from) {
        final Sig sig = text == null ? null : decode(text);
        final ArrayList<Own> l = new ArrayList<>(ownAll(account));
        if (sig == null || l.size() >= MAX_OWN) {
            return false;
        }
        l.add(new Own(text, sig, from));
        setOwnAll(account, l);
        return true;
    }

    /** Puts a new text (moved / resized) in place of the signature at {@code index}, keeping who drew it. */
    public static void replaceOwn(int account, int index, String text) {
        final Sig sig = text == null ? null : decode(text);
        final ArrayList<Own> l = new ArrayList<>(ownAll(account));
        if (sig == null || index < 0 || index >= l.size()) {
            return;
        }
        l.set(index, new Own(text, sig, l.get(index).author));
        setOwnAll(account, l);
    }

    public static void removeOwn(int account, int index) {
        final ArrayList<Own> l = new ArrayList<>(ownAll(account));
        if (index >= 0 && index < l.size()) {
            l.remove(index);
            setOwnAll(account, l);
        }
    }

    public static boolean canAddOwn(int account) {
        return ownAll(account).size() < MAX_OWN;
    }

    /** The settings were reloaded (an import, a reset): the own signatures are read again. */
    static synchronized void forgetOwn() {
        ownLists.clear();
    }

    /** Who drew a signature: a user (id + the name they had then) or nobody known (anonymous). */
    public static final class Author {
        public final long id;
        public final String name;

        public Author(long id, String name) {
            this.id = Math.max(0, id);
            this.name = id > 0 && name != null ? clip(name) : "";
        }

        public boolean anonymous() {
            return id <= 0;
        }

        private static String clip(String n) {
            // no line breaks, control or text-direction characters (a name can't reorder the menu's text)
            final StringBuilder clean = new StringBuilder(n.length());
            for (int k = 0; k < n.length(); k++) {
                final char ch = n.charAt(k);
                final int type = Character.getType(ch);
                if (type == Character.CONTROL || type == Character.FORMAT || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
                    clean.append(ch == '\n' || ch == '\t' ? ' ' : "");
                } else {
                    clean.append(ch);
                }
            }
            n = clean.toString().trim();
            final byte[] b = n.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (b.length <= 48) {
                return n;
            }
            // cut on a character, not in the middle of one
            int len = 0, i = 0;
            while (i < n.length()) {
                final int cp = n.codePointAt(i);
                final int bytes = new String(Character.toChars(cp)).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                if (len + bytes > 45) {
                    break;
                }
                len += bytes;
                i += Character.charCount(cp);
            }
            return n.substring(0, i) + "…";
        }

        private static String name64(String n) {
            return Base64.encodeToString(n.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        }

        private static String unname64(String v) {
            if (v == null || v.isEmpty() || v.length() > 80) {
                return "";
            }
            try {
                return clip(new String(Base64.decode(v, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), java.nio.charset.StandardCharsets.UTF_8));
            } catch (Throwable e) {
                return "";
            }
        }

        String encodePref() {
            return anonymous() ? "a" : id + ":" + name64(name);
        }

        @Nullable
        static Author decodePref(String v) {
            if (v == null || v.isEmpty()) {
                return null;
            }
            if ("a".equals(v)) {
                return new Author(0, null);
            }
            final int c = v.indexOf(':');
            try {
                final long id = Long.parseLong(c < 0 ? v : v.substring(0, c));
                return new Author(id, c < 0 ? "" : unname64(v.substring(c + 1)));
            } catch (Throwable e) {
                return null;
            }
        }

        /** "|sga=…|sgn=…" for the shared style. */
        String styleSuffix() {
            return anonymous() ? "|" + STYLE_FROM + "=a"
                : "|" + STYLE_FROM + "=" + id + (name.isEmpty() ? "" : "|" + STYLE_FROM_NAME + "=" + name64(name));
        }
    }

    // region Shared style
    // The first signature goes as "|sg=…" (what older versions read), the others as "|sg1=…" … "|sg5=…"; the author of
    // each (when someone else drew it) as "|sga[N]=<id|a>" and "|sgn[N]=<name64>". The whole style stays within
    // `budget` characters (older readers drop a longer style): signatures past the first are simplified to fit, and one
    // that still doesn't fit is left out (it shows only to the person).

    private static String key(String base, int i) {
        return i == 0 ? base : base + i;
    }

    /** An own account's signatures as their part of the shared style, within {@code budget} characters. */
    static String ownStyleSuffix(long userId, int budget) {
        final ArrayList<Own> l = ownOf(userId);
        final StringBuilder sb = new StringBuilder();
        int slot = 0;
        for (int i = 0; i < l.size(); i++) {
            final Own o = l.get(i);
            final String authorPart = o.author == null ? "" : authorSuffix(o.author, slot);
            // the first goes as it is (older readers decode it); the others packed (deflated), read only by 3.6.2-beta4+
            String text = slot == 0 ? o.text : packed(o.text);
            int need = 2 + key(STYLE_KEY, slot).length() + text.length() + authorPart.length();
            if (sb.length() + need > budget && i > 0) {
                text = shrinkToFit(o.sig, budget - sb.length() - 2 - key(STYLE_KEY, slot).length() - authorPart.length(), slot > 0);
                need = text == null ? Integer.MAX_VALUE : 2 + key(STYLE_KEY, slot).length() + text.length() + authorPart.length();
            }
            if (text == null || sb.length() + need > budget) {
                continue;
            }
            sb.append('|').append(key(STYLE_KEY, slot)).append('=').append(text).append(authorPart);
            slot++;
        }
        return sb.toString();
    }

    /** How many signatures a style (or its signature part) carries. */
    public static int countIn(String style) {
        if (style == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < MAX_OWN; i++) {
            if (style.contains("|" + key(STYLE_KEY, i) + "=")) {
                n++;
            }
        }
        return n;
    }

    private static String authorSuffix(Author a, int slot) {
        return a.anonymous() ? "|" + key(STYLE_FROM, slot) + "=a"
            : "|" + key(STYLE_FROM, slot) + "=" + a.id + (a.name.isEmpty() ? "" : "|" + key(STYLE_FROM_NAME, slot) + "=" + Author.name64(a.name));
    }

    /** A coarser copy of the signature (fewer points) whose text fits in {@code room} characters, or null. */
    @Nullable
    private static String shrinkToFit(Sig sig, int room, boolean pack) {
        if (room < 24) {
            return null;
        }
        for (int eps = 2; eps <= 12; eps += 2) {
            final Sig c = sig.copy();
            c.strokes.clear();
            for (Stroke st : sig.strokes) {
                c.strokes.add(simplified(st, eps));
            }
            String t = encode(c);
            if (t != null && pack) {
                t = packed(t);
            }
            if (t != null && t.length() <= room) {
                return t;
            }
        }
        return null;
    }

    /** "~" + base64url of the deflated signature bytes when that is shorter (3.6.2-beta4+ readers; slots past the first). */
    static String packed(String text) {
        try {
            final byte[] raw = Base64.decode(text, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            final java.util.zip.Deflater d = new java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION, true);
            d.setInput(raw);
            d.finish();
            final byte[] buf = new byte[raw.length + 64];
            final int n = d.deflate(buf);
            final boolean done = d.finished();
            d.end();
            if (!done) {
                return text;
            }
            final String p = "~" + Base64.encodeToString(buf, 0, n, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            return p.length() < text.length() ? p : text;
        } catch (Throwable e) {
            return text;
        }
    }

    /** The plain text of a (maybe packed) signature, or null when it can't be read (inflated size capped). */
    @Nullable
    static String unpacked(String v) {
        if (v == null || !v.startsWith("~")) {
            return v;
        }
        try {
            final byte[] in = Base64.decode(v.substring(1), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            final java.util.zip.Inflater inf = new java.util.zip.Inflater(true);
            // (the raw "nowrap" stream wants one extra dummy byte after it on some zlib versions)
            inf.setInput(java.util.Arrays.copyOf(in, in.length + 1));
            final byte[] out = new byte[MAX_CHARS]; // the plain signature's bytes are well under its text limit
            final int n = inf.inflate(out);
            final boolean done = inf.finished();
            inf.end();
            if (!done || n <= 0) {
                return null; // too big or broken
            }
            return Base64.encodeToString(out, 0, n, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Ramer–Douglas–Peucker on the grid points (eps in grid units); the ends are kept. */
    private static Stroke simplified(Stroke st, int eps) {
        final int n = st.xs.length;
        if (n <= 2) {
            return st;
        }
        final boolean[] keep = new boolean[n];
        keep[0] = keep[n - 1] = true;
        rdp(st, 0, n - 1, eps, keep);
        int m = 0;
        for (boolean k : keep) {
            if (k) m++;
        }
        final Stroke out = new Stroke();
        out.color = st.color;
        out.width = st.width;
        out.xs = new int[m];
        out.ys = new int[m];
        for (int i = 0, j = 0; i < n; i++) {
            if (keep[i]) {
                out.xs[j] = st.xs[i];
                out.ys[j] = st.ys[i];
                j++;
            }
        }
        return out;
    }

    private static void rdp(Stroke st, int a, int b, int eps, boolean[] keep) {
        if (b <= a + 1) {
            return;
        }
        final float ax = st.xs[a], ay = st.ys[a], bx = st.xs[b], by = st.ys[b];
        final float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy);
        int best = -1;
        float bestD = -1;
        for (int i = a + 1; i < b; i++) {
            final float px = st.xs[i], py = st.ys[i];
            final float d = len < 0.001f ? (float) Math.hypot(px - ax, py - ay) : Math.abs(dy * px - dx * py + bx * ay - by * ax) / len;
            if (d > bestD) {
                bestD = d;
                best = i;
            }
        }
        if (bestD > eps) {
            keep[best] = true;
            rdp(st, a, best, eps, keep);
            rdp(st, best, b, eps, keep);
        }
    }

    @Nullable
    private static String styleValue(String style, String key) {
        if (style == null) {
            return null;
        }
        final int at = style.indexOf("|" + key + "=");
        if (at < 0) {
            return null;
        }
        final int from = at + key.length() + 2;
        final int end = style.indexOf('|', from);
        return style.substring(from, end < 0 ? style.length() : end);
    }

    @Nullable
    private static Author styleAuthor(String style, int slot, long owner) {
        final String from = styleValue(style, key(STYLE_FROM, slot));
        if (TextUtils.isEmpty(from)) {
            return null;
        }
        if ("a".equals(from)) {
            return new Author(0, null);
        }
        try {
            final long id = Long.parseLong(from);
            if (id <= 0 || id == owner) {
                return null;
            }
            return new Author(id, Author.unname64(styleValue(style, key(STYLE_FROM_NAME, slot))));
        } catch (Throwable e) {
            return null;
        }
    }
    // endregion

    private static final ArrayList<Shown> NONE = new ArrayList<>();
    private static volatile Object[] ownShown;

    /** Someone's signatures: the own ones from the settings, others' from their shared style (empty: none / not shown). */
    public static ArrayList<Shown> allOf(int account, long userId) {
        if (userId == 0) {
            return NONE;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && UserConfig.getInstance(a).getClientUserId() == userId) {
                if (a != account) {
                    return NONE;
                }
                // made once per own list (this runs on every header frame and touch)
                final ArrayList<Own> own = ownOf(userId);
                final Object[] cached = ownShown;
                if (cached != null && cached[0] == own) {
                    //noinspection unchecked
                    return (ArrayList<Shown>) cached[1];
                }
                final ArrayList<Shown> out = new ArrayList<>(own.size());
                for (Own o : own) {
                    out.add(new Shown(o.sig, o.author));
                }
                ownShown = new Object[]{own, out};
                return out;
            }
        }
        if (!SolegramConfig.profileCards) {
            return NONE;
        }
        final String style = SolegramCloud.styleOf(userId);
        if (TextUtils.isEmpty(style) || !style.contains("|" + STYLE_KEY)) {
            return NONE;
        }
        final String cacheKey = userId + "\u0000" + style;
        ArrayList<Shown> l = parsedLists.get(cacheKey);
        if (l == null) {
            l = new ArrayList<>();
            for (int i = 0; i < MAX_OWN; i++) {
                final String text = unpacked(styleValue(style, key(STYLE_KEY, i)));
                if (TextUtils.isEmpty(text) || text.length() > MAX_CHARS) {
                    continue;
                }
                final Sig sig = decode(text);
                if (sig != null) {
                    l.add(new Shown(sig, styleAuthor(style, i, userId)));
                }
            }
            parsedLists.put(cacheKey, l);
        }
        return l;
    }

    /** Whether any of someone's signatures was drawn by somebody else (a tap on it tells who). */
    public static boolean hasAuthored(int account, long userId) {
        for (Shown s : allOf(account, userId)) {
            if (s.author != null) {
                return true;
            }
        }
        return false;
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


    private static Path[] pxPaths(Sig s, float bw) {
        if (s.pxPaths != null && s.pxWidth == bw) {
            return s.pxPaths;
        }
        final Path[] unit = paths(s);
        final Path[] px = new Path[unit.length];
        // a matrix of its own: a chat thumbnail is drawn on the sending thread while the UI draws a header
        final android.graphics.Matrix pxMatrix = new android.graphics.Matrix();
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
