/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.util.SparseIntArray;

import org.telegram.messenger.FileLog;

/**
 * Icon packs: Telegram's icons, or thin (Phosphor light) or filled (Phosphor fill) ones.
 * <p>
 * The swap happens where drawables load: while a pack is on, the app's and the main activity's Resources are
 * wrapped and {@code getDrawable} turns a Telegram id into the pack's id. Every way Telegram loads an icon ends
 * there ({@code Resources.getDrawable}, {@code Context.getDrawable}, {@code ContextCompat}/{@code ResourcesCompat},
 * {@code ImageView.setImageResource}), so the screens need no changes. With the standard icons nothing is wrapped.
 * Raw reads ({@code BitmapFactory.decodeResource}, notifications, shortcuts, widgets) keep Telegram's files.
 */
public final class SolegramIcons {

    public static final int PACK_STANDARD = 0;
    public static final int PACK_PHOSPHOR = 1;
    public static final int PACK_HUGEICONS = 2;
    public static final int PACK_MINGCUTE = 3;
    public static final int PACK_MAJESTICONS = 4;
    public static final int PACK_SOLAR = 5;
    // 3.6.2-beta2: more open sets, made by solegram/tools/icon_packs
    public static final int PACK_TABLER = 6;
    public static final int PACK_LUCIDE = 7;
    public static final int PACK_FLUENT = 8;
    public static final int PACK_REMIX = 9;
    public static final int PACK_MATERIAL = 10;
    public static final int PACK_BOOTSTRAP = 11;
    public static final int PACK_IONICONS = 12;
    public static final int PACK_COUNT = 13;

    /** Telegram id -> pack id of the active pack; null with the standard icons. */
    private static volatile SparseIntArray active;
    private static volatile int activePack = -1;
    private static final SparseIntArray[] maps = new SparseIntArray[PACK_COUNT];
    private static SparseIntArray lineMap;
    private static SparseIntArray solarLineMap;
    private static final int[][] tabs = new int[PACK_COUNT][], tabsSelected = new int[PACK_COUNT][];

    /** Called by SolegramConfig whenever settings are read. */
    static void setPack(int pack) {
        if (pack == activePack) {
            return;
        }
        activePack = pack;
        active = pack == PACK_STANDARD ? null : map(pack);
    }

    public static boolean isActive() {
        return active != null;
    }

    private static int[] pairsOf(int pack) {
        switch (pack) {
            case PACK_PHOSPHOR: return SolegramIconMaps.phosphor();
            case PACK_HUGEICONS: return SolegramIconMaps.hugeicons();
            case PACK_MINGCUTE: return SolegramIconMaps.mingcute();
            case PACK_MAJESTICONS: return SolegramIconMaps.majesticons();
            case PACK_SOLAR: return SolegramIconMaps.solar();
            case PACK_TABLER: return SolegramIconMaps.tabler();
            case PACK_LUCIDE: return SolegramIconMaps.lucide();
            case PACK_FLUENT: return SolegramIconMaps.fluent();
            case PACK_REMIX: return SolegramIconMaps.remix();
            case PACK_MATERIAL: return SolegramIconMaps.material();
            case PACK_BOOTSTRAP: return SolegramIconMaps.bootstrap();
            case PACK_IONICONS: return SolegramIconMaps.ionicons();
            default: return null;
        }
    }

    private static synchronized SparseIntArray map(int pack) {
        if (pack <= PACK_STANDARD || pack >= PACK_COUNT) {
            return null;
        }
        if (maps[pack] == null) {
            maps[pack] = build(pairsOf(pack));
        }
        return maps[pack];
    }

    private static SparseIntArray build(int[] pairs) {
        final SparseIntArray m = new SparseIntArray(pairs.length / 2);
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return m;
    }

    /** The id the active pack draws for a Telegram drawable id. */
    public static int map(int id, SparseIntArray m) {
        if (m == null) {
            return id;
        }
        final int r = m.get(id);
        return r != 0 ? r : id;
    }

