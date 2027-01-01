/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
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

    private static final Pattern ID = Pattern.compile("(?:id\\s*:?\\s*)?([-−–]?)(\\d{5,13})", Pattern.CASE_INSENSITIVE);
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
        if (TextUtils.isEmpty(text) || text.length() > 24) {
            return 0;
        }
        final Matcher m = ID.matcher(text.toString().trim());
        if (!m.matches()) {
            return 0;
        }
        final long n = Long.parseLong(m.group(2));
        if (n == 0) {
            return 0;
        }
        if (n > CHANNEL_SHIFT) {
            return -(n - CHANNEL_SHIFT);
        }
        return m.group(1).isEmpty() ? n : -n;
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
        return peer instanceof TLRPC.User ? ((TLRPC.User) peer).id : peer instanceof TLRPC.Chat ? -((TLRPC.Chat) peer).id : 0;
    }

    /** What this phone knows: memory at once, else the database (then the callback comes later); null = nothing. */
    public static void findLocally(int account, long id, Utilities.Callback<TLObject> done) {
        final TLObject loaded = inMemory(account, id);
        if (loaded != null) {
            done.run(visible(account, loaded));
            return;
        }
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            final TLRPC.User user = id > 0 ? storage.getUser(id) : null;
            final TLRPC.Chat chat = user == null ? storage.getChat(Math.abs(id)) : null;
            AndroidUtilities.runOnUIThread(() -> {
                final MessagesController mc = MessagesController.getInstance(account);
                if (user != null) {
                    mc.putUser(user, true);
                } else if (chat != null) {
                    mc.putChat(chat, true);
                }
                done.run(visible(account, user != null ? user : chat));
            });
        });
    }

    private static TLObject inMemory(int account, long id) {
        final MessagesController mc = MessagesController.getInstance(account);
        final TLRPC.User user = id > 0 ? mc.getUser(id) : null;
        return user != null ? user : mc.getChat(Math.abs(id));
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
                askUser(account, target.id, done);
            } else {
                askChannel(account, -target.id, done);
            }
        });
    }

    private static void askUser(int account, long id, Utilities.Callback<TLObject> done) {
        final TLRPC.TL_users_getUsers req = new TLRPC.TL_users_getUsers();
        final TLRPC.TL_inputUser input = new TLRPC.TL_inputUser();
        input.user_id = id; // without an access hash: Telegram knows whether this account has met them
        req.id.add(input);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof Vector) {
                for (Object o : ((Vector<?>) response).objects) {
                    if (o instanceof TLRPC.User && !(o instanceof TLRPC.TL_userEmpty) && ((TLRPC.User) o).id == id) {
                        final TLRPC.User user = (TLRPC.User) o;
                        final ArrayList<TLRPC.User> users = new ArrayList<>(Collections.singletonList(user));
                        MessagesController.getInstance(account).putUsers(users, false);
                        MessagesStorage.getInstance(account).putUsersAndChats(users, null, true, true);
                        done.run(visible(account, user));
                        return;
                    }
                }
            }
            askChannel(account, id, done); // maybe a channel's id copied without its minus
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static void askChannel(int account, long id, Utilities.Callback<TLObject> done) {
        final TLRPC.TL_channels_getChannels req = new TLRPC.TL_channels_getChannels();
        final TLRPC.TL_inputChannel input = new TLRPC.TL_inputChannel();
        input.channel_id = id;
        req.id.add(input);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            final TLRPC.Chat chat = takeChat(account, response, id);
            if (chat != null) {
                done.run(visible(account, chat));
                return;
            }
            final TLRPC.TL_messages_getChats basic = new TLRPC.TL_messages_getChats();
            basic.id.add(id);
            ConnectionsManager.getInstance(account).sendRequest(basic, (response2, error2) -> AndroidUtilities.runOnUIThread(() ->
                done.run(visible(account, takeChat(account, response2, id)))), ConnectionsManager.RequestFlagFailOnServerErrors);
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static TLRPC.Chat takeChat(int account, TLObject response, long id) {
        if (!(response instanceof TLRPC.messages_Chats)) {
            return null;
        }
        for (TLRPC.Chat chat : ((TLRPC.messages_Chats) response).chats) {
            if (chat != null && chat.id == id && !(chat instanceof TLRPC.TL_chatEmpty)) {
                final ArrayList<TLRPC.Chat> chats = new ArrayList<>(Collections.singletonList(chat));
                MessagesController.getInstance(account).putChats(chats, false);
                MessagesStorage.getInstance(account).putUsersAndChats(null, chats, true, true);
                return chat;
            }
        }
        return null;
    }

    /** Opens the profile behind an id, or says plainly that Telegram does not give it. */
    public static void openProfile(BaseFragment from, long id) {
        if (from == null || from.getParentActivity() == null || id == 0) {
            return;
        }
        final int account = from.getCurrentAccount();
        final boolean[] cancelled = {false};
        final AlertDialog progress = new AlertDialog(from.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        progress.setOnCancelListener(d -> cancelled[0] = true);
        progress.showDelayed(250);
        find(account, new Target(id, null), peer -> {
            progress.dismiss();
            if (cancelled[0] || from.getParentActivity() == null) {
                return;
            }
            if (peer == null) {
                new AlertDialog.Builder(from.getParentActivity(), from.getResourceProvider())
                    .setTitle("ID " + id)
                    .setMessage(LocaleController.getString(id > 0 ? R.string.SG_ProfileByIdNone : R.string.SG_ProfileByIdNoneChat))
                    .setPositiveButton(LocaleController.getString(R.string.OK), null)
                    .show();
                return;
            }
            final Bundle args = new Bundle();
            if (peer instanceof TLRPC.User) {
                args.putLong("user_id", ((TLRPC.User) peer).id);
                if (((TLRPC.User) peer).id == UserConfig.getInstance(account).getClientUserId()) {
                    args.putBoolean("my_profile", true);
                }
            } else {
                args.putLong("chat_id", ((TLRPC.Chat) peer).id);
            }
            from.presentFragment(new ProfileActivity(args));
        });
    }
}
