/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a person set up for their OWN profile in Solegram (avatar shape, signatures, name emoji and effect, colours,
 * stats.fm, the music's pattern): kept apart for every account in the app. Each setting lives in Solegram's settings
 * under "&lt;name&gt;_&lt;the account's user id&gt;" (the user id, not the slot: a slot is reused by the next login).
 * <p>
 * Before 3.6.4 each was one value for the whole app, so the look made on one account showed on (and was sent to the
 * cloud for) every other account too. {@link #migrate} gives those values to one account, once.
 */
public final class SolegramOwnProfile {

    // the settings' names (also the plain keys of older versions and of a settings file)
    public static final String AVATAR_SHAPE = "ownAvatarShape";
    public static final String NAME_EMOJI = "nameEmoji";
    public static final String NAME_EFFECT = "nameEffect";
    public static final String STATS_FM = "statsFmUser";
    public static final String MUSIC_EMOJI = "profileMusicEmoji";
    static final String COLORS_SET = "selfColorsSet";
    static final String COLOR_NAME = "selfNameColor", COLOR_NAME_EMOJI = "selfNameEmoji";
    static final String COLOR_PROFILE = "selfProfileColor", COLOR_PROFILE_EMOJI = "selfProfileEmoji";
    static final String CUSTOM_1 = "selfCustom1", CUSTOM_2 = "selfCustom2";
    static final String NAME_CUSTOM_1 = "selfNameCustom1", NAME_CUSTOM_2 = "selfNameCustom2";

    private static final List<String> INTS = Arrays.asList(AVATAR_SHAPE, NAME_EFFECT, COLOR_NAME, COLOR_PROFILE,
        CUSTOM_1, CUSTOM_2, NAME_CUSTOM_1, NAME_CUSTOM_2);
    private static final List<String> LONGS = Arrays.asList(NAME_EMOJI, MUSIC_EMOJI, COLOR_NAME_EMOJI, COLOR_PROFILE_EMOJI);
    private static final List<String> STRINGS = Arrays.asList(STATS_FM, SolegramSignature.KEY_LIST, SolegramSignature.KEY_OWN, SolegramSignature.KEY_FROM);
    private static final List<String> BOOLS = Arrays.asList(COLORS_SET);
    private static final List<String> ALL = new ArrayList<>();

    static {
        ALL.addAll(INTS);
        ALL.addAll(LONGS);
        ALL.addAll(STRINGS);
        ALL.addAll(BOOLS);
    }

    /** One account's own look (the signatures are in {@link SolegramSignature}, which parses them). Never changes. */
    public static final class Own {
        final long userId;
        /** The shape of the own avatar ({@code SolegramStickerShapes} id), -1: the usual one. */
        public final int avatarShape;
        /** The custom emoji next to the name (0: none) and the name's effect (0: none). */
        public final long nameEmoji;
        public final int nameEffect;
        /** Colours chosen in Solegram: the palette ids and their emoji count only with {@link #colorsSet}. */
        public final boolean colorsSet;
        public final int nameColor, profileColor;
        public final long nameColorEmoji, profileEmoji;
        /** Own colours of the profile (top, bottom) and of the name (the name, the second stripe); 0: none. */
        public final int custom1, custom2, nameCustom1, nameCustom2;
        /** The linked stats.fm profile ("" none). */
        public final String statsFm;
        /** The emoji spreading out from the music's cover (0: none). */
        public final long musicEmoji;

        private Own(long userId) {
            this.userId = userId;
            final SharedPreferences p = userId == 0 ? null : SolegramConfig.prefs();
            avatarShape = readInt(p, AVATAR_SHAPE, userId, -1);
            nameEmoji = readLong(p, NAME_EMOJI, userId);
            final int effect = readInt(p, NAME_EFFECT, userId, 0);
            nameEffect = SolegramNameEffect.kindOf(effect) == SolegramNameEffect.RETIRED_FLAME ? 0 : effect;
            boolean set = false;
            try {
                set = p != null && p.getBoolean(key(COLORS_SET, userId), false);
            } catch (ClassCastException ignore) {
            }
            colorsSet = set;
            nameColor = readInt(p, COLOR_NAME, userId, 0);
            nameColorEmoji = readLong(p, COLOR_NAME_EMOJI, userId);
            profileColor = readInt(p, COLOR_PROFILE, userId, -1);
            profileEmoji = readLong(p, COLOR_PROFILE_EMOJI, userId);
            custom1 = readInt(p, CUSTOM_1, userId, 0);
            custom2 = readInt(p, CUSTOM_2, userId, 0);
            nameCustom1 = readInt(p, NAME_CUSTOM_1, userId, 0);
            nameCustom2 = readInt(p, NAME_CUSTOM_2, userId, 0);
            String fm = "";
            try {
                fm = p == null ? "" : p.getString(key(STATS_FM, userId), "");
            } catch (ClassCastException ignore) {
            }
            statsFm = fm == null ? "" : fm;
            musicEmoji = readLong(p, MUSIC_EMOJI, userId);
        }

        /** The colour id the own name is drawn with when own colours are chosen, else -1. */
        public int nameCustomId() {
            return nameCustom1 != 0 ? SolegramCustomColors.nameId(nameCustom1, nameCustom2 != 0 ? nameCustom2 : nameCustom1) : -1;
        }
    }

    private static final Own NOBODY = new Own(0);
    /** The accounts read so far; replaced whole (names and avatars ask on every draw, without a lock). */
    private static volatile Own[] read = new Own[0];

    private SolegramOwnProfile() {
    }

    /** The key a setting is kept under for an account. */
    static String key(String name, long userId) {
        return name + "_" + userId;
    }

    private static int readInt(SharedPreferences p, String name, long userId, int def) {
        if (p == null) {
            return def;
        }
        try {
            return p.getInt(key(name, userId), def);
        } catch (ClassCastException notInt) {
            return def;
        }
    }

    private static long readLong(SharedPreferences p, String name, long userId) {
        if (p == null) {
            return 0;
        }
        try {
            return p.getLong(key(name, userId), 0);
        } catch (ClassCastException notLong) {
            return 0;
        }
    }

    /** The look of the account in this slot. Any thread. */
    public static Own ofAccount(int account) {
        return ofUser(UserConfig.getInstance(account).getClientUserId());
    }

    /** The look of an own account by its USER ID (never pass a slot number here). Any thread. */
    public static Own ofUser(long userId) {
        if (userId == 0) {
            return NOBODY;
        }
        for (Own o : read) {
            if (o.userId == userId) {
                return o;
            }
        }
        synchronized (SolegramOwnProfile.class) {
            final Own[] now = read;
            for (Own o : now) {
                if (o.userId == userId) {
                    return o;
                }
            }
            // read and published under the lock changes are made under: a stale one can't come back after a change
            final Own o = new Own(userId);
            final Own[] next = now.length >= UserConfig.MAX_ACCOUNT_COUNT * 2 ? new Own[1] : Arrays.copyOf(now, now.length + 1);
            next[next.length - 1] = o;
            read = next;
            return o;
        }
    }

    /** The settings were reloaded or changed: every account's look is read again. */
    static synchronized void forget() {
        read = new Own[0];
    }

    /** An editor wrapper: the changes of one account's look, saved together. */
    public static final class Edit {
        private final long userId;
        private final SharedPreferences.Editor e = SolegramConfig.prefs().edit();

        private Edit(long userId) {
            this.userId = userId;
        }

        public Edit putInt(String name, int value) {
            e.putInt(key(name, userId), value);
            return this;
        }

        public Edit putLong(String name, long value) {
            e.putLong(key(name, userId), value);
            return this;
        }

        public Edit putBoolean(String name, boolean value) {
            e.putBoolean(key(name, userId), value);
            return this;
        }

        public Edit putString(String name, String value) {
            e.putString(key(name, userId), value);
            return this;
        }

        public Edit remove(String name) {
            e.remove(key(name, userId));
            return this;
        }

        public void apply() {
            if (userId == 0) {
                return; // nobody is logged in there
            }
            synchronized (SolegramOwnProfile.class) {
                e.apply();
                read = new Own[0];
            }
            SolegramConfig.version++; // screens built with the old look are laid out again
        }
    }

    public static Edit edit(int account) {
        return new Edit(UserConfig.getInstance(account).getClientUserId());
    }

    // region A settings file (export / import)

    /** Whether a settings key belongs to an own profile (a plain name, or one account's "name_id"). */
    static boolean isOwnKey(String key) {
        if (key == null) {
            return false;
        }
        if (ALL.contains(key)) {
            return true;
        }
        final int at = key.lastIndexOf('_');
        return at > 0 && at < key.length() - 1 && TextUtils.isDigitsOnly(key.substring(at + 1)) && ALL.contains(key.substring(0, at));
    }

    /** The look of the account open now, under the plain names (no user ids in the file; older versions read it too). */
    static void exportTo(JSONObject values) throws org.json.JSONException {
        final long self = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId();
        if (self == 0) {
            return;
        }
        final java.util.Map<String, ?> all = SolegramConfig.prefs().getAll();
        for (String name : ALL) {
            final Object v = all.get(key(name, self));
            if (v != null) {
                values.put(name, v);
            }
        }
    }

    /** A value of a settings file: it goes to the account open now. False: not taken. */
    static boolean importValue(SharedPreferences.Editor e, String name, Object value) {
        final long self = UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId();
        return self != 0 && ALL.contains(name) && put(e, key(name, self), name, value);
    }

    private static boolean put(SharedPreferences.Editor e, String key, String name, Object v) {
        if (INTS.contains(name) && v instanceof Number) {
            e.putInt(key, ((Number) v).intValue());
        } else if (LONGS.contains(name) && v instanceof Number) {
            e.putLong(key, ((Number) v).longValue());
        } else if (STRINGS.contains(name) && v instanceof String) {
            e.putString(key, (String) v);
        } else if (BOOLS.contains(name) && v instanceof Boolean) {
            e.putBoolean(key, (Boolean) v);
        } else {
            return false;
        }
        return true;
    }
    // endregion

    // region One look for the whole app → one per account (once)

    static final String MIGRATED = "ownPerAccount";
    /** In the cloud's settings: the account whose look was sent for this one too ("copyOf_&lt;id&gt;" = that user id). */
    static final String COPY_OF = "copyOf_";
    /** …and what was sent for that account then, per field ("copy_&lt;field&gt;_&lt;id&gt;"). */
    static final String COPY = "copy_";

    /**
     * The look older versions kept for the whole app goes to ONE account; the others start empty. Called before the
     * settings are read (the accounts are not loaded yet: their ids are read from their own files).
     * <p>
     * Which account: the one with a Solegram banner card (a card is published from one account, on purpose), then one
     * whose look the cloud took; the account open now when that doesn't tell (older versions sent the look for every
     * account).
     */
    static void migrate() {
        final SharedPreferences p = SolegramConfig.prefs();
        if (p.getBoolean(MIGRATED, false)) {
            return;
        }
        try {
            boolean any = false;
            for (String name : ALL) {
                any |= p.contains(name);
            }
            if (!any) {
                p.edit().putBoolean(MIGRATED, true).apply();
                return;
            }
            final Context ctx = ApplicationLoader.applicationContext;
            final ArrayList<Long> ids = new ArrayList<>();
            final int selectedSlot = ctx.getSharedPreferences("userconfing", Context.MODE_PRIVATE).getInt("selectedAccount", 0);
            long selected = 0;
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                final long id = savedUserId(ctx, a);
                if (id != 0 && !ids.contains(id)) {
                    ids.add(id);
                    if (a == selectedSlot) {
                        selected = id;
                    }
                }
            }
            if (ids.isEmpty()) {
                return; // nobody is logged in: the next start with an account
            }
            final SharedPreferences cloud = ctx.getSharedPreferences(SolegramCloud.PREFS, Context.MODE_PRIVATE);
            long owner = 0;
            int best = -1;
            for (long id : ids) {
                int score = 0;
                if (!TextUtils.isEmpty(cloud.getString("card_" + id, ""))) {
                    score += 2;
                }
                if (cloud.getLong("okAt_" + id, 0) != 0) {
                    score++;
                }
                if (score > best || score == best && id == selected) {
                    best = score;
                    owner = id;
                }
            }
            // first what was sent for the others (see SolegramCloud.settleCopies), then the look itself: a start cut short
            // in between does both again
            noteCopies(cloud, owner, ids);
            boolean has = false; // the account already has a look of its own (set up after a start without accounts)
            for (String name : ALL) {
                has |= p.contains(key(name, owner));
            }
            final java.util.Map<String, ?> all = p.getAll();
            final SharedPreferences.Editor e = p.edit();
            for (String name : ALL) {
                final Object v = all.get(name);
                if (v != null && !has) {
                    put(e, key(name, owner), name, v);
                }
                e.remove(name);
            }
            e.putBoolean(MIGRATED, true).commit();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    /**
     * Older versions sent the one look for every account. For the accounts that did not get it: what this phone sent is
     * forgotten (a plain "my value is empty now" push could wipe what the person set up for that account on another
     * phone), and noted so the cloud's copy is taken out only where it still is that very copy.
     */
    private static void noteCopies(SharedPreferences cloud, long owner, ArrayList<Long> ids) {
        final SharedPreferences.Editor e = cloud.edit();
        for (long id : ids) {
            if (id == owner) {
                continue;
            }
            boolean sent = cloud.contains("sent_" + id);
            for (String f : new String[]{"look", "name", "style"}) {
                final String k = "sent_" + f + "_" + id;
                sent |= !TextUtils.isEmpty(cloud.getString(k, null));
                final String copy = cloud.getString("sent_" + f + "_" + owner, null);
                if (!TextUtils.isEmpty(copy) && !"\u0000".equals(copy)) {
                    e.putString(COPY + f + "_" + id, copy);
                }
                e.remove(k).remove("sentPrev_" + f + "_" + id);
            }
            e.remove("sent_" + id); // (a still older version's single mark: it made every field go, empty ones too)
            if (sent || !TextUtils.isEmpty(cloud.getString("card_" + id, ""))) {
                e.putLong(COPY_OF + id, owner);
            }
        }
        e.commit();
    }

    /** The user id saved in an account slot's own settings file (0: nobody). */
    private static long savedUserId(Context ctx, int slot) {
        try {
            final String s = ctx.getSharedPreferences(slot == 0 ? "userconfing" : "userconfig" + slot, Context.MODE_PRIVATE).getString("user", null);
            if (TextUtils.isEmpty(s)) {
                return 0;
            }
            final SerializedData data = new SerializedData(Base64.decode(s, Base64.DEFAULT));
            final TLRPC.User u = TLRPC.User.TLdeserialize(data, data.readInt32(false), false);
            data.cleanup();
            return u == null ? 0 : u.id;
        } catch (Throwable t) {
            FileLog.e(t);
            return 0;
        }
    }
    // endregion
}