    /**
     * Resources to hand out for {@code base}: base itself with the standard icons, otherwise a wrapper that
     * swaps the icons. {@code current} is the wrapper handed out last; it is reused while it still matches base
     * (the system may give base new assets, e.g. when the WebView loads: then a fresh wrapper sees them).
     */
    public static Resources wrap(Resources base, Resources current) {
        if (base == null || active == null) {
            return base;
        }
        if (current instanceof Res) {
            final Res r = (Res) current;
            if (r.base == base && r.assets == base.getAssets()) {
                return r;
            }
        }
        try {
            return new Res(base);
        } catch (Throwable e) {
            FileLog.e(e);
            return base;
        }
    }

    /** Keeps a wrapper's configuration in step with its base (orientation, night mode, locale...). */
    public static void onConfigurationChanged(Resources resources) {
        if (resources instanceof Res) {
            ((Res) resources).sync();
        }
    }

    /** Resources without the swap, to draw Telegram's own icons (the standard pack in the picker). */
    public static Resources original(Resources resources) {
        return resources instanceof Res ? ((Res) resources).base : resources;
    }

    // region Settings icon style

    /** Coloured tiles (each row its own colour), thin lines in the theme's colour, one-colour tiles (the accent). */
    public static final int STYLE_TILES = 0;
    public static final int STYLE_LINES = 1;
    public static final int STYLE_TILES_MONO = 2;

    /** Settings icons as thin lines in the theme's colour, without tiles (every settings screen). */
    public static boolean lineStyle() {
        return SolegramConfig.settingsIconStyle == STYLE_LINES;
    }

    /** Telegram's grey icons (rows, menus) take the theme's colour, whatever the settings icon style. */
    public static boolean accentIcons() {
        return true;
    }

    /**
     * A tile's colour, one flat colour (top = bottom: Telegram's two-tone pairs looked like a strange gradient), made
     * vivid: the row's own colour (the more colourful of its pair), or the theme's accent (one-colour tiles, no colour).
     */
    public static int[] tileColors(int top, int bottom, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        int c;
        if (SolegramConfig.settingsIconStyle == STYLE_TILES_MONO || (top == 0 && bottom == 0)) {
            c = lineColor(resourcesProvider);
        } else if (top == 0 || bottom == 0) {
            c = top != 0 ? top : bottom;
        } else {
            c = saturation(top) >= saturation(bottom) ? top : bottom;
        }
        c = vivid(c);
        return new int[]{c, c};
    }

    private static float saturation(int color) {
        final float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(color, hsv);
        return hsv[1] * hsv[2];
    }

    /**
     * The glyph's colour on a tile: white, but on a tile too light for white (yellow, pastel accents, light system
     * colours) a deep shade of the tile's own hue, so the icon stays readable.
     */
    public static int glyphOn(int tile) {
        final double l = androidx.core.graphics.ColorUtils.calculateLuminance(tile | 0xFF000000);
        if (1.05 / (l + 0.05) >= 2.0) {
            return 0xFFFFFFFF;
        }
        final float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(tile, hsv);
        hsv[1] = hsv[1] < 0.12f ? hsv[1] : Math.min(1f, hsv[1] * 1.15f + 0.1f);
        hsv[2] = 0.26f;
        return android.graphics.Color.HSVToColor(hsv);
    }

    public static int glyphOn(int top, int bottom, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        return glyphOn(tileColors(top, bottom, resourcesProvider)[0]);
    }

    /** Brighter and more colourful, so tiles are not dull (greys stay grey). */
    public static int vivid(int color) {
        final float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(color, hsv);
        if (hsv[1] > 0.12f) {
            hsv[1] = Math.min(0.92f, hsv[1] * 1.12f + 0.06f);
        }
        hsv[2] = Math.max(hsv[2], 0.86f);
        return android.graphics.Color.HSVToColor(hsv);
    }

    /** Tile colours for rows that came without one: iOS-like tones picked by the icon (stable), red rows red. */
    private static final int[] AUTO_TILES = {0xFF3D9BF0, 0xFF34C759, 0xFFFF9F0A, 0xFFAF52DE, 0xFFFF375F, 0xFF30B0C7,
        0xFF5E5CE6, 0xFFFF6B3D, 0xFF32ADE6, 0xFF4CAF50};

    public static int autoTileColor(int iconResId, boolean red, boolean accent, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        if (red) {
            return 0xFFFF453A;
        }
        if (accent) {
            return lineColor(resourcesProvider);
        }
        return AUTO_TILES[Math.abs((iconResId * 0x9E3779B1) >>> 7) % AUTO_TILES.length];
    }

