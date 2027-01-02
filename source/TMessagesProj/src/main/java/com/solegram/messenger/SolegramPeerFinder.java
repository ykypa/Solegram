/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.Vector;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a person, group or channel by what people copy: a numeric id, an @username, a t.me or tg:// link. An id is
 * looked up in memory, then in this phone's database, then asked from Telegram, which answers only about peers this
 * account has already met. Hidden chats are not found here either. Everything is called on the UI thread.
 */
public final class SolegramPeerFinder {

    private SolegramPeerFinder() {
    }

    /** What a text points at: an id (negative for groups and channels) or a username. */
    public static final class Target {
        public final long id;
        public final String username;

        private Target(long id, String username) {
            this.id = id;
            this.username = username;
        }
    }

    /** Bot API ids of channels and supergroups are -100 and the id itself. */
    private static final long CHANNEL_SHIFT = 1_000_000_000_000L;

    /** The digits may be in groups (spaces of any kind); with "id" before them even a short number is meant as an id. */
    private static final Pattern ID = Pattern.compile("(?:((?:user|chat|channel|peer)?[\\s_]*id|ид|айди)[\\s:=#№]*)?([-−–]?)(\\d{1,13})", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern GAPS = Pattern.compile("(?<=[\\d\\-−–])[\\s\\u00A0\\u2007\\u2009\\u202F]+(?=\\d)|[\\u200B-\\u200F\\u2060-\\u2069\\uFEFF]");
    private static final Pattern LINK = Pattern.compile("(?:https?://)?(?:www\\.)?(?:t|telegram)\\.(?:me|dog)/([^?#]+).*", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK_NAME_FIRST = Pattern.compile("(?:https?://)?([a-z][a-z0-9_]{3,31})\\.t\\.me(?:[/?#].*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{2,31}", Pattern.CASE_INSENSITIVE);
    /** Pages of t.me that are no usernames. */
    private static final HashSet<String> NO_NAMES = new HashSet<>(Arrays.asList("joinchat", "addlist", "addstickers", "addemoji", "addtheme",
        "proxy", "socks", "share", "setlanguage", "bg", "login", "confirmphone", "invoice", "giftcode", "contact", "iv", "msg", "nft", "call", "m"));

    /**
     * The id in a text that is nothing else ("123456789", "id123456789", "-1001234567890"), 0 = not an id. Negative for
     * a group or channel; a positive one may still be a group or channel copied without its minus.
     */
    public static long parseId(CharSequence text) {
        final Matcher m = idIn(text);
        if (m == null) {
            return 0;
        }
        final long n = Long.parseLong(m.group(3));
        if (n > CHANNEL_SHIFT) {
            return -(n - CHANNEL_SHIFT);
        }
        return m.group(2).isEmpty() ? n : -n;
    }

    private static Matcher idIn(CharSequence text) {
        if (TextUtils.isEmpty(text) || text.length() > 40) {
            return null;
        }
        final Matcher m = ID.matcher(GAPS.matcher(text).replaceAll("").trim());
        return m.matches() && (m.group(1) != null || m.group(3).length() >= 5) && Long.parseLong(m.group(3)) != 0 ? m : null;
    }

    /** The id as it was written ("-1001234567890" stays so), for showing it back. */
    public static String label(CharSequence text, long id) {
        final Matcher m = idIn(text);
        return m == null ? String.valueOf(id) : (m.group(2).isEmpty() ? "" : "-") + m.group(3);
    }

    /** An id, an @username or a link to a profile, or null when the text is something else (a name to search for). */
    public static Target parse(CharSequence text) {
        final long id = parseId(text);
        if (id != 0) {
            return new Target(id, null);
        }
        final String s = text == null ? "" : text.toString().trim();
        if (s.isEmpty() || s.length() > 512 || s.indexOf(' ') >= 0 || s.indexOf('\n') >= 0) {
            return null;
        }
        if (s.charAt(0) == '@') {
            return ofName(s.substring(1));
        }
        if (s.regionMatches(true, 0, "tg:", 0, 3)) {
            try {
                final Uri uri = Uri.parse(s.startsWith("tg://") ? s : "tg://" + s.substring(3).replaceFirst("^/+", ""));
                if ("resolve".equals(uri.getHost())) {
                    return ofName(uri.getQueryParameter("domain"));
                }
                if ("user".equals(uri.getHost()) || "openmessage".equals(uri.getHost())) {
                    final String user = uri.getQueryParameter("user".equals(uri.getHost()) ? "id" : "user_id");
                    final String chat = uri.getQueryParameter("chat_id");
                    final long found = !TextUtils.isEmpty(user) ? Long.parseLong(user) : TextUtils.isEmpty(chat) ? 0 : -Long.parseLong(chat);
                    return found == 0 ? null : new Target(found, null);
                }
            } catch (Exception ignore) {
                // not a link after all
            }
            return null;
        }
        Matcher m = LINK.matcher(s);
        if (m.matches()) {
            final String[] path = m.group(1).split("/");
            if (path.length == 0) {
                return null;
            }
            if ("c".equalsIgnoreCase(path[0])) {
                // a message of a private group: t.me/c/<id>/<message>
                return path.length > 1 && path[1].matches("\\d{1,13}") ? new Target(-Long.parseLong(path[1]), null) : null;
            }
            if (path[0].matches("@id\\d{1,13}")) {
                // t.me/@id<id>, as Telegram for iOS understands it
                final long user = Long.parseLong(path[0].substring(3));
                return user == 0 ? null : new Target(user, null);
            }
            return ofName("s".equalsIgnoreCase(path[0]) && path.length > 1 ? path[1] : path[0]);
        }
        m = LINK_NAME_FIRST.matcher(s);
        return m.matches() ? ofName(m.group(1)) : null;
    }

    private static Target ofName(String name) {
        if (name != null && name.startsWith("@")) {
            name = name.substring(1);
        }
        return name == null || !NAME.matcher(name).matches() || NO_NAMES.contains(name.toLowerCase()) ? null : new Target(0, name);
    }

    /** The id of a user, or minus the id of a chat; 0 for anything else. */
    public static long idOf(Object peer) {
        return peer instanceof TLGen_User ? ((TLGen_User) peer).id : peer instanceof TLGen_Chat ? -((TLGen_Chat) peer).id : 0;
    }

    /**
     * What this phone knows: memory at once, else the database (then the callback comes later); null = nothing. People
     * and channels have numbers of their own, so the same one may be both: a positive id is a person first, and a group
     * or channel only when this phone knows no such person.
     */
    public static void findLocally(int account, long id, Utilities.Callback<TLObject> done) {
        final TLObject loaded = inMemory(account, id);
        if (loaded != null) {
            done.run(visible(account, loaded));
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            TLGen_User found = id > 0 ? storage.getUser(id) : null;
            final TLGen_User user = found instanceof TLGen_User_userEmpty ? null : found;
            final TLGen_Chat chat = user == null ? storage.getChat(Math.abs(id)) : null;
            AndroidUtilities.runOnUIThread(() -> {
                final MessagesController mc = MessagesController.getInstance(account);
                if (user != null) {
                    mc.putUser(user, true);
                    final TLGen_User now = mc.getUser(id);
                    done.run(visible(account, now != null ? now : user));
                    return;
                }
                if (chat != null) {
                    mc.putChat(chat, true);
                }
                final TLGen_Chat now = mc.getChat(Math.abs(id));
                done.run(visible(account, now != null ? now : chat instanceof TLGen_Chat_chatEmpty ? null : chat));
            });
        });
    }

    private static TLObject inMemory(int account, long id) {
        final MessagesController mc = MessagesController.getInstance(account);
        final TLObject peer = id > 0 ? mc.getUser(id) : mc.getChat(-id);
        return peer instanceof TLGen_User_userEmpty || peer instanceof TLGen_Chat_chatEmpty ? null : peer;
    }

    /** What is loaded in the app right now, asking neither the database nor Telegram; null = nothing. */
    public static TLObject peek(int account, Target target) {
        if (target == null) {
            return null;
        }
        return visible(account, target.username != null ? MessagesController.getInstance(account).getUserOrChat(target.username) : inMemory(account, target.id));
    }

    private static TLObject visible(int account, TLObject peer) {
        return peer == null || SolegramHiddenChats.isHiddenPeer(account, peer) ? null : peer;
    }

    /** Finds the peer here or asks Telegram; null when it can't be had. */
    public static void find(int account, Target target, Utilities.Callback<TLObject> done) {
        if (target == null) {
            done.run(null);
            return;
        }
        if (target.username != null) {
            final MessagesController mc = MessagesController.getInstance(account);
            final TLObject known = mc.getUserOrChat(target.username);
            if (known != null) {
                done.run(visible(account, known));
                return;
            }
            mc.getUserNameResolver().resolve(target.username, peerId ->
                done.run(peerId == null || peerId == 0 || peerId == Long.MAX_VALUE ? null : visible(account, mc.getUserOrChat(peerId))));
            return;
        }
        if (SolegramHiddenChats.isHidden(account, target.id)) {
            done.run(null);
            return;
        }
        findLocally(account, target.id, peer -> {
            if (peer != null) {
                done.run(peer);
            } else if (target.id > 0) {
                // a positive one may be a channel's id copied without its minus
                askUser(account, target.id, 0, user -> {
                    if (user != null) {
                        done.run(user);
                    } else {
                        askChannel(account, target.id, 0, done);
                    }
                });
            } else {
                askChannel(account, -target.id, 0, done);
            }
        });
    }

    /** access is 0 when it isn't known: then only Telegram knows whether this account has met them. */
    private static void askUser(int account, long id, long access, Utilities.Callback<TLObject> done) {
        final TLGen_InputUser_inputUser input = new TLGen_InputUser_inputUser();
        input.user_id = id;
        input.access_hash = access;
        askUser(account, id, input, done);
    }

    private static void askUser(int account, long id, TLGen_InputUser input, Utilities.Callback<TLObject> done) {
        final TLMethod_users_getUsers req = new TLMethod_users_getUsers();
        req.id.add(input);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof Vector) {
                for (Object o : ((Vector<?>) response).objects) {
                    if (o instanceof TLGen_User && !(o instanceof TLGen_User_userEmpty) && ((TLGen_User) o).id == id) {
                        final TLGen_User user = (TLGen_User) o;
                        final ArrayList<TLGen_User> users = new ArrayList<>(Collections.singletonList(user));
                        MessagesController.getInstance(account).putUsers(users, false);
                        MessagesStorage.getInstance(account).putUsersAndChats(users, null, true, true);
                        final TLGen_User now = MessagesController.getInstance(account).getUser(id);
                        done.run(visible(account, now != null ? now : user));
                        return;
                    }
                }
            }
            done.run(null);
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static void askChannel(int account, long id, long access, Utilities.Callback<TLObject> done) {
        final TLGen_InputChannel_inputChannel input = new TLGen_InputChannel_inputChannel();
        input.channel_id = id;
        input.access_hash = access;
        askChannel(account, id, input, channel -> {
            if (channel != null) {
                done.run(channel);
                return;
            }
            final TLMethod_messages_getChats basic = new TLMethod_messages_getChats();
            basic.id.add(id);
            ConnectionsManager.getInstance(account).sendRequest(basic, (response, error) -> AndroidUtilities.runOnUIThread(() ->
                done.run(visible(account, takeChat(account, response, id)))), ConnectionsManager.RequestFlagFailOnServerErrors);
        });
    }

    private static void askChannel(int account, long id, TLGen_InputChannel input, Utilities.Callback<TLObject> done) {
        final TLMethod_channels_getChannels req = new TLMethod_channels_getChannels();
        req.id.add(input);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() ->
            done.run(visible(account, takeChat(account, response, id)))), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static TLGen_Chat takeChat(int account, TLObject response, long id) {
        if (!(response instanceof TLGen_messages_Chats)) {
            return null;
        }
        for (TLGen_Chat chat : ((TLGen_messages_Chats) response).chats) {
            if (chat != null && chat.id == id && !(chat instanceof TLGen_Chat_chatEmpty)) {
                final ArrayList<TLGen_Chat> chats = new ArrayList<>(Collections.singletonList(chat));
                MessagesController.getInstance(account).putChats(chats, false);
                MessagesStorage.getInstance(account).putUsersAndChats(null, chats, true, true);
                final TLGen_Chat now = MessagesController.getInstance(account).getChat(id);
                return now != null ? now : chat;
            }
        }
        return null;
    }

    // region a peer its profile can be opened with

    /**
     * Telegram often gives the people and channels of a group only in part ("min"): a name and a photo, but no right to
     * ask for the profile. Such a profile opens empty.
     */
    private static boolean partial(int account, TLObject peer) {
        if (peer instanceof TLGen_User) {
            final TLGen_User user = (TLGen_User) peer;
            if (user.deleted || user.id == UserConfig.getInstance(account).getClientUserId()) {
                return false;
            }
            return user.access_hash == 0 ? user.fromMessageDialogId == 0 || user.fromMessageId == 0 : user.min;
        }
        if (peer instanceof TLGen_Chat) {
            final TLGen_Chat chat = (TLGen_Chat) peer;
            if (!ChatObject.isChannel(chat)) {
                return false;
            }
            return chat.access_hash == 0 ? chat.fromMessageDialogId == 0 || chat.fromMessageId == 0 : chat.min;
        }
        return true;
    }

    /**
     * As {@link #find} for an id, but it goes on until there is a peer its profile can be opened with: by the access this
     * phone has, by the username, then by a message of theirs (Telegram shows a person to whoever shares a chat with them,
     * if told where they were seen). What is known only in part is better than nothing and comes last.
     */
    private static void findForProfile(int account, long id, AtomicBoolean cancelled, Utilities.Callback<TLObject> done) {
        if (SolegramHiddenChats.isHidden(account, id)) {
            done.run(null);
            return;
        }
        findLocally(account, id, known -> {
            if (cancelled.get() || known != null && !partial(account, known)) {
                done.run(known);
                return;
            }
            // with no connection nobody answers: then what is known in part is opened after all
            final boolean[] over = {false};
            final Utilities.Callback<TLObject> end = peer -> {
                if (!over[0]) {
                    over[0] = true;
                    done.run(peer);
                }
            };
            if (known != null) {
                AndroidUtilities.runOnUIThread(() -> end.run(known), 10_000);
            }
            final boolean person = known instanceof TLGen_User || known == null && id > 0;
            final boolean channel = !(known instanceof TLGen_User);
            final Utilities.Callback<TLObject> bySight = best -> {
                if (cancelled.get() || best != null && !partial(account, best)) {
                    end.run(best);
                    return;
                }
                new Sightings(account, Math.abs(id), person, channel, cancelled, seen -> end.run(seen != null ? seen : best)).start();
            };
            final Utilities.Callback<TLObject> byName = asked -> {
                final TLObject best = asked != null ? asked : known;
                if (cancelled.get() || best == null || !partial(account, best)) {
                    bySight.run(best);
                } else {
                    askByName(account, best, named -> bySight.run(named != null ? named : best));
                }
            };
            final long access = known instanceof TLGen_User ? ((TLGen_User) known).access_hash : known instanceof TLGen_Chat ? ((TLGen_Chat) known).access_hash : 0;
            if (!person) {
                askChannel(account, Math.abs(id), access, byName);
                return;
            }
            askUser(account, id, access, user -> {
                if (user != null || !channel || cancelled.get()) {
                    byName.run(user);
                } else {
                    askChannel(account, id, 0, byName);
                }
            });
        });
    }

    private static void askByName(int account, TLObject peer, Utilities.Callback<TLObject> done) {
        final String name = peer instanceof TLGen_User ? UserObject.getPublicUsername((TLGen_User) peer) : ChatObject.getPublicUsername((TLGen_Chat) peer);
        if (TextUtils.isEmpty(name)) {
            done.run(null);
            return;
        }
        final MessagesController mc = MessagesController.getInstance(account);
        final long id = idOf(peer);
        mc.getUserNameResolver().resolve(name, null, true, peerId ->
            done.run(peerId == null || peerId != id ? null : visible(account, mc.getUserOrChat(id))));
    }

    /**
     * Looks through the messages on this phone for ones that name the peer (its author, whose message was forwarded, a
     * mention) and asks Telegram for the peer with one of them. Goes chat by chat, so the database is never held for long.
     */
    private static final class Sightings implements Runnable {
        private static final int MAX_CHATS = 500, MAX_MESSAGES = 3000, MAX_FOUND = 6, IN_CHAT = 2;
        private static final long MAX_TIME = 5000;

        private final int account;
        private final long id;
        private final boolean person, channel;
        private final AtomicBoolean cancelled;
        private final Utilities.Callback<TLObject> done;
        private final MessagesStorage storage;
        private final String needle;
        private final long until = SystemClock.elapsedRealtime() + MAX_TIME;
        private ArrayList<Long> chats; // null = not read yet
        private int next;
        private final ArrayList<long[]> found = new ArrayList<>(); // {chat, message}

        Sightings(int account, long id, boolean person, boolean channel, AtomicBoolean cancelled, Utilities.Callback<TLObject> done) {
            this.account = account;
            this.id = id;
            this.person = person;
            this.channel = channel;
            this.cancelled = cancelled;
            this.done = done;
            storage = MessagesStorage.getInstance(account);
            // an id inside a stored message: 8 bytes, the low one first
            final StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(String.format(Locale.US, "%02X", (id >> (8 * i)) & 0xFF));
            }
            needle = hex.toString();
        }

        void start() {
            storage.getStorageQueue().postRunnable(this);
        }

        /** One step on the storage's thread: the list of chats, then one chat a step. */
        @Override
        public void run() {
            SQLiteCursor cursor = null;
            try {
                if (chats == null) {
                    chats = new ArrayList<>();
                    cursor = storage.getDatabase().queryFinalized(String.format(Locale.US, "SELECT did FROM dialogs ORDER BY date DESC LIMIT %d", MAX_CHATS));
                    while (cursor.next()) {
                        final long did = cursor.longValue(0);
                        if (did != -id && (DialogObject.isUserDialog(did) || DialogObject.isChatDialog(did))) {
                            chats.add(did);
                        }
                    }
                } else if (next < chats.size()) {
                    final long did = chats.get(next++);
                    cursor = storage.getDatabase().queryFinalized(String.format(Locale.US,
                        "SELECT mid FROM (SELECT mid, data FROM messages_v2 WHERE uid = %d AND mid > 0 ORDER BY mid DESC LIMIT %d) WHERE instr(data, X'%s') > 0 LIMIT %d",
                        did, MAX_MESSAGES, needle, IN_CHAT));
                    while (cursor.next()) {
                        found.add(new long[]{did, cursor.intValue(0)});
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                }
            }
            if (!cancelled.get() && found.size() < MAX_FOUND && next < chats.size() && SystemClock.elapsedRealtime() < until) {
                storage.getStorageQueue().postRunnable(this);
                return;
            }
            // the chats themselves, to tell Telegram where it was
            final ArrayList<TLObject> where = new ArrayList<>();
            for (long[] f : found) {
                where.add(f[0] > 0 ? storage.getUser(f[0]) : storage.getChat(-f[0]));
            }
            AndroidUtilities.runOnUIThread(() -> {
                final MessagesController mc = MessagesController.getInstance(account);
                for (TLObject peer : where) {
                    if (peer instanceof TLGen_User) {
                        mc.putUser((TLGen_User) peer, true);
                    } else if (peer instanceof TLGen_Chat) {
                        mc.putChat((TLGen_Chat) peer, true);
                    }
                }
                ask(0, person);
            });
        }

        private void ask(int i, boolean asPerson) {
            if (cancelled.get()) {
                done.run(null);
                return;
            }
            if (i >= found.size()) {
                if (asPerson && channel && !found.isEmpty()) {
                    ask(0, false);
                } else {
                    done.run(null);
                }
                return;
            }
            final long did = found.get(i)[0];
            final int mid = (int) found.get(i)[1];
            if (SolegramHiddenChats.isHidden(account, did)) {
                ask(i + 1, asPerson);
                return;
            }
            final Utilities.Callback<TLObject> next = peer -> {
                if (peer == null) {
                    ask(i + 1, asPerson);
                    return;
                }
                if (!partial(account, peer)) {
                    done.run(peer);
                    return;
                }
                // still given in part, but now it is known where they can be seen: requests name that message. Only once
                // the database has saved the peer as it came (it writes this very object on its own thread)
                storage.getStorageQueue().postRunnable(() -> AndroidUtilities.runOnUIThread(() -> {
                    if (peer instanceof TLGen_User) {
                        ((TLGen_User) peer).access_hash = 0;
                        ((TLGen_User) peer).fromMessageDialogId = did;
                        ((TLGen_User) peer).fromMessageId = mid;
                    } else if (peer instanceof TLGen_Chat) {
                        ((TLGen_Chat) peer).access_hash = 0;
                        ((TLGen_Chat) peer).fromMessageDialogId = did;
                        ((TLGen_Chat) peer).fromMessageId = mid;
                    }
                    done.run(peer);
                }));
            };
            final TLGen_InputPeer where = MessagesController.getInstance(account).getInputPeer(did);
            if (asPerson) {
                final TLGen_InputUser_inputUserFromMessage input = new TLGen_InputUser_inputUserFromMessage();
                input.peer = where;
                input.msg_id = mid;
                input.user_id = id;
                askUser(account, id, input, next);
            } else {
                final TLGen_InputChannel_inputChannelFromMessage input = new TLGen_InputChannel_inputChannelFromMessage();
                input.peer = where;
                input.msg_id = mid;
                input.channel_id = id;
                askChannel(account, id, input, next);
            }
        }
    }
    // endregion

    /** Opens the profile behind an id, or says plainly that Telegram does not give it. */
    public static void openProfile(BaseFragment from, long id) {
        openProfile(from, id, String.valueOf(id));
    }

    /** label: the id as the person wrote it. */
    public static void openProfile(BaseFragment from, long id, String label) {
        if (from == null || from.getParentActivity() == null || id == 0) {
            return;
        }
        final int account = from.getCurrentAccount();
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AlertDialog progress = new AlertDialog(from.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setOnCancelListener(d -> cancelled.set(true));
        progress.showDelayed(250);
        findForProfile(account, id, cancelled, peer -> {
            progress.dismiss();
            if (cancelled.get() || from.getParentActivity() == null) {
                return;
            }
            if (peer == null) {
                new AlertDialog.Builder(from.getParentActivity(), from.getResourceProvider())
                    .setTitle("ID " + label)
                    .setMessage(LocaleController.getString(id > 0 ? R.string.SG_ProfileByIdNone : R.string.SG_ProfileByIdNoneChat))
                    .setPositiveButton(LocaleController.getString(R.string.OK), null)
                    .show();
                return;
            }
            from.presentFragment(new ProfileActivity(profileArgs(account, idOf(peer))));
        });
    }

    /** What a profile screen needs to show this peer (negative = a group or channel). */
    public static Bundle profileArgs(int account, long id) {
        final Bundle args = new Bundle();
        if (id > 0) {
            args.putLong("user_id", id);
            if (id == UserConfig.getInstance(account).getClientUserId()) {
                args.putBoolean("my_profile", true);
            }
        } else {
            args.putLong("chat_id", -id);
        }
        return args;
    }
}
