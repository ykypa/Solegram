/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.os.SystemClock;
import android.text.TextUtils;
import android.util.SparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;

/**
 * The Feed: recent posts of every channel the user follows, newest first, in one list.
 * Telegram has no such method for regular accounts, so the controller asks each followed channel
 * for its latest posts (a few requests at a time) and merges them. Albums become one post.
 * Loading history does not mark anything as read and does not count views.
 */
public class FeedController {

    public static class Post {
        public long channelId;
        public TLGen_Chat channel;
        /** First message of the post (the album's first item for albums). */
        public MessageObject message;
        /** All messages of an album, in order; a single message otherwise. */
        public final ArrayList<MessageObject> group = new ArrayList<>();
        public int date;
        public String key;
        /** The long text was unfolded by the user. */
        public boolean expanded;
        /** Translation of the text (Solegram translator), shown instead of the original while showTranslated. */
        public String translatedText, translatedSource;
        public boolean showTranslated, translating;
        /** AI summary of the text (Solegram summarizer), shown instead of the original while showSummary. */
        public String summaryText, summarySource;
        public boolean showSummary, summarizing;
        /** From a channel the user doesn't follow: Telegram's «similar channels» to the followed ones. */
        public boolean recommended;
    }

    private static final int CHANNELS_LIMIT = 60;
    private static final int PARALLEL = 3;
    private static final long FRESH_MS = 3 * 60 * 1000L;
    /** While a message is being sent the next request waits (in steps of YIELD_STEP), but never longer than YIELD_MAX. */
    private static final long YIELD_STEP = 250;
    private static final long YIELD_MAX = 3000;
    /** Answers arriving close together update the list once. */
    private static final long REBUILD_DELAY = 200;

    private static final SparseArray<FeedController> instances = new SparseArray<>();

    public static FeedController getInstance(int account) {
        FeedController c = instances.get(account);
        if (c == null) {
            instances.put(account, c = new FeedController(account));
        }
        return c;
    }

    private final int account;
    private final ArrayList<Post> posts = new ArrayList<>();
    /** Posts of each loaded channel; kept while a refresh runs so the list does not collapse. */
    private final HashMap<Long, ArrayList<Post>> byChannel = new HashMap<>();
    /** Every shown post by key, so a refresh keeps the same objects (and their expanded/translated state). */
    private final HashMap<String, Post> postsByKey = new HashMap<>();
    private final HashSet<Long> requestedChannels = new HashSet<>();
    private boolean loading;
    private long loadedAt;
    private int generation;
    private int pendingRequests;
    private ArrayList<TLGen_Chat> queue;
    private long yieldingSince;
    private boolean rebuildScheduled;
    private final Runnable rebuildRunnable = () -> {
        rebuildScheduled = false;
        rebuild();
    };

    private FeedController(int account) {
        this.account = account;
    }

    public ArrayList<Post> getPosts() {
        return posts;
    }

    public boolean isLoading() {
        return loading;
    }

    public boolean isEmptyAndLoaded() {
        return !loading && loadedAt != 0 && posts.isEmpty();
    }

    /** Loads unless the feed was refreshed a moment ago. */
    public void loadIfStale() {
        if (!loading && System.currentTimeMillis() - loadedAt > FRESH_MS) {
            reload();
        } else if (!loading && loadedAt != 0) {
            maybeLoadRecommendations();
        }
    }