    /**
     * Every row with an icon on a Solegram screen gets a tile (rows that set no colour of their own get one here), so
     * no icon is left bare next to tiled ones. Nothing changes with the line style.
     */
    public static void tileRows(java.util.ArrayList<org.telegram.ui.Components.UItem> items, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        if (lineStyle() || items == null) {
            return;
        }
        for (org.telegram.ui.Components.UItem item : items) {
            if (item == null || item.viewType != org.telegram.ui.Components.UniversalAdapter.VIEW_TYPE_TEXT
                && item.viewType != org.telegram.ui.Components.UniversalAdapter.VIEW_TYPE_TEXT_SETTINGS
                || item.iconResId == 0 || item.iconTileTop != 0 || item.object instanceof Drawable) {
                continue;
            }
            final int c = autoTileColor(item.iconResId, item.red, item.accent, resourcesProvider);
            item.setIconTile(androidx.core.graphics.ColorUtils.blendARGB(c, 0xFFFFFFFF, 0.14f), c);
        }
    }

    /**
     * The tile colour of one row in a fixed run of rows (their icons in order): each row its own auto colour, changed when
     * it would look the same as the row before it. For Telegram's older list screens that bind rows one by one.
     */
    public static int tileInRun(int[] iconIds, int iconResId) {
        int prev = 0;
        for (int id : iconIds) {
            int c = AUTO_TILES[Math.abs((id * 0x9E3779B1) >>> 7) % AUTO_TILES.length];
            if (prev != 0 && sameTile(c, prev)) {
                c = unlike(prev, 0, id);
            }
            if (id == iconResId) {
                return c;
            }
            prev = c;
        }
        return autoTileColor(iconResId, false, false, null);
    }

    /** Two tile colours a person sees as the same (hue within 22°, or both grey and close in lightness). */
    public static boolean sameTile(int a, int b) {
        final float[] x = new float[3], y = new float[3];
        android.graphics.Color.colorToHSV(a, x);
        android.graphics.Color.colorToHSV(b, y);
        final boolean greyA = x[1] < 0.18f, greyB = y[1] < 0.18f;
        if (greyA || greyB) {
            return greyA && greyB && Math.abs(x[2] - y[2]) < 0.2f;
        }
        float d = Math.abs(x[0] - y[0]);
        d = Math.min(d, 360 - d);
        return d < 22f;
    }

    /** A tile colour unlike both neighbours (0 = none), starting from a place picked by the row. */
    private static int unlike(int before, int after, int seed) {
        for (int k = 0; k < AUTO_TILES.length; k++) {
            final int c = AUTO_TILES[Math.abs(seed + k) % AUTO_TILES.length];
            if ((before == 0 || !sameTile(c, vivid(before))) && (after == 0 || !sameTile(c, vivid(after)))) {
                return c;
            }
        }
        return AUTO_TILES[Math.abs(seed) % AUTO_TILES.length];
    }

