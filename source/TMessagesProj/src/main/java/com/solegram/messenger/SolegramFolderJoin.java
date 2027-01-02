/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;

/**
 * Joins chats of a shared folder (t.me/addlist/…) one by one, without adding the folder. Only public chats can be
 * joined this way: Telegram lets a private chat of a folder link in only together with the folder itself
 * (chatlists.joinChatlistInvite), so those are counted apart and told honestly. One run at a time; it keeps going when
 * the sheet is closed.
 */
public final class SolegramFolderJoin {

    private static final long GAP_MS = 700;
    /** A longer wait Telegram asks for (FLOOD_WAIT, seconds) ends the run. */
    private static final int MAX_WAIT_S = 60;

    public static final class Result {
        /** Joined; requests to join sent (the admins decide); private: only with the folder; not joined for another reason. */
        public int joined, requested, closed, failed;
        /** Telegram asked to wait too long: the rest was not tried. */
        public boolean wait;
        /** The account is in too many channels already: the rest was not tried. */
        @Nullable
        public TLRPC.TL_error limit;

        /** What happened, a line per kind. */
        public CharSequence text() {
            final ArrayList<String> lines = new ArrayList<>();
            if (joined > 0) {
                lines.add(formatString(R.string.SG_FolderJoinDone, joined));
            }
            if (requested > 0) {
                lines.add(formatString(R.string.SG_FolderJoinRequests, requested));
            }
            if (closed > 0) {
                lines.add(joined + requested + failed == 0 && !wait && limit == null ? getString(R.string.SG_FolderJoinPrivateOnly)
                    : formatString(R.string.SG_FolderJoinPrivate, closed));
            }
            if (failed > 0) {
                lines.add(formatString(R.string.SG_FolderJoinFailed, failed));
            }
            if (wait) {
                lines.add(getString(R.string.SG_FolderJoinWait));
            }
            return TextUtils.join("\n", lines);
        }
    }

    public interface Listener {
        void onProgress(int done, int total);

        void onFinished(Result result);
    }

    private static boolean running;

    private final int account;
    private final ArrayList<Long> ids;
    private final Listener listener;
    private final Result result = new Result();
    private int index;
    private int waits;

    private SolegramFolderJoin(int account, ArrayList<Long> ids, Listener listener) {
        this.account = account;
        this.ids = ids;
        this.listener = listener;
    }

    /**
     * Whether a chat the user is not in can be opened and joined by itself: it has a public link (or is a group open by
     * its place / its channel). Basic groups and private channels are not.
     */
    public static boolean canJoinAlone(@Nullable TLGen_Chat chat) {
        return ChatObject.isChannel(chat) && !(chat instanceof TLGen_Chat_channelForbidden)
            && (ChatObject.isPublic(chat) || chat.has_geo || chat.has_link && chat.megagroup);
    }

    /** Joins the chats (their ids, positive). False: another run is not over yet. UI thread, as the listener. */
    public static boolean start(int account, ArrayList<Long> chatIds, Listener listener) {
        if (running) {
            return false;
        }
        running = true;
        new SolegramFolderJoin(account, new ArrayList<>(chatIds), listener).step();
        return true;
    }

    private void step() {
        final MessagesController mc = MessagesController.getInstance(account);
        // (chats that need no request are passed at once)
        while (index < ids.size()) {
            final TLGen_Chat chat = mc.getChat(ids.get(index));
            if (chat != null && !ChatObject.isNotInChat(chat)) {
                index++; // joined meanwhile (on its own screen)
                result.joined++;
            } else if (chat != null && canJoinAlone(chat)) {
                break;
            } else {
                index++;
                result.closed++;
            }
        }
        listener.onProgress(index, ids.size());
        if (index >= ids.size()) {
            finish();
            return;
        }
        final long chatId = ids.get(index);
        final TLMethod_channels_joinChannel req = new TLMethod_channels_joinChannel();
        req.channel = MessagesController.getInputChannel(mc.getChat(chatId));
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error == null) {
                joined(chatId, response);
            }
            AndroidUtilities.runOnUIThread(() -> answer(chatId, response, error));
        });
    }

    /** The joined chat reaches the chat list, as after Telegram's own «Join». Any thread. */
    private void joined(long chatId, TLObject response) {
        if (!(response instanceof TLGen_messages_ChatInviteJoinResult_chatInviteJoinResultOk)) {
            return;
        }
        try {
            final MessagesController mc = MessagesController.getInstance(account);
            final TLGen_Updates updates = ((TLGen_messages_ChatInviteJoinResult_chatInviteJoinResultOk) response).updates;
            boolean hasJoinMessage = false;
            for (int a = 0; a < updates.updates.size(); a++) {
                final TLGen_Update u = updates.updates.get(a);
                if (u instanceof TLGen_Update_updateNewChannelMessage
                    && ((TLGen_Update_updateNewChannelMessage) u).message.action instanceof TLGen_MessageAction_messageActionChatAddUser) {
                    hasJoinMessage = true;
                    break;
                }
            }
            mc.processUpdates(updates, false);
            if (!hasJoinMessage) {
                mc.generateJoinMessage(chatId, true);
            }
            AndroidUtilities.runOnUIThread(() -> mc.loadFullChat(chatId, 0, true), 1000);
            MessagesStorage.getInstance(account).updateDialogsWithDeletedMessages(-chatId, chatId, new ArrayList<>(), null);
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    private void answer(long chatId, TLObject response, @Nullable TLRPC.TL_error error) {
        if (error == null) {
            if (response instanceof TLGen_messages_ChatInviteJoinResult_chatInviteJoinResultOk) {
                result.joined++;
            } else {
                result.failed++; // a guard bot wants the person checked first: that is done on the chat's own screen
            }
            next(GAP_MS);
            return;
        }
        final String text = error.text == null ? "" : error.text;
        if (text.startsWith("FLOOD_WAIT")) {
            final int seconds = Utilities.parseInt(text);
            if (seconds > MAX_WAIT_S || ++waits > 3) {
                result.wait = true;
                finish();
            } else {
                AndroidUtilities.runOnUIThread(this::step, (Math.max(1, seconds) + 1) * 1000L); // the same chat again
            }
            return;
        }
        switch (text) {
            case "CHANNELS_TOO_MUCH":
                result.limit = error;
                finish();
                return;
            case "USER_ALREADY_PARTICIPANT":
                result.joined++;
                break;
            case "INVITE_REQUEST_SENT":
                result.requested++;
                // the chat's own screen shows «request sent» then (as after its button)
                MessagesController.getNotificationsSettings(account).edit().putLong("dialog_join_requested_time_" + -chatId, System.currentTimeMillis()).apply();
                break;
            case "CHANNEL_PRIVATE":
            case "CHANNEL_PUBLIC_GROUP_NA":
                result.closed++;
                break;
            default:
                FileLog.e("solegram folder join: " + text);
                result.failed++;
                break;
        }
        next(GAP_MS);
    }

    private void next(long delay) {
        index++;
        if (index >= ids.size()) {
            delay = 0;
        }
        AndroidUtilities.runOnUIThread(this::step, delay);
    }

    private void finish() {
        running = false;
        listener.onFinished(result);
    }
}
