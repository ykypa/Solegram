/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;

/**
 * Solegram's own server (solegram/server: a Cloudflare Worker): what Solegram users share with each other — the
 * profile look and the name's emoji/effect (the same strings the bio marks carry) and the badges list — without
 * invisible marks in bios and the official channel's description.
 * <p>
 * Reading needs nothing. Writing needs a token, got with Telegram's own login: the server is the domain of
 * @Solegram_bot, so Telegram signs this account's id with the bot's key (messages.requestUrlAuth / acceptUrlAuth),
 * and the server checks that signature. Nobody can write someone else's profile; only the admins can change badges.
 * The old marks stay a fallback: a user the server knows nothing about is read from their bio as before.
 */
public final class SolegramCloud {

    public static final String BASE = "https://solegram-api.sblauncherrblx.workers.dev";
    private static final String LOGIN_URL = BASE + "/login";

    static final String PREFS = "solegram_cloud";
    private static final long FRESH_MS = 60 * 60 * 1000L;           // a user's shared look is asked again after 1 h
    // fewer requests: the server's free plan has a daily limit, and when it ran out every request failed until the next
    // day — logins and saves of everyone included
    private static final long EMPTY_FRESH_MS = 3 * 60 * 60 * 1000L; // "has nothing" is asked again after 3 h
    private static final long OPEN_FRESH_MS = 2 * 60 * 1000L;        // an opened profile is asked again after 2 min
    private static final long RETRY_MS = 90 * 1000L;                // after a failed login (others wait that long)
    private static final long FETCH_RETRY_MS = 2 * 60 * 1000L;      // after a failed profiles request
    /** Solegram's own thread for these requests (they may wait up to ~25 s; Telegram's shared queue must not). */
    private static final org.telegram.messenger.DispatchQueue queue = new org.telegram.messenger.DispatchQueue("solegramCloud");
    private static final int BATCH = 25; // (small answers: some networks cut long Cloudflare replies)
    private static final int KEEP = 3000;

    private SolegramCloud() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // region Others' looks

    /** What the server holds for a user: look (U+2064 mark), name (U+2063 mark); none = the server has nothing. */
    private static final class Entry {
        String look = "", name = "", card = "", style = "";
        boolean has;
        long fetched;
    }

    private static HashMap<Long, Entry> cache;
    private static final HashSet<Long> pending = new HashSet<>();
    private static final HashMap<Long, Integer> pendingAccount = new HashMap<>();
    private static boolean flushScheduled, flushing;
    private static long failedAt;
    private static boolean saveScheduled;

    private static synchronized HashMap<Long, Entry> cache() {
        if (cache == null) {
            cache = new HashMap<>();
            try {
                final String raw = prefs().getString("profiles", "");
                if (!TextUtils.isEmpty(raw)) {
                    final JSONObject o = new JSONObject(raw);
                    for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                        final String k = it.next();
                        final JSONObject v = o.optJSONObject(k);
                        if (v == null) {
                            continue;
                        }
                        final Entry e = new Entry();
                        e.look = v.optString("l", "");
                        e.name = v.optString("n", "");
                        e.card = v.optString("c", "");
                        e.style = v.optString("s", "");
                        e.has = v.optBoolean("h", false);
                        e.fetched = v.optLong("f", 0);
                        cache.put(Long.parseLong(k), e);
                    }
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
        }
        return cache;
    }

    /** Loads the cached profiles off the UI thread before the first list asks for them. */
    public static void warm() {
        cache();
        // the first Keystore decrypt of each account's token happens here, not on the UI thread at the first push
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            try {
                final UserConfig uc = UserConfig.getInstance(a);
                if (uc.isClientActivated() && hasToken(uc.getClientUserId())) {
                    token(uc.getClientUserId());
                }
            } catch (Throwable ignore) {
            }
        }
    }

    private static void scheduleSave() {
        if (saveScheduled) {
            return;
        }
        saveScheduled = true;
        queue.postRunnable(() -> {
            // the entries are copied under the lock (rows ask want()/marksOr() under it on the UI thread); the JSON is
            // built outside it
            final long[] ids;
            final Entry[] copies;
            synchronized (SolegramCloud.class) {
                saveScheduled = false;
                // the newest ones are kept when there are too many
                final ArrayList<Map.Entry<Long, Entry>> all = new ArrayList<>(cache().entrySet());
                if (all.size() > KEEP) {
                    all.sort((a, b) -> Long.compare(b.getValue().fetched, a.getValue().fetched));
                    for (int i = all.size() - 1; i >= KEEP; i--) {
                        cache().remove(all.get(i).getKey());
                    }
                }
                ids = new long[cache().size()];
                copies = new Entry[ids.length];
                int i = 0;
                for (Map.Entry<Long, Entry> me : cache().entrySet()) {
                    final Entry e = me.getValue(), c = new Entry();
                    c.has = e.has;
                    c.look = e.look;
                    c.name = e.name;
                    c.card = e.card;
                    c.style = e.style;
                    c.fetched = e.fetched;
                    ids[i] = me.getKey();
                    copies[i++] = c;
                }
            }
            final JSONObject o = new JSONObject();
            try {
                for (int i = 0; i < ids.length; i++) {
                    final Entry e = copies[i];
                    final JSONObject v = new JSONObject();
                    if (e.has) {
                        v.put("h", true);
                        v.put("l", e.look);
                        v.put("n", e.name);
                        if (e.card != null && !e.card.isEmpty()) {
                            v.put("c", e.card);
                        }
                        if (e.style != null && !e.style.isEmpty()) {
                            v.put("s", e.style);
                        }
                    }
                    v.put("f", e.fetched);
                    o.put(String.valueOf(ids[i]), v);
                }
            } catch (Throwable t) {
                FileLog.e(t);
                return;
            }
            prefs().edit().putString("profiles", o.toString()).apply();
        }, 2000);
    }

    /**
     * The marks to read for a user: what the server holds when it holds something, else the bio (old versions, or
     * people the server has not answered about yet).
     */
    public static String marksOr(long userId, @Nullable String bio) {
        final Entry e;
        synchronized (SolegramCloud.class) {
            e = cache().get(userId);
        }
        if (e != null && e.has) {
            return e.look + e.name;
        }
        return bio;
    }

