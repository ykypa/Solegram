package com.solegram.messenger;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextPaint;

import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;

/**
 * Solegram: an emoji font of the user's own (a colour emoji .ttf/.otf/.ttc). Telegram draws every standard emoji from
 * 64 px pictures (Emoji.loadEmoji ← EmojiPack); with a font chosen, those pictures are drawn from the font instead
 * ({@link #render}), so every place that shows emoji — texts, the keyboard, big emoji, media captions — uses it, and an
 * emoji the font lacks keeps Telegram's picture. Fonts live in files/solegram_fonts/emoji (apart from the app fonts,
 * whose «in use» files are cleared on every change). Takes effect after a restart.
 *
 * The class name starts with «SolegramFonts», so the build's font instrumentation leaves its Paints alone.
 */
public final class SolegramFontsEmoji {

    public static final long MAX_SIZE = 64L * 1024 * 1024;
    private static final int SIDE = 64;

    private SolegramFontsEmoji() {
    }

    private static File dir() {
        final File d = new File(SolegramFonts.dir(), "emoji");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    // region library

    /** The added emoji fonts, oldest first. */
    public static ArrayList<SolegramFonts.Entry> installed() {
        final ArrayList<SolegramFonts.Entry> out = new ArrayList<>();
        final File[] files = dir().listFiles((d, n) -> n.endsWith(".font"));
        if (files == null) {
            return out;
        }
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
        for (File f : files) {
            final String id = f.getName().substring(0, f.getName().length() - 5);
            String name = readText(new File(dir(), id + ".name"));
            if (name == null || name.trim().isEmpty()) {
                name = id;
            }
            out.add(new SolegramFonts.Entry(id, name.trim(), f));
        }
        return out;
    }

    /** Copies an emoji font into the app; refuses files that are not colour emoji fonts Android can draw. */
    public static SolegramFonts.Entry add(java.io.InputStream in, String fallbackName) throws SolegramFonts.FontException {
        final String id = Long.toString(System.currentTimeMillis());
        final File tmp = new File(dir(), id + ".tmp");
        try (java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
            final byte[] buf = new byte[64 * 1024];
            long total = 0;
            int r;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > MAX_SIZE) {
                    throw new SolegramFonts.FontException(true);
                }
                out.write(buf, 0, r);
            }
        } catch (SolegramFonts.FontException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        } catch (Throwable e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new SolegramFonts.FontException(false);
        }
        if (!SolegramFonts.looksLikeFont(tmp) || !isColorEmojiFont(tmp) || !drawsEmoji(tmp)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new SolegramFonts.FontException(false, true);
        }
        final File file = new File(dir(), id + ".font");
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new SolegramFonts.FontException(false);
        }
        String name = SolegramFonts.fontName(file);
        if (name == null || name.trim().isEmpty()) {
            name = fallbackName == null ? "" : fallbackName.replaceAll("(?i)\\.(ttf|otf|ttc)$", "");
        }
        if (name.trim().isEmpty()) {
            name = id;
        }
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        writeText(new File(dir(), id + ".name"), name.trim());
        return new SolegramFonts.Entry(id, name.trim(), file);
    }

    /** The emoji font in use (its file is there), or null = Telegram's emoji. */
    public static String activeId() {
        final String id = SolegramConfig.prefs().getString("emojiFontId", null);
        if (id == null || !new File(dir(), id + ".font").isFile()) {
            return null;
        }
        return id;
    }

    /** As the app started: the font is read once per process, so a change shows after a restart. */
    private static volatile String startedWith;
    private static volatile boolean startedRead;

    public static boolean active() {
        if (!startedRead) {
            synchronized (SolegramFontsEmoji.class) {
                if (!startedRead) {
                    try {
                        startedWith = activeId();
                    } catch (Throwable e) {
                        startedWith = null;
                    }
                    startedRead = true;
                }
            }
        }
        return startedWith != null;
    }

    public static void select(SolegramFonts.Entry e) {
        SolegramConfig.prefs().edit().putString("emojiFontId", e.id).apply();
    }

    public static void selectTelegram() {
        SolegramConfig.prefs().edit().remove("emojiFontId").apply();
    }

    public static void remove(SolegramFonts.Entry e) {
        if (e.id.equals(SolegramConfig.prefs().getString("emojiFontId", null))) {
            selectTelegram();
        }
        //noinspection ResultOfMethodCallIgnored
        e.file.delete();
        //noinspection ResultOfMethodCallIgnored
        new File(dir(), e.id + ".name").delete();
    }

    // endregion

    // region drawing

    private static Typeface face;
    private static boolean faceTried;
    private static float scale; // text size that fits the reference emoji into the picture
    private static float baseline;
    private static int[] ranges; // the font's cmap, for systems without a fallback-free typeface
    private static TextPaint paint;
    private static final Rect bounds = new Rect();

    /** A face of the font for a preview (null when it can't be read). */
    public static Typeface typeface(File file) {
        return build(file);
    }

    private static Typeface build(File file) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                // the font first (Android still adds the phone's emoji font at the end: coverage is checked by the cmap)
                return new Typeface.CustomFallbackBuilder(
                    new android.graphics.fonts.FontFamily.Builder(new android.graphics.fonts.Font.Builder(file).build()).build()
                ).build();
            }
            return Typeface.createFromFile(file);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static boolean ready() {
        if (faceTried) {
            return face != null;
        }
        faceTried = true;
        if (!active()) {
            return false;
        }
        try {
            final File file = new File(dir(), startedWith + ".font");
            final Typeface t = build(file);
            // the font's own cmap: an emoji it lacks keeps Telegram's picture (not the phone's emoji font)
            final int[] r = cmapRanges(file);
            if (t == null || r == null) {
                return false;
            }
            final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(t);
            p.setTextSize(100);
            p.getTextBounds("😀", 0, 2, bounds);
            final float ref = Math.max(bounds.width(), bounds.height());
            if (ref <= 0) {
                return false;
            }
            scale = 100f * 0.92f * SIDE / ref;
            baseline = SIDE / 2f - (bounds.top + bounds.bottom) / 2f * (scale / 100f);
            p.setTextSize(scale);
            ranges = r;
            paint = p;
            face = t;
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            face = null;
            return false;
        }
    }

    /** The emoji drawn with the chosen font into Telegram's picture size, or null (no font, or the font lacks it). */
    public static synchronized Bitmap render(String code) {
        if (code == null || code.isEmpty() || !active()) {
            return null;
        }
        try {
            if (!ready() || !covers(code)) {
                return null;
            }
            final Bitmap b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
            final float w = paint.measureText(code);
            new Canvas(b).drawText(code, (SIDE - w) / 2f, baseline, paint);
            return b;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static boolean covers(String code) {
        // the phone's emoji font is a fallback behind ours: the first code point must be in the font's own cmap,
        // and a sequence that came out as several glyphs (not joined by this font) is not taken
        final int cp = code.codePointAt(0);
        if (ranges == null || !inRanges(ranges, cp)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            return paint.hasGlyph(code);
        }
        final float one = paint.measureText("😀");
        return one <= 0 || paint.measureText(code) <= one * 1.3f;
    }

    // endregion

    // region checks

    /** Colour emoji fonts Android draws: bitmap (CBDT/CBLC, sbix) or COLR layers, with U+1F600 in the cmap. */
    static boolean isColorEmojiFont(File file) {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            final java.util.HashMap<String, long[]> t = tables(f);
            final boolean color = t.containsKey("CBDT") && t.containsKey("CBLC") || t.containsKey("sbix") || t.containsKey("COLR");
            if (!color) {
                return false;
            }
            final int[] r = cmapRanges(f, t);
            return r != null && inRanges(r, 0x1F600);
        } catch (Throwable e) {
            return false;
        }
    }

    /** Android itself draws the font's 😀 in colour (catches fonts this system can't show). */
    private static boolean drawsEmoji(File file) {
        final Typeface t = build(file);
        if (t == null) {
            return false;
        }
        try {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(t);
            p.setTextSize(40);
            if (Build.VERSION.SDK_INT >= 29 && !p.hasGlyph("😀")) {
                return false;
            }
            final Bitmap b = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
            new Canvas(b).drawText("😀", 2, 40, p);
            final int[] px = new int[48 * 48];
            b.getPixels(px, 0, 48, 0, 0, 48, 48);
            b.recycle();
            int coloured = 0;
            final float[] hsv = new float[3];
            for (int c : px) {
                if ((c >>> 24) < 128) {
                    continue;
                }
                android.graphics.Color.colorToHSV(c | 0xFF000000, hsv);
                if (hsv[1] > 0.25f && hsv[2] > 0.25f) {
                    coloured++;
                }
            }
            return coloured > 40;
        } catch (Throwable e) {
            return false;
        }
    }

    private static int[] cmapRanges(File file) {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            return cmapRanges(f, tables(f));
        } catch (Throwable e) {
            return null;
        }
    }

    /** The cmap's format-12 groups as [start, end, start, end …] (sorted as in the font). */
    private static int[] cmapRanges(RandomAccessFile f, java.util.HashMap<String, long[]> t) throws java.io.IOException {
        final long[] cmap = t.get("cmap");
        if (cmap == null) {
            return null;
        }
        f.seek(cmap[0]);
        f.readUnsignedShort();
        final int n = f.readUnsignedShort();
        final long[] candidates = new long[Math.min(n, 64)];
        int found = 0;
        for (int i = 0; i < n && i < 64; i++) {
            final int platform = f.readUnsignedShort(), encoding = f.readUnsignedShort();
            final long offset = f.readInt() & 0xFFFFFFFFL;
            if (platform == 3 && encoding == 10 || platform == 0 && encoding == 4) {
                candidates[found++] = cmap[0] + offset;
            }
        }
        long best = -1;
        for (int i = 0; i < found && best < 0; i++) {
            f.seek(candidates[i]);
            if (f.readUnsignedShort() == 12) {
                best = candidates[i];
            }
        }
        if (best < 0) {
            return null;
        }
        f.seek(best + 2);
        f.readUnsignedShort();
        f.readInt();
        f.readInt();
        final long groups = f.readInt() & 0xFFFFFFFFL;
        if (groups <= 0 || groups > 200000) {
            return null;
        }
        final int[] out = new int[(int) groups * 2];
        for (int i = 0; i < groups; i++) {
            out[i * 2] = f.readInt();
            out[i * 2 + 1] = f.readInt();
            f.readInt();
        }
        return out;
    }

    private static boolean inRanges(int[] r, int cp) {
        for (int i = 0; i + 1 < r.length; i += 2) {
            if (cp >= r[i] && cp <= r[i + 1]) {
                return true;
            }
        }
        return false;
    }

    /** The sfnt's tables (a collection: its first font's), tag → {offset, length}. */
    private static java.util.HashMap<String, long[]> tables(RandomAccessFile f) throws java.io.IOException {
        final java.util.HashMap<String, long[]> out = new java.util.HashMap<>();
        f.seek(0);
        long start = 0;
        if (f.readInt() == 0x74746366) { // 'ttcf'
            f.readInt();
            if (f.readInt() <= 0) {
                return out;
            }
            start = f.readInt() & 0xFFFFFFFFL;
        }
        f.seek(start + 4);
        final int count = f.readUnsignedShort();
        f.skipBytes(6);
        for (int i = 0; i < count && i < 200; i++) {
            final byte[] tag = new byte[4];
            f.readFully(tag);
            f.readInt();
            final long offset = f.readInt() & 0xFFFFFFFFL, length = f.readInt() & 0xFFFFFFFFL;
            out.put(new String(tag, "ISO-8859-1"), new long[]{offset, length});
        }
        return out;
    }

    // endregion

    private static String readText(File f) {
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            final byte[] b = new byte[(int) Math.min(f.length(), 4096)];
            final int n = in.read(b);
            return n > 0 ? new String(b, 0, n, "UTF-8") : null;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void writeText(File f, String text) {
        try (java.io.OutputStream out = new java.io.FileOutputStream(f)) {
            out.write(text.getBytes("UTF-8"));
        } catch (Throwable ignore) {
        }
    }
}