    /**
     * Coloured tiles: no two tiles one after another have the same colour (Telegram's and Solegram's lists both gave
     * neighbours one colour in places). Rows are taken in order (non-tile rows between them do not separate them); a
     * clashing row takes another colour unlike both neighbours. The Solegram row (the app icon's colours) never changes.
     * Called after every list is filled (UniversalAdapter), so it holds for every settings screen built that way.
     */
    public static void separateTiles(java.util.ArrayList<org.telegram.ui.Components.UItem> items) {
        if (items == null || SolegramConfig.settingsIconStyle != STYLE_TILES || items.size() < 2) {
            return;
        }
        int settingType = -1;
        try {
            settingType = org.telegram.ui.Components.UItem.getFactory(org.telegram.ui.SettingsActivity.SettingCell.Factory.class).viewType;
        } catch (Throwable ignore) {
        }
        final java.util.ArrayList<org.telegram.ui.Components.UItem> rows = new java.util.ArrayList<>();
        final java.util.ArrayList<Integer> colors = new java.util.ArrayList<>();
        for (org.telegram.ui.Components.UItem item : items) {
            if (item == null || item.iconResId == 0) {
                continue;
            }
            int c = 0;
            if (item.viewType == settingType) {
                final int top = (int) item.longValue, bottom = (int) (item.longValue >>> 32);
                c = top != 0 || bottom != 0 ? tileColors(top, bottom, null)[0] : 0;
                if (item.iconResId == org.telegram.messenger.R.drawable.sg_settings_mark) {
                    c = 0x01000000; // fixed (the app icon's colour, read when drawn)
                }
            } else if ((item.viewType == org.telegram.ui.Components.UniversalAdapter.VIEW_TYPE_TEXT
                || item.viewType == org.telegram.ui.Components.UniversalAdapter.VIEW_TYPE_TEXT_SETTINGS) && item.iconTileTop != 0
                    && !(item.object instanceof Drawable)) {
                c = tileColors(item.iconTileTop, item.iconTileBottom != 0 ? item.iconTileBottom : item.iconTileTop, null)[0];
            }
            if (c != 0) {
                rows.add(item);
                colors.add(c);
            }
        }
        android.content.Context ctx = org.telegram.messenger.ApplicationLoader.applicationContext;
        for (int i = 0; i < colors.size(); i++) {
            if (colors.get(i) == 0x01000000) {
                colors.set(i, ctx != null ? appIconColors(ctx)[0] : 0xFFFF5B3A);
            }
        }
        for (int i = 1; i < rows.size(); i++) {
            if (!sameTile(colors.get(i), colors.get(i - 1))) {
                continue;
            }
            final boolean fixedHere = rows.get(i).iconResId == org.telegram.messenger.R.drawable.sg_settings_mark;
            final int target = fixedHere ? i - 1 : i;
            if (target == i - 1 && rows.get(target).iconResId == org.telegram.messenger.R.drawable.sg_settings_mark) {
                continue;
            }
            final int before = target > 0 ? colors.get(target - 1) : 0;
            final int after = target + 1 < colors.size() ? colors.get(target + 1) : 0;
            final int c = unlike(before, after, rows.get(target).iconResId * 31 + target);
            colors.set(target, c);
            final org.telegram.ui.Components.UItem item = rows.get(target);
            if (item.viewType == settingType) {
                item.longValue = ((long) c << 32) | (c & 0xFFFFFFFFL);
            } else {
                item.iconTileTop = c;
                item.iconTileBottom = c;
            }
        }
    }

    /** One colour made into a tile's soft top-to-bottom gradient. */
    public static int[] tileColors(int color, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        return tileColors(color, color, resourcesProvider);
    }

    /** Every tile is this size (dp), whatever cell it is in; its glyph fits this box, trimmed of empty margins. */
    public static final int TILE_DP = 28;
    public static final float GLYPH_DP = 18f;
    private static final android.util.LruCache<String, android.graphics.Bitmap> glyphs = new android.util.LruCache<>(96);

    /**
     * The glyph inside a tile: the same icon as the line style (the chosen pack), white, with its empty margins cut away
     * and scaled to one box, so every glyph looks the same size (packs draw icons with different paddings). The drawable
     * is 24dp (the tile minus the cells' 2dp padding), the glyph centred in it.
     */
    public static Drawable tileGlyph(Context context, int id, int ignoredSizeDp) {
        return trimmedGlyph(context, id, 0xFFFFFFFF);
    }

    public static Drawable tileGlyphColored(Context context, int id, int color) {
        return trimmedGlyph(context, id, color);
    }

