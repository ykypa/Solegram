package com.solegram.messenger;

import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.Vector;
import org.telegram.tlgen.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Who read my message in a group: Telegram's messages.getMessageReadParticipants (the «seen by» of the message menu),
 * asked for my own read messages as they are shown, kept for a minute, a few requests at a time. The chat shows up to
 * {@link #MAX_SHOWN} of them as small avatars under the bubble (ChatMessageCell), the whole list in SolegramReadersSheet.
 * Telegram answers only in groups up to chat_read_mark_size_threshold members and for a week after sending.
 */
public final class SolegramReadAvatars {

    public static final int MAX_SHOWN = 5;
    private static final long FRESH_MS = 60_000L, ERROR_RETRY_MS = 120_000L;
    private static final int RUNNING_MAX = 2;

    public static final class Entry {
        /** Readers, the earliest first (as Telegram answers), without me. */
        public long[] ids = new long[0];
        public int[] dates = new int[0];
        /** When this list last changed, and which readers came in then (they pop in once). */
        public long changedAt;
        public final HashSet<Long> fresh = new HashSet<>();
        long askedAt;
        boolean loading;
        long retryAt;
        boolean answered;

        public int count() {
            return ids.length;
        }
    }

    public interface Listener {
        void onReadersChanged(String key);
    }

    private static final LinkedHashMap<String, Entry> cache = new LinkedHashMap<String, Entry>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SolegramReadAvatars.Entry> eldest) {
            return size() > 500;
        }
    };
    private static final HashMap<String, ArrayList<Listener>> waiting = new HashMap<>();
    private static final ArrayDeque<Object[]> queue = new ArrayDeque<>();
    private static int running;
    /** Chats whose members were fetched to know the readers' names: when (one request per chat per 10 minutes). */
    private static final HashMap<Long, Long> membersAskedAt = new HashMap<>();
    private static long floodUntil;
    private static boolean floodPumpPosted;

    /** The listener no longer waits for this message (its row shows another one, or went away). */
    public static void forget(String key, Listener listener) {
        if (key == null || listener == null) {
            return;
        }
        final ArrayList<Listener> list = waiting.get(key);
        if (list != null) {
            list.remove(listener);
            if (list.isEmpty()) {
                waiting.remove(key);
            }
        }
    }

    private SolegramReadAvatars() {
    }

    public static String key(int account, MessageObject m) {
        return account + "_" + m.getDialogId() + "_" + m.getId();
    }

    /** Whether Telegram can tell who read this message (my own, read, in a small group, at most a week old). */
    public static boolean eligible(int account, MessageObject m) {
        if (!SolegramConfig.readAvatars || m == null || m.messageOwner == null) {
            return false;
        }
        if (!m.isOutOwner() || !m.isSent() || m.isSending() || m.isSendError() || m.isEditing() || m.isUnread()
                || m.scheduled || m.isSponsored() || m.getId() <= 0) {
            return false;
        }
        if (m.messageOwner.action != null && !(m.messageOwner.action instanceof TLGen_MessageAction_messageActionEmpty)) {
            return false;
        }
        final long dialogId = m.getDialogId();
        if (dialogId >= 0) {
            return false;
        }
        final MessagesController mc = MessagesController.getInstance(account);
        final TLGen_Chat chat = mc.getChat(-dialogId);
        if (chat == null || ChatObject.isChannel(chat) && !chat.megagroup || ChatObject.isMonoForum(chat)) {
            return false;
        }
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        if (now - m.messageOwner.date >= mc.config.chatReadMarkExpirePeriod.get()) {
            return false;
        }
        // the group's size: a basic group's full info often has no participants_count (its list or the chat has it);
        // unknown (0) is let through — Telegram itself refuses a too big group, and the answer is then empty
        final TLGen_ChatFull full = mc.getChatFull(chat.id);
        int members = full != null ? full.participants_count : 0;
        if (members <= 0 && full != null && full.participants != null && full.participants.participants != null) {
            members = full.participants.participants.size();
        }
        if (members <= 0) {
            members = chat.participants_count;
        }
        return members <= 0 || members <= mc.config.chatReadMarkSizeThreshold.get();
    }

    /** What is known now (null = nothing yet). UI thread. */
    public static Entry peek(int account, MessageObject m) {
        return m == null ? null : cache.get(key(account, m));
    }

    /** Asks Telegram when nothing fresh is known; the listener hears once when the readers change. UI thread. */
    public static void want(int account, MessageObject m, Listener listener) {
        if (m == null) {
            return;
        }
        final String k = key(account, m);
        Entry e = cache.get(k);
        final long now = SystemClock.elapsedRealtime();
        if (e == null) {
            e = new Entry();
            cache.put(k, e);
        }
        final boolean ask = !e.loading && now >= e.retryAt && !(e.answered && now - e.askedAt < FRESH_MS);
        // a listener only waits for an answer that is on its way
        if (listener != null && (e.loading || ask)) {
            ArrayList<Listener> list = waiting.get(k);
            if (list == null) {
                waiting.put(k, list = new ArrayList<>());
            }
            if (!list.contains(listener)) {
                list.add(listener);
            }
        }
        if (!ask) {
            return;
        }
        e.loading = true;
        e.askedAt = now;
        queue.add(new Object[]{account, m.getDialogId(), m.getId(), k,
            m.messageOwner.from_id != null ? m.messageOwner.from_id.user_id : 0L});
        pump();
    }

    private static void pump() {
        while (running < RUNNING_MAX && !queue.isEmpty()) {
            final long now = SystemClock.elapsedRealtime();
            if (now < floodUntil) {
                if (!floodPumpPosted) {
                    floodPumpPosted = true;
                    AndroidUtilities.runOnUIThread(() -> {
                        floodPumpPosted = false;
                        pump();
                    }, floodUntil - now + 50);
                }
                return;
            }
            // the newest first; a message nobody waits for any more (scrolled away) is not asked
            final Object[] job = queue.pollLast();
            final String jk = (String) job[3];
            final ArrayList<Listener> l = waiting.get(jk);
            if (l == null || l.isEmpty()) {
                final Entry je = cache.get(jk);
                if (je != null) {
                    je.loading = false;
                    je.askedAt = 0;
                }
                continue;
            }
            running++;
            ask((int) job[0], (long) job[1], (int) job[2], (String) job[3], (long) job[4]);
        }
    }

    private static void ask(int account, long dialogId, int msgId, String k, long fromId) {
        final MessagesController mc = MessagesController.getInstance(account);
        final TLMethod_messages_getMessageReadParticipants req = new TLMethod_messages_getMessageReadParticipants();
        req.peer = mc.getInputPeer(dialogId);
        req.msg_id = msgId;
        if (req.peer == null) {
            finish(k, null, null, false);
            return;
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null || !(response instanceof Vector)) {
                if (error != null && error.text != null && error.text.startsWith("FLOOD_WAIT")) {
                    int s = 30;
                    try {
                        s = Integer.parseInt(error.text.substring(error.text.lastIndexOf('_') + 1));
                    } catch (Throwable ignore) {
                    }
                    floodUntil = SystemClock.elapsedRealtime() + Math.min(600, Math.max(5, s)) * 1000L;
                }
                finish(k, null, null, false);
                return;
            }
            final long self = UserConfig.getInstance(account).getClientUserId();
            final ArrayList<Long> ids = new ArrayList<>();
            final ArrayList<Integer> dates = new ArrayList<>();
            for (Object o : ((Vector) response).objects) {
                long id;
                int date = 0;
                if (o instanceof TLGen_ReadParticipantDate) {
                    id = ((TLGen_ReadParticipantDate) o).user_id;
                    date = ((TLGen_ReadParticipantDate) o).date;
                } else if (o instanceof Long) {
                    id = (Long) o;
                } else {
                    continue;
                }
                if (id <= 0 || id == self || id == fromId || ids.contains(id)) {
                    continue;
                }
                ids.add(id);
                dates.add(date);
            }
            // the readers' names: the members of a small group are usually known; otherwise fetched once
            boolean unknown = false;
            for (long id : ids) {
                if (mc.getUser(id) == null) {
                    unknown = true;
                    break;
                }
            }
            if (unknown) {
                loadMembers(account, -dialogId, () -> finish(k, ids, dates, true));
            } else {
                finish(k, ids, dates, true);
            }
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static void loadMembers(int account, long chatId, Runnable done) {
        final Long at = membersAskedAt.get(chatId);
        final long now = SystemClock.elapsedRealtime();
        if (at != null && now - at < 10 * 60_000L) {
            done.run();
            return;
        }
        membersAskedAt.put(chatId, now);
        final MessagesController mc = MessagesController.getInstance(account);
        final TLGen_Chat chat = mc.getChat(chatId);
        if (ChatObject.isChannel(chat)) {
            final TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
            req.channel = mc.getInputChannel(chatId);
            req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
            req.offset = 0;
            req.limit = mc.config.chatReadMarkSizeThreshold.get();
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (response instanceof TLGen_channels_ChannelParticipants_channelParticipants) {
                    mc.putUsers(((TLGen_channels_ChannelParticipants_channelParticipants) response).users, false);
                }
                done.run();
            }));
        } else {
            final TLMethod_messages_getFullChat req = new TLMethod_messages_getFullChat();
            req.chat_id = chatId;
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (response instanceof TLGen_messages_ChatFull) {
                    mc.putUsers(((TLGen_messages_ChatFull) response).users, false);
                }
                done.run();
            }));
        }
    }

    private static void finish(String k, ArrayList<Long> ids, ArrayList<Integer> dates, boolean ok) {
        running = Math.max(0, running - 1);
        final Entry e = cache.get(k);
        if (e == null) {
            waiting.remove(k);
        } else {
            e.loading = false;
            if (!ok) {
                e.retryAt = SystemClock.elapsedRealtime() + ERROR_RETRY_MS;
                waiting.remove(k);
            } else {
                e.answered = true;
                final long[] newIds = new long[ids.size()];
                final int[] newDates = new int[ids.size()];
                for (int i = 0; i < newIds.length; i++) {
                    newIds[i] = ids.get(i);
                    newDates[i] = dates.get(i);
                }
                if (!java.util.Arrays.equals(newIds, e.ids)) {
                    final HashSet<Long> old = new HashSet<>();
                    for (long id : e.ids) {
                        old.add(id);
                    }
                    e.fresh.clear();
                    for (long id : newIds) {
                        if (!old.contains(id)) {
                            e.fresh.add(id);
                        }
                    }
                    e.ids = newIds;
                    e.dates = newDates;
                    e.changedAt = SystemClock.elapsedRealtime();
                    final ArrayList<Listener> list = waiting.remove(k);
                    if (list != null) {
                        for (Listener l : list) {
                            try {
                                l.onReadersChanged(k);
                            } catch (Throwable t) {
                                org.telegram.messenger.FileLog.e(t);
                            }
                        }
                    }
                } else {
                    e.dates = newDates;
                    waiting.remove(k);
                }
            }
        }
        pump();
    }
}