    /** Followed broadcast channels, most recently active first. */
    private ArrayList<TLGen_Dialog> channelDialogs() {
        final MessagesController mc = MessagesController.getInstance(account);
        final ArrayList<TLGen_Dialog> result = new ArrayList<>();
        final HashSet<Long> seen = new HashSet<>();
        final long[] hidden = SolegramHiddenChats.idsFor(account);
        for (TLGen_Dialog d : mc.getAllDialogs()) {
            if (!DialogObject.isChatDialog(d.id) || SolegramHiddenChats.contains(hidden, d.id)) {
                continue; // hidden channels stay out of the Feed too
            }
            final TLGen_Chat chat = mc.getChat(-d.id);
            if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.isNotInChat(chat) || mc.isPromoDialog(d.id, false) || !seen.add(chat.id)) {
                continue;
            }
            if (SolegramConfig.feedSkipMuted && mc.isDialogMuted(d.id, 0)) {
                continue;
            }
            result.add(d);
        }
        Collections.sort(result, (a, b) -> Integer.compare(b.last_message_date, a.last_message_date));
        return result;
    }

    private int seenDate = -1;

    private int seenDate() {
        if (seenDate < 0) {
            seenDate = MessagesController.getMainSettings(account).getInt("solegramFeedSeen", 0);
            if (seenDate == 0) {
                // first run: start counting from now instead of showing every channel as new
                markSeen();
            }
        }
        return seenDate;
    }

    /** The Feed was looked at: posts up to now are no longer new. */
    public void markSeen() {
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        if (now <= seenDate) {
            return;
        }
        seenDate = now;
        freshCountedAt = 0;
        MessagesController.getMainSettings(account).edit().putInt("solegramFeedSeen", now).apply();
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.solegramFeedSeen);
    }

    /** Channels that posted since the Feed was last opened (for the tab badge); reads only local data. */
    private int freshCount;
    private boolean recountScheduled;
    private long freshCountedAt;

    public int countFreshChannels() {
        final long now = System.currentTimeMillis();
        if (now - freshCountedAt < 1500) {
            // asked on every interface update: recount at most every 1.5 s, and once more after the pause
            if (!recountScheduled) {
                recountScheduled = true;
                AndroidUtilities.runOnUIThread(() -> {
                    recountScheduled = false;
                    freshCountedAt = 0;
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.solegramFeedSeen);
                }, 1600);
            }
            return freshCount;
        }
        freshCountedAt = now;
        final int since = seenDate();
        final MessagesController mc = MessagesController.getInstance(account);
        int count = 0;
        final long[] hidden = SolegramHiddenChats.idsFor(account);
        for (TLGen_Dialog d : mc.getAllDialogs()) {
            if (d.last_message_date <= since || !DialogObject.isChatDialog(d.id) || SolegramHiddenChats.contains(hidden, d.id)) {
                continue;
            }
            final TLGen_Chat chat = mc.getChat(-d.id);
            if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.isNotInChat(chat) || mc.isPromoDialog(d.id, false)) {
                continue;
            }
            if (SolegramConfig.feedSkipMuted && mc.isDialogMuted(d.id, 0)) {
                continue;
            }
            count++;
        }
        return freshCount = count;
    }

    public void reload() {
        if (!UserConfig.getInstance(account).isClientActivated()) {
            return;
        }
        final MessagesController mc = MessagesController.getInstance(account);
        final ArrayList<TLGen_Chat> channels = new ArrayList<>();
        for (TLGen_Dialog d : channelDialogs()) {
            channels.add(mc.getChat(-d.id));
            if (channels.size() >= CHANNELS_LIMIT) {
                break;
            }
        }
        generation++;
        loading = true;
        requestedChannels.clear();
        sourceVotes.clear();
        sourceChats.clear();
        mentionVotes.clear();
        for (TLGen_Chat chat : channels) {
            requestedChannels.add(chat.id);
        }
        queue = channels;
        pendingRequests = 0;
        notifyChanged();
        // channels found within the day: their posts load at once, next to the followed ones
        maybeLoadRecommendations(true);
        if (channels.isEmpty()) {
            finish();
            return;
        }
        for (int i = 0; i < PARALLEL; i++) {
            requestNext(generation);
        }
    }

    private void requestNext(int gen) {
        if (gen != generation) {
            return;
        }
        if (queue == null || queue.isEmpty()) {
            if (pendingRequests == 0) {
                finish();
            }
            return;
        }
        // the Feed is a bulk load of up to CHANNELS_LIMIT histories on the connection messages go out on:
        // it waits while the user sends something, so the message is not queued behind it
        if (SendMessagesHelper.getInstance(account).isSendingAnyMessage()) {
            final long now = SystemClock.elapsedRealtime();
            if (yieldingSince == 0) {
                yieldingSince = now;
            }
            if (now - yieldingSince < YIELD_MAX) {
                AndroidUtilities.runOnUIThread(() -> requestNext(gen), YIELD_STEP);
                return;
            }
        } else {
            yieldingSince = 0;
        }
        final TLGen_Chat chat = queue.remove(0);
        final TLMethod_messages_getHistory req = new TLMethod_messages_getHistory();
        req.peer = MessagesController.getInputPeer(chat);
        req.limit = postsPerChannel();
        pendingRequests++;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (gen != generation) {
                return; // reload() already reset the counter for the new round
            }
            pendingRequests--;
            if (response instanceof TLGen_messages_Messages) {
                final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                MessagesController.getInstance(account).putUsers(res.users, false);
                MessagesController.getInstance(account).putChats(res.chats, false);
                final ArrayList<TLRPC.Message> list = new ArrayList<>();
                for (TLRPC.Message m : res.messages) {
                    if (m instanceof TLRPC.TL_message) {
                        list.add(m);
                    }
                }
                byChannel.put(chat.id, buildChannelPosts(chat, list));
                collectSources(chat, res);
                scheduleRebuild();
            } else if (error != null) {
                FileLog.d("feed: " + chat.id + " " + error.text);
            }
            requestNext(gen);
        }));
    }

    private void finish() {
        loading = false;
        maybeLoadRecommendations();
        loadedAt = System.currentTimeMillis();
        // channels that are no longer followed (or now hidden) leave the feed
        byChannel.keySet().retainAll(requestedChannels);
        final HashSet<String> alive = new HashSet<>();
        for (ArrayList<Post> list : byChannel.values()) {
            for (Post post : list) {
                alive.add(post.key);
            }
        }
        postsByKey.keySet().retainAll(alive);
        AndroidUtilities.cancelRunOnUIThread(rebuildRunnable);
        rebuildScheduled = false;
        rebuild();
    }

    /** Up to CHANNELS_LIMIT answers come in a few seconds: the list (sorted, diffed and bound again) follows at most every REBUILD_DELAY. */
    private void scheduleRebuild() {
        if (!rebuildScheduled) {
            rebuildScheduled = true;
            AndroidUtilities.runOnUIThread(rebuildRunnable, REBUILD_DELAY);
        }
    }

    /** One channel's messages as posts (album items folded into one); MessageObjects are made once here. */
    private ArrayList<Post> buildChannelPosts(TLGen_Chat chat, ArrayList<TLRPC.Message> messages) {
        final ArrayList<Post> result = new ArrayList<>();
        final HashMap<Long, Post> albums = new HashMap<>();
        for (TLRPC.Message m : messages) {
            final boolean noMedia = m.media == null || m.media instanceof TLRPC.TL_messageMediaEmpty;
            if (noMedia && TextUtils.isEmpty(m.message)) {
                continue;
            }
            final MessageObject mo = new MessageObject(account, m, false, false);
            if (m.grouped_id != 0) {
                final Post album = albums.get(m.grouped_id);
                if (album != null) {
                    album.group.add(mo);
                    // the album's caption usually sits on one of the items
                    if (TextUtils.isEmpty(album.message.messageOwner.message) && !TextUtils.isEmpty(m.message)) {
                        album.message = mo;
                    }
                    continue;
                }
            }
            final String key = chat.id + (m.grouped_id != 0 ? "g" + m.grouped_id : "m" + m.id);
            Post post = postsByKey.get(key);
            if (post == null) {
                postsByKey.put(key, post = new Post());
            }
            post.key = key;
            post.channelId = chat.id;
            post.channel = chat;
            post.message = mo;
            post.group.clear();
            post.group.add(mo);
            post.date = m.date;
            result.add(post);
            if (m.grouped_id != 0) {
                albums.put(m.grouped_id, post);
            }
        }
        for (Post album : albums.values()) {
            Collections.sort(album.group, (a, b) -> Integer.compare(a.getId(), b.getId()));
        }
        for (Post post : result) {
            if (post.translatedText != null && !TextUtils.equals(post.translatedSource, post.message.messageOwner.message)) {
                post.translatedText = null; // the post was edited since it was translated
                post.showTranslated = false;
            }
            if (post.summaryText != null && !TextUtils.equals(post.summarySource, post.message.messageOwner.message)) {
                post.summaryText = null; // edited since it was summarized
                post.showSummary = false;
            }
        }
        return result;
    }

    // posts the user hid from the Feed (their keys), kept on the device
    private java.util.HashSet<String> hidden;

    private android.content.SharedPreferences hiddenPrefs() {
        return org.telegram.messenger.ApplicationLoader.applicationContext.getSharedPreferences("solegram_feed_hidden_" + account, android.content.Context.MODE_PRIVATE);
    }

    private java.util.HashSet<String> hidden() {
        if (hidden == null) {
            hidden = new java.util.HashSet<>(hiddenPrefs().getStringSet("keys", java.util.Collections.emptySet()));
        }
        return hidden;
    }

    /** Hides a post from the Feed (or shows it again). */
    public void setHidden(Post post, boolean hide) {
        if (post == null || post.key == null) {
            return;
        }
        final java.util.HashSet<String> set = hidden();
        if (hide ? set.add(post.key) : set.remove(post.key)) {
            // a bounded list: the oldest keys go first once it grows large
            if (set.size() > 2000) {
                final java.util.Iterator<String> it = set.iterator();
                while (set.size() > 1500 && it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
            hiddenPrefs().edit().putStringSet("keys", new java.util.HashSet<>(set)).apply();
            rebuild();
        }
    }

    /** A post's kind for the feed's settings. */
    public static final int KIND_MEDIA = 0, KIND_TEXT = 1, KIND_REPOST = 2;

    public static int kindOf(Post p) {
        final TLRPC.Message m = p.message != null ? p.message.messageOwner : null;
        if (m == null) {
            return KIND_TEXT;
        }
        if (m.fwd_from != null) {
            return KIND_REPOST;
        }
        final boolean media = m.media != null && !(m.media instanceof TLRPC.TL_messageMediaEmpty) && !(m.media instanceof TLRPC.TL_messageMediaWebPage);
        return media ? KIND_MEDIA : KIND_TEXT;
    }

    /** The amount the settings give the post's kind: all, about half (the same half every time), or none. */
    private static boolean wanted(Post p) {
        final int kind = kindOf(p);
        final int amount = kind == KIND_MEDIA ? SolegramConfig.feedMediaPosts : kind == KIND_TEXT ? SolegramConfig.feedTextPosts : SolegramConfig.feedReposts;
        if (amount == SolegramConfig.FEED_ALL) {
            return true;
        }
        if (amount == SolegramConfig.FEED_NONE) {
            return false;
        }
        final int h = p.key != null ? p.key.hashCode() * 0x9E3779B1 : 0;
        return ((h >>> 16) & 1) == 0;
    }

    /** The feed's settings changed: the list is put together again; counts that need new loads load them. */
    public void applySettings(boolean followedCount, boolean recCount) {
        if (followedCount) {
            reload();
        }
        if (recCount && SolegramConfig.feedRecommendations) {
            recGeneration++;
            recsLoading = false;
            recsLoadedAt = 0;
            if (savedTargets().size() < recChannels()) {
                recPrefs().edit().remove("peersAt").apply(); // more channels wanted: find them anew
            }
            aiMayAsk = true;
            maybeLoadRecommendations();
        }
        rebuild();
    }

    /** Merges all loaded channels into one list, newest first; recommended posts go in between, one every few. */
    private void rebuild() {
        final ArrayList<Post> result = new ArrayList<>();
        final java.util.HashSet<String> hiddenKeys = hidden();
        for (ArrayList<Post> list : byChannel.values()) {
            for (Post p : list) {
                if ((p.key == null || !hiddenKeys.contains(p.key)) && wanted(p)) {
                    result.add(p);
                }
            }
        }
        Collections.sort(result, (a, b) -> Integer.compare(b.date, a.date));
        final ArrayList<Post> recs = new ArrayList<>();
        if (SolegramConfig.feedRecommendations) {
            for (ArrayList<Post> list : recommendedByChannel.values()) {
                for (Post p : list) {
                    if ((p.key == null || !hiddenKeys.contains(p.key)) && wanted(p)) {
                        recs.add(p);
                    }
                }
            }
            Collections.sort(recs, (a, b) -> Integer.compare(b.date, a.date));
        }
        posts.clear();
        if (recs.isEmpty()) {
            posts.addAll(result);
        } else {
            // one recommended post after every recEvery() followed ones (two channels in a row never repeat)
            int r = 0;
            long lastRecChannel = 0;
            for (int i = 0; i < result.size(); i++) {
                posts.add(result.get(i));
                if ((i + 1) % recEvery() == 0 && r < recs.size()) {
                    int pick = r;
                    while (pick < recs.size() - 1 && recs.get(pick).channelId == lastRecChannel) {
                        pick++;
                    }
                    final Post rec = recs.remove(pick);
                    lastRecChannel = rec.channelId;
                    posts.add(rec);
                }
            }
            if (result.size() < recEvery()) {
                posts.addAll(recs); // few followed channels: the recommendations follow them
            }
        }
        notifyChanged();
    }

    // region Recommended posts: channels similar to the followed ones, the user doesn't follow
    //
    // Where they come from, in order, until recChannels() are found: Telegram's own «similar channels» (skipped for a day
    // when it answered nothing — for some accounts it always does), Solegram AI (names channels like the followed ones),
    // then the channels the followed ones repost and mention. Every candidate is checked (public, big enough, not
    // followed, not restricted). The found channels are kept for a day (id + access hash), so the next opening loads
    // their posts at once, even before the followed channels; names looked up are kept too, so none is asked twice.
    // Requests go a few at a time and the posts show up as they come.

    // amounts from the feed's settings (FeedSettingsActivity)
    private static int recEvery() { return SolegramConfig.feedRecEvery; }
    private static int recChannels() { return SolegramConfig.feedRecChannels; }
    private static int recPosts() { return SolegramConfig.feedRecPosts; }
    private static int postsPerChannel() { return SolegramConfig.feedPostsPerChannel; }
    private static final int REC_MIN_SUBSCRIBERS = 5000;
    private static final int REC_MAX_AGE = 7 * 24 * 60 * 60;
    private static final long REC_FRESH_MS = 3 * 60 * 60 * 1000L;
    /** Nothing came (no answer, nothing fit): try again this soon, not in REC_FRESH_MS. */
    private static final long REC_RETRY_MS = 30 * 60 * 1000L;
    private static final long REC_DAY_MS = 24 * 60 * 60 * 1000L;
    private static final int REC_SEEDS = 10;
    private static final int REC_PARALLEL = 3;
    private static int maxAiResolves() { return Math.max(16, recChannels() + 10); }
    private static final int MAX_POST_RESOLVES = 10;
    private final HashMap<Long, ArrayList<Post>> recommendedByChannel = new HashMap<>();
    private long recsLoadedAt;
    private boolean recsLoading;
    private int recGeneration;
    private String aiStatus = "-";
    /** The next round may show the AI's consent dialog (the user asked for it: the report / the switch). */
    private boolean aiMayAsk;

    /** A channel to show posts of: what a request needs (id + access hash), the chat when known. */
    private static final class Target {
        final long id;
        final long hash;
        TLGen_Chat chat;

        Target(long id, long hash, TLGen_Chat chat) {
            this.id = id;
            this.hash = hash;
            this.chat = chat;
        }
    }

    private android.content.SharedPreferences recPrefs() {
        return org.telegram.messenger.ApplicationLoader.applicationContext.getSharedPreferences("solegram_feed_ai_" + account, android.content.Context.MODE_PRIVATE);
    }

    /**
     * Only well-known, public, unrestricted channels: at least REC_MIN_SUBSCRIBERS, not marked scam or fake, no
     * restriction (Telegram marks adult and banned content with one), not followed and not hidden.
     */
    private boolean goodRecommendation(TLGen_Chat chat, long[] hiddenIds) {
        if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat)) {
            recDropped[0]++;
            return false;
        }
        if (!ChatObject.isNotInChat(chat)) {
            recDropped[1]++;
            return false;
        }
        if (!ChatObject.isPublic(chat)) {
            recDropped[2]++;
            return false;
        }
        if (chat.scam || chat.fake || chat.restricted || chat.restriction_reason != null && !chat.restriction_reason.isEmpty()) {
            recDropped[3]++;
            return false;
        }
        // a count the server did not send (0) is not taken for a small channel
        if (chat.participants_count > 0 && chat.participants_count < REC_MIN_SUBSCRIBERS) {
            recDropped[4]++;
            return false;
        }
        if (SolegramHiddenChats.contains(hiddenIds, -chat.id)) {
            recDropped[5]++;
            return false;
        }
        return true;
    }

    // what the last recommendations round did (shown on request in betas, to find out why nothing shows)
    private final int[] recDropped = new int[6];
    private int recAsked, recAnswered, recFound, recPicked, recWithPosts, recPostsSeen, recCandidates, recResolved, recCachedHits;
    private String recLastError, recStage = "-";

    public boolean isRecommendationsLoading() {
        return recsLoading;
    }

    /** Ids of the chats in the dialogs (followed or not left) and the followed channels' usernames: never recommended. */
    private HashSet<Long> knownChatIds() {
        final HashSet<Long> skip = new HashSet<>();
        for (TLGen_Dialog d : MessagesController.getInstance(account).getAllDialogs()) {
            if (DialogObject.isChatDialog(d.id)) {
                skip.add(-d.id);
            }
        }
        return skip;
    }

    private HashSet<String> followedNames() {
        final MessagesController mc = MessagesController.getInstance(account);
        final HashSet<String> names = new HashSet<>();
        for (TLGen_Dialog d : channelDialogs()) {
            final String u = ChatObject.getPublicUsername(mc.getChat(-d.id));
            if (u != null) {
                names.add(u.toLowerCase(java.util.Locale.ROOT));
            }
        }
        return names;
    }

    /** The channels found the last time (kept a day): their posts can load at once. */
    private ArrayList<Target> savedTargets() {
        final android.content.SharedPreferences p = recPrefs();
        final ArrayList<Target> list = new ArrayList<>();
        if (System.currentTimeMillis() - p.getLong("peersAt", 0) > REC_DAY_MS) {
            return list;
        }
        final HashSet<Long> skip = knownChatIds();
        for (String s : p.getString("peers", "").split(" ")) {
            final String[] f = s.split(":");
            if (f.length != 2) {
                continue;
            }
            try {
                final long id = Long.parseLong(f[0]), hash = Long.parseLong(f[1]);
                if (!skip.contains(id)) {
                    list.add(new Target(id, hash, MessagesController.getInstance(account).getChat(id)));
                }
            } catch (NumberFormatException ignore) {
            }
        }
        return list;
    }

    private void saveTargets(ArrayList<Target> targets) {
        final StringBuilder b = new StringBuilder();
        for (Target t : targets) {
            if (b.length() > 0) {
                b.append(' ');
            }
            b.append(t.id).append(':').append(t.hash);
        }
        recPrefs().edit().putString("peers", b.toString()).putLong("peersAt", System.currentTimeMillis()).apply();
    }

    /** @param early called when the followed channels start loading: only the saved channels' posts, if any */
    private void maybeLoadRecommendations(boolean early) {
        if (!SolegramConfig.feedRecommendations) {
            if (!recommendedByChannel.isEmpty()) {
                recommendedByChannel.clear();
            }
            return;
        }
        final long since = System.currentTimeMillis() - recsLoadedAt;
        if (recsLoading || since < (recommendedByChannel.isEmpty() ? REC_RETRY_MS : REC_FRESH_MS)) {
            return;
        }
        final ArrayList<Target> saved = savedTargets();
        while (saved.size() > recChannels()) {
            saved.remove(saved.size() - 1); // fewer similar channels wanted than were found
        }
        if (saved.size() >= recChannels() / 2) {
            // found within the day: their posts at once, nothing asked anew
            recsLoading = true;
            final int gen = ++recGeneration;
            resetReport();
            recStage = "saved";
            recPicked = saved.size();
            loadPosts(gen, saved, false);
            return;
        }
        if (early) {
            return; // finding new ones uses the followed channels' posts: after they load
        }
        recsLoading = true;
        final int gen = ++recGeneration;
        resetReport();
        askTelegram(gen);
    }

    private void maybeLoadRecommendations() {
        maybeLoadRecommendations(false);
    }

    private void resetReport() {
        recAsked = recAnswered = recFound = recPicked = recWithPosts = recPostsSeen = recCandidates = recResolved = recCachedHits = 0;
        recLastError = null;
        aiStatus = "-";
        java.util.Arrays.fill(recDropped, 0);
    }

    // region Telegram's similar channels

    private void askTelegram(int gen) {
        final android.content.SharedPreferences p = recPrefs();
        if (System.currentTimeMillis() - p.getLong("tgEmptyAt", 0) < REC_DAY_MS) {
            recStage = "telegram skipped";
            afterTelegram(gen, new ArrayList<>());
            return;
        }
        recStage = "telegram";
        // the general list for this account + the lists of the most active followed channels
        final ArrayList<TLGen_Chat> seeds = new ArrayList<>();
        seeds.add(null);
        final MessagesController mc = MessagesController.getInstance(account);
        for (TLGen_Dialog d : channelDialogs()) {
            final TLGen_Chat chat = mc.getChat(-d.id);
            if (chat != null && ChatObject.isPublic(chat)) {
                seeds.add(chat);
            }
            if (seeds.size() >= REC_SEEDS + 1) {
                break;
            }
        }
        final HashMap<Long, Integer> votes = new HashMap<>();
        final HashMap<Long, TLGen_Chat> found = new HashMap<>();
        final int[] left = {seeds.size()};
        recAsked = seeds.size();
        for (TLGen_Chat seed : seeds) {
            final TLMethod_channels_getChannelRecommendations req = new TLMethod_channels_getChannelRecommendations();
            if (seed != null) {
                req.flags |= 1;
                req.channel = MessagesController.getInputChannel(seed);
            }
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                if (gen != recGeneration) {
                    return;
                }
                if (error != null) {
                    recLastError = error.text;
                }
                if (response instanceof TLGen_messages_Chats) {
                    recAnswered++;
                    final ArrayList<TLGen_Chat> chats = ((TLGen_messages_Chats) response).chats;
                    mc.putChats(chats, false);
                    for (TLGen_Chat chat : chats) {
                        found.put(chat.id, chat);
                        votes.put(chat.id, (votes.containsKey(chat.id) ? votes.get(chat.id) : 0) + 1);
                    }
                }
                if (--left[0] == 0) {
                    recFound = found.size();
                    if (found.isEmpty() && recAnswered > 0) {
                        // it answers, with nothing: not asked again today
                        recPrefs().edit().putLong("tgEmptyAt", System.currentTimeMillis()).apply();
                    }
                    final long[] hiddenIds = SolegramHiddenChats.idsFor(account);
                    final HashSet<Long> skip = knownChatIds();
                    final ArrayList<TLGen_Chat> good = new ArrayList<>();
                    for (TLGen_Chat chat : found.values()) {
                        if (!skip.contains(chat.id) && chat.access_hash != 0 && goodRecommendation(chat, hiddenIds)) {
                            good.add(chat);
                        }
                    }
                    // named by more followed channels first, then the bigger ones
                    Collections.sort(good, (a, b) -> {
                        final int va = votes.containsKey(a.id) ? votes.get(a.id) : 0, vb = votes.containsKey(b.id) ? votes.get(b.id) : 0;
                        return va != vb ? Integer.compare(vb, va) : Integer.compare(b.participants_count, a.participants_count);
                    });
                    final ArrayList<Target> picked = new ArrayList<>();
                    for (TLGen_Chat chat : good) {
                        if (picked.size() >= recChannels()) {
                            break;
                        }
                        picked.add(new Target(chat.id, chat.access_hash, chat));
                    }
                    afterTelegram(gen, picked);
                }
            }));
        }
    }

    private void afterTelegram(int gen, ArrayList<Target> picked) {
        if (gen != recGeneration) {
            return;
        }
        if (picked.size() >= recChannels()) {
            finishDiscovery(gen, picked);
        } else {
            askAi(gen, picked);
        }
    }

    // endregion

    // region Solegram AI

    private static final java.util.regex.Pattern AI_NAME = java.util.regex.Pattern.compile("@([A-Za-z][A-Za-z0-9_]{4,31})");

    private void askAi(int gen, ArrayList<Target> picked) {
        final android.content.SharedPreferences p = recPrefs();
        final String cached = p.getString("names", "");
        if (!TextUtils.isEmpty(cached) && System.currentTimeMillis() - p.getLong("at", 0) < REC_DAY_MS) {
            aiStatus = "cached";
            resolveNames(gen, picked, namesToList(cached), maxAiResolves(), () -> afterAi(gen, picked));
            return;
        }
        // the followed channels as the model reads them
        final MessagesController mc = MessagesController.getInstance(account);
        final StringBuilder in = new StringBuilder();
        int n = 0;
        for (TLGen_Dialog d : channelDialogs()) {
            final TLGen_Chat c = mc.getChat(-d.id);
            if (c == null || c.title == null) {
                continue;
            }
            in.append(c.title.replace('\n', ' '));
            final String u = ChatObject.getPublicUsername(c);
            if (u != null) {
                in.append(" (@").append(u).append(')');
            }
            final ArrayList<Post> posts = byChannel.get(c.id);
            if (posts != null && !posts.isEmpty()) {
                in.append(':');
                for (int i = 0; i < Math.min(2, posts.size()); i++) {
                    final String t = posts.get(i).message != null && posts.get(i).message.messageOwner != null ? posts.get(i).message.messageOwner.message : null;
                    if (!TextUtils.isEmpty(t)) {
                        final String line = t.replace('\n', ' ').trim();
                        in.append(' ').append(line.length() > 140 ? line.substring(0, 140) + "…" : line).append(" |");
                    }
                }
            }
            in.append('\n');
            if (++n >= 30 || in.length() > 6000) {
                break;
            }
        }
        if (n == 0) {
            aiStatus = "no channels";
            afterAi(gen, picked);
            return;
        }
        recStage = "ai";
        aiStatus = "asking";
        final boolean mayAsk = aiMayAsk;
        aiMayAsk = false;
        SolegramAI.similarChannels(in.toString(), mayAsk, (answer, error, source) -> {
            if (gen != recGeneration) {
                return;
            }
            if (answer == null) {
                aiStatus = error != null ? "failed " + error : "needs consent";
                afterAi(gen, picked);
                return;
            }
            final java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
            final java.util.regex.Matcher m = AI_NAME.matcher(answer);
            while (m.find() && names.size() < 40) {
                names.add(m.group(1).toLowerCase(java.util.Locale.ROOT));
            }
            aiStatus = "answered " + names.size();
            final String joined = TextUtils.join(" ", names);
            if (!names.isEmpty()) {
                recPrefs().edit().putString("names", joined).putLong("at", System.currentTimeMillis()).apply();
            }
            resolveNames(gen, picked, namesToList(joined), maxAiResolves(), () -> afterAi(gen, picked));
        });
    }

    private static ArrayList<String> namesToList(String names) {
        final ArrayList<String> list = new ArrayList<>();
        for (String s : names.split(" ")) {
            if (!s.isEmpty()) {
                list.add(s);
            }
        }
        return list;
    }

    private void afterAi(int gen, ArrayList<Target> picked) {
        if (gen != recGeneration) {
            return;
        }
        if (picked.size() >= recChannels()) {
            finishDiscovery(gen, picked);
        } else {
            fromPosts(gen, picked);
        }
    }

    // endregion

    // region Looking up usernames (a few at a time; the answers kept, so a name is never asked twice)

    private void resolveNames(int gen, ArrayList<Target> picked, ArrayList<String> names, int budget, Runnable done) {
        recStage = "checking";
        final HashSet<Long> skip = knownChatIds();
        for (Target t : picked) {
            skip.add(t.id);
        }
        final HashSet<String> followed = followedNames();
        final java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        final android.content.SharedPreferences p = recPrefs();
        for (String name : names) {
            if (followed.contains(name)) {
                continue;
            }
            final String known = p.getString("res_" + name, null);
            if (known == null) {
                queue.add(name);
                continue;
            }
            // looked up before: a channel that passed the check (id:hash), or nothing usable ("0")
            recCachedHits++;
            final String[] f = known.split(":");
            if (f.length == 2 && picked.size() < recChannels()) {
                try {
                    final long id = Long.parseLong(f[0]), hash = Long.parseLong(f[1]);
                    if (!skip.contains(id)) {
                        picked.add(new Target(id, hash, MessagesController.getInstance(account).getChat(id)));
                        skip.add(id);
                    }
                } catch (NumberFormatException ignore) {
                }
            }
        }
        recCandidates += names.size();
        final int[] state = {0, budget}; // in flight, look-ups left
        final Runnable[] pump = new Runnable[1];
        pump[0] = () -> {
            if (gen != recGeneration) {
                return;
            }
            while (state[0] < REC_PARALLEL && state[1] > 0 && !queue.isEmpty() && picked.size() < recChannels()) {
                final String name = queue.poll();
                state[0]++;
                state[1]--;
                final TLMethod_contacts_resolveUsername req = new TLMethod_contacts_resolveUsername();
                req.username = name;
                ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                    state[0]--;
                    String keep = "0";
                    if (response instanceof TLGen_contacts_ResolvedPeer) {
                        final TLGen_contacts_ResolvedPeer r = (TLGen_contacts_ResolvedPeer) response;
                        final MessagesController mc = MessagesController.getInstance(account);
                        mc.putUsers(r.users, false);
                        mc.putChats(r.chats, false);
                        if (r.peer instanceof TLGen_Peer_peerChannel) {
                            recResolved++;
                            TLGen_Chat chat = null;
                            for (TLGen_Chat c : r.chats) {
                                if (c.id == r.peer.channel_id) {
                                    chat = c;
                                }
                            }
                            if (chat != null && chat.access_hash != 0 && goodRecommendation(chat, SolegramHiddenChats.idsFor(account))) {
                                keep = chat.id + ":" + chat.access_hash;
                                if (gen == recGeneration && !skip.contains(chat.id) && picked.size() < recChannels()) {
                                    picked.add(new Target(chat.id, chat.access_hash, chat));
                                    skip.add(chat.id);
                                }
                            }
                        }
                    } else if (error != null) {
                        recLastError = "resolve " + error.text;
                        if (error.text != null && error.text.startsWith("FLOOD_WAIT")) {
                            state[1] = 0; // no more look-ups this round
                            keep = null;
                        }
                    }
                    if (keep != null) {
                        final android.content.SharedPreferences.Editor e = recPrefs().edit().putString("res_" + name, keep);
                        e.apply();
                    }
                    pump[0].run();
                }));
            }
            if (state[0] == 0 && (queue.isEmpty() || state[1] <= 0 || picked.size() >= recChannels())) {
                recPicked = picked.size();
                done.run();
            }
        };
        pump[0].run();
    }

    // endregion

    // region The channels the followed ones repost and mention (when Telegram and the AI give too few)

    private final HashMap<Long, Integer> sourceVotes = new HashMap<>();
    private final HashMap<Long, TLGen_Chat> sourceChats = new HashMap<>();
    private final HashMap<String, Integer> mentionVotes = new HashMap<>();

    private static final java.util.regex.Pattern TME = java.util.regex.Pattern.compile(
        "(?i)^(?:https?://)?(?:www\\.)?(?:t\\.me|telegram\\.me|telegram\\.dog)/([a-z0-9_]{5,32})(?:[/?#].*)?$");
    private static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("(?i)^[a-z][a-z0-9_]{4,31}$");

    /** Reposts (forwarded from a channel) and @mentions / t.me links in a followed channel's posts. */
    private void collectSources(TLGen_Chat from, TLGen_messages_Messages res) {
        try {
            final HashMap<Long, TLGen_Chat> chats = new HashMap<>();
            for (TLGen_Chat c : res.chats) {
                chats.put(c.id, c);
            }
            for (TLRPC.Message m : res.messages) {
                if (m.fwd_from != null && m.fwd_from.from_id instanceof TLGen_Peer_peerChannel) {
                    final long id = m.fwd_from.from_id.channel_id;
                    if (id != from.id) {
                        sourceVotes.put(id, (sourceVotes.containsKey(id) ? sourceVotes.get(id) : 0) + 2);
                        final TLGen_Chat c = chats.get(id);
                        if (c != null) {
                            sourceChats.put(id, c);
                        }
                    }
                }
                if (m.entities == null || m.message == null) {
                    continue;
                }
                for (TLRPC.MessageEntity e : m.entities) {
                    String name = null;
                    if (e instanceof TLRPC.TL_messageEntityMention) {
                        if (e.offset >= 0 && e.offset + e.length <= m.message.length() && e.length > 1) {
                            name = m.message.substring(e.offset + 1, e.offset + e.length);
                        }
                    } else if (e instanceof TLRPC.TL_messageEntityUrl || e instanceof TLRPC.TL_messageEntityTextUrl) {
                        String url = e instanceof TLRPC.TL_messageEntityTextUrl ? e.url : null;
                        if (url == null && e.offset >= 0 && e.offset + e.length <= m.message.length()) {
                            url = m.message.substring(e.offset, e.offset + e.length);
                        }
                        if (url != null) {
                            final java.util.regex.Matcher mt = TME.matcher(url.trim());
                            if (mt.matches()) {
                                name = mt.group(1);
                            }
                        }
                    }
                    if (name != null && NAME.matcher(name).matches()) {
                        final String key = name.toLowerCase(java.util.Locale.ROOT);
                        if (!key.equalsIgnoreCase(ChatObject.getPublicUsername(from)) && !key.equals("joinchat") && !key.equals("addstickers")
                                && !key.equals("share") && !key.equals("proxy") && !key.equals("socks") && !key.equals("addemoji")) {
                            mentionVotes.put(key, (mentionVotes.containsKey(key) ? mentionVotes.get(key) : 0) + 1);
                        }
                    }
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private void fromPosts(int gen, ArrayList<Target> picked) {
        recStage = "reposts";
        final HashSet<Long> skip = knownChatIds();
        for (Target t : picked) {
            skip.add(t.id);
        }
        final long[] hiddenIds = SolegramHiddenChats.idsFor(account);
        final HashMap<String, Integer> byName = new HashMap<>(mentionVotes);
        // reposted channels known in full go in directly; the others by their username
        final ArrayList<Long> ids = new ArrayList<>(sourceVotes.keySet());
        Collections.sort(ids, (a, b) -> Integer.compare(sourceVotes.get(b), sourceVotes.get(a)));
        for (Long id : ids) {
            if (skip.contains(id)) {
                continue;
            }
            final TLGen_Chat c = sourceChats.get(id);
            if (c == null) {
                continue;
            }
            if (!c.min && c.access_hash != 0) {
                if (picked.size() < recChannels() && goodRecommendation(c, hiddenIds)) {
                    picked.add(new Target(c.id, c.access_hash, c));
                    skip.add(c.id);
                }
            } else {
                final String u = ChatObject.getPublicUsername(c);
                if (u != null) {
                    final String key = u.toLowerCase(java.util.Locale.ROOT);
                    byName.put(key, (byName.containsKey(key) ? byName.get(key) : 0) + sourceVotes.get(id));
                }
            }
        }
        final ArrayList<String> names = new ArrayList<>(byName.keySet());
        Collections.sort(names, (a, b) -> Integer.compare(byName.get(b), byName.get(a)));
        if (picked.size() >= recChannels() || names.isEmpty()) {
            finishDiscovery(gen, picked);
            return;
        }
        resolveNames(gen, picked, names, MAX_POST_RESOLVES, () -> finishDiscovery(gen, picked));
    }

    // endregion

    private void finishDiscovery(int gen, ArrayList<Target> picked) {
        if (gen != recGeneration) {
            return;
        }
        recPicked = picked.size();
        if (!picked.isEmpty()) {
            saveTargets(picked);
        }
        loadPosts(gen, picked, true);
    }

    /** The channels' last posts, a few at a time; each channel's posts show as soon as they come. */
    private void loadPosts(int gen, ArrayList<Target> targets, boolean discovered) {
        recStage = "posts";
        if (targets.isEmpty()) {
            recsLoading = false;
            recsLoadedAt = System.currentTimeMillis();
            recStage = "done";
            return;
        }
        final java.util.ArrayDeque<Target> queue = new java.util.ArrayDeque<>(targets);
        final HashSet<Long> round = new HashSet<>();
        final int[] inFlight = {0};
        final Runnable[] pump = new Runnable[1];
        pump[0] = () -> {
            if (gen != recGeneration) {
                return;
            }
            while (inFlight[0] < REC_PARALLEL && !queue.isEmpty()) {
                final Target t = queue.poll();
                inFlight[0]++;
                final TLMethod_messages_getHistory req = new TLMethod_messages_getHistory();
                final TLGen_InputPeer_inputPeerChannel peer = new TLGen_InputPeer_inputPeerChannel();
                peer.channel_id = t.id;
                peer.access_hash = t.hash;
                req.peer = peer;
                req.limit = Math.min(20, Math.max(6, recPosts() * 2 + 2));
                ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                    inFlight[0]--;
                    if (gen != recGeneration) {
                        return;
                    }
                    if (response instanceof TLGen_messages_Messages) {
                        final TLGen_messages_Messages res = (TLGen_messages_Messages) response;
                        final MessagesController mc = MessagesController.getInstance(account);
                        mc.putUsers(res.users, false);
                        mc.putChats(res.chats, false);
                        TLGen_Chat chat = null;
                        for (TLGen_Chat c : res.chats) {
                            if (c.id == t.id) {
                                chat = c;
                            }
                        }
                        if (chat == null) {
                            chat = t.chat != null ? t.chat : mc.getChat(t.id);
                        }
                        // a saved channel the user has joined since is no longer a recommendation
                        if (chat != null && ChatObject.isNotInChat(chat)) {
                            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
                            final ArrayList<TLRPC.Message> list = new ArrayList<>();
                            recPostsSeen += res.messages.size();
                            for (TLRPC.Message m : res.messages) {
                                if (m instanceof TLRPC.TL_message && now - m.date < REC_MAX_AGE) {
                                    list.add(m);
                                }
                            }
                            final ArrayList<Post> posts = buildChannelPosts(chat, list);
                            while (posts.size() > recPosts()) {
                                posts.remove(posts.size() - 1);
                            }
                            for (Post p : posts) {
                                p.recommended = true;
                            }
                            if (!posts.isEmpty()) {
                                recommendedByChannel.put(chat.id, posts);
                                round.add(chat.id);
                                recWithPosts++;
                                scheduleRebuild();
                            }
                        }
                    } else if (error != null) {
                        recLastError = "history " + error.text;
                    }
                    pump[0].run();
                }));
            }
            if (inFlight[0] == 0 && queue.isEmpty()) {
                // what this round did not bring goes
                recommendedByChannel.keySet().retainAll(round);
                recsLoading = false;
                recsLoadedAt = System.currentTimeMillis();
                recStage = "done";
                if (round.isEmpty() && !discovered) {
                    // the saved channels gave nothing (no new posts in a week): find others next time
                    recPrefs().edit().remove("peersAt").apply();
                }
                rebuild();
            }
        };
        pump[0].run();
    }

    /** Loads the recommendations again now, finding channels anew (the betas' report). */
    public void forceRecommendations() {
        if (recsLoading) {
            return;
        }
        recsLoadedAt = 0;
        recPrefs().edit().remove("peersAt").apply();
        aiMayAsk = true;
        maybeLoadRecommendations();
    }

    /** The setting was switched: show or drop the recommendations at once. */
    public void onRecommendationsSwitched() {
        if (!SolegramConfig.feedRecommendations) {
            recGeneration++;
            recsLoading = false;
            recommendedByChannel.clear();
            rebuild();
        } else {
            recsLoadedAt = 0;
            aiMayAsk = true;
            maybeLoadRecommendations();
        }
    }

    // endregion

    private void notifyChanged() {
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.solegramFeedUpdated);
    }
}
