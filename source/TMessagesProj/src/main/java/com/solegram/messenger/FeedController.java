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
        public TLRPC.Chat channel;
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
    private static final int POSTS_PER_CHANNEL = 10;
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
    private ArrayList<TLRPC.Chat> queue;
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
    private ArrayList<TLRPC.Dialog> channelDialogs() {
        final MessagesController mc = MessagesController.getInstance(account);
        final ArrayList<TLRPC.Dialog> result = new ArrayList<>();
        final HashSet<Long> seen = new HashSet<>();
        final long[] hidden = SolegramHiddenChats.idsFor(account);
        for (TLRPC.Dialog d : mc.getAllDialogs()) {
            if (!DialogObject.isChatDialog(d.id) || SolegramHiddenChats.contains(hidden, d.id)) {
                continue; // hidden channels stay out of the Feed too
            }
            final TLRPC.Chat chat = mc.getChat(-d.id);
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
        for (TLRPC.Dialog d : mc.getAllDialogs()) {
            if (d.last_message_date <= since || !DialogObject.isChatDialog(d.id) || SolegramHiddenChats.contains(hidden, d.id)) {
                continue;
            }
            final TLRPC.Chat chat = mc.getChat(-d.id);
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
        final ArrayList<TLRPC.Chat> channels = new ArrayList<>();
        for (TLRPC.Dialog d : channelDialogs()) {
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
        for (TLRPC.Chat chat : channels) {
            requestedChannels.add(chat.id);
        }
        queue = channels;
        pendingRequests = 0;
        notifyChanged();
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
        final TLRPC.Chat chat = queue.remove(0);
        final TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = MessagesController.getInputPeer(chat);
        req.limit = POSTS_PER_CHANNEL;
        pendingRequests++;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (gen != generation) {
                return; // reload() already reset the counter for the new round
            }
            pendingRequests--;
            if (response instanceof TLRPC.messages_Messages) {
                final TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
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
    private ArrayList<Post> buildChannelPosts(TLRPC.Chat chat, ArrayList<TLRPC.Message> messages) {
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

    /** Merges all loaded channels into one list, newest first; recommended posts go in between, one every few. */
    private void rebuild() {
        final ArrayList<Post> result = new ArrayList<>();
        final java.util.HashSet<String> hiddenKeys = hidden();
        for (ArrayList<Post> list : byChannel.values()) {
            for (Post p : list) {
                if (p.key == null || !hiddenKeys.contains(p.key)) {
                    result.add(p);
                }
            }
        }
        Collections.sort(result, (a, b) -> Integer.compare(b.date, a.date));
        final ArrayList<Post> recs = new ArrayList<>();
        if (SolegramConfig.feedRecommendations) {
            for (ArrayList<Post> list : recommendedByChannel.values()) {
                for (Post p : list) {
                    if (p.key == null || !hiddenKeys.contains(p.key)) {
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
            // one recommended post after every REC_EVERY followed ones (two channels in a row never repeat)
            int r = 0;
            long lastRecChannel = 0;
            for (int i = 0; i < result.size(); i++) {
                posts.add(result.get(i));
                if ((i + 1) % REC_EVERY == 0 && r < recs.size()) {
                    int pick = r;
                    while (pick < recs.size() - 1 && recs.get(pick).channelId == lastRecChannel) {
                        pick++;
                    }
                    final Post rec = recs.remove(pick);
                    lastRecChannel = rec.channelId;
                    posts.add(rec);
                }
            }
            if (result.size() < REC_EVERY) {
                posts.addAll(recs); // few followed channels: the recommendations follow them
            }
        }
        notifyChanged();
    }

    // region Recommended posts: channels similar to the followed ones (Telegram's own «similar channels»)

    private static final int REC_EVERY = 4;
    private static final int REC_CHANNELS = 8;
    private static final int REC_POSTS = 2;
    private static final int REC_MIN_SUBSCRIBERS = 5000;
    private static final int REC_MAX_AGE = 7 * 24 * 60 * 60;
    private static final long REC_FRESH_MS = 3 * 60 * 60 * 1000L;
    /** Nothing came (no answer, nothing fit): try again this soon, not in REC_FRESH_MS. */
    private static final long REC_RETRY_MS = 30 * 60 * 1000L;
    private static final int REC_SEEDS = 6;
    private long recWaitingSince;
    private final HashMap<Long, ArrayList<Post>> recommendedByChannel = new HashMap<>();
    private long recsLoadedAt;
    private boolean recsLoading;
    private int recGeneration;

    /**
     * Only well-known, public, unrestricted channels: at least REC_MIN_SUBSCRIBERS, not marked scam or fake, no
     * restriction (Telegram marks adult and banned content with one), not followed and not hidden.
     */
    private boolean goodRecommendation(TLRPC.Chat chat, long[] hiddenIds) {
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
        // a count the server did not send (0) is not taken for a small channel: Telegram suggests known channels anyway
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
    private int recAsked, recAnswered, recFound, recPicked, recWithPosts, recPostsSeen;
    private String recLastError;

    /** A short report of the last recommendations round. */
    public String recommendationsReport() {
        return "on=" + SolegramConfig.feedRecommendations + " loading=" + recsLoading
            + " age=" + (recsLoadedAt == 0 ? "-" : ((System.currentTimeMillis() - recsLoadedAt) / 1000) + "s")
            + "\nasked=" + recAsked + " answered=" + recAnswered + " err=" + recLastError
            + "\nai=" + aiStatus
            + "\nfound=" + recFound + " candidates=" + recFromPosts + " resolved=" + recResolved + " picked=" + recPicked
            + "\ndropped: type=" + recDropped[0] + " followed=" + recDropped[1] + " private=" + recDropped[2]
            + " restricted=" + recDropped[3] + " small=" + recDropped[4] + " hidden=" + recDropped[5]
            + "\nchannels with posts=" + recWithPosts + " posts seen=" + recPostsSeen
            + "\nshown now=" + recommendedByChannel.size();
    }

    private void maybeLoadRecommendations() {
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
        recsLoading = true;
        final int gen = ++recGeneration;
        // the general list for this account + the lists of the three most active followed channels
        final ArrayList<TLRPC.Chat> seeds = new ArrayList<>();
        seeds.add(null);
        final MessagesController mc = MessagesController.getInstance(account);
        for (TLRPC.Dialog d : channelDialogs()) {
            final TLRPC.Chat chat = mc.getChat(-d.id);
            if (chat != null && ChatObject.isPublic(chat)) {
                seeds.add(chat);
            }
            if (seeds.size() >= REC_SEEDS + 1) {
                break;
            }
        }
        final HashMap<Long, Integer> votes = new HashMap<>();
        final HashMap<Long, TLRPC.Chat> found = new HashMap<>();
        final int[] left = {seeds.size()};
        recAsked = seeds.size();
        recAnswered = 0;
        recLastError = null;
        recFound = recPicked = recWithPosts = recPostsSeen = recFromPosts = recResolved = 0;
        java.util.Arrays.fill(recDropped, 0);
        for (TLRPC.Chat seed : seeds) {
            final TLRPC.TL_channels_getChannelRecommendations req = new TLRPC.TL_channels_getChannelRecommendations();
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
                    FileLog.d("feed recs: " + (seed != null ? seed.id : 0) + " " + error.text);
                }
                if (response instanceof TLRPC.messages_Chats) {
                    recAnswered++;
                    final ArrayList<TLRPC.Chat> chats = ((TLRPC.messages_Chats) response).chats;
                    MessagesController.getInstance(account).putChats(chats, false);
                    for (TLRPC.Chat chat : chats) {
                        found.put(chat.id, chat);
                        votes.put(chat.id, (votes.containsKey(chat.id) ? votes.get(chat.id) : 0) + 1);
                    }
                }
                if (--left[0] == 0) {
                    pickRecommended(gen, found, votes);
                }
            }));
        }
    }

    private void pickRecommended(int gen, HashMap<Long, TLRPC.Chat> found, HashMap<Long, Integer> votes) {
        final long[] hiddenIds = SolegramHiddenChats.idsFor(account);
        final ArrayList<TLRPC.Chat> picked = new ArrayList<>();
        recFound = found.size();
        for (TLRPC.Chat chat : found.values()) {
            if (goodRecommendation(chat, hiddenIds)) {
                picked.add(chat);
            }
        }
        // named by more followed channels first, then the bigger ones
        Collections.sort(picked, (a, b) -> {
            final int va = votes.containsKey(a.id) ? votes.get(a.id) : 0, vb = votes.containsKey(b.id) ? votes.get(b.id) : 0;
            return va != vb ? Integer.compare(vb, va) : Integer.compare(b.participants_count, a.participants_count);
        });
        while (picked.size() > REC_CHANNELS) {
            picked.remove(picked.size() - 1);
        }
        recPicked = picked.size();
        if (picked.size() < REC_CHANNELS) {
            // Telegram may suggest nothing at all (for some accounts every list comes back empty): Solegram AI names
            // channels like the followed ones (each checked here); without AI, the channels they repost and mention
            addFromAi(gen, picked);
            return;
        }
        startRecommendedPosts(gen, picked);
    }

    private void startRecommendedPosts(int gen, ArrayList<TLRPC.Chat> picked) {
        if (gen != recGeneration) {
            return;
        }
        if (picked.isEmpty()) {
            recsLoading = false;
            recsLoadedAt = System.currentTimeMillis();
            return;
        }
        final HashMap<Long, ArrayList<Post>> fresh = new HashMap<>();
        requestRecommended(gen, picked, 0, fresh);
    }

    // region Similar channels from the followed channels' own posts

    private static final int MAX_RESOLVES = 6;
    private static final int MAX_AI_RESOLVES = 12;
    private static final long AI_FRESH_MS = 24 * 60 * 60 * 1000L;
    private int resolveBudget = MAX_RESOLVES;
    private String aiStatus = "-";
    /** The next round may show the AI's consent dialog (the user asked for it: the report / the switch). */
    private boolean aiMayAsk;

    private android.content.SharedPreferences aiPrefs() {
        return org.telegram.messenger.ApplicationLoader.applicationContext.getSharedPreferences("solegram_feed_ai_" + account, android.content.Context.MODE_PRIVATE);
    }

    private static final java.util.regex.Pattern AI_NAME = java.util.regex.Pattern.compile("@([A-Za-z][A-Za-z0-9_]{4,31})");

    private void addFromAi(int gen, ArrayList<TLRPC.Chat> picked) {
        final android.content.SharedPreferences p = aiPrefs();
        final String cached = p.getString("names", "");
        if (!TextUtils.isEmpty(cached) && System.currentTimeMillis() - p.getLong("at", 0) < AI_FRESH_MS) {
            aiStatus = "cached";
            resolveAiNames(gen, picked, cached);
            return;
        }
        // the followed channels as the model reads them
        final MessagesController mc = MessagesController.getInstance(account);
        final StringBuilder in = new StringBuilder();
        int n = 0;
        for (TLRPC.Dialog d : channelDialogs()) {
            final TLRPC.Chat c = mc.getChat(-d.id);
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
            addFromPosts(gen, picked);
            return;
        }
        aiStatus = "asking";
        final boolean mayAsk = aiMayAsk;
        aiMayAsk = false;
        SolegramAI.similarChannels(in.toString(), mayAsk, (answer, error, source) -> {
            if (gen != recGeneration) {
                return;
            }
            if (answer == null) {
                aiStatus = error != null ? "failed " + error : "needs consent";
                addFromPosts(gen, picked);
                return;
            }
            final java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
            final java.util.regex.Matcher m = AI_NAME.matcher(answer);
            while (m.find() && names.size() < 30) {
                names.add(m.group(1).toLowerCase(java.util.Locale.ROOT));
            }
            aiStatus = "answered " + names.size();
            final String joined = TextUtils.join(" ", names);
            if (!names.isEmpty()) {
                aiPrefs().edit().putString("names", joined).putLong("at", System.currentTimeMillis()).apply();
            }
            resolveAiNames(gen, picked, joined);
        });
    }

    private void resolveAiNames(int gen, ArrayList<TLRPC.Chat> picked, String names) {
        final MessagesController mc = MessagesController.getInstance(account);
        final HashSet<Long> skip = new HashSet<>();
        for (TLRPC.Dialog d : mc.getAllDialogs()) {
            if (DialogObject.isChatDialog(d.id)) {
                skip.add(-d.id);
            }
        }
        for (TLRPC.Chat c : picked) {
            skip.add(c.id);
        }
        final HashSet<String> skipNames = new HashSet<>();
        for (TLRPC.Dialog d : channelDialogs()) {
            final String u = ChatObject.getPublicUsername(mc.getChat(-d.id));
            if (u != null) {
                skipNames.add(u.toLowerCase(java.util.Locale.ROOT));
            }
        }
        final ArrayList<Candidate> list = new ArrayList<>();
        for (String name : names.split(" ")) {
            if (name.isEmpty() || skipNames.contains(name)) {
                continue;
            }
            final Candidate c = new Candidate();
            c.username = name;
            list.add(c);
        }
        if (list.isEmpty()) {
            addFromPosts(gen, picked);
            return;
        }
        recFromPosts = list.size();
        recResolved = 0;
        resolveBudget = MAX_AI_RESOLVES;
        resolveNext(gen, list, 0, picked, 0, skip);
    }
    private final HashMap<Long, Integer> sourceVotes = new HashMap<>();
    private final HashMap<Long, TLRPC.Chat> sourceChats = new HashMap<>();
    private final HashMap<String, Integer> mentionVotes = new HashMap<>();
    /** Usernames already looked up (lower case → channel id, 0 = not a usable channel): never asked twice. */
    private final HashMap<String, Long> resolvedNames = new HashMap<>();
    private int recFromPosts, recResolved;

    private static final java.util.regex.Pattern TME = java.util.regex.Pattern.compile(
        "(?i)^(?:https?://)?(?:www\\.)?(?:t\\.me|telegram\\.me|telegram\\.dog)/([a-z0-9_]{5,32})(?:[/?#].*)?$");
    private static final java.util.regex.Pattern NAME = java.util.regex.Pattern.compile("(?i)^[a-z][a-z0-9_]{4,31}$");

    /** Reposts (forwarded from a channel) and @mentions / t.me links in a followed channel's posts. */
    private void collectSources(TLRPC.Chat from, TLRPC.messages_Messages res) {
        try {
            final HashMap<Long, TLRPC.Chat> chats = new HashMap<>();
            for (TLRPC.Chat c : res.chats) {
                chats.put(c.id, c);
            }
            for (TLRPC.Message m : res.messages) {
                if (m.fwd_from != null && m.fwd_from.from_id instanceof TLRPC.TL_peerChannel) {
                    final long id = m.fwd_from.from_id.channel_id;
                    if (id != from.id) {
                        sourceVotes.put(id, (sourceVotes.containsKey(id) ? sourceVotes.get(id) : 0) + 2);
                        final TLRPC.Chat c = chats.get(id);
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

    private static final class Candidate {
        long id;
        TLRPC.Chat chat;
        String username;
        int votes;
    }

    private void addFromPosts(int gen, ArrayList<TLRPC.Chat> picked) {
        final MessagesController mc = MessagesController.getInstance(account);
        final HashSet<Long> skip = new HashSet<>();
        for (TLRPC.Dialog d : mc.getAllDialogs()) {
            if (DialogObject.isChatDialog(d.id)) {
                skip.add(-d.id);
            }
        }
        for (TLRPC.Chat c : picked) {
            skip.add(c.id);
        }
        final HashSet<String> skipNames = new HashSet<>();
        for (TLRPC.Dialog d : channelDialogs()) {
            final String u = ChatObject.getPublicUsername(mc.getChat(-d.id));
            if (u != null) {
                skipNames.add(u.toLowerCase(java.util.Locale.ROOT));
            }
        }
        final HashMap<String, Candidate> byName = new HashMap<>();
        final ArrayList<Candidate> list = new ArrayList<>();
        for (java.util.Map.Entry<Long, Integer> en : sourceVotes.entrySet()) {
            if (skip.contains(en.getKey())) {
                continue;
            }
            final Candidate c = new Candidate();
            c.id = en.getKey();
            c.votes = en.getValue();
            c.chat = sourceChats.get(c.id);
            final String u = c.chat != null ? ChatObject.getPublicUsername(c.chat) : null;
            c.username = u != null ? u.toLowerCase(java.util.Locale.ROOT) : null;
            if (c.username != null) {
                if (skipNames.contains(c.username)) {
                    continue;
                }
                byName.put(c.username, c);
            }
            list.add(c);
        }
        for (java.util.Map.Entry<String, Integer> en : mentionVotes.entrySet()) {
            if (skipNames.contains(en.getKey())) {
                continue;
            }
            final Candidate known = byName.get(en.getKey());
            if (known != null) {
                known.votes += en.getValue();
                continue;
            }
            final Candidate c = new Candidate();
            c.username = en.getKey();
            c.votes = en.getValue();
            list.add(c);
        }
        Collections.sort(list, (a, b) -> Integer.compare(b.votes, a.votes));
        recFromPosts = list.size();
        recResolved = 0;
        resolveBudget = MAX_RESOLVES;
        resolveNext(gen, list, 0, picked, 0, skip);
    }

    /** One candidate after another: a full channel goes in as it is, a username is looked up (few, each only once). */
    private void resolveNext(int gen, ArrayList<Candidate> list, int index, ArrayList<TLRPC.Chat> picked, int resolves, HashSet<Long> skip) {
        if (gen != recGeneration) {
            return;
        }
        final long[] hiddenIds = SolegramHiddenChats.idsFor(account);
        final MessagesController mc = MessagesController.getInstance(account);
        int i = index;
        while (i < list.size() && picked.size() < REC_CHANNELS) {
            final Candidate c = list.get(i++);
            TLRPC.Chat chat = c.chat != null && !c.chat.min && c.chat.access_hash != 0 ? c.chat : null;
            if (chat == null && c.username != null && resolvedNames.containsKey(c.username)) {
                final long id = resolvedNames.get(c.username);
                chat = id != 0 ? mc.getChat(id) : null;
                if (chat == null) {
                    continue;
                }
            }
            if (chat != null) {
                if (!skip.contains(chat.id) && goodRecommendation(chat, hiddenIds)) {
                    picked.add(chat);
                    skip.add(chat.id);
                }
                continue;
            }
            if (c.username == null || resolves >= resolveBudget) {
                continue;
            }
            final int next = i;
            final int nextResolves = resolves + 1;
            final String username = c.username;
            final TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
            req.username = username;
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                long found = 0;
                if (response instanceof TLRPC.TL_contacts_resolvedPeer) {
                    final TLRPC.TL_contacts_resolvedPeer r = (TLRPC.TL_contacts_resolvedPeer) response;
                    mc.putUsers(r.users, false);
                    mc.putChats(r.chats, false);
                    if (r.peer instanceof TLRPC.TL_peerChannel) {
                        found = r.peer.channel_id;
                        recResolved++;
                    }
                } else if (error != null) {
                    recLastError = "resolve " + error.text;
                    if (error.text != null && error.text.startsWith("FLOOD_WAIT")) {
                        // no more look-ups this round
                        resolvedNames.put(username, 0L);
                        AndroidUtilities.runOnUIThread(() -> resolveNext(gen, list, next, picked, resolveBudget, skip), 300);
                        return;
                    }
                }
                resolvedNames.put(username, found);
                if (gen != recGeneration) {
                    return;
                }
                if (found != 0) {
                    final TLRPC.Chat got = mc.getChat(found);
                    if (got != null && !skip.contains(got.id) && goodRecommendation(got, SolegramHiddenChats.idsFor(account))) {
                        picked.add(got);
                        skip.add(got.id);
                    }
                }
                AndroidUtilities.runOnUIThread(() -> resolveNext(gen, list, next, picked, nextResolves, skip), 300);
            }));
            return;
        }
        recPicked = picked.size();
        startRecommendedPosts(gen, picked);
    }

    // endregion

    /** The picked channels' last posts, one channel after another (a light load next to the followed ones). */
    private void requestRecommended(int gen, ArrayList<TLRPC.Chat> channels, int index, HashMap<Long, ArrayList<Post>> fresh) {
        if (gen != recGeneration) {
            return;
        }
        if (index >= channels.size()) {
            recsLoading = false;
            recsLoadedAt = System.currentTimeMillis();
            recommendedByChannel.clear();
            recommendedByChannel.putAll(fresh);
            rebuild();
            return;
        }
        // waits while a message is going out, but not for ever (a message stuck in sending kept the posts away for good)
        if (SendMessagesHelper.getInstance(account).isSendingAnyMessage()) {
            final long now = SystemClock.elapsedRealtime();
            if (recWaitingSince == 0) {
                recWaitingSince = now;
            }
            if (now - recWaitingSince < 8000) {
                AndroidUtilities.runOnUIThread(() -> requestRecommended(gen, channels, index, fresh), 600);
                return;
            }
        } else {
            recWaitingSince = 0;
        }
        final TLRPC.Chat chat = channels.get(index);
        final TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = MessagesController.getInputPeer(chat);
        req.limit = 6;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (gen != recGeneration) {
                return;
            }
            if (response instanceof TLRPC.messages_Messages) {
                final TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                MessagesController.getInstance(account).putUsers(res.users, false);
                MessagesController.getInstance(account).putChats(res.chats, false);
                final int now = ConnectionsManager.getInstance(account).getCurrentTime();
                final ArrayList<TLRPC.Message> list = new ArrayList<>();
                recPostsSeen += res.messages.size();
                for (TLRPC.Message m : res.messages) {
                    if (m instanceof TLRPC.TL_message && now - m.date < REC_MAX_AGE) {
                        list.add(m);
                    }
                }
                final ArrayList<Post> posts = buildChannelPosts(chat, list);
                while (posts.size() > REC_POSTS) {
                    posts.remove(posts.size() - 1);
                }
                for (Post p : posts) {
                    p.recommended = true;
                }
                if (!posts.isEmpty()) {
                    fresh.put(chat.id, posts);
                    recWithPosts++;
                }
            } else if (error != null) {
                recLastError = "history " + error.text;
            }
            AndroidUtilities.runOnUIThread(() -> requestRecommended(gen, channels, index + 1, fresh), 250);
        }));
    }

    /** Loads the recommendations again now (the betas' report). */
    public void forceRecommendations() {
        if (recsLoading) {
            return;
        }
        recsLoadedAt = 0;
        recommendedByChannel.clear();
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
