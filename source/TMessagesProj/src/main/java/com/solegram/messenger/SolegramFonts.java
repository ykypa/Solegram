/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Typeface;
import android.os.Build;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The app's font. By default Telegram's bundled Roboto; the user may choose the device's system font, one of a
 * curated set (downloaded once from Google Fonts as TTF), or their own font from a file or a link.
 *
 * <p>Every typeface in the app comes through {@link org.telegram.messenger.AndroidUtilities#getTypeface}, which
 * calls {@link #systemFor}: so one place decides the whole app's font. A custom font is given per weight/italic
 * where those files exist, otherwise one base file is used and the heavier/italic faces are synthesised. Anything
 * that fails to load falls back to the bundled Roboto, so a broken font never breaks the app's text.
 */
public final class SolegramFonts {

    private SolegramFonts() {
    }

    /** Android's own faces, kept before an added font takes their place (for the previews of the other choices). */
    private static final Typeface ORIGINAL_DEFAULT = Typeface.DEFAULT;
    private static final Typeface ORIGINAL_MEDIUM = Build.VERSION.SDK_INT >= 28
        ? Typeface.create(Typeface.DEFAULT, 500, false) : Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface ORIGINAL_SANS = Typeface.SANS_SERIF;
    private static final Typeface ORIGINAL_BOLD = Typeface.DEFAULT_BOLD;
    /**
     * What a brand-new Paint carries on this phone. On some Androids / firmwares it is not null but the system face, so
     * "a paint without a typeface" can't be told by null alone (rows like «Change Chat Wallpaper» kept the old font).
     */
    private static final Typeface PAINT_DEFAULT = paintDefault();

    private static Typeface paintDefault() {
        try {
            return new android.graphics.Paint().getTypeface();
        } catch (Throwable e) {
            return null;
        }
    }

    /** Android's plain regular face (by any of its names) or none: what the added font stands in for. */
    private static boolean plainDefault(Typeface t) {
        return t == null || t == ORIGINAL_DEFAULT || t == ORIGINAL_SANS || (PAINT_DEFAULT != null && t == PAINT_DEFAULT);
    }

    /** Deletes the fonts of the 3.4.1 betas 41-50 (those were removed; the files are not the user's own fonts). */
    static void deleteCustom() {
        new Thread(() -> {
            try {
                final File d = new File(ApplicationLoader.applicationContext.getFilesDir(), "solegram_fonts");
                final File[] files = d.listFiles();
                if (files != null) {
                    for (File f : files) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
                //noinspection ResultOfMethodCallIgnored
                d.delete();
            } catch (Throwable ignore) {
            }
        }, "sgFontsCleanup").start();
    }

    public static File dir() {
        final File d = new File(ApplicationLoader.applicationContext.getFilesDir(), "solegram_fonts");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    // a face is named by weight and italic, e.g. "400", "500i"
    private static final ConcurrentHashMap<String, Typeface> cache = new ConcurrentHashMap<>();
    private static volatile String cacheKey = "";

    private static void resetIfChanged() {
        final String key = SolegramConfig.appFont + "|" + SolegramConfig.appFontToken;
        if (!key.equals(cacheKey)) {
            cache.clear();
            cacheKey = key;
        }
    }

    /** @return a typeface replacing the bundled asset, or null to keep it. */
    public static Typeface systemFor(String assetPath) {
        if (assetPath == null || ApplicationLoaderReady.notReady()) {
            return null;
        }
        SolegramConfig.load();
        final String mode = SolegramConfig.appFont;
        if (mode == null || mode.isEmpty()) {
            return null; // bundled Roboto
        }
        String p = assetPath.toLowerCase();
        if ("custom".equals(mode) && p.startsWith("fonts/num")) {
            // the rounded digits of counters and badges: in an added font too (its digits)
            resetIfChanged();
            final Typeface t = custom(500, false);
            return t;
        }
        if (!p.startsWith("fonts/r")) {
            return null; // Instant View serif, the TON sign, icons stay as they are
        }
        if ("system".equals(mode)) {
            return systemFont(p);
        }
        // a chosen or custom font
        resetIfChanged();
        final boolean italic = p.contains("italic");
        final int weight;
        if (p.contains("rmono")) {
            // a code/monospace face: a custom font is not monospaced, so keep the device monospace
            return Typeface.MONOSPACE;
        } else if (p.contains("rextrabold")) {
            weight = 800;
        } else if (p.contains("medium") || p.contains("rbold") || p.contains("rcondensedbold")) {
            weight = 500;
        } else {
            weight = 400;
        }
        final Typeface t = custom(weight, italic);
        return t != null ? t : null; // null -> bundled font
    }

    private static Typeface custom(int weight, boolean italic) {
        final String name = weight + (italic ? "i" : "");
        Typeface cached = cache.get(name);
        if (cached != null) {
            return cached;
        }
        // the file for this exact weight/italic, then nearby ones, then the plain base
        Typeface base = load(fileFor(weight, italic));
        boolean exact = base != null;
        if (base == null && italic) {
            base = load(fileFor(weight, false));
        }
        if (base == null) {
            base = load(fileFor(400, false));
        }
        if (base == null) {
            return null;
        }
        Typeface result = null;
        if (exact) {
            result = base;
        } else if (weight != 400 && Build.VERSION.SDK_INT >= 26 && isVariable(fileFor(400, false))) {
            // a variable font has the weight itself
            result = variation(fileFor(400, false), weight, italic);
        }
        if (result != null) {
            // done
        } else if (Build.VERSION.SDK_INT >= 28) {
            // one static file: medium and bold text get a synthesised bold, so they still stand out
            result = Typeface.create(base, weight >= 500 ? 700 : weight, italic);
        } else {
            int style = (weight >= 600 ? Typeface.BOLD : Typeface.NORMAL) | (italic ? Typeface.ITALIC : 0);
            result = Typeface.create(base, style);
        }
        if (result != null) {
            cache.put(name, result);
        }
        return result;
    }

    /** The file name for a weight/italic inside {@link #dir()}. */
    public static String fileName(int weight, boolean italic) {
        return weight + (italic ? "i" : "") + ".ttf";
    }

    private static File fileFor(int weight, boolean italic) {
        return new File(dir(), fileName(weight, italic));
    }

    private static Typeface load(File file) {
        if (file == null || !file.isFile() || file.length() < 64) {
            return null;
        }
        try {
            return Typeface.createFromFile(file);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static Typeface systemFont(String p) {
        boolean italic = p.contains("italic");
        if (p.contains("rmono")) {
            return Typeface.MONOSPACE;
        }
        int weight;
        if (p.contains("rextrabold")) {
            weight = 800;
        } else if (p.contains("rcondensedbold")) {
            return Typeface.create("sans-serif-condensed", Typeface.BOLD);
        } else if (p.contains("medium") || p.contains("rbold")) {
            weight = 500;
        } else {
            weight = 400;
        }
        if (Build.VERSION.SDK_INT >= 28) {
            return Typeface.create(Typeface.DEFAULT, weight, italic);
        }
        int style = (weight >= 500 ? Typeface.BOLD : Typeface.NORMAL) | (italic ? Typeface.ITALIC : 0);
        return Typeface.create(weight == 500 ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT, style);
    }

    // region the user's own fonts

    /** A font the user added (a TTF/OTF file kept in the app's files). */
    public static final class Entry {
        public final String id;
        public final String name;
        public final File file;

        Entry(String id, String name, File file) {
            this.id = id;
            this.name = name;
            this.file = file;
        }
    }

    public static final long MAX_SIZE = 25L * 1024 * 1024;

    public static final class FontException extends Exception {
        public final boolean tooBig;

        FontException(boolean tooBig) {
            this.tooBig = tooBig;
        }
    }

    private static File lib() {
        final File d = new File(dir(), "lib");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    /** The added fonts, oldest first. */
    public static java.util.ArrayList<Entry> installed() {
        final java.util.ArrayList<Entry> out = new java.util.ArrayList<>();
        final File[] files = lib().listFiles((d, n) -> n.endsWith(".ttf"));
        if (files == null) {
            return out;
        }
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
        for (File f : files) {
            final String id = f.getName().substring(0, f.getName().length() - 4);
            String name = readText(new File(lib(), id + ".name"));
            if (name == null || name.trim().isEmpty()) {
                name = id;
            }
            out.add(new Entry(id, name.trim(), f));
        }
        return out;
    }

    /** Copies a font from a stream into the app, checks it really is a font Android can draw, and names it. */
    public static Entry add(java.io.InputStream in, String fallbackName) throws FontException {
        final String id = Long.toString(System.currentTimeMillis());
        final File tmp = new File(lib(), id + ".tmp");
        try (java.io.OutputStream out = new java.io.FileOutputStream(tmp)) {
            final byte[] buf = new byte[16 * 1024];
            long total = 0;
            int r;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > MAX_SIZE) {
                    throw new FontException(true);
                }
                out.write(buf, 0, r);
            }
        } catch (FontException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        } catch (Throwable e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new FontException(false);
        }
        if (!looksLikeFont(tmp) || load(tmp) == null) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new FontException(false);
        }
        final File file = new File(lib(), id + ".ttf");
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new FontException(false);
        }
        String name = fontName(file);
        if (name == null || name.trim().isEmpty()) {
            name = fallbackName == null ? "" : fallbackName.replaceAll("(?i)\\.(ttf|otf|ttc)$", "");
        }
        if (name.trim().isEmpty()) {
            name = id;
        }
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        writeText(new File(lib(), id + ".name"), name.trim());
        return new Entry(id, name.trim(), file);
    }

    /** The id of the added font in use, or null. */
    public static String activeId() {
        return "custom".equals(SolegramConfig.appFont) ? SolegramConfig.prefs().getString("appFontId", null) : null;
    }

    /** Puts an added font in use (from the next start the whole app draws with it). */
    public static boolean select(Entry e) {
        try {
            clearActive();
            copy(e.file, fileFor(400, false));
            SolegramConfig.prefs().edit().putString("appFontId", e.id).apply();
            SolegramConfig.setAppFont("custom", e.name);
            return true;
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    /** Back to the bundled font ("") or the phone's ("system"). */
    public static void selectBuiltIn(String mode) {
        clearActive();
        SolegramConfig.prefs().edit().remove("appFontId").apply();
        SolegramConfig.setAppFont(mode, "");
    }

    public static void remove(Entry e) {
        final boolean active = e.id.equals(activeId());
        //noinspection ResultOfMethodCallIgnored
        e.file.delete();
        //noinspection ResultOfMethodCallIgnored
        new File(lib(), e.id + ".name").delete();
        if (active) {
            selectBuiltIn("");
        }
    }

    private static void clearActive() {
        final File[] files = dir().listFiles((d, n) -> n.endsWith(".ttf"));
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        cache.clear();
    }

    /** True when the font in use is an added one and its file is there. */
    static boolean customReady() {
        final File f = fileFor(400, false);
        return f.isFile() && f.length() >= 64;
    }

    /** Regular and medium faces for the preview: of an added font, or of the bundled/phone font (mode "" / "system"). */
    public static Typeface[] previewFaces(String mode, Entry e) {
        if (e != null) {
            final Typeface regular = load(e.file);
            if (regular != null) {
                Typeface medium = null;
                if (Build.VERSION.SDK_INT >= 26 && isVariable(e.file)) {
                    medium = variation(e.file, 500, false);
                }
                if (medium == null) {
                    medium = Build.VERSION.SDK_INT >= 28 ? Typeface.create(regular, 700, false) : Typeface.create(regular, Typeface.BOLD);
                }
                return new Typeface[]{regular, medium};
            }
        }
        if ("system".equals(mode)) {
            return new Typeface[]{ORIGINAL_DEFAULT, ORIGINAL_MEDIUM};
        }
        Typeface medium;
        try {
            medium = Typeface.createFromAsset(ApplicationLoader.applicationContext.getAssets(), "fonts/rmedium.ttf");
        } catch (Throwable t) {
            medium = ORIGINAL_MEDIUM;
        }
        return new Typeface[]{ORIGINAL_DEFAULT, medium};
    }

    /**
     * Makes an added font the default one, so ALL text (most of Telegram's text has no typeface of its own and is
     * drawn in the default) uses it. Called once at start, before any view; nothing happens if Android refuses.
     */
    public static void applyDefault() {
        if (!"custom".equals(SolegramConfig.appFont) || ApplicationLoaderReady.notReady()) {
            return;
        }
        try {
            final Typeface t = custom(400, false);
            if (t == null) {
                return;
            }
            sgRegular = t;
            sgBold = orSame(custom(700, false), orSame(custom(500, false), t));
            try {
                final java.lang.reflect.Method m = Typeface.class.getDeclaredMethod("setDefault", Typeface.class);
                m.setAccessible(true);
                m.invoke(null, t);
            } catch (Throwable first) {
                setStatic("sDefaultTypeface", t);
            }
            // much of the app names a typeface itself: Typeface.DEFAULT / SANS_SERIF / DEFAULT_BOLD (80+ places), the
            // defaults by style, and families by name ("sans-serif-medium" in styles, charts, chips): all of them
            // become the added font. Each step is separate, so one Android refusing does not stop the others.
            final Typeface medium = orSame(custom(500, false), t);
            final Typeface bold = orSame(custom(700, false), medium);
            final Typeface italic = orSame(custom(400, true), t);
            final Typeface boldItalic = orSame(custom(700, true), bold);
            setStatic("DEFAULT", t);
            setStatic("SANS_SERIF", t);
            setStatic("DEFAULT_BOLD", bold);
            setStatic("sDefaults", new Typeface[]{t, bold, italic, boldItalic});
            try {
                final java.lang.reflect.Field f = Typeface.class.getDeclaredField("sSystemFontMap");
                f.setAccessible(true);
                @SuppressWarnings("unchecked")
                final java.util.Map<String, Typeface> map = (java.util.Map<String, Typeface>) f.get(null);
                if (map != null) {
                    final java.util.Map<String, Typeface> fonts = new java.util.HashMap<>(map);
                    for (String family : new String[]{"sans-serif", "roboto", "arial", "helvetica", "tahoma", "verdana",
                        "sans-serif-light", "sans-serif-thin", "sans-serif-black", "google-sans", "google-sans-text"}) {
                        if (fonts.containsKey(family) || "sans-serif".equals(family)) {
                            fonts.put(family, t);
                        }
                    }
                    for (String family : new String[]{"sans-serif-medium", "google-sans-medium", "roboto-medium"}) {
                        fonts.put(family, medium);
                    }
                    try {
                        map.putAll(fonts);
                    } catch (Throwable readOnly) {
                        f.set(null, fonts);
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** The added font's regular face while one is in use, else null (then {@link #adopt} does nothing). */
    private static volatile Typeface sgRegular;
    /** Its bold face (for code that kept Android's DEFAULT_BOLD from before the swap). */
    private static volatile Typeface sgBold;

    /**
     * Called by the build (SolegramFontsInstrumentation) right after the app makes any Paint/TextPaint: a paint with
     * no typeface would draw in Android's default, which an app can't change — it gets the added font instead.
     */
    public static void adopt(android.graphics.Paint paint) {
        final Typeface t = sgRegular;
        if (t != null && paint != null && paint.getTypeface() != t && plainDefault(paint.getTypeface())) {
            paint.setTypeface(t);
        }
    }

    /** Every paint.setTypeface(...) in the app comes here (the build rewrites it): "no typeface" = the added font. */
    public static Typeface sgSetTypeface(android.graphics.Paint paint, Typeface typeface) {
        final Typeface regular = sgRegular;
        if (regular != null) {
            if (plainDefault(typeface)) {
                typeface = regular;
            } else if (typeface == ORIGINAL_BOLD && sgBold != null) {
                typeface = sgBold;
            }
        }
        return paint.setTypeface(typeface);
    }

    private static Typeface orSame(Typeface t, Typeface fallback) {
        return t != null ? t : fallback;
    }

    private static void setStatic(String name, Object value) {
        try {
            final java.lang.reflect.Field f = Typeface.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** An added font is in use (Telegram's "system bold" switch must not take medium text away from it). */
    public static boolean customActive() {
        return "custom".equals(SolegramConfig.appFont);
    }

    private static Typeface variation(File file, int weight, boolean italic) {
        if (Build.VERSION.SDK_INT < 26) {
            return null;
        }
        try {
            return new Typeface.Builder(file).setFontVariationSettings("'wght' " + weight).setWeight(weight).setItalic(italic).build();
        } catch (Throwable e) {
            return null;
        }
    }

    /** The sfnt's tables: tag → {offset, length}. */
    private static java.util.HashMap<String, long[]> tables(java.io.RandomAccessFile f) throws java.io.IOException {
        final java.util.HashMap<String, long[]> out = new java.util.HashMap<>();
        f.seek(0);
        final int magic = f.readInt();
        if (magic == 0x74746366) {
            return out; // a collection: its fonts' tables are elsewhere; not needed
        }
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

    static boolean isVariable(File file) {
        try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(file, "r")) {
            return tables(f).containsKey("fvar");
        } catch (Throwable e) {
            return false;
        }
    }

    /** The font's own name from its 'name' table (full name, else family), or null. */
    static String fontName(File file) {
        try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(file, "r")) {
            final long[] t = tables(f).get("name");
            if (t == null || t[0] + 6 > f.length()) {
                return null;
            }
            f.seek(t[0]);
            f.readUnsignedShort();
            final int count = f.readUnsignedShort();
            final long strings = t[0] + f.readUnsignedShort();
            String best = null;
            int bestScore = -1;
            for (int i = 0; i < count && i < 500; i++) {
                final int platform = f.readUnsignedShort(), encoding = f.readUnsignedShort(), language = f.readUnsignedShort();
                final int nameId = f.readUnsignedShort(), length = f.readUnsignedShort(), offset = f.readUnsignedShort();
                if ((nameId != 4 && nameId != 1) || length <= 0 || length > 256) {
                    continue;
                }
                final boolean windows = platform == 3 && (encoding == 1 || encoding == 10);
                final boolean mac = platform == 1 && encoding == 0;
                final boolean unicode = platform == 0;
                if (!windows && !mac && !unicode) {
                    continue;
                }
                final int score = (nameId == 4 ? 10 : 0) + (windows && language == 0x409 ? 3 : windows || unicode ? 2 : 1);
                if (score <= bestScore) {
                    continue;
                }
                final long back = f.getFilePointer();
                f.seek(strings + offset);
                final byte[] b = new byte[length];
                f.readFully(b);
                f.seek(back);
                final String v = new String(b, mac ? "ISO-8859-1" : "UTF-16BE").replaceAll("\\p{Cntrl}", "").trim();
                if (!v.isEmpty()) {
                    best = v;
                    bestScore = score;
                }
            }
            return best;
        } catch (Throwable e) {
            return null;
        }
    }

    private static void copy(File from, File to) throws java.io.IOException {
        try (java.io.InputStream in = new java.io.FileInputStream(from); java.io.OutputStream out = new java.io.FileOutputStream(to)) {
            final byte[] buf = new byte[16 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
            }
        }
    }

    private static String readText(File f) {
        if (!f.isFile() || f.length() > 4096) {
            return null;
        }
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            final byte[] b = new byte[(int) f.length()];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) {
                n += r;
            }
            return new String(b, 0, n, "UTF-8");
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
    // endregion

    /** Validates an sfnt (TrueType/OpenType) file by its magic, so a download that is really an error page is refused. */
    public static boolean looksLikeFont(File file) {
        if (file == null || !file.isFile() || file.length() < 256) {
            return false;
        }
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            final byte[] b = new byte[4];
            if (in.read(b) != 4) {
                return false;
            }
            final int magic = ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
            return magic == 0x00010000   // TrueType
                || magic == 0x4F54544F   // 'OTTO' (OpenType CFF)
                || magic == 0x74727565   // 'true'
                || magic == 0x74746366;  // 'ttcf' (collection)
        } catch (Throwable e) {
            return false;
        }
    }

    /** Guards against use before the application context exists. */
    static final class ApplicationLoaderReady {
        static boolean notReady() {
            return ApplicationLoader.applicationContext == null;
        }
    }
}