    /**
     * The profile card the server holds for a user: "<banner post id>;<card config>" (post id 0 = no banner post), ""
     * when the server knows the user has none, null when the server has not answered about them (read the channel).
     */
    @Nullable
    public static String cardOf(long userId) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && UserConfig.getInstance(a).getClientUserId() == userId) {
                return prefs().getString("card_" + userId, ""); // the own card: what this phone last saved
            }
        }
        synchronized (SolegramCloud.class) {
            final Entry e = cache().get(userId);
            if (e == null || e.fetched == 0) {
                return null;
            }
            return e.has ? e.card : "";
        }
    }

    /**
     * The name colour / reply emoji / own colours someone keeps in the cloud (a Card config "v1|…" with only the style
     * fields), or null. For the own account: what this phone would send.
     */
    @Nullable
    public static String styleOf(long userId) {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && UserConfig.getInstance(a).getClientUserId() == userId) {
                return null; // the own colours come from the local settings
            }
        }
        synchronized (SolegramCloud.class) {
            final Entry e = cache().get(userId);
            return e != null && e.has && !e.style.isEmpty() ? e.style : null;
        }
    }

    /** Someone is shown: their shared look is asked of the server (in batches) unless it was asked lately. */
    public static void want(int account, long userId) {
        want(account, userId, false);
    }

    /**
     * {@code opened}: the user's profile (or chat) was just opened — what the server holds is asked again unless it was
     * asked in the last 30 s, so a fresh change shows at once instead of after the list's cache runs out.
     */
    public static void want(int account, long userId, boolean opened) {
        if (userId <= 0) {
            return;
        }
        final long now = System.currentTimeMillis();
        synchronized (SolegramCloud.class) {
            final Entry e = cache().get(userId);
            final long fresh = opened ? OPEN_FRESH_MS : e != null && e.has ? FRESH_MS : EMPTY_FRESH_MS;
            if (e != null && e.fetched <= now && now - e.fetched < fresh || pending.contains(userId)) { // (a clock set back: stale)
                return;
            }
            if (failedAt != 0 && now - failedAt < FETCH_RETRY_MS) {
                return;
            }
            pending.add(userId);
            pendingAccount.put(userId, account);
            if (flushScheduled) {
                return;
            }
            flushScheduled = true;
        }
        AndroidUtilities.runOnUIThread(SolegramCloud::flush, 1200);
    }

    private static void flush() {
        final ArrayList<Long> ids = new ArrayList<>();
        final HashMap<Long, Integer> accounts = new HashMap<>();
        synchronized (SolegramCloud.class) {
            flushScheduled = false;
            if (flushing) {
                flushScheduled = true;
                AndroidUtilities.runOnUIThread(SolegramCloud::flush, 600);
                return;
            }
            for (Iterator<Long> it = pending.iterator(); it.hasNext() && ids.size() < BATCH; ) {
                final long id = it.next();
                it.remove();
                ids.add(id);
                final Integer a = pendingAccount.remove(id);
                accounts.put(id, a == null ? UserConfig.selectedAccount : a);
            }
            if (ids.isEmpty()) {
                return;
            }
            flushing = true;
        }
        queue.postRunnable(() -> {
            final StringBuilder q = new StringBuilder();
            for (long id : ids) {
                if (q.length() > 0) {
                    q.append(',');
                }
                q.append(id);
            }
            final String body = http("GET", BASE + "/v1/profiles?ids=" + q, null, null);
            final ArrayList<Long> changed = new ArrayList<>();
            final ArrayList<Long> cardChanged = new ArrayList<>();
            final long now = System.currentTimeMillis();
            synchronized (SolegramCloud.class) {
                flushing = false;
                if (body == null) {
                    failedAt = now;
                } else {
                    failedAt = 0;
                    try {
                        final JSONObject profiles = new JSONObject(body).optJSONObject("profiles");
                        for (long id : ids) {
                            final JSONObject p = profiles == null ? null : profiles.optJSONObject(String.valueOf(id));
                            Entry e = cache().get(id);
                            final boolean was = e != null && e.has;
                            final String wasLook = e == null ? "" : e.look, wasName = e == null ? "" : e.name, wasCard = e == null ? "" : e.card, wasStyle = e == null ? "" : e.style;
                            if (e == null) {
                                e = new Entry();
                                cache().put(id, e);
                            }
                            e.fetched = now;
                            e.has = p != null;
                            e.look = p == null ? "" : safeMark(p.optString("look", ""));
                            e.name = p == null ? "" : safeMark(p.optString("name", ""));
                            final String card = p == null ? "" : p.optString("card", "");
                            e.card = card.length() <= 4096 ? card : "";
                            final String style = p == null ? "" : p.optString("style", "");
                            e.style = style.length() <= 4096 ? style : "";
                            if (was != e.has || !wasLook.equals(e.look) || !wasName.equals(e.name) || !wasStyle.equals(e.style)) {
                                changed.add(id);
                            }
                            if (!wasCard.equals(e.card)) {
                                cardChanged.add(id);
                            }
                        }
                    } catch (Throwable t) {
                        FileLog.e(t);
                    }
                    scheduleSave();
                }
                if (!pending.isEmpty() && !flushScheduled) {
                    flushScheduled = true;
                    AndroidUtilities.runOnUIThread(SolegramCloud::flush, 1200);
                }
            }
            if (!changed.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    final HashSet<Integer> redraw = new HashSet<>();
                    for (long id : changed) {
                        final Integer a = accounts.get(id);
                        final int acc = a == null ? UserConfig.selectedAccount : a;
                        SolegramNameEmojiShare.onCloud(acc, id);
                        redraw.add(acc);
                    }
                    // the name colour / reply emoji ("style") may have changed too: names and profiles drawn again, once
                    for (int acc : redraw) {
                        org.telegram.messenger.NotificationCenter.getInstance(acc).postNotificationName(org.telegram.messenger.NotificationCenter.updateInterfaces,
                            org.telegram.messenger.MessagesController.UPDATE_MASK_NAME | org.telegram.messenger.MessagesController.UPDATE_MASK_EMOJI_STATUS);
                    }
                });
            }
            if (!cardChanged.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    for (long id : cardChanged) {
                        final Integer a = accounts.get(id);
                        SolegramProfileCard.onCloudCard(a == null ? UserConfig.selectedAccount : a, id);
                    }
                });
            }
        });
    }

    /** Only the mark alphabets get through (an invisible separator and variation selectors), nothing to show. */
    private static String safeMark(String s) {
        if (s == null || s.length() > 512) {
            return "";
        }
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (c != '⁣' && c != '⁤' && (c < 0xFE00 || c > 0xFE0F)) {
                return "";
            }
        }
        return s;
    }
    // endregion

    // region The own look

    private static final boolean[] pushScheduled = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    /** The own look / name marks changed (or the app started): the server gets them a moment later. */
    public static void pushOwn(int account) {
        if (account < 0 || account >= pushScheduled.length || pushScheduled[account]) {
            return;
        }
        pushScheduled[account] = true;
        AndroidUtilities.runOnUIThread(() -> {
            pushScheduled[account] = false;
            pushNow(account, err -> afterAutoPush(account, err));
        }, 1500);
    }

    // a push that failed for a passing reason (login, network, server busy) is tried again by itself: 2, 10, 30, 60 min
    private static final long[] AUTO_RETRY_MS = {2 * 60_000L, 10 * 60_000L, 30 * 60_000L, 60 * 60_000L};
    private static final Runnable[] autoRetry = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];
    private static final int[] autoRetryStep = new int[UserConfig.MAX_ACCOUNT_COUNT];

    private static void afterAutoPush(int account, @Nullable String err) {
        if (autoRetry[account] != null) {
            AndroidUtilities.cancelRunOnUIThread(autoRetry[account]);
            autoRetry[account] = null;
        }
        if (err == null) {
            // all good: while the app keeps running, what the server holds is looked at again in 6 h
            autoRetryStep[account] = 0;
            final Runnable later = new Runnable() {
                @Override
                public void run() {
                    if (autoRetry[account] == this) {
                        autoRetry[account] = null;
                    }
                    pushNow(account, e -> afterAutoPush(account, e));
                }
            };
            autoRetry[account] = later;
            AndroidUtilities.runOnUIThread(later, CHECK_EVERY_MS + 60_000L);
            return;
        }
        if ("NO_ACCOUNT".equals(err) || err.startsWith("HTTP_4") && !"HTTP_429".equals(err) && !"HTTP_403".equals(err) && !"HTTP_408".equals(err)) {
            autoRetryStep[account] = 0;
            return;
        }
        final long delay = AUTO_RETRY_MS[Math.min(autoRetryStep[account], AUTO_RETRY_MS.length - 1)];
        autoRetryStep[account]++;
        final Runnable r = new Runnable() {
            @Override
            public void run() {
                if (autoRetry[account] == this) {
                    autoRetry[account] = null;
                }
                pushNow(account, e -> afterAutoPush(account, e));
            }
        };
        autoRetry[account] = r;
        AndroidUtilities.runOnUIThread(r, delay);
    }

    /**
     * «Synchronise now» (settings): the login is tried again at once and everything this phone holds is sent again
     * (the server merges, so nothing another phone saved is lost). {@code done} (UI thread) gets null or an error.
     */
    public static void syncNow(int account, Utilities.Callback<String> done) {
        if (!UserConfig.getInstance(account).isClientActivated()) {
            done.run("NO_ACCOUNT");
            return;
        }
        final long self = UserConfig.getInstance(account).getClientUserId();
        loginFailedAt[account] = 0;
        botFallback[account] = true; // the person tapped: a refused site login may go through the bot
        // "\u0000" = send the current value again. Only for what this phone holds: an empty value would DELETE that field
        // on the server, wiping what another phone (or this one before a reinstall) shared; a field switched off here is
        // still sent, because it differs from what this phone sent last.
        final SharedPreferences.Editor resend = prefs().edit().remove("sent_" + self);
        final String[] mine = ownValues(self);
        for (int i = 0; i < FIELDS.length; i++) {
            if (!mine[i].isEmpty()) {
                resend.putString("sent_" + FIELDS[i] + "_" + self, "\u0000");
            }
        }
        resend.apply();
        pushNow(account, err -> {
            botFallback[account] = false; // only for this tap
            afterAutoPush(account, err);
            done.run(err);
        });
    }

    /** What the last attempt to share the own look did, for the settings row. */
    public static final class Status {
        /** When the server last took the own look (0: never on this phone). */
        public long okAt;
        /** The last error (null: none since the last success). */
        @Nullable
        public String error;
        /** Why the last login failed (Telegram's answer), or null. */
        @Nullable
        public String loginWhy;
        /** Nothing chosen in Solegram to share (the last attempt had nothing to send). */
        public boolean nothing;
        public boolean loggedIn;
    }

    public static Status status(int account) {
        final Status st = new Status();
        final long self = UserConfig.getInstance(account).getClientUserId();
        final SharedPreferences p = prefs();
        st.okAt = p.getLong("okAt_" + self, 0);
        st.error = p.getString("err_" + self, null);
        st.loginWhy = p.getString("loginWhy_" + self, null);
        st.nothing = p.getBoolean("nothing_" + self, false);
        st.loggedIn = hasToken(self);
        return st;
    }

    private static void noteResult(long self, @Nullable String error, boolean nothing) {
        final SharedPreferences.Editor e = prefs().edit();
        e.putBoolean("nothing_" + self, nothing);
        if (error == null) {
            if (!nothing) {
                e.putLong("okAt_" + self, System.currentTimeMillis());
            }
            e.remove("err_" + self);
        } else {
            e.putString("err_" + self, error);
        }
        e.apply();
    }

    /**
     * Sends what changed of the own look, name mark, style and card to the server now (the server MERGES: fields not
     * sent keep their value, so a second phone or a fresh install never wipes what another one saved). A field this
     * phone never sent goes only when it holds something; the card only after this phone set or removed one.
     * {@code done} (UI thread) gets null or an error. A busy login or a too-early write is retried a few times.
     */
    public static void pushNow(int account, @Nullable Utilities.Callback<String> done) {
        pushNow(account, done, 0);
    }

    private static final String[] FIELDS = {"look", "name", "style", "card"};

    /** What this phone shares now for the account {@code self} (its own look, not the open account's), in the order of {@link #FIELDS}. */
    private static String[] ownValues(long self) {
        return new String[]{
            SolegramNameEmojiShare.ownProfileMark(self),
            SolegramNameEmojiShare.enabled() ? SolegramNameEmojiShare.ownMark(self) : "",
            SolegramProfileCard.ownStyle(self),
            prefs().getString("card_" + self, "")
        };
    }

    /** When the server copy was last read back per account (0: not in this run). */
    private static final long[] checkedServerAt = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long CHECK_EVERY_MS = 6 * 60 * 60 * 1000L;
    private static final long DIFF_FIX_EVERY_MS = 24 * 60 * 60 * 1000L;

    /**
     * Once per start and account (after a successful push): what the server holds for the own account is read back, and
     * every field this phone holds that the server lacks is sent again (a different value may be another phone's newer one). Repairs a look another phone
     * or an older version wiped, which «sent last» alone never notices (this phone thinks it is up to date).
     */
    private static void checkServerCopy(int account) {
        final long nowMs = System.currentTimeMillis();
        if (checkedServerAt[account] != 0 && nowMs - checkedServerAt[account] < CHECK_EVERY_MS || !UserConfig.getInstance(account).isClientActivated()) {
            return;
        }
        checkedServerAt[account] = nowMs;
        final long self = UserConfig.getInstance(account).getClientUserId();
        queue.postRunnable(() -> {
            final String body = http("GET", BASE + "/v1/profiles?ids=" + self, null, null);
            if (body == null) {
                AndroidUtilities.runOnUIThread(() -> checkedServerAt[account] = 0); // try again with the next push
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    final JSONObject profiles = new JSONObject(body).optJSONObject("profiles");
                    final JSONObject held = profiles == null ? null : profiles.optJSONObject(String.valueOf(self));
                    final String[] mine = ownValues(self);
                    final SharedPreferences.Editor e = prefs().edit();
                    boolean resend = false;
                    for (int i = 0; i < FIELDS.length; i++) {
                        if (mine[i].isEmpty()) {
                            continue; // nothing of this phone's own: whatever another phone shared stays
                        }
                        final String there = held == null ? "" : held.optString(FIELDS[i], "");
                        if (there.isEmpty()) {
                            // the server LACKS it: sent again
                            e.putString("sent_" + FIELDS[i] + "_" + self, "\u0000");
                            resend = true;
                        } else if (!there.equals(mine[i]) && there.equals(prefs().getString("sentPrev_" + FIELDS[i] + "_" + self, null))) {
                            // it still holds what THIS phone sent before the last save (that save didn't take): sent
                            // again, at most once a day. A value this phone never sent is another phone's: left alone.
                            final String key = "diffFixAt_" + FIELDS[i] + "_" + self;
                            if (System.currentTimeMillis() - prefs().getLong(key, 0) > DIFF_FIX_EVERY_MS) {
                                e.putLong(key, System.currentTimeMillis());
                                e.putString("sent_" + FIELDS[i] + "_" + self, "\u0000");
                                resend = true;
                            }
                        }
                    }
                    if (resend) {
                        e.apply();
                        pushNow(account, err -> afterAutoPush(account, err));
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                }
            });
        });
    }

    /**
     * Before 3.6.4 the whole app had ONE look and it was sent for every account. An account that did not get that look
     * (SolegramOwnProfile.migrate) may still show its copy on the server: what the server holds is read, and only a field
     * that still is exactly the other account's look is marked as «sent by this phone», so the normal push replaces it
     * with this account's own value (or removes it when there is none). Anything else there was set up for this account
     * (another phone): left alone. UI thread; {@code then} runs whatever the answer (unreachable: tried with the next push —
     * until then nothing is removed, an empty field is never sent without that mark).
     */
    private static void settleCopies(int account, long self, Runnable then) {
        final long owner = prefs().getLong(SolegramOwnProfile.COPY_OF + self, 0);
        queue.postRunnable(() -> {
            final String body = http("GET", BASE + "/v1/profiles?ids=" + self, null, null);
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    if (body != null && prefs().contains(SolegramOwnProfile.COPY_OF + self)) {
                        final JSONObject profiles = new JSONObject(body).optJSONObject("profiles");
                        final JSONObject held = profiles == null ? null : profiles.optJSONObject(String.valueOf(self));
                        final String[] theirs = ownValues(owner);
                        final SharedPreferences.Editor e = prefs().edit().remove(SolegramOwnProfile.COPY_OF + self);
                        for (int i = 0; i < 3; i++) {
                            final String there = held == null ? "" : held.optString(FIELDS[i], "");
                            final String copy = prefs().getString(SolegramOwnProfile.COPY + FIELDS[i] + "_" + self, "");
                            final String sent = "sent_" + FIELDS[i] + "_" + self;
                            if (!there.isEmpty() && (there.equals(copy) || there.equals(theirs[i])) && !prefs().contains(sent)) {
                                e.putString(sent, there);
                            }
                            e.remove(SolegramOwnProfile.COPY + FIELDS[i] + "_" + self);
                        }
                        // the banner card stays (it was published from this account), only the other account's colours on it go
                        final String card = prefs().getString("card_" + self, "");
                        if (!card.isEmpty() && (held == null || card.equals(held.optString("card", "")))) {
                            final String clean = SolegramProfileCard.withoutCopiedStyle(card, self, owner);
                            if (clean != null) {
                                e.putString("card_" + self, clean);
                                SolegramProfileCard.forget(self);
                            }
                        }
                        e.apply();
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                }
                then.run();
            });
        });
    }

    private static void pushNow(int account, @Nullable Utilities.Callback<String> done, int attempt) {
        if (!UserConfig.getInstance(account).isClientActivated()) {
            if (done != null) {
                done.run("NO_ACCOUNT");
            }
            return;
        }
        final long self = UserConfig.getInstance(account).getClientUserId();
        final SharedPreferences p = prefs();
        if (attempt == 0 && p.contains(SolegramOwnProfile.COPY_OF + self)) {
            settleCopies(account, self, () -> pushNow(account, done, 1));
            return;
        }
        final String[] keys = FIELDS;
        final String[] values = ownValues(self);
        final JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < keys.length; i++) {
                String last = p.getString("sent_" + keys[i] + "_" + self, null);
                if (last == null && p.contains("sent_" + self)) {
                    last = "\u0000"; // an older version sent a look before: the current value goes, even when empty
                }
                final boolean known = i != 3 || p.getBoolean("cardSet_" + self, false) || p.contains("card_" + self);
                if (!known) {
                    continue; // this phone never set or removed a card: the server keeps whatever another one saved
                }
                if (values[i].length() > 4000) {
                    continue; // the server would refuse the whole save for one oversized field
                }
                if (last == null ? !values[i].isEmpty() : !last.equals(values[i])) {
                    o.put(keys[i], values[i]);
                }
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        if (o.length() == 0) {
            // nothing new to send: "nothing" only when this phone has nothing of its own to share at all
            boolean any = false;
            for (int i = 0; i < 3; i++) {
                any |= !values[i].isEmpty();
            }
            any |= !values[3].isEmpty();
            noteResult(self, null, !any); // (an old error goes either way)
            if (any) {
                checkServerCopy(account); // (reading needs no login: what the server holds is checked even without one)
            }
            if (done != null) {
                done.run(null);
            }
            return;
        }
        withToken(account, token -> {
            if (token == null) {
                if (loggingIn[account] && attempt < 40) { // (a login through the bot can take ~1.5 min)
                    // another push is logging in right now: try again when it is done
                    AndroidUtilities.runOnUIThread(() -> pushNow(account, done, attempt + 1), 3000);
                } else {
                    noteResult(self, "LOGIN_FAILED", false);
                    if (done != null) {
                        done.run("LOGIN_FAILED");
                    }
                }
                return;
            }
            queue.postRunnable(() -> {
                String error = null;
                boolean again = false;
                try {
                    final int[] status = new int[1];
                    final String answer = http("PUT", BASE + "/v1/profile", o.toString(), token, status);
                    if (status[0] == 401) {
                        forgetToken(self);
                        error = "LOGIN_EXPIRED";
                        again = attempt < 2;
                    } else if (status[0] == 429) {
                        error = "TOO_OFTEN";
                        again = attempt < 4;
                    } else if (answer != null) {
                        final SharedPreferences.Editor e = p.edit();
                        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                            final String k = it.next();
                            final String before = p.getString("sent_" + k + "_" + self, null);
                            if (before != null && !"\u0000".equals(before) && !before.equals(o.optString(k, ""))) {
                                e.putString("sentPrev_" + k + "_" + self, before);
                            }
                            e.putString("sent_" + k + "_" + self, o.optString(k, ""));
                        }
                        e.apply();
                    } else {
                        error = status[0] == 0 ? "NETWORK" : "HTTP_" + status[0];
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                    error = t.getClass().getSimpleName();
                }
                final String err = error;
                final boolean retry = again;
                AndroidUtilities.runOnUIThread(() -> {
                    if (retry) {
                        // the values are read again then: whatever changed meanwhile goes too
                        AndroidUtilities.runOnUIThread(() -> pushNow(account, done, attempt + 1), 2500);
                        return;
                    }
                    noteResult(self, err, false);
                    if (err == null) {
                        checkServerCopy(account);
                    }
                    if (done != null) {
                        done.run(err);
                    }
                });
            });
        });
    }

    /** The own card was published ("<post id>;<config>") or removed (null): the server gets it with the look. */
    public static void setOwnCard(int account, @Nullable String card) {
        setOwnCard(account, card, null);
    }

    /** The own card ("<banner post id>;<config>", null = none) is kept here and sent to the server now. */
    public static void setOwnCard(int account, @Nullable String card, @Nullable Utilities.Callback<String> done) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        if (card == null || card.isEmpty()) {
            prefs().edit().remove("card_" + self).putBoolean("cardSet_" + self, true).apply();
        } else {
            prefs().edit().putString("card_" + self, card).putBoolean("cardSet_" + self, true).apply();
        }
        // (a failed save is tried again by itself like any other)
        pushNow(account, err -> {
            afterAutoPush(account, err);
            if (done != null) {
                done.run(err);
            }
        });
    }
    // endregion

    // region Badges

    public interface BadgesCallback {
        /** list = null when the server could not be read; version 0 = the server has no list yet. */
        void run(@Nullable Map<Long, Integer> list, long version);
    }

    /** The badges list from the server (any thread; the callback runs on the UI thread). */
    public static void fetchBadges(BadgesCallback done) {
        queue.postRunnable(() -> {
            final String body = http("GET", BASE + "/v1/badges", null, null);
            Map<Long, Integer> list = null;
            long v = 0;
            if (body != null) {
                try {
                    final JSONObject o = new JSONObject(body);
                    v = o.optLong("v", 0);
                    final JSONArray a = o.optJSONArray("list");
                    list = new HashMap<>();
                    for (int i = 0; a != null && i < a.length(); i++) {
                        final JSONArray e = a.optJSONArray(i);
                        if (e == null || e.length() != 2) {
                            continue;
                        }
                        list.put(Long.parseLong(e.getString(0)), e.getInt(1));
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                    list = null;
                }
            }
            final Map<Long, Integer> result = list;
            final long version = v;
            AndroidUtilities.runOnUIThread(() -> done.run(result, version));
        });
    }

    public interface Done {
        void run(boolean ok, @Nullable String error);
    }

    /** Writes the badges list (only the server's admins may). */
    public static void putBadges(int account, Map<Long, Integer> list, Done done) {
        if (com.solegram.messenger.plugins.PluginRuntimeGuard.fromPlugin()) {
            if (done != null) {
                done.run(false, "REFUSED"); // the badges list is the owner's, never a plugin's
            }
            return;
        }
        withToken(account, token -> {
            if (token == null) {
                done.run(false, "LOGIN_FAILED");
                return;
            }
            queue.postRunnable(() -> {
                String error = null;
                try {
                    final JSONArray a = new JSONArray();
                    for (Map.Entry<Long, Integer> e : list.entrySet()) {
                        a.put(new JSONArray().put(String.valueOf(e.getKey())).put((int) e.getValue()));
                    }
                    final int[] status = new int[1];
                    final String answer = http("PUT", BASE + "/v1/badges", new JSONObject().put("list", a).toString(), token, status);
                    if (status[0] == 401) {
                        forgetToken(UserConfig.getInstance(account).getClientUserId());
                    }
                    if (answer == null) {
                        error = status[0] == 403 ? "NOT_ADMIN" : "HTTP_" + status[0];
                    }
                } catch (Throwable t) {
                    error = t.getClass().getSimpleName();
                }
                final String err = error;
                AndroidUtilities.runOnUIThread(() -> done.run(err == null, err));
            });
        });
    }
    // endregion

    // region Login (Telegram signs the account's id for the bot whose domain the server is)

    private interface TokenCallback {
        /** null when no token could be had. UI thread. */
        void run(@Nullable String token);
    }

    // The server token (for the owner it carries the admin right to the badges) is kept encrypted with a Keystore key
    // (SolegramSecrets, a class plugins may not reach), not as plain text in the settings; "hasTok_" only says there
    // is one. A plain one of an older version is moved over on first use; where the Keystore fails it stays plain.
    private static final String SECRET_TOKEN = "cloudTok_";

    private static boolean hasToken(long self) {
        final SharedPreferences p = prefs();
        return p.getBoolean("hasTok_" + self, false) || p.contains("tok_" + self);
    }

    @Nullable
    private static String token(long self) {
        final SharedPreferences p = prefs();
        final String plain = p.getString("tok_" + self, null);
        if (plain != null) {
            if (SolegramSecrets.put(SECRET_TOKEN + self, plain)) {
                p.edit().remove("tok_" + self).putBoolean("hasTok_" + self, true).apply();
            }
            return plain;
        }
        if (!p.getBoolean("hasTok_" + self, false)) {
            return null;
        }
        final String v = SolegramSecrets.get(SECRET_TOKEN + self);
        if (TextUtils.isEmpty(v)) {
            if (!SolegramSecrets.has(SECRET_TOKEN + self)) {
                p.edit().remove("hasTok_" + self).apply(); // the Keystore key is gone (data moved): log in again
            }
            return null; // (a passing Keystore failure: read again next time)
        }
        return v;
    }

    private static void saveToken(long self, String token) {
        final SharedPreferences.Editor e = prefs().edit();
        if (SolegramSecrets.put(SECRET_TOKEN + self, token)) {
            e.remove("tok_" + self).putBoolean("hasTok_" + self, true);
        } else {
            e.putString("tok_" + self, token);
        }
        e.apply();
    }

    private static void forgetToken(long userId) {
        // logged in again later: everything is sent again (the server may have lost it). A field that was shared goes
        // as it is now even when emptied meanwhile ("\u0000"), else a look switched off here would stay on the server.
        final SharedPreferences p = prefs();
        SolegramSecrets.put(SECRET_TOKEN + userId, "");
        final SharedPreferences.Editor e = p.edit().remove("tok_" + userId).remove("hasTok_" + userId).remove("sent_" + userId);
        for (String f : FIELDS) {
            final String was = p.getString("sent_" + f + "_" + userId, null);
            if (was != null && !was.isEmpty()) {
                e.putString("sent_" + f + "_" + userId, "\u0000");
            } else {
                e.remove("sent_" + f + "_" + userId);
            }
        }
        e.apply();
    }

    private static final boolean[] loggingIn = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    /** Set by «sync now» (the person's own tap): a refused site login may go through the bot. */
    private static final boolean[] botFallback = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    private static final long[] loginFailedAt = new long[UserConfig.MAX_ACCOUNT_COUNT];

    private static void withToken(int account, TokenCallback done) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        final String saved = token(self);
        if (saved != null) {
            done.run(saved);
            return;
        }
        if (prefs().getBoolean("hasTok_" + self, false) && SolegramSecrets.has(SECRET_TOKEN + self)) {
            done.run(null); // the token is there but the Keystore didn't answer just now: read again on the next try
            return;
        }
        if (loggingIn[account] || loginFailedAt[account] != 0 && System.currentTimeMillis() - loginFailedAt[account] < RETRY_MS) {
            done.run(null);
            return;
        }
        loggingIn[account] = true;
        if (System.currentTimeMillis() - prefs().getLong("siteRefusedAt_" + self, 0) < 3 * 24 * 60 * 60 * 1000L) {
            // Telegram refused this account the site login before: the bot right away (on its back-off unless tapped)
            if (botFallback[account] || botAutoDue(self)) {
                startBotLogin(account, self, done);
            } else {
                loggingIn[account] = false;
                loginFailedAt[account] = System.currentTimeMillis();
                done.run(null);
            }
            return;
        }
        final TLMethod_messages_requestUrlAuth req = new TLMethod_messages_requestUrlAuth();
        req.flags |= 4; // url
        req.url = LOGIN_URL;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLGen_UrlAuthResult_urlAuthResultAccepted) {
                exchange(account, self, ((TLGen_UrlAuthResult_urlAuthResultAccepted) response).url, done);
            } else if (response instanceof TLGen_UrlAuthResult_urlAuthResultRequest && ((TLGen_UrlAuthResult_urlAuthResultRequest) response).match_codes != null
                && !((TLGen_UrlAuthResult_urlAuthResultRequest) response).match_codes.isEmpty()) {
                // Telegram wants the person to confirm a matching code: can't be done silently
                loginFailed(account, "request: match codes", done);
            } else if (response instanceof TLGen_UrlAuthResult_urlAuthResultRequest) {
                final TLMethod_messages_acceptUrlAuth accept = new TLMethod_messages_acceptUrlAuth();
                accept.flags |= 4; // url
                accept.url = LOGIN_URL;
                accept.write_allowed = false;
                ConnectionsManager.getInstance(account).sendRequest(accept, (r, e) -> AndroidUtilities.runOnUIThread(() -> {
                    if (r instanceof TLGen_UrlAuthResult_urlAuthResultAccepted) {
                        exchange(account, self, ((TLGen_UrlAuthResult_urlAuthResultAccepted) r).url, done);
                    } else {
                        loginFailed(account, "accept: " + (e != null ? e.text : r != null ? r.getClass().getSimpleName() : "null"), done);
                    }
                }));
            } else {
                // urlAuthResultDefault: the bot has no domain set (BotFather /setdomain) — the old marks keep working
                loginFailed(account, "request: " + (error != null ? error.text : response != null ? response.getClass().getSimpleName() : "null"), done);
            }
        }));
    }

    private static void botLoginFailed(int account, String why, TokenCallback done) {
        FileLog.e("solegram cloud bot login: " + why);
        if ("start".equals(why) || "claim".equals(why)) {
            // the server couldn't be reached / didn't answer: not this account's fault, the back-off doesn't grow
            final long selfId = UserConfig.getInstance(account).getClientUserId();
            final int tries = prefs().getInt("botTries_" + selfId, 0);
            if (tries > 0) {
                prefs().edit().putInt("botTries_" + selfId, tries - 1).apply();
            }
        }
        prefs().edit().putString("loginWhy_" + UserConfig.getInstance(account).getClientUserId(), "bot: " + why).apply();
        loggingIn[account] = false;
        loginFailedAt[account] = System.currentTimeMillis();
        done.run(null);
    }

    /**
     * Login through @Solegram_bot (works without /setdomain): the server gives a one-time code, this account starts the
     * bot with it (messages.startBot = "/start <code>"), Telegram tells the server who sent it (the bot's webhook), and the
     * code is traded for a token. The bot's chat is deleted afterwards unless the user had it before.
     * When the site login was refused (Telegram answers some accounts with urlAuthResultDefault or wants a code
     * confirmed): on the person's tap of «Solegram cloud», and by itself at most once a day per account (the bot's chat
     * is hidden meanwhile and never notifies).
     */
    private static void botLogin(int account, long self, TokenCallback done) {
        queue.postRunnable(() -> {
            String nonce = null, bot = null;
            try {
                final String answer = http("POST", BASE + "/v1/auth/start", "{}", null);
                if (answer != null) {
                    final JSONObject o = new JSONObject(answer);
                    nonce = o.optString("nonce", null);
                    bot = o.optString("bot", "Solegram_bot");
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
            final String code = nonce, botName = bot;
            AndroidUtilities.runOnUIThread(() -> {
                if (code == null || !code.matches("[0-9a-f]{32}") || botName == null || !botName.matches("[A-Za-z0-9_]{5,32}")) {
                    botLoginFailed(account, "start", done);
                    return;
                }
                final org.telegram.messenger.MessagesController mc = org.telegram.messenger.MessagesController.getInstance(account);
                final TLMethod_contacts_resolveUsername resolve = new TLMethod_contacts_resolveUsername();
                resolve.username = botName;
                ConnectionsManager.getInstance(account).sendRequest(resolve, (r, e) -> AndroidUtilities.runOnUIThread(() -> {
                    TLGen_User botUser = null;
                    if (r instanceof TLGen_contacts_ResolvedPeer) {
                        mc.putUsers(((TLGen_contacts_ResolvedPeer) r).users, false);
                        mc.putChats(((TLGen_contacts_ResolvedPeer) r).chats, false);
                        for (TLGen_User u : ((TLGen_contacts_ResolvedPeer) r).users) {
                            if (u != null && u.bot && botName.equalsIgnoreCase(org.telegram.messenger.UserObject.getPublicUsername(u))) {
                                botUser = u;
                            }
                        }
                    }
                    if (botUser == null) {
                        botLoginFailed(account, "resolve " + (e != null ? e.text : ""), done);
                        return;
                    }
                    final TLGen_User b = botUser;
                    // did the user have a chat with the bot already? Asked of the server (the loaded list may not hold
                    // an old or archived chat); when it can't be told, the chat is kept (never delete a real chat)
                    final TLMethod_messages_getPeerDialogs peers = new TLMethod_messages_getPeerDialogs();
                    final TLGen_InputDialogPeer_inputDialogPeer dp = new TLGen_InputDialogPeer_inputDialogPeer();
                    dp.peer = mc.getInputPeer(b.id);
                    peers.peers.add(dp);
                    ConnectionsManager.getInstance(account).sendRequest(peers, (pr, pe) -> AndroidUtilities.runOnUIThread(() -> {
                        boolean had = true;
                        if (pr instanceof TLGen_messages_PeerDialogs) {
                            had = false;
                            for (TLGen_Dialog d : ((TLGen_messages_PeerDialogs) pr).dialogs) {
                                if (d != null && d.top_message != 0) {
                                    had = true;
                                }
                            }
                        }
                        startBotLogin(account, self, code, b, had || mc.dialogs_dict.get(b.id) != null, done);
                    }));
                }));
            });
        });
    }

    private static void startBotLogin(int account, long self, String code, TLGen_User b, boolean hadChat, TokenCallback done) {
        final org.telegram.messenger.MessagesController mc = org.telegram.messenger.MessagesController.getInstance(account);
        // the bot's chat never shows up in the lists while this runs (and goes away afterwards)
        hideBotChat(account, b.id, true);
        final TLMethod_messages_startBot start = new TLMethod_messages_startBot();
        start.bot = mc.getInputUser(b);
        start.peer = mc.getInputPeer(b.id);
        start.random_id = Utilities.random.nextLong();
        start.start_param = code;
        ConnectionsManager.getInstance(account).sendRequest(start, (r2, e2) -> {
            if (r2 instanceof TLGen_Updates) {
                mc.processUpdates((TLGen_Updates) r2, false);
            }
            if (e2 != null) {
                AndroidUtilities.runOnUIThread(() -> {
                    showBotChatLater(account, b.id, hadChat);
                    botLoginFailed(account, "startBot " + e2.text, done);
                });
                return;
            }
            claim(account, self, code, b.id, hadChat, 0, done);
        });
    }

    /**
     * Asks the server whether the bot saw the nonce yet (up to ~20 s). Once it did, the bot has sent THIS account a
     * one-time code in its (hidden) chat: it is read there and the claim is made with nonce + code — a nonce alone,
     * made by someone else and started from this account by a tricked tap, gets them nothing.
     */
    private static void claim(int account, long self, String nonce, long botId, boolean hadChat, int attempt, TokenCallback done) {
        claim(account, self, nonce, null, botId, hadChat, attempt, done);
    }

    private static final java.util.regex.Pattern BOT_CODE = java.util.regex.Pattern.compile("Solegram code: ([A-Z2-9]{10})");

    private static void claim(int account, long self, String nonce, @Nullable String loginCode, long botId, boolean hadChat, int attempt, TokenCallback done) {
        queue.postRunnable(() -> {
            String token = null;
            boolean pending = false, codeNeeded = false;
            try {
                final int[] status = new int[1];
                final JSONObject req = new JSONObject().put("nonce", nonce);
                if (loginCode != null) {
                    req.put("code", loginCode);
                }
                final String answer = http("POST", BASE + "/v1/auth/claim", req.toString(), null, status);
                if (status[0] == 202) {
                    pending = true;
                    codeNeeded = answer != null && new JSONObject(answer).optBoolean("code_needed", false);
                } else if (answer != null) {
                    final JSONObject o = new JSONObject(answer);
                    if (String.valueOf(self).equals(o.optString("user_id"))) {
                        token = o.optString("token", null);
                    }
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
            final String result = token;
            final boolean wait = pending && attempt < 40; // (up to ~60 s: Telegram may pass the /start on late)
            final boolean needCode = codeNeeded && loginCode == null;
            AndroidUtilities.runOnUIThread(() -> {
                if (wait && needCode) {
                    // the bot answered this account: its code is in the bot's chat
                    readBotCode(account, botId, 0, code -> {
                        if (code == null) {
                            showBotChatLater(account, botId, hadChat);
                            botLoginFailed(account, "no code from the bot", done);
                        } else {
                            claim(account, self, nonce, code, botId, hadChat, attempt + 1, done);
                        }
                    });
                    return;
                }
                if (wait && loginCode == null) {
                    AndroidUtilities.runOnUIThread(() -> claim(account, self, nonce, null, botId, hadChat, attempt + 1, done), 1500);
                    return;
                }
                showBotChatLater(account, botId, hadChat);
                if (result == null) {
                    botLoginFailed(account, "claim", done);
                    return;
                }
                loggingIn[account] = false;
                loginFailedAt[account] = 0;
                saveToken(self, result);
                prefs().edit().remove("loginWhy_" + self).remove("botTries_" + self).apply();
                done.run(result);
            });
        }, attempt == 0 ? 1200 : 0);
    }

    /** The newest code the bot sent this account (its private chat), retried a few times while it arrives. UI thread. */
    private static void readBotCode(int account, long botId, int attempt, Utilities.Callback<String> done) {
        final org.telegram.messenger.MessagesController mc = org.telegram.messenger.MessagesController.getInstance(account);
        final TLMethod_messages_getHistory req = new TLMethod_messages_getHistory();
        req.peer = mc.getInputPeer(botId);
        req.limit = 5;
        ConnectionsManager.getInstance(account).sendRequest(req, (r, e) -> AndroidUtilities.runOnUIThread(() -> {
            String code = null;
            final ArrayList<Integer> ids = new ArrayList<>();
            if (r instanceof TLGen_messages_Messages) {
                for (TLRPC.Message m : ((TLGen_messages_Messages) r).messages) {
                    if (m == null || m.message == null) {
                        continue;
                    }
                    if (m.out && m.message.startsWith("/start ")) {
                        ids.add(m.id);
                    }
                    if (!m.out && m.from_id != null && m.from_id.user_id == botId || !m.out && m.peer_id != null && m.peer_id.user_id == botId) {
                        final java.util.regex.Matcher x = BOT_CODE.matcher(m.message);
                        if (x.find()) {
                            ids.add(m.id);
                            if (code == null) {
                                code = x.group(1); // newest first
                            }
                        }
                    }
                }
            }
            if (code == null && attempt < 20) {
                AndroidUtilities.runOnUIThread(() -> readBotCode(account, botId, attempt + 1, done), 1500);
                return;
            }
            if (code != null && !ids.isEmpty()) {
                // the code and the /start go from the chat whether or not the whole chat is deleted afterwards
                try {
                    mc.deleteMessages(ids, null, null, botId, 0, true, 0);
                } catch (Throwable t) {
                    FileLog.e(t);
                }
            }
            done.run(code);
        }));
    }

    /** The login through the bot is over: its chat is deleted (unless the user had it) and stops being hidden later. */
    private static void showBotChatLater(int account, long botId, boolean hadChat) {
        if (!hadChat) {
            // the bot's chat existed only for this: it goes away
            try {
                org.telegram.messenger.MessagesController.getInstance(account).deleteDialog(botId, 0);
            } catch (Throwable t) {
                FileLog.e(t);
            }
        }
        // hidden a little longer: the deletion reaches the lists before the chat may show again
        AndroidUtilities.runOnUIThread(() -> hideBotChat(account, botId, false), hadChat ? 1500 : 8000);
    }

    /** Hides / shows the bot's chat for the login and has the chat lists rebuilt with that. UI thread. */
    private static void hideBotChat(int account, long botId, boolean hide) {
        SolegramHiddenChats.hideForNow(account, botId, hide);
        try {
            final org.telegram.messenger.MessagesController mc = org.telegram.messenger.MessagesController.getInstance(account);
            mc.sortDialogs(null);
            org.telegram.messenger.NotificationCenter.getInstance(account).postNotificationName(org.telegram.messenger.NotificationCenter.dialogsNeedReload);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    // the automatic bot login is tried again after 10 min, 1 h, 6 h, then once a day (a passing failure no longer costs a day)
    private static final long[] BOT_RETRY_MS = {10 * 60_000L, 60 * 60_000L, 6 * 60 * 60_000L, 24 * 60 * 60_000L};

    /** Whether the automatic bot login may run now for this account (a tap always may). */
    private static boolean botAutoDue(long selfId) {
        final SharedPreferences p = prefs();
        final int tries = p.getInt("botTries_" + selfId, 0);
        final long at = p.getLong("botAutoAt_" + selfId, 0);
        return tries == 0 || System.currentTimeMillis() - at > BOT_RETRY_MS[Math.min(tries - 1, BOT_RETRY_MS.length - 1)];
    }

    /** A failure on the server's side, not Telegram's (unreachable, too many requests, server error): try again soon. */
    private static boolean serverTrouble(@Nullable String why) {
        return why != null && (why.startsWith("server unreachable") || why.startsWith("server 429") || why.startsWith("server 5"));
    }

    private static void loginFailed(int account, String why, TokenCallback done) {
        FileLog.e("solegram cloud login: " + why);
        final long selfId = UserConfig.getInstance(account).getClientUserId();
        if (!serverTrouble(why)) {
            if (why != null && why.startsWith("request: ")) {
                // Telegram itself refused this account the site login (some never get it): the next logins go straight
                // through the bot; the site is tried again after a few days
                prefs().edit().putLong("siteRefusedAt_" + selfId, System.currentTimeMillis()).apply();
            }
            if (botFallback[account] || botAutoDue(selfId)) {
                startBotLogin(account, selfId, done);
                return;
            }
        }
        prefs().edit().putString("loginWhy_" + selfId, why.length() > 120 ? why.substring(0, 120) : why).apply();
        loggingIn[account] = false;
        loginFailedAt[account] = System.currentTimeMillis();
        done.run(null);
    }

    /** The bot login, counting automatic tries for the back-off (a tap doesn't count against it). */
    private static void startBotLogin(int account, long selfId, TokenCallback done) {
        final boolean tap = botFallback[account];
        botFallback[account] = false;
        if (!tap) {
            final SharedPreferences p = prefs();
            p.edit().putLong("botAutoAt_" + selfId, System.currentTimeMillis())
                .putInt("botTries_" + selfId, p.getInt("botTries_" + selfId, 0) + 1).apply();
        }
        botLogin(account, selfId, done);
    }

    /** The signed login Telegram returned (the url with the fields after '?' or '#') → a token from the server. */
    private static void exchange(int account, long self, @Nullable String signedUrl, TokenCallback done) {
        if (TextUtils.isEmpty(signedUrl)) {
            loginFailed(account, "no url", done);
            return;
        }
        int at = signedUrl.indexOf('?');
        if (at < 0) {
            at = signedUrl.indexOf('#');
        }
        if (at < 0) {
            loginFailed(account, "no fields", done);
            return;
        }
        final String query = signedUrl.substring(at + 1);
        queue.postRunnable(() -> {
            String token = null;
            final int[] status = new int[1];
            try {
                final String answer = http("POST", BASE + "/v1/auth", new JSONObject().put("query", query).toString(), null, status);
                if (answer != null) {
                    final JSONObject o = new JSONObject(answer);
                    if (String.valueOf(self).equals(o.optString("user_id"))) {
                        token = o.optString("token", null);
                    }
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
            final String result = token;
            AndroidUtilities.runOnUIThread(() -> {
                if (result == null) {
                    // 0 = the server could not be reached (network, VPN, a blocked workers.dev), else its HTTP status
                    loginFailed(account, status[0] == 0 ? "server unreachable" : "server " + status[0], done);
                    return;
                }
                loggingIn[account] = false;
                loginFailedAt[account] = 0;
                saveToken(self, result);
                prefs().edit().remove("loginWhy_" + self).apply();
                done.run(result);
            });
        });
    }
    // endregion

    // region HTTP

    /**
     * Telegram's in-app proxy for these requests too when it is a plain SOCKS5 proxy without a password (where Telegram
     * itself only works through one, workers.dev may be blocked as well). MTProto proxies can't carry HTTPS: direct.
     */
    private static java.net.Proxy proxyForRequests() {
        try {
            final org.telegram.messenger.SharedConfig.ProxyInfo info = org.telegram.messenger.SharedConfig.currentProxy;
            final org.telegram.utils.proxy.ProxySettings ps = info != null ? info.settings : null;
            if (org.telegram.messenger.SharedConfig.isProxyEnabled() && ps != null && ps.getType() == org.telegram.utils.proxy.ProxySettings.Type.SOCKS5 && TextUtils.isEmpty(ps.getSecret())
                && !TextUtils.isEmpty(ps.getAddress()) && ps.getPort() > 0) {
                // a SOCKS5 proxy with a login works too now: its name and password are answered only for that proxy
                socksLogin(ps.getAddress(), ps.getUser(), ps.getPassword());
                return new java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress.createUnresolved(ps.getAddress(), ps.getPort()));
            }
        } catch (Throwable ignore) {
        }
        return java.net.Proxy.NO_PROXY;
    }

    private static volatile String socksHost, socksUser, socksPass;
    private static boolean authenticatorSet;

    /** Telegram's SOCKS5 login for our own requests: answered only for that proxy's host and a SOCKS request. */
    private static synchronized void socksLogin(String host, String user, String pass) {
        socksHost = host;
        socksUser = user;
        socksPass = pass;
        if (TextUtils.isEmpty(user) || authenticatorSet) {
            return;
        }
        authenticatorSet = true;
        java.net.Authenticator.setDefault(new java.net.Authenticator() {
            @Override
            protected java.net.PasswordAuthentication getPasswordAuthentication() {
                final String h = socksHost, u = socksUser, p = socksPass;
                final String protocol = getRequestingProtocol();
                if (h == null || TextUtils.isEmpty(u) || protocol == null || !protocol.toUpperCase(java.util.Locale.ROOT).startsWith("SOCKS")
                    || !h.equalsIgnoreCase(getRequestingHost())) {
                    return null;
                }
                return new java.net.PasswordAuthentication(u, p == null ? new char[0] : p.toCharArray());
            }
        });
    }

    /** The last network failure of a request to the server (for the report), or null. */
    private static volatile String lastNetError;
    private static volatile String lastRoute = "direct";

    @Nullable
    private static String http(String method, String url, @Nullable String json, @Nullable String token) {
        return http(method, url, json, token, null);
    }

    /** A small JSON request; the body on 2xx, else null (status[0] = the HTTP status, 0 on a network error). */
    @Nullable
    private static String http(String method, String url, @Nullable String json, @Nullable String token, @Nullable int[] status) {
        // the proxy Telegram uses first (when it is a SOCKS5 one); when the server can't be reached through it, directly
        // too (a proxy that doesn't pass HTTPS). A proxy the person switched off is never used, and a direct request
        // is never sent twice (a POST that reached the server would be repeated).
        // Routes in turn while the server can't be reached at all (no HTTP answer): Telegram's SOCKS5 proxy (when on),
        // the phone's own route (a Wi-Fi / system proxy or VPN), then straight. Each route is tried once.
        // Another route only when this one surely never reached the server: no HTTP answer AND the request's body was not
        // sent (a login code is good once, a save would hit the write gap) — st[1] = 1 once the body went out.
        final java.net.Proxy socks = proxyForRequests();
        final int[] st = new int[2];
        String body = null;
        boolean done = false;
        if (socks != java.net.Proxy.NO_PROXY) {
            body = http(method, url, json, token, st, socks);
            done = body != null || st[0] != 0 || st[1] != 0;
        }
        if (!done) {
            st[0] = st[1] = 0;
            body = http(method, url, json, token, st, null);
            done = body != null || st[0] != 0 || st[1] != 0;
            if (!done && systemProxied(url)) {
                st[0] = st[1] = 0;
                body = http(method, url, json, token, st, java.net.Proxy.NO_PROXY);
            }
        }
        if (status != null) {
            status[0] = st[0];
        }
        return body;
    }

    /** Whether the phone's own settings send this url through a proxy (then «straight» is a different route). */
    private static boolean systemProxied(String url) {
        try {
            for (java.net.Proxy p : java.net.ProxySelector.getDefault().select(new java.net.URI(url))) {
                if (p.type() != java.net.Proxy.Type.DIRECT) {
                    return true;
                }
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    @Nullable
    private static String http(String method, String url, @Nullable String json, @Nullable String token, int[] status, @Nullable java.net.Proxy proxy) {
        // proxy null = the phone's own route (its proxy settings / VPN)
        HttpURLConnection c = null;
        int got = 0; // the HTTP answer's code once it came (a failure reading its body is still an answer)
        try {
            c = (HttpURLConnection) (proxy == null ? new URL(url).openConnection() : new URL(url).openConnection(proxy));
            c.setRequestMethod(method);
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "Solegram/" + Solegram.getVersionName());
            c.setRequestProperty("Accept", "application/json");
            if (token != null) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (json != null) {
                final byte[] b = json.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(b.length);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(b);
                }
                if (status.length > 1) {
                    status[1] = 1; // the body went out: the server may have it
                }
            }
            final int code = c.getResponseCode();
            got = code;
            status[0] = code;
            lastRoute = proxy == null ? "system" : proxy == java.net.Proxy.NO_PROXY ? "direct" : "socks";
            lastNetError = null;
            if (code < 200 || code >= 300) {
                return null;
            }
            try (InputStream in = c.getInputStream()) {
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                final byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 1 << 20) {
                        return null; // never that big
                    }
                }
                return out.toString("UTF-8");
            }
        } catch (Throwable t) {
            status[0] = got;
            lastNetError = (proxy == null ? "system: " : proxy == java.net.Proxy.NO_PROXY ? "direct: " : "socks: ") + t.getClass().getSimpleName()
                + (t.getMessage() != null ? " " + (t.getMessage().length() > 120 ? t.getMessage().substring(0, 120) : t.getMessage()) : "");
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }
    // endregion

    /**
     * A report for support (the settings row's long press): the app's version, what the last attempts did and a live
     * check of the server (how long it took, which way). No token, look or other secret goes in it. UI thread callback.
     */
    public static void diagnostics(int account, Utilities.Callback<String> done) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        final Status st = status(account);
        queue.postRunnable(() -> {
            final long t0 = android.os.SystemClock.elapsedRealtime();
            final int[] code = new int[1];
            final String body = http("GET", BASE + "/v1/profiles?ids=" + self, null, null, code);
            final long ms = android.os.SystemClock.elapsedRealtime() - t0;
            final StringBuilder b = new StringBuilder();
            b.append("Solegram ").append(Solegram.getVersionName()).append(" · Android ").append(android.os.Build.VERSION.RELEASE).append('\n');
            b.append("account ").append(self).append(" · logged in ").append(st.loggedIn).append('\n');
            b.append("last ok ").append(st.okAt == 0 ? "never" : new java.util.Date(st.okAt).toString()).append('\n');
            b.append("error ").append(st.error).append(" · login ").append(st.loginWhy).append(" · nothing ").append(st.nothing).append('\n');
            b.append("server ").append(code[0]).append(" in ").append(ms).append(" ms via ").append(lastRoute);
            if (body != null) {
                b.append(body.contains("\"" + self + "\"") ? " · holds this profile" : " · has nothing of this profile");
            }
            b.append('\n');
            if (lastNetError != null) {
                b.append("network ").append(lastNetError).append('\n');
            }
            b.append("proxy ").append(org.telegram.messenger.SharedConfig.isProxyEnabled() ? "on" : "off")
                .append(" · bot fallback at ").append(prefs().getLong("botAutoAt_" + self, 0))
                .append(" · bot tries ").append(prefs().getInt("botTries_" + self, 0))
                .append(prefs().getLong("siteRefusedAt_" + self, 0) != 0 ? " · site login refused" : "");
            final String report = b.toString();
            AndroidUtilities.runOnUIThread(() -> done.run(report));
        });
    }
}
