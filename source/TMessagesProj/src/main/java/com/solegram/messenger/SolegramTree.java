/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A New Year tree the people of a chat decorate together (in the New Year season only).
 *
 * The tree lives in the chat itself: every change is a small silent message — a visible line for other apps
 * («🎄 … #SolegramTree») and the change after it, invisible: U+2060, then the bytes as variation selectors
 * (U+FE00..FE0F, one per half byte). Solegram hides those messages and builds the tree from them: ornaments by id, the
 * last change wins. A photo ornament is a photo message whose caption carries the change (the photo is the ornament).
 */
public final class SolegramTree {

    private static final char START = '\u2060';
    private static final int MAGIC = 0xE7, VERSION = 1;
    public static final String HASHTAG = "#SolegramTree";

    public static final int KIND_EMOJI = 1, KIND_CUSTOM = 2, KIND_STICKER = 3, KIND_PHOTO = 4;
    private static final int OP_PUT = 1, OP_REMOVE = 2, OP_HELLO = 3;
    public static final int MAX_ORNAMENTS = 80;

    /** One toy on the tree: where (0..1 of the tree's box), how big (part of the box's width), turned how far. */
    public static final class Ornament {
        public int id;
        public int kind;
        public float x, y, size, rot;
        public String emoji;
        public long docId, setId, setHash;
        @Nullable
        public TLRPC.Photo photo;
        public long author;

        public Ornament copy() {
            final Ornament o = new Ornament();
            o.id = id;
            o.kind = kind;
            o.x = x;
            o.y = y;
            o.size = size;
            o.rot = rot;
            o.emoji = emoji;
            o.docId = docId;
            o.setId = setId;
            o.setHash = setHash;
            o.photo = photo;
            o.author = author;
            return o;
        }

        boolean sameAs(Ornament o) {
            return o != null && o.kind == kind && Math.abs(o.x - x) < 0.002f && Math.abs(o.y - y) < 0.002f
                && Math.abs(o.size - size) < 0.002f && Math.abs(o.rot - rot) < 0.5f && TextUtils.equals(o.emoji, emoji) && o.docId == docId;
        }
    }

    /** A chat's tree: its ornaments in drawing order (the last changed on top). */
    public static final class Tree {
        public final long dialogId;
        public final LinkedHashMap<Integer, Ornament> ornaments = new LinkedHashMap<>();
        public boolean exists;
        boolean loaded, loading;
        final HashSet<Integer> applied = new HashSet<>();
        /** When each ornament was last changed (message date, then id): an older change never wins. */
        final HashMap<Integer, Long> stamps = new HashMap<>();
        final ArrayList<MessageObject> waiting = new ArrayList<>();

        Tree(long dialogId) {
            this.dialogId = dialogId;
        }

        public ArrayList<Ornament> list() {
            return new ArrayList<>(ornaments.values());
        }
    }

    public interface Listener {
        void onTreeChanged(int account, long dialogId);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    @SuppressWarnings("unchecked")
    private static final HashMap<Long, Tree>[] trees = new HashMap[UserConfig.MAX_ACCOUNT_COUNT];

    private SolegramTree() {
    }

    public static void addListener(Listener l) {
        listeners.addIfAbsent(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** The tree is a New Year thing: it exists only in the season (7 December – 17 January). */
    public static boolean available() {
        return SolegramNewYear.season();
    }

    // region Marks

    /** Whether a message's text / caption carries a tree change (cheap; called for every message made). */
    public static boolean isAction(@Nullable String text) {
        if (text == null || text.length() < 3) {
            return false;
        }
        final int at = text.lastIndexOf(START);
        return at >= 0 && at + 2 < text.length() && text.charAt(at + 1) == (char) (0xFE00 + (MAGIC >> 4)) && text.charAt(at + 2) == (char) (0xFE00 + (MAGIC & 15));
    }

    /** A push's text of a tree change (the invisible part may be cut there): «🎄 … #SolegramTree». */
    public static boolean looksLikeAction(@Nullable CharSequence text) {
        if (text == null || text.length() < 4) {
            return false;
        }
        final String s = text.toString();
        return s.contains("\uD83C\uDF84") && s.contains(HASHTAG);
    }

    private static String mark(byte[] data) {
        final StringBuilder sb = new StringBuilder(data.length * 2 + 3);
        sb.append(START);
        for (byte b : data) {
            sb.append((char) (0xFE00 + ((b >> 4) & 15)));
            sb.append((char) (0xFE00 + (b & 15)));
        }
        return sb.toString();
    }

    @Nullable
    private static byte[] readMark(String text) {
        final int at = text.lastIndexOf(START);
        if (at < 0) {
            return null;
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = at + 1;
        while (i + 1 < text.length()) {
            final int hi = text.charAt(i) - 0xFE00, lo = text.charAt(i + 1) - 0xFE00;
            if (hi < 0 || hi > 15 || lo < 0 || lo > 15) {
                break;
            }
            out.write(hi << 4 | lo);
            i += 2;
        }
        return out.size() > 2 ? out.toByteArray() : null;
    }

    private static final class W {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();

        void u8(int v) {
            b.write(v & 0xFF);
        }

        void u16(int v) {
            u8(v >> 8);
            u8(v);
        }

        void u32(int v) {
            u16(v >>> 16);
            u16(v);
        }

        void i64(long v) {
            u32((int) (v >>> 32));
            u32((int) v);
        }
    }

    private static final class Rd {
        final byte[] d;
        int p;

        Rd(byte[] d) {
            this.d = d;
        }

        int u8() {
            if (p >= d.length) {
                throw new IndexOutOfBoundsException();
            }
            return d[p++] & 0xFF;
        }

        int u16() {
            return u8() << 8 | u8();
        }

        int u32() {
            return u16() << 16 | u16();
        }

        long i64() {
            return ((long) u32() << 32) | (u32() & 0xFFFFFFFFL);
        }
    }

    private static int q(float v, float max) {
        return Math.max(0, Math.min(65535, Math.round(v / max * 65535)));
    }

    private static byte[] encode(ArrayList<Ornament> puts, ArrayList<Integer> removes, boolean hello) {
        final W w = new W();
        w.u8(MAGIC);
        w.u8(VERSION);
        w.u8((hello ? 1 : 0) + puts.size() + removes.size());
        if (hello) {
            w.u8(OP_HELLO);
        }
        for (Ornament o : puts) {
            w.u8(OP_PUT);
            w.u32(o.id);
            w.u8(o.kind);
            w.u16(q(o.x, 1f));
            w.u16(q(o.y, 1f));
            w.u16(q(o.size, 1f));
            w.u16(q(((o.rot % 360) + 360) % 360, 360f));
            if (o.kind == KIND_EMOJI) {
                // at most 32 bytes, cut between characters
                String em = o.emoji == null ? "" : o.emoji;
                byte[] e = em.getBytes(StandardCharsets.UTF_8);
                while (e.length > 32 && em.length() > 0) {
                    em = em.substring(0, em.offsetByCodePoints(em.length(), -1));
                    e = em.getBytes(StandardCharsets.UTF_8);
                }
                w.u8(e.length);
                w.b.write(e, 0, e.length);
            } else if (o.kind == KIND_CUSTOM) {
                w.i64(o.docId);
            } else if (o.kind == KIND_STICKER) {
                w.i64(o.docId);
                w.i64(o.setId);
                w.i64(o.setHash);
            }
        }
        for (Integer id : removes) {
            w.u8(OP_REMOVE);
            w.u32(id);
        }
        return w.b.toByteArray();
    }

    /** Applies one message's changes to the tree. False: not a valid tree message. */
    private static long stampOf(TLRPC.Message msg) {
        return ((long) msg.date << 31) | (msg.id > 0 ? msg.id : Integer.MAX_VALUE);
    }

    /** Whether a change stamped {@code stamp} may change ornament {@code id} (and remembers it when so). */
    private static boolean newer(Tree t, int id, long stamp) {
        final Long prev = t.stamps.get(id);
        if (prev != null && prev > stamp) {
            return false;
        }
        t.stamps.put(id, stamp);
        return true;
    }

    private static boolean apply(Tree t, MessageObject m) {
        final TLRPC.Message msg = m.messageOwner;
        if (msg == null || msg.message == null || msg.fwd_from != null) {
            return false; // a forwarded copy belongs to another chat's tree
        }
        final long stamp = stampOf(msg);
        final byte[] data = readMark(msg.message);
        if (data == null) {
            return false;
        }
        try {
            final Rd r = new Rd(data);
            if (r.u8() != MAGIC || r.u8() != VERSION) {
                return false;
            }
            final int n = r.u8();
            for (int i = 0; i < n; i++) {
                final int op = r.u8();
                if (op == OP_HELLO) {
                    t.exists = true;
                } else if (op == OP_PUT) {
                    final Ornament o = new Ornament();
                    o.id = r.u32();
                    o.kind = r.u8();
                    o.x = r.u16() / 65535f;
                    o.y = r.u16() / 65535f;
                    o.size = Math.max(0.04f, Math.min(0.6f, r.u16() / 65535f));
                    o.rot = r.u16() / 65535f * 360f;
                    o.author = m.getFromChatId();
                    if (o.kind == KIND_EMOJI) {
                        final int len = r.u8();
                        if (len > 32 || r.p + len > data.length) {
                            return false;
                        }
                        o.emoji = new String(data, r.p, len, StandardCharsets.UTF_8);
                        r.p += len;
                    } else if (o.kind == KIND_CUSTOM) {
                        o.docId = r.i64();
                    } else if (o.kind == KIND_STICKER) {
                        o.docId = r.i64();
                        o.setId = r.i64();
                        o.setHash = r.i64();
                    } else if (o.kind != KIND_PHOTO) {
                        return false;
                    }
                    if (!newer(t, o.id, stamp)) {
                        continue; // a later change of it is already here
                    }
                    final Ornament was = t.ornaments.remove(o.id);
                    if (o.kind == KIND_PHOTO) {
                        // the photo is the media of the message that put it on; a move keeps it
                        if (msg.media instanceof TLRPC.TL_messageMediaPhoto && msg.media.photo != null) {
                            o.photo = msg.media.photo;
                        } else if (was != null) {
                            o.photo = was.photo;
                        }
                        if (o.photo == null) {
                            continue;
                        }
                    }
                    if (t.ornaments.size() < MAX_ORNAMENTS) {
                        t.ornaments.put(o.id, o);
                    }
                    t.exists = true;
                } else if (op == OP_REMOVE) {
                    final int id = r.u32();
                    if (newer(t, id, stamp)) {
                        t.ornaments.remove(id);
                    }
                    t.exists = true;
                } else {
                    break; // a newer kind of change: the rest is unknown
                }
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }
    // endregion

    // region The trees

    private static synchronized HashMap<Long, Tree> of(int account) {
        if (trees[account] == null) {
            trees[account] = new HashMap<>();
        }
        return trees[account];
    }

    /** The chat's tree (loads it from the chat once). */
    public static Tree get(int account, long dialogId) {
        Tree t = of(account).get(dialogId);
        if (t == null) {
            t = new Tree(dialogId);
            of(account).put(dialogId, t);
        }
        if (!t.loaded && !t.loading && available() && !org.telegram.messenger.DialogObject.isEncryptedDialog(dialogId)) {
            load(account, t);
        }
        return t;
    }

    /** Tree messages of a chat (new ones, loaded ones): the tree follows them. Called on the UI thread. */
    public static void feed(int account, long dialogId, ArrayList<MessageObject> list) {
        if (list == null || list.isEmpty() || !available()) {
            return;
        }
        final Tree t = of(account).get(dialogId);
        if (t == null) {
            // not looked at yet: it will be read from the chat when it is
            boolean any = false;
            for (MessageObject m : list) {
                any |= m != null && m.sgTreeAction;
            }
            if (any) {
                final Tree n = new Tree(dialogId);
                of(account).put(dialogId, n);
                load(account, n);
            }
            return;
        }
        boolean changed = false;
        for (MessageObject m : list) {
            if (m == null || !m.sgTreeAction) {
                continue;
            }
            if (t.loading) {
                t.waiting.add(m);
                continue;
            }
            if (m.getId() > 0 && !t.applied.add(m.getId())) {
                continue;
            }
            changed |= apply(t, m);
        }
        if (changed) {
            notifyChanged(account, dialogId);
        }
    }

    private static void notifyChanged(int account, long dialogId) {
        for (Listener l : listeners) {
            l.onTreeChanged(account, dialogId);
        }
    }

    private static int seasonStart() {
        final Calendar c = Calendar.getInstance();
        final int year = c.get(Calendar.MONTH) == Calendar.JANUARY ? c.get(Calendar.YEAR) - 1 : c.get(Calendar.YEAR);
        c.clear();
        c.set(year, Calendar.DECEMBER, 1);
        return (int) (c.getTimeInMillis() / 1000);
    }

    /** Finds the chat's tree messages of this season (up to 5 pages), oldest first. */
    private static void load(int account, Tree t) {
        t.loading = true;
        final ArrayList<TLRPC.Message> found = new ArrayList<>();
        loadPage(account, t, 0, 0, found);
    }

    private static void loadPage(int account, Tree t, int offsetId, int page, ArrayList<TLRPC.Message> found) {
        final TLRPC.InputPeer peer = MessagesController.getInstance(account).getInputPeer(t.dialogId);
        if (peer == null || peer instanceof TLRPC.TL_inputPeerEmpty) {
            finishLoad(account, t, found);
            return;
        }
        final TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = peer;
        req.q = HASHTAG;
        req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
        req.min_date = seasonStart();
        req.offset_id = offsetId;
        req.limit = 100;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.messages_Messages) {
                final TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                MessagesController.getInstance(account).putUsers(res.users, false);
                MessagesController.getInstance(account).putChats(res.chats, false);
                found.addAll(res.messages);
                int minId = Integer.MAX_VALUE;
                for (TLRPC.Message m : res.messages) {
                    minId = Math.min(minId, m.id);
                }
                if (res.messages.size() >= 100 && page < 4 && minId != Integer.MAX_VALUE) {
                    loadPage(account, t, minId, page + 1, found);
                    return;
                }
            }
            finishLoad(account, t, found);
        }));
    }

    private static void finishLoad(int account, Tree t, ArrayList<TLRPC.Message> found) {
        found.sort((a, b) -> Integer.compare(a.id, b.id));
        for (TLRPC.Message msg : found) {
            if (msg == null || !isAction(msg.message) || !t.applied.add(msg.id)) {
                continue;
            }
            try {
                apply(t, new MessageObject(account, msg, false, false));
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        t.loading = false;
        t.loaded = true;
        final ArrayList<MessageObject> later = new ArrayList<>(t.waiting);
        t.waiting.clear();
        for (MessageObject m : later) {
            if (m.getId() <= 0 || t.applied.add(m.getId())) {
                apply(t, m);
            }
        }
        notifyChanged(account, t.dialogId);
    }
    // endregion

    // region Changes from this phone

    public static int newId() {
        return Utilities_random() & 0x7FFFFFFF;
    }

    private static int Utilities_random() {
        return org.telegram.messenger.Utilities.random.nextInt();
    }

    /**
     * Sends what changed (the editor's result) to the chat as one silent message, and puts it on the tree here at once.
     * Photos go as separate photo messages (the photo is the ornament).
     */
    public static void send(int account, long dialogId, ArrayList<Ornament> before, ArrayList<Ornament> after, boolean hello) {
        final HashMap<Integer, Ornament> old = new HashMap<>();
        for (Ornament o : before) {
            old.put(o.id, o);
        }
        final ArrayList<Ornament> puts = new ArrayList<>();
        final ArrayList<Integer> removes = new ArrayList<>();
        final HashSet<Integer> now = new HashSet<>();
        for (Ornament o : after) {
            now.add(o.id);
            final Ornament was = old.get(o.id);
            if (!o.sameAs(was)) {
                puts.add(o);
            }
        }
        for (Ornament o : before) {
            if (!now.contains(o.id)) {
                removes.add(o.id);
            }
        }
        // new photos: each its own photo message (path kept in the ornament's emoji field while editing)
        final ArrayList<Ornament> photos = new ArrayList<>();
        for (int i = puts.size() - 1; i >= 0; i--) {
            final Ornament o = puts.get(i);
            if (o.kind == KIND_PHOTO && o.photo == null) {
                photos.add(o);
                puts.remove(i);
            }
        }
        final Tree t = get(account, dialogId);
        if (!puts.isEmpty() || !removes.isEmpty() || hello) {
            // a message holds up to ~1500 bytes of changes: big edits go in several
            int from = 0;
            boolean first = true;
            while (first || from < puts.size()) {
                final int to = Math.min(puts.size(), from + 24);
                final ArrayList<Ornament> part = new ArrayList<>(puts.subList(from, to));
                final ArrayList<Integer> rem = first ? removes : new ArrayList<>();
                final String text = visibleText(hello && first, !rem.isEmpty() && part.isEmpty()) + " " + HASHTAG + " " + mark(encode(part, rem, hello && first));
                final SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(text, dialogId);
                p.searchLinks = false;
                SendMessagesHelper.getInstance(account).sendMessage(p);
                first = false;
                from = to;
            }
        }
        for (Ornament o : photos) {
            final String path = o.emoji;
            o.emoji = null;
            final ArrayList<Ornament> one = new ArrayList<>();
            one.add(o);
            final String caption = LocaleController.getString(R.string.SG_TreePhotoText) + " " + HASHTAG + " " + mark(encode(one, new ArrayList<>(), false));
            SendMessagesHelper.prepareSendingPhoto(AccountInstance.getInstance(account), path, null, dialogId, null, null, null, caption, null, null, null, 0, null, false, 0, 0, null);
        }
        // here at once (the messages coming back change nothing: the same values; older ones can't undo it)
        final long stampNow = ((long) ConnectionsManager.getInstance(account).getCurrentTime() << 31) | Integer.MAX_VALUE;
        for (Integer id : removes) {
            t.stamps.put(id, stampNow);
            t.ornaments.remove(id);
        }
        for (Ornament o : puts) {
            t.stamps.put(o.id, stampNow);
            t.ornaments.remove(o.id);
            t.ornaments.put(o.id, o.copy());
        }
        t.exists = true;
        notifyChanged(account, dialogId);
    }

    private static String visibleText(boolean hello, boolean removing) {
        if (hello) {
            return LocaleController.getString(R.string.SG_TreeHelloText);
        }
        return LocaleController.getString(removing ? R.string.SG_TreeRemoveText : R.string.SG_TreeUpdateText);
    }
    // endregion

    // region Hidden here, open elsewhere

    private static final String PREFS = "solegram_tree";

    /** The person swiped the chat's tree away (it waits as a small tab at the edge). */
    public static boolean isFolded(long dialogId) {
        return org.telegram.messenger.ApplicationLoader.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getBoolean("fold_" + dialogId, false);
    }

    public static void setFolded(long dialogId, boolean folded) {
        org.telegram.messenger.ApplicationLoader.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putBoolean("fold_" + dialogId, folded).apply();
    }
    // endregion
}
