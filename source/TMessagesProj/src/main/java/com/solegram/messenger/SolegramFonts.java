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
        if ("flex".equals(mode)) {
            return flexFor(p);
        }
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
        /** An emoji font was asked for and this is not a colour emoji font Android can draw. */
        public final boolean notEmoji;

        FontException(boolean tooBig) {
            this(tooBig, false);
        }

        FontException(boolean tooBig, boolean notEmoji) {
            this.tooBig = tooBig;
            this.notEmoji = notEmoji;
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
        if ("flex".equals(mode)) {
            final Typeface[] faces = flexPreview(SolegramConfig.fontFlexWidth, previewGrade(SolegramConfig.fontFlexGrade));
            if (faces != null) {
                return faces;
            }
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
        final boolean flexMode = "flex".equals(SolegramConfig.appFont) && Build.VERSION.SDK_INT >= 26;
        if (!("custom".equals(SolegramConfig.appFont) || flexMode) || ApplicationLoaderReady.notReady()) {
            return;
        }
        flexOn = flexMode;
        try {
            final Typeface t = face(400, false);
            if (t == null) {
                return;
            }
            sgRegular = t;
            sgBold = orSame(face(700, false), orSame(face(500, false), t));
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
            final Typeface medium = orSame(face(500, false), t);
            final Typeface bold = orSame(face(700, false), medium);
            final Typeface italic = orSame(face(400, true), t);
            final Typeface boldItalic = orSame(face(700, true), bold);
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
                    if (flexMode) {
                        // Roboto Flex has every weight and width itself: the named families get their real ones
                        putFace(fonts, "sans-serif-light", flex(300, false, 14, appWidth()));
                        putFace(fonts, "sans-serif-thin", flex(200, false, 14, appWidth()));
                        putFace(fonts, "sans-serif-black", flex(900, false, 14, appWidth()));
                        putFace(fonts, "sans-serif-condensed", flex(400, false, 14, condensed()));
                        putFace(fonts, "sans-serif-condensed-medium", flex(500, false, 14, condensed()));
                        putFace(fonts, "sans-serif-condensed-light", flex(300, false, 14, condensed()));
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
            paint.setTypeface(flexOn ? sized(t, paint.getTextSize()) : t);
        }
    }

    /**
     * Every paint.setTextSize(...) in the app comes here (the build rewrites it). With Roboto Flex the face follows the
     * size: its optical-size axis draws small text a little wider and more open, big text tighter and finer — as type is
     * drawn for print at each size. Costs one map look-up when nothing changes.
     */
    public static void sgSetTextSize(android.graphics.Paint paint, float size) {
        paint.setTextSize(size);
        if (flexOn) {
            final Typeface t = paint.getTypeface();
            if (t != null) {
                final Typeface s = sized(t, size);
                if (s != t) {
                    paint.setTypeface(s);
                }
            }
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
            if (flexOn && typeface != null) {
                typeface = sized(typeface, paint.getTextSize());
            }
        }
        return paint.setTypeface(typeface);
    }

    // region Roboto Flex

    public static final String FLEX_ASSET = "fonts/RobotoFlex.ttf";
    /** Roboto Flex is the font in use (Android 8+: its axes need Typeface.Builder). */
    private static volatile boolean flexOn;
    private static final ConcurrentHashMap<String, Typeface> flexFaces = new ConcurrentHashMap<>();
    /** A Roboto Flex face -> {weight, italic 0/1, optical size, width} (to re-make it at another size). */
    private static final ConcurrentHashMap<Typeface, int[]> flexInfo = new ConcurrentHashMap<>();
    // optical sizes the faces are made at (the axis runs 8–144 pt; text sizes snap to the nearest)
    private static final int[] OPSZ = {9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 20, 22, 24, 28, 32, 36, 40, 48, 56, 64, 72, 96, 120, 144};

    public static boolean flexActive() {
        return flexOn;
    }

    private static int condensed() {
        return Math.max(75, Math.round(appWidth() * 0.82f));
    }

    /** Whether the app's theme is dark, told by LaunchActivity on every theme change (null: not told yet). */
    private static volatile Boolean themeDark;

    public static void onThemeDark(boolean dark) {
        themeDark = dark;
    }

    /**
     * The grade: the user's, minus a little in a dark theme (light text on dark looks bolder than it is). Until the app
     * says which theme is on, the phone's night mode stands in (the theme class itself is not touched from here: it may
     * not be ready this early).
     */
    private static int grade() {
        int g = SolegramConfig.fontFlexGrade;
        boolean dark;
        final Boolean told = themeDark;
        if (told != null) {
            dark = told;
        } else {
            try {
                final int mode = ApplicationLoader.applicationContext.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                dark = mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            } catch (Throwable e) {
                dark = false;
            }
        }
        if (dark) {
            g -= 25;
        }
        return Math.max(-200, Math.min(150, g));
    }

    private static int opszFor(float textSizePx) {
        float pt = 14;
        try {
            final float density = org.telegram.messenger.AndroidUtilities.density;
            if (density > 0 && textSizePx > 0) {
                pt = textSizePx / density;
            }
        } catch (Throwable ignore) {
        }
        int best = OPSZ[0];
        for (int o : OPSZ) {
            if (Math.abs(o - pt) < Math.abs(best - pt)) {
                best = o;
            }
        }
        return best;
    }

    /** The same Roboto Flex face made for this text size (or the face itself when it is not one of ours). */
    private static Typeface sized(Typeface t, float textSizePx) {
        final int[] info = flexInfo.get(t);
        if (info == null) {
            return t;
        }
        final int opsz = opszFor(textSizePx);
        if (info[2] == opsz) {
            return t;
        }
        final Typeface s = flex(info[0], info[1] != 0, opsz, info[3]);
        return s != null ? s : t;
    }

    /**
     * A Roboto Flex face: the exact weight (wght), optical size (opsz), width (wdth), grade (GRAD), and for italics its
     * real slant (slnt −10: Roboto Flex has no separate italic, it leans the upright letters properly).
     */
    @androidx.annotation.Nullable
    public static Typeface flex(int weight, boolean italic, int opsz, int width) {
        if (Build.VERSION.SDK_INT < 26) {
            return null;
        }
        weight = Math.max(100, Math.min(1000, weight));
        width = Math.max(25, Math.min(151, width));
        // the app's grade is taken once (at the first face) and kept for the run: a theme switch or a slider doesn't
        // start a second set of faces (the setting applies after a restart, as the font itself does)
        int grade = appGrade;
        if (grade == Integer.MIN_VALUE) {
            grade = appGrade = grade();
        }
        final String key = weight + "/" + (italic ? 1 : 0) + "/" + opsz + "/" + width + "/" + grade;
        Typeface t = flexFaces.get(key);
        if (t != null) {
            return t;
        }
        t = buildFlex(weight, italic, opsz, width, grade);
        if (t == null) {
            return null;
        }
        if (t != null) {
            flexFaces.put(key, t);
            flexInfo.put(t, new int[]{weight, italic ? 1 : 0, opsz, width});
        }
        return t;
    }

    private static volatile int appGrade = Integer.MIN_VALUE;
    private static volatile int appWidthNow = -1;

    /** The letters' width for this run (taken once; the slider applies after a restart, like the font). */
    private static int appWidth() {
        int w = appWidthNow;
        if (w < 0) {
            w = appWidthNow = SolegramConfig.fontFlexWidth;
        }
        return w;
    }

    /**
     * A Roboto Flex face from the font FILE in the app's files (copied out of the APK once): Android maps a file and
     * shares it between all faces, while each face made from the (compressed) asset would unpack its own 1.7 MB copy.
     */
    @androidx.annotation.Nullable
    private static Typeface buildFlex(int weight, boolean italic, int opsz, int width, int grade) {
        try {
            final File file = flexFile();
            if (file == null) {
                return null;
            }
            final String axes = "'wght' " + weight + ", 'opsz' " + opsz + ", 'wdth' " + width + ", 'GRAD' " + grade
                + (italic ? ", 'slnt' -10" : "");
            return new Typeface.Builder(file).setFontVariationSettings(axes).setWeight(weight).setItalic(italic).build();
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    private static volatile File flexFile;

    @androidx.annotation.Nullable
    private static File flexFile() {
        File f = flexFile;
        if (f != null) {
            return f;
        }
        synchronized (SolegramFonts.class) {
            if (flexFile != null) {
                return flexFile;
            }
            try {
                final File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "solegram_flex");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                f = new File(dir, "RobotoFlex-" + org.telegram.messenger.BuildConfig.SOLEGRAM_BUILD + ".ttf");
                if (!f.isFile() || f.length() < 1024) {
                    final File[] old = dir.listFiles();
                    if (old != null) {
                        for (File o : old) {
                            //noinspection ResultOfMethodCallIgnored
                            o.delete();
                        }
                    }
                    final File part = new File(dir, "part.tmp");
                    try (java.io.InputStream in = ApplicationLoader.applicationContext.getAssets().open(FLEX_ASSET);
                         java.io.OutputStream out = new java.io.FileOutputStream(part)) {
                        final byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                    }
                    if (!part.renameTo(f)) {
                        return null;
                    }
                }
                flexFile = f;
                return f;
            } catch (Throwable e) {
                FileLog.e(e);
                return null;
            }
        }
    }

    /** Faces for the font screen's preview: made for this look and not kept (sliders must not pile faces up). */
    @androidx.annotation.Nullable
    public static Typeface[] flexPreview(int width, int grade) {
        if (Build.VERSION.SDK_INT < 26) {
            return null;
        }
        final Typeface r = buildFlex(400, false, 14, width, grade), m = buildFlex(500, false, 14, width, grade);
        return r != null && m != null ? new Typeface[]{r, m} : null;
    }

    /** The grade the preview shows for a slider value (the dark theme takes its 25 off, as in the app). */
    public static int previewGrade(int userGrade) {
        final int was = SolegramConfig.fontFlexGrade;
        SolegramConfig.fontFlexGrade = userGrade;
        try {
            return grade();
        } finally {
            SolegramConfig.fontFlexGrade = was;
        }
    }

    /** For a bundled Roboto asset: the matching Roboto Flex face. */
    private static Typeface flexFor(String p) {
        if (Build.VERSION.SDK_INT < 26 || p.contains("rmono")) {
            return null; // code stays monospaced (Telegram's own mono face); old Androids keep the bundled Roboto
        }
        final boolean italic = p.contains("italic");
        final int w = appWidth();
        if (p.startsWith("fonts/num")) {
            return flex(600, false, 14, w); // counters / badges digits
        }
        if (!p.startsWith("fonts/r")) {
            return null; // Instant View serif, the TON sign, icons stay as they are
        }
        if (p.contains("rcondensedbold")) {
            return flex(700, false, 14, condensed());
        }
        if (p.contains("rextrabold")) {
            return flex(800, italic, 14, w);
        }
        if (p.contains("medium") || p.contains("rbold")) {
            return flex(500, italic, 14, w);
        }
        return flex(400, italic, 14, w);
    }

    private static void putFace(java.util.Map<String, Typeface> fonts, String family, Typeface t) {
        if (t != null) {
            fonts.put(family, t);
        }
    }

    /** The face of the font in use for a weight: Roboto Flex or the added font. */
    private static Typeface face(int weight, boolean italic) {
        if (flexOn) {
            return flex(weight, italic, 14, appWidth());
        }
        return custom(weight, italic);
    }

    // endregion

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
        return "custom".equals(SolegramConfig.appFont) || flexOn;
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