    private static Drawable trimmedGlyph(Context context, int id, int color) {
        final String key = id + "|" + activePack + "|" + Integer.toHexString(color) + "|" + org.telegram.messenger.AndroidUtilities.density + "|b";
        android.graphics.Bitmap out = glyphs.get(key);
        if (out == null) {
            // on a tile: Solar's own FILLED glyph (Bold) when the icon has one, else the line glyph (filled softly below)
            Drawable d = boldIcon(context, id, color);
            final boolean bold = d != null;
            if (d == null) {
                d = lineIcon(context, id, color);
            }
            if (d == null) {
                try {
                    d = context.getResources().getDrawable(id).mutate();
                    d.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
                } catch (Throwable e) {
                    return null;
                }
            }
            try {
                final int render = org.telegram.messenger.AndroidUtilities.dp(40);
                final android.graphics.Bitmap big = android.graphics.Bitmap.createBitmap(render, render, android.graphics.Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, render, render);
                d.draw(new android.graphics.Canvas(big));
                if (!bold) {
                    // no Solar Bold twin: the line glyph stays crisp, what it encloses gets a soft fill
                    fillGlyph(big, color);
                }
                // what is really drawn
                int l = render, t = render, r = -1, btm = -1;
                final int[] row = new int[render];
                for (int y = 0; y < render; y++) {
                    big.getPixels(row, 0, render, 0, y, render, 1);
                    for (int x = 0; x < render; x++) {
                        if ((row[x] >>> 24) > 24) {
                            if (x < l) l = x;
                            if (x > r) r = x;
                            if (y < t) t = y;
                            if (y > btm) btm = y;
                        }
                    }
                }
                final int size = org.telegram.messenger.AndroidUtilities.dp(TILE_DP - 4);
                out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
                if (r >= l && btm >= t) {
                    final float w = r - l + 1, h = btm - t + 1;
                    final float box = org.telegram.messenger.AndroidUtilities.dp(GLYPH_DP);
                    final float k = box / Math.max(w, h);
                    final android.graphics.RectF dst = new android.graphics.RectF((size - w * k) / 2f, (size - h * k) / 2f, (size + w * k) / 2f, (size + h * k) / 2f);
                    new android.graphics.Canvas(out).drawBitmap(big, new android.graphics.Rect(l, t, r + 1, btm + 1), dst,
                        new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG));
                }
                big.recycle();
                glyphs.put(key, out);
            } catch (Throwable e) {
                return null;
            }
        }
        final android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable(context.getResources(), out);
        return bd;
    }

    /**
     * Turns a line glyph into a filled one: what its outline encloses is painted solid, the outer edge keeps its smooth
     * pixels, and the glyph's inner lines (a face inside a circle, the lines inside a bubble) are cut out of the fill as
     * clear strokes, so the icon reads the same, only solid. A glyph that encloses nothing stays as it is.
     */
    static void fillGlyph(android.graphics.Bitmap b, int color) {
        final int w = b.getWidth(), h = b.getHeight(), n = w * h;
        final int[] px = new int[n];
        b.getPixels(px, 0, w, 0, 0, w, h);
        final boolean[] ink = new boolean[n];
        for (int i = 0; i < n; i++) {
            ink[i] = (px[i] >>> 24) > 40;
        }
        // outside = the empty space reachable from the border (4 neighbours)
        final boolean[] outside = new boolean[n];
        final int[] queue = new int[n];
        int head = 0, tail = 0;
        for (int x = 0; x < w; x++) {
            for (int y : new int[]{0, h - 1}) {
                final int i = y * w + x;
                if (!ink[i] && !outside[i]) { outside[i] = true; queue[tail++] = i; }
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x : new int[]{0, w - 1}) {
                final int i = y * w + x;
                if (!ink[i] && !outside[i]) { outside[i] = true; queue[tail++] = i; }
            }
        }
        while (head < tail) {
            final int i = queue[head++], x = i % w, y = i / w;
            if (x > 0 && !ink[i - 1] && !outside[i - 1]) { outside[i - 1] = true; queue[tail++] = i - 1; }
            if (x < w - 1 && !ink[i + 1] && !outside[i + 1]) { outside[i + 1] = true; queue[tail++] = i + 1; }
            if (y > 0 && !ink[i - w] && !outside[i - w]) { outside[i - w] = true; queue[tail++] = i - w; }
            if (y < h - 1 && !ink[i + w] && !outside[i + w]) { outside[i + w] = true; queue[tail++] = i + w; }
        }
        // the enclosed space gets a soft fill under the untouched line (like Solar's two-tone glyphs)
        final int rgb = color & 0xFFFFFF, fill = 0x6B; // ~42%
        for (int i = 0; i < n; i++) {
            if (!outside[i] && !ink[i]) {
                final int a = px[i] >>> 24;
                if (a < fill) {
                    px[i] = (fill << 24) | rgb;
                }
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    /** Solar's filled (Bold) glyph for this icon, tinted, or null (no twin, or another icon pack). */
    @androidx.annotation.Nullable
    private static Drawable boldIcon(Context context, int id, int color) {
        if (activePack != PACK_SOLAR && activePack != PACK_STANDARD) {
            return null;
        }
        try {
            final SparseIntArray solarLine, bold;
            synchronized (SolegramIcons.class) {
                if (solarLineMap == null) {
                    solarLineMap = build(SolegramIconMaps.solarLine());
                }
                if (solarBoldMap == null) {
                    solarBoldMap = build(SolegramIconMaps.solarBold());
                }
                solarLine = solarLineMap;
                bold = solarBoldMap;
            }
            final int line = solarLine.get(id);
            final int res = bold.get(line != 0 ? line : id);
            if (res == 0) {
                return null;
            }
            final Drawable d = original(context.getResources()).getDrawable(res).mutate();
            d.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
            return d;
        } catch (Throwable e) {
            return null;
        }
    }

    private static SparseIntArray solarBoldMap;

    /** The app icon the user picked for the launcher: its background and its logo colour (for the Solegram row's tile). */
    private static int[] appIconColors;
    private static String appIconKey;

    public static int[] appIconColors(Context context) {
        int bgRes = org.telegram.messenger.R.drawable.sg_icon_bg_sunset, fgRes = org.telegram.messenger.R.drawable.sg_icon_fg_sunset;
        try {
            for (org.telegram.ui.LauncherIconController.LauncherIcon icon : org.telegram.ui.LauncherIconController.LauncherIcon.values()) {
                if (org.telegram.ui.LauncherIconController.isEnabled(icon)) {
                    bgRes = icon.background;
                    fgRes = icon.foreground;
                    break;
                }
            }
        } catch (Throwable ignore) {
        }
        final String key = bgRes + "|" + fgRes;
        if (key.equals(appIconKey) && appIconColors != null) {
            return appIconColors;
        }
        int bg = 0xFFFF5B3A, logo = 0xFFFFF2EF;
        try {
            final android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(108, 108, android.graphics.Bitmap.Config.ARGB_8888);
            final android.graphics.Canvas c = new android.graphics.Canvas(b);
            final Drawable bgD = context.getResources().getDrawable(bgRes), fgD = context.getResources().getDrawable(fgRes);
            bgD.setBounds(0, 0, 108, 108);
            bgD.draw(c);
            bg = b.getPixel(6, 6) | 0xFF000000;
            b.eraseColor(0);
            fgD.setBounds(0, 0, 108, 108);
            fgD.draw(c);
            final int p = b.getPixel(54, 46);
            if ((p >>> 24) > 200) {
                logo = p | 0xFF000000;
            }
            b.recycle();
        } catch (Throwable ignore) {
        }
        appIconKey = key;
        return appIconColors = new int[]{bg, logo};
    }

    /** A tile behind a settings icon (the soft top light and rim of Telegram's tiles), in the style's colours. */
    public static Drawable tile(int top, int bottom, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        final int[] c = tileColors(top, bottom, resourcesProvider);
        final org.telegram.ui.SettingsActivity.SettingCell.Background bg = new org.telegram.ui.SettingsActivity.SettingCell.Background();
        bg.setColor(c[0], c[1]);
        bg.setDrawBorder(true);
        return bg;
    }

    /** The colour of the line icons: the theme's accent, as its section headers have it. */
    public static int lineColor(org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        return org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteBlueHeader, resourcesProvider);
    }

    /**
     * The colour of a settings row's icon: Telegram's grey icons take the theme's colour with the line style on, so
     * every settings and feature icon is in one colour (red, blue... icons of special rows keep their own).
     */
    public static int iconColor(int colorKey, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        if (accentIcons() && (colorKey == org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteGrayIcon || colorKey == org.telegram.ui.ActionBar.Theme.key_dialogIcon)) {
            return lineColor(resourcesProvider);
        }
        return org.telegram.ui.ActionBar.Theme.getColor(colorKey, resourcesProvider);
    }

    /**
     * The colour of an icon in a popup menu: Telegram's grey takes the theme's colour too (with the line style on),
     * a colour a menu item set for itself (red for "Delete") stays.
     */
    public static int menuIconColor(int color, org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider) {
        if (accentIcons() && color == org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_actionBarDefaultSubmenuItemIcon, resourcesProvider)) {
            return lineColor(resourcesProvider);
        }
        return color;
    }

    /** The line glyph for a Telegram icon (Solar's, or the thin one), tinted; Telegram's own when neither pack has it. */
    public static Drawable lineIcon(Context context, int id, int color) {
        final Resources res = original(context.getResources());
        Drawable d;
        try {
            final SparseIntArray line;
            synchronized (SolegramIcons.class) {
                if (lineMap == null) {
                    lineMap = build(SolegramIconMaps.line());
                }
                line = lineMap;
            }
            // Solar's glyph first (soft and rounded, at the size and line weight of the line icons) unless another
            // pack was chosen; then the line one
            final SparseIntArray solarLine;
            synchronized (SolegramIcons.class) {
                if (solarLineMap == null) {
                    solarLineMap = build(SolegramIconMaps.solarLine());
                }
                solarLine = solarLineMap;
            }
            final int solar = activePack == PACK_SOLAR || activePack == PACK_STANDARD ? solarLine.get(id) : 0;
            // the newer packs draw settings rows with their own glyphs too
            final SparseIntArray packMap = activePack >= PACK_TABLER ? map(activePack) : null;
            final int packOwn = packMap != null ? packMap.get(id) : 0;
            final int own = solar != 0 ? solar : packOwn != 0 ? packOwn : line.get(id);
            d = res.getDrawable(own != 0 ? own : map(id, map(PACK_PHOSPHOR)));
        } catch (Throwable e) {
            d = null;
        }
        if (d == null) {
            return null;
        }
        d = d.mutate();
        d.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
        return d;
    }
    // endregion

    /** A pack's icon for a Telegram drawable id, whatever pack is on now (the picker's previews). */
    public static Drawable preview(Context context, int pack, int id) {
        final Resources res = original(context.getResources());
        final Drawable d = res.getDrawable(map(id, map(pack)));
        return d == null ? null : d.mutate();
    }

    private static int dotsShift = -1, dotsShiftPack = -1;

    /**
     * How far to the left a message's "more" dots go. Telegram's stand upright, a thin column in the middle of the
     * icon; most packs draw them lying, and those end close to the bubble's edge. Measured from the glyph itself,
     * so its right end keeps the distance Telegram's dots have.
     */
    public static int messageDotsShift(Drawable dots) {
        if (active == null || dots == null) {
            return 0;
        }
        if (dotsShiftPack == activePack && dotsShift >= 0) {
            return dotsShift;
        }
        int shift = 0;
        try {
            final int w = dots.getIntrinsicWidth(), h = dots.getIntrinsicHeight();
            if (w > 0 && h > 0) {
                final android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
                final Drawable copy = dots.getConstantState() != null ? dots.getConstantState().newDrawable().mutate() : dots;
                final android.graphics.Rect old = new android.graphics.Rect(copy.getBounds());
                copy.setBounds(0, 0, w, h);
                copy.setAlpha(255);
                copy.draw(new android.graphics.Canvas(bitmap));
                copy.setBounds(old);
                final int[] px = new int[w * h];
                bitmap.getPixels(px, 0, w, 0, 0, w, h);
                bitmap.recycle();
                int right = -1;
                for (int x = w - 1; x >= 0 && right < 0; x--) {
                    for (int y = 0; y < h; y++) {
                        if ((px[y * w + x] >>> 24) > 40) {
                            right = x;
                            break;
                        }
                    }
                }
                if (right >= 0) {
                    // Telegram's column of dots ends about 10dp before the icon's right side
                    final int gap = w - 1 - right;
                    shift = Math.max(0, org.telegram.messenger.AndroidUtilities.dp(10) - gap);
                }
            }
        } catch (Throwable ignore) {
        }
        dotsShift = shift;
        dotsShiftPack = activePack;
        return shift;
    }

    /**
     * The static icon a bottom or attach tab shows instead of its Lottie animation, or 0 with the standard pack
     * (or a tab the pack has no icon for). The selected tab gets the pack's filled glyph.
     */
    public static int tabIcon(String tabName, boolean selected) {
        final int pack = activePack;
        if (pack <= PACK_STANDARD || pack >= PACK_COUNT) {
            return 0;
        }
        final String[] names = SolegramIconMaps.TAB_NAMES;
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(tabName)) {
                synchronized (SolegramIcons.class) {
                    if (tabs[pack] == null) {
                        switch (pack) {
                            case PACK_PHOSPHOR: tabs[pack] = SolegramIconMaps.phosphorTabs(); tabsSelected[pack] = SolegramIconMaps.phosphorTabsSelected(); break;
                            case PACK_HUGEICONS: tabs[pack] = SolegramIconMaps.hugeiconsTabs(); tabsSelected[pack] = SolegramIconMaps.hugeiconsTabsSelected(); break;
                            case PACK_MINGCUTE: tabs[pack] = SolegramIconMaps.mingcuteTabs(); tabsSelected[pack] = SolegramIconMaps.mingcuteTabsSelected(); break;
                            case PACK_MAJESTICONS: tabs[pack] = SolegramIconMaps.majesticonsTabs(); tabsSelected[pack] = SolegramIconMaps.majesticonsTabsSelected(); break;
                            case PACK_TABLER: tabs[pack] = SolegramIconMaps.tablerTabs(); tabsSelected[pack] = SolegramIconMaps.tablerTabsSelected(); break;
                            case PACK_LUCIDE: tabs[pack] = SolegramIconMaps.lucideTabs(); tabsSelected[pack] = SolegramIconMaps.lucideTabsSelected(); break;
                            case PACK_FLUENT: tabs[pack] = SolegramIconMaps.fluentTabs(); tabsSelected[pack] = SolegramIconMaps.fluentTabsSelected(); break;
                            case PACK_REMIX: tabs[pack] = SolegramIconMaps.remixTabs(); tabsSelected[pack] = SolegramIconMaps.remixTabsSelected(); break;
                            case PACK_MATERIAL: tabs[pack] = SolegramIconMaps.materialTabs(); tabsSelected[pack] = SolegramIconMaps.materialTabsSelected(); break;
                            case PACK_BOOTSTRAP: tabs[pack] = SolegramIconMaps.bootstrapTabs(); tabsSelected[pack] = SolegramIconMaps.bootstrapTabsSelected(); break;
                            case PACK_IONICONS: tabs[pack] = SolegramIconMaps.ioniconsTabs(); tabsSelected[pack] = SolegramIconMaps.ioniconsTabsSelected(); break;
                            default: tabs[pack] = SolegramIconMaps.solarTabs(); tabsSelected[pack] = SolegramIconMaps.solarTabsSelected(); break;
                        }
                    }
                }
                // filled when selected, as Telegram's own tab icons are
                final int filled = selected && tabsSelected[pack] != null && i < tabsSelected[pack].length ? tabsSelected[pack][i] : 0;
                return filled != 0 ? filled : tabs[pack][i];
            }
        }
        return 0;
    }

    /**
     * Resources sharing the base's assets and configuration; only drawable loading differs. The deprecated
     * constructor is the public way to make such a copy (it gets its own ResourcesImpl, kept in step by
     * {@link #sync()} and by forwarding {@link #updateConfiguration} to the base).
     */
    @SuppressWarnings("deprecation")
    static final class Res extends Resources {

        final Resources base;
        final AssetManager assets;

        Res(Resources base) {
            super(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration());
            this.base = base;
            this.assets = base.getAssets();
        }

        @Override
        public Drawable getDrawable(int id) throws NotFoundException {
            return super.getDrawable(map(id, active));
        }

        @Override
        public Drawable getDrawable(int id, Theme theme) throws NotFoundException {
            return super.getDrawable(map(id, active), theme);
        }

        @Override
        public Drawable getDrawableForDensity(int id, int density) throws NotFoundException {
            return super.getDrawableForDensity(map(id, active), density);
        }

        @Override
        public Drawable getDrawableForDensity(int id, int density, Theme theme) {
            return super.getDrawableForDensity(map(id, active), density, theme);
        }

        // readers always see the live values of the base
        @Override
        public Configuration getConfiguration() {
            return base != null ? base.getConfiguration() : super.getConfiguration();
        }

        @Override
        public DisplayMetrics getDisplayMetrics() {
            return base != null ? base.getDisplayMetrics() : super.getDisplayMetrics();
        }

        @Override
        public void updateConfiguration(Configuration config, DisplayMetrics metrics) {
            // the locale change of LocaleController and similar go to both (base is null inside super's constructor)
            if (base != null) {
                base.updateConfiguration(config, metrics);
            }
            super.updateConfiguration(config, metrics);
        }

        void sync() {
            try {
                super.updateConfiguration(base.getConfiguration(), base.getDisplayMetrics());
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }

    private SolegramIcons() {
    }
}
