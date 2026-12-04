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

    private static final String PREFS = "solegram_cloud";
    private static final long FRESH_MS = 6 * 60 * 60 * 1000L;       // a user's shared look is asked again after 6 h
    private static final long RETRY_MS = 10 * 60 * 1000L;           // after a failed request
    private static final int BATCH = 100;
    private static final int KEEP = 3000;

    private SolegramCloud() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // region Others' looks

    /** What the server holds for a user: look (U+2064 mark), name (U+2063 mark); none = the server has nothing. */
    private static final class Entry {
        String look = "", name = "", card = "";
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

    private static void scheduleSave() {
        if (saveScheduled) {
            return;
        }
        saveScheduled = true;
        Utilities.globalQueue.postRunnable(() -> {
            final JSONObject o = new JSONObject();
            synchronized (SolegramCloud.class) {
                saveScheduled = false;
                try {
                    // the newest ones are kept when there are too many
                    final ArrayList<Map.Entry<Long, Entry>> all = new ArrayList<>(cache().entrySet());
                    if (all.size() > KEEP) {
                        all.sort((a, b) -> Long.compare(b.getValue().fetched, a.getValue().fetched));
                        for (int i = all.size() - 1; i >= KEEP; i--) {
                            cache().remove(all.get(i).getKey());
                        }
                    }
                    for (Map.Entry<Long, Entry> me : cache().entrySet()) {
                        final Entry e = me.getValue();
                        final JSONObject v = new JSONObject();
                        if (e.has) {
                            v.put("h", true);
                            v.put("l", e.look);
                            v.put("n", e.name);
                            if (!e.card.isEmpty()) {
                                v.put("c", e.card);
                            }
                        }
                        v.put("f", e.fetched);
                        o.put(String.valueOf(me.getKey()), v);
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                    return;
                }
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

    /** Someone is shown: their shared look is asked of the server (in batches) unless it was asked lately. */
    public static void want(int account, long userId) {
        if (userId <= 0) {
            return;
        }
        final long now = System.currentTimeMillis();
        synchronized (SolegramCloud.class) {
            final Entry e = cache().get(userId);
            if (e != null && now - e.fetched < FRESH_MS || pending.contains(userId)) {
                return;
            }
            if (failedAt != 0 && now - failedAt < RETRY_MS) {
                return;
            }
            pending.add(userId);
            pendingAccount.put(userId, account);
            if (flushScheduled) {
                return;
            }
            flushScheduled = true;
        }
        AndroidUtilities.runOnUIThread(SolegramCloud::flush, 400);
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
        Utilities.globalQueue.postRunnable(() -> {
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
                            final String wasLook = e == null ? "" : e.look, wasName = e == null ? "" : e.name, wasCard = e == null ? "" : e.card;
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
                            if (was != e.has || !wasLook.equals(e.look) || !wasName.equals(e.name)) {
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
                    AndroidUtilities.runOnUIThread(SolegramCloud::flush, 400);
                }
            }
            if (!changed.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    for (long id : changed) {
                        final Integer a = accounts.get(id);
                        SolegramNameEmojiShare.onCloud(a == null ? UserConfig.selectedAccount : a, id);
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
            pushNow(account, null);
        }, 1500);
    }

    /** Sends the own look, name mark and card to the server now; {@code done} (UI thread) gets null or an error. */
    public static void pushNow(int account, @Nullable Utilities.Callback<String> done) {
        if (!UserConfig.getInstance(account).isClientActivated()) {
            if (done != null) {
                done.run("NO_ACCOUNT");
            }
            return;
        }
        final String look = SolegramNameEmojiShare.ownProfileMark();
        final String name = SolegramNameEmojiShare.enabled() ? SolegramNameEmojiShare.ownMark() : "";
        final long self = UserConfig.getInstance(account).getClientUserId();
        final String card = prefs().getString("card_" + self, "");
        final String sent = look + "|" + name + "|" + card;
        if (sent.equals(prefs().getString("sent_" + self, null))) {
            if (done != null) {
                done.run(null);
            }
            return;
        }
        withToken(account, token -> {
            if (token == null) {
                if (done != null) {
                    done.run("LOGIN_FAILED");
                }
                return;
            }
            Utilities.globalQueue.postRunnable(() -> {
                String error = null;
                try {
                    final JSONObject o = new JSONObject();
                    o.put("look", look);
                    o.put("name", name);
                    if (!card.isEmpty()) {
                        o.put("card", card);
                    }
                    final int[] status = new int[1];
                    final String answer = http("PUT", BASE + "/v1/profile", o.toString(), token, status);
                    if (status[0] == 401) {
                        forgetToken(self);
                        error = "LOGIN_EXPIRED";
                    } else if (answer != null) {
                        prefs().edit().putString("sent_" + self, sent).apply();
                    } else {
                        error = status[0] == 0 ? "NETWORK" : "HTTP_" + status[0];
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                    error = t.getClass().getSimpleName();
                }
                final String err = error;
                if (done != null) {
                    AndroidUtilities.runOnUIThread(() -> done.run(err));
                }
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
            prefs().edit().remove("card_" + self).apply();
        } else {
            prefs().edit().putString("card_" + self, card).apply();
        }
        pushNow(account, done);
    }
    // endregion

    // region Badges

    public interface BadgesCallback {
        /** list = null when the server could not be read; version 0 = the server has no list yet. */
        void run(@Nullable Map<Long, Integer> list, long version);
    }

    /** The badges list from the server (any thread; the callback runs on the UI thread). */
    public static void fetchBadges(BadgesCallback done) {
        Utilities.globalQueue.postRunnable(() -> {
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
        withToken(account, token -> {
            if (token == null) {
                done.run(false, "LOGIN_FAILED");
                return;
            }
            Utilities.globalQueue.postRunnable(() -> {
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

    private static void forgetToken(long userId) {
        prefs().edit().remove("tok_" + userId).remove("sent_" + userId).apply();
    }

    private static final boolean[] loggingIn = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    private static long loginFailedAt;

    private static void withToken(int account, TokenCallback done) {
        final long self = UserConfig.getInstance(account).getClientUserId();
        final String saved = prefs().getString("tok_" + self, null);
        if (saved != null) {
            done.run(saved);
            return;
        }
        if (loggingIn[account] || loginFailedAt != 0 && System.currentTimeMillis() - loginFailedAt < RETRY_MS) {
            done.run(null);
            return;
        }
        loggingIn[account] = true;
        final TLRPC.TL_messages_requestUrlAuth req = new TLRPC.TL_messages_requestUrlAuth();
        req.flags |= 4; // url
        req.url = LOGIN_URL;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.TL_urlAuthResultAccepted) {
                exchange(account, self, ((TLRPC.TL_urlAuthResultAccepted) response).url, done);
            } else if (response instanceof TLRPC.TL_urlAuthResultRequest) {
                final TLRPC.TL_messages_acceptUrlAuth accept = new TLRPC.TL_messages_acceptUrlAuth();
                accept.flags |= 4; // url
                accept.url = LOGIN_URL;
                accept.write_allowed = false;
                ConnectionsManager.getInstance(account).sendRequest(accept, (r, e) -> AndroidUtilities.runOnUIThread(() -> {
                    if (r instanceof TLRPC.TL_urlAuthResultAccepted) {
                        exchange(account, self, ((TLRPC.TL_urlAuthResultAccepted) r).url, done);
                    } else {
                        loginFailed(account, "accept: " + (e != null ? e.text : String.valueOf(r)), done);
                    }
                }));
            } else {
                // urlAuthResultDefault: the bot has no domain set (BotFather /setdomain) — the old marks keep working
                loginFailed(account, "request: " + (error != null ? error.text : String.valueOf(response)), done);
            }
        }));
    }

    private static void loginFailed(int account, String why, TokenCallback done) {
        FileLog.e("solegram cloud login: " + why);
        loggingIn[account] = false;
        loginFailedAt = System.currentTimeMillis();
        done.run(null);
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
        Utilities.globalQueue.postRunnable(() -> {
            String token = null;
            try {
                final String answer = http("POST", BASE + "/v1/auth", new JSONObject().put("query", query).toString(), null);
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
                    loginFailed(account, "exchange", done);
                    return;
                }
                loggingIn[account] = false;
                loginFailedAt = 0;
                prefs().edit().putString("tok_" + self, result).apply();
                done.run(result);
            });
        });
    }
    // endregion

    // region HTTP

    @Nullable
    private static String http(String method, String url, @Nullable String json, @Nullable String token) {
        return http(method, url, json, token, null);
    }

    /** A small JSON request; the body on 2xx, else null (status[0] = the HTTP status, 0 on a network error). */
    @Nullable
    private static String http(String method, String url, @Nullable String json, @Nullable String token, @Nullable int[] status) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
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
            }
            final int code = c.getResponseCode();
            if (status != null) {
                status[0] = code;
            }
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
            if (status != null) {
                status[0] = 0;
            }
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }
    // endregion
}
