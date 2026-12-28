/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Song lyrics: synced lines when a source has them, plain text otherwise. Asked only when the lyrics are opened, with
 * the track's title, artist and length; kept in memory. Sources, one after another until good synced lyrics are found:
 * LRCLIB (lrclib.net, a free open lyrics library: exact lookup, then searches), NetEase Cloud Music's public web API
 * (synced, many Russian and world songs), then lyrics.ovh (plain text). Titles are cleaned first (track numbers, file
 * extensions, «(Official Video)», «(feat. …)», «- Remastered»; «Artist - Title» file names are split) and every answer
 * must match the title and one of the artists (also across Cyrillic/Latin spelling). Lyrics of a version whose length is
 * far from the track's are shown as plain text (their times would be off).
 */
public final class SolegramLyrics {

    public static final class Line {
        /** Start in milliseconds (-1 for plain lyrics). */
        public final long time;
        public final String text;
        /** When the singing of this line ends (-1: unknown, guessed by {@link #timeLetters}). */
        long end = -1;
        /** Word (or syllable) timing from the source: start / end ms and the text range each covers; null = none. */
        long[] segStart, segEnd;
        int[] segFrom, segTo;
        /**
         * Karaoke: when each letter starts and ends being sung (ms), as long as the text; null for plain lyrics.
         * {@link #wordTimed}: the source said when each word is sung (else the line's time is spread by syllables).
         */
        public long[] letterStart, letterEnd;
        public boolean wordTimed;

        Line(long time, String text) {
            this.time = time;
            this.text = text;
        }

        /** How much of the line is sung at {@code ms}: whole letters before it plus a fraction of the next. */
        public float sungAt(long ms) {
            if (letterStart == null || letterStart.length == 0) {
                return 0;
            }
            final int n = letterStart.length;
            if (ms >= letterEnd[n - 1]) {
                return n;
            }
            // binary search: the last letter that has started
            int lo = 0, hi = n - 1, at = -1;
            while (lo <= hi) {
                final int mid = (lo + hi) >>> 1;
                if (letterStart[mid] <= ms) {
                    at = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            if (at < 0) {
                return 0;
            }
            final long len = letterEnd[at] - letterStart[at];
            final float f = len <= 0 ? 1f : Math.min(1f, (ms - letterStart[at]) / (float) len);
            return at + f;
        }
    }

    public static final class Lyrics {
        public final ArrayList<Line> lines = new ArrayList<>();
        public boolean synced;
        public boolean instrumental;

        /** The line playing at a moment (-1 before the first). */
        public int lineAt(long ms) {
            if (!synced) {
                return -1;
            }
            int found = -1;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).time <= ms) {
                    found = i;
                } else {
                    break;
                }
            }
            return found;
        }

        /** The same lines without their times. */
        Lyrics plain() {
            final Lyrics l = new Lyrics();
            l.instrumental = instrumental;
            for (Line ln : lines) {
                l.lines.add(new Line(-1, ln.text));
            }
            return l;
        }
    }

    private static final String API = "https://lrclib.net/api/";
    private static final String NETEASE = "https://music.163.com/api/";
    private static final String OVH = "https://api.lyrics.ovh/v1/";
    private static final String AGENT = "Solegram (https://github.com/ykypa/Solegram)";
    private static final String BROWSER = "Mozilla/5.0";
    /** NetEase credit lines («作词 : …», «制作人 : …»). */
    private static final String CYRILLIC = "абвгдеёжзийклмнопрстуфхцчшщъыьэюяіїєґ";
    private static final String[] LATIN = {"a", "b", "v", "g", "d", "e", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p", "r",
            "s", "t", "u", "f", "kh", "ts", "ch", "sh", "shch", "", "y", "", "e", "yu", "ya", "i", "yi", "ye", "g"};

    /** Patterns apart: if one ever fails on a device it fails the lookup (caught there), not the player. */
    private static final class Rx {
        static final Pattern TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
        static final Pattern WORD_TAG = Pattern.compile("<(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?>");
        static final Pattern YRC_LINE = Pattern.compile("\\[(\\d{1,9}),(\\d{1,9})]");
        static final Pattern YRC_WORD = Pattern.compile("\\((\\d{1,9}),(\\d{1,9}),-?\\d{1,9}\\)");
        static final Pattern ANY_TAG = Pattern.compile("\\[[^\\]]*]");
        static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        static final Pattern EXTENSION = Pattern.compile("\\.(mp3|m4a|flac|ogg|opus|wav|aac|wma)$", FLAGS);
        static final Pattern TRACK_NUMBER = Pattern.compile("^\\d{1,3}\\s*[.\\-_)]\\s*");
        static final Pattern JUNK = Pattern.compile("\\s*[(\\[]\\s*(?:official|lyric|lyrics|audio|video|music video|clip|клип|премьера|hd|hq|4k|mv|visuali[sz]er|explicit|clean|prod\\.?|remaster|remastered|bonus|текст)[^)\\]]*[)\\]]", FLAGS);
        static final Pattern FEAT = Pattern.compile("\\s*[(\\[]?\\s*(?:feat\\.?|ft\\.?|featuring|при уч\\.?)\\s+[^)\\]]*[)\\]]?", FLAGS);
        static final Pattern TAIL = Pattern.compile("\\s+-\\s+(?:(?:\\d{4}\\s+)?remaster(?:ed)?|radio edit|single version|original mix).*$", FLAGS);
        static final Pattern BRACKETS = Pattern.compile("\\s*[(\\[][^)\\]]*[)\\]]");
        static final Pattern ARTIST_SPLIT = Pattern.compile("\\s*(?:,|&|;|/|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bx\\b|\\bх\\b|\\bvs\\.?)\\s*", FLAGS); // Android: \b and \w are Unicode already, UNICODE_CHARACTER_CLASS throws
        static final Pattern NOT_LETTER = Pattern.compile("[^\\p{L}\\p{Nd}]");
        static final Pattern CREDIT = Pattern.compile("^\\s*[^:：]{0,24}[\\u4e00-\\u9fff][^:：]{0,24}[:：]");
    }

    /** Results by track (null value: looked up, nothing found). */
    private static final HashMap<String, Lyrics> cache = new java.util.LinkedHashMap<String, Lyrics>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, Lyrics> eldest) {
            return size() > 48; // the recent tracks only (each holds per-letter timing)
        }
    };

    private SolegramLyrics() {
    }

    private static String key(String title, String artist, int seconds) {
        return (artist == null ? "" : artist.toLowerCase()) + "\n" + (title == null ? "" : title.toLowerCase()) + "\n" + seconds;
    }

    public static boolean isCached(String title, String artist, int seconds) {
        return cache.containsKey(key(title, artist, seconds));
    }

    @Nullable
    public static Lyrics cached(String title, String artist, int seconds) {
        return cache.get(key(title, artist, seconds));
    }

    /** Looks the lyrics up; {@code done} runs on the UI thread with them, or null when there are none. */
    public static void load(String title, String artist, int seconds, Utilities.Callback<Lyrics> done) {
        if (TextUtils.isEmpty(title)) {
            done.run(null);
            return;
        }
        final String k = key(title, artist, seconds);
        if (cache.containsKey(k)) {
            done.run(cache.get(k));
            return;
        }
        SolegramNet.lyrics().postRunnable(() -> {
            final Search s = new Search(title, artist, seconds);
            Lyrics result = null;
            try {
                result = s.run();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final Lyrics r = result;
            // no source answered at all (no network): don't remember "nothing", try again next time
            final boolean remember = r != null || s.answered;
            AndroidUtilities.runOnUIThread(() -> {
                if (remember) {
                    cache.put(k, r);
                }
                done.run(r);
            });
        });
    }

    // ------------------------------------------------------------------ matching

    static String cleanTitle(String t) {
        t = Rx.EXTENSION.matcher(t.trim()).replaceAll("").trim();
        t = Rx.TRACK_NUMBER.matcher(t).replaceAll("");
        t = Rx.JUNK.matcher(t).replaceAll("");
        t = Rx.FEAT.matcher(t).replaceAll("");
        t = Rx.TAIL.matcher(t).replaceAll("");
        t = t.replaceAll("\\s+", " ").trim();
        int a = 0, b = t.length();
        while (a < b && " -_".indexOf(t.charAt(a)) >= 0) a++;
        while (b > a && " -_".indexOf(t.charAt(b - 1)) >= 0) b--;
        return t.substring(a, b);
    }

    static ArrayList<String> artists(String a) {
        final ArrayList<String> out = new ArrayList<>();
        if (a == null) {
            return out;
        }
        for (String x : Rx.ARTIST_SPLIT.split(a)) {
            x = x.trim();
            if (!x.isEmpty()) {
                out.add(x);
            }
        }
        return out;
    }

    /** Lower case, Cyrillic spelled in Latin letters, only letters and digits (Джарахов = Dzharakhov). */
    static String norm(String s) {
        s = s.toLowerCase().replace('ё', 'е');
        final StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            final int j = CYRILLIC.indexOf(c);
            if (j >= 0) {
                b.append(LATIN[j]);
            } else {
                b.append(c);
            }
        }
        s = b.toString().replace('j', 'y').replace("x", "ks").replace("h", "");
        return Rx.NOT_LETTER.matcher(s).replaceAll("");
    }

    private static String bare(String t) {
        final String b = Rx.BRACKETS.matcher(t).replaceAll("").trim();
        return b.isEmpty() ? t : b;
    }

    static boolean titleOk(String want, String got) {
        if (got == null) {
            return false;
        }
        final String a = norm(bare(cleanTitle(want)));
        final String b = norm(bare(cleanTitle(got)));
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (a.equals(b)) {
            return true;
        }
        if (a.length() < 4 || b.length() < 4 || !a.contains(b) && !b.contains(a)) {
            return false;
        }
        // «Song 2» is another song than «Song»
        final String rest = a.length() > b.length() ? a.replace(b, "") : b.replace(a, "");
        return !rest.matches("\\d+");
    }

    static boolean artistOk(String want, String got) {
        if (TextUtils.isEmpty(want)) {
            return true;
        }
        if (got == null) {
            return false;
        }
        final ArrayList<String> gs = new ArrayList<>();
        for (String g : artists(got)) {
            gs.add(norm(g));
        }
        gs.add(norm(got));
        for (String w0 : artists(want)) {
            final String w = norm(w0);
            if (w.isEmpty()) {
                continue;
            }
            for (String g : gs) {
                if (!g.isEmpty() && (w.equals(g) || w.length() >= 4 && (g.contains(w) || w.contains(g) && g.length() >= 4))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** One lookup: the cleaned names, the best lyrics found so far. */
    private static final class Search {
        final String title, artist, first;
        final int seconds;
        boolean answered;
        Lyrics best;
        double bestRank = Double.MAX_VALUE;

        Search(String rawTitle, String rawArtist, int seconds) {
            String t = cleanTitle(rawTitle);
            String a = rawArtist == null ? "" : rawArtist.trim();
            final String al = a.toLowerCase();
            if (al.equals("unknown") || al.equals("unknown artist") || al.equals("<unknown>") || al.equals("неизвестный исполнитель")) {
                a = "";
            }
            final int dash = t.indexOf(" - ");
            if (a.isEmpty() && dash > 0) {
                a = t.substring(0, dash).trim();
                t = cleanTitle(t.substring(dash + 3));
            }
            if (t.isEmpty()) {
                t = rawTitle.trim();
            }
            title = t;
            artist = a;
            final ArrayList<String> list = artists(a);
            first = list.isEmpty() ? "" : list.get(0);
            this.seconds = seconds;
        }

        /** Lower is better: synced and close in length, then synced a bit off, then plain/far, then instrumental. */
        private void offer(Lyrics l, double diff) {
            if (l == null) {
                return;
            }
            double rank;
            if (l.synced && seconds > 0 && diff <= 8 && wordTimed(l)) { // (an unknown length can't tell the version)
                rank = -1 + diff / 100; // word by word (karaoke): better than any line-timed version
            } else if (l.synced && diff <= 8) {
                rank = diff / 100;
            } else if (l.synced && diff <= 20) {
                rank = 1 + diff / 100;
            } else if (!l.lines.isEmpty()) {
                rank = 2;
                if (l.synced) {
                    l = l.plain();
                }
            } else {
                rank = 2.5;
            }
            if (rank < bestRank) {
                bestRank = rank;
                best = l;
            }
        }

        private boolean good() {
            return bestRank < 1;
        }

        private boolean wordTimed(Lyrics l) {
            for (Line ln : l.lines) {
                if (ln.wordTimed) {
                    return true;
                }
            }
            return false;
        }

        private double diff(double duration) {
            return seconds > 0 && duration > 0 ? Math.abs(duration - seconds) : 0;
        }

        @Nullable
        /** NetEase is asked only for word timing, quickly (LRCLIB's lines are already good). */
        boolean wordsOnly;

        private String get(String url, String agent) {
            try {
                final String body = wordsOnly ? fetch(url, agent, 2500, 3000) : fetch(url, agent);
                if (body != null) {
                    answered = true;
                }
                return body;
            } catch (Exception e) {
                return null;
            }
        }

        Lyrics run() {
            lrclib();
            // NetEase too, even with good lines from LRCLIB: it often has the words' own timing (karaoke). With a good
            // LRCLIB result already in hand it is only asked quickly (short timeouts) and only word timing is taken.
            if (bestRank >= 0) {
                wordsOnly = good();
                netease();
            }
            if (best == null) {
                ovh();
            }
            return best;
        }

        private void lrclibOne(JSONObject o) {
            if (o == null || !titleOk(title, o.optString("trackName")) || !artistOk(artist, o.optString("artistName"))) {
                return;
            }
            offer(parse(o), diff(o.optDouble("duration", 0)));
        }

        private void lrclib() {
            try {
                if (!artist.isEmpty()) {
                    final String body = get(API + "get?track_name=" + enc(title) + "&artist_name=" + enc(artist) + (seconds > 0 ? "&duration=" + seconds : ""), AGENT);
                    if (!TextUtils.isEmpty(body)) {
                        lrclibOne(new JSONObject(body));
                    }
                    if (good()) {
                        return;
                    }
                }
                final ArrayList<String> queries = new ArrayList<>();
                if (!first.isEmpty()) {
                    queries.add("track_name=" + enc(title) + "&artist_name=" + enc(first));
                }
                queries.add("q=" + enc((first.isEmpty() ? "" : first + " ") + title));
                if (!first.isEmpty()) {
                    queries.add("track_name=" + enc(title));
                }
                for (String q : queries) {
                    final String body = get(API + "search?" + q, AGENT);
                    if (!TextUtils.isEmpty(body)) {
                        final JSONArray a = new JSONArray(body);
                        for (int i = 0; i < a.length() && i < 20; i++) {
                            lrclibOne(a.optJSONObject(i));
                        }
                    }
                    if (good()) {
                        return;
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        private void netease() {
            try {
                final String body = get(NETEASE + "search/get?s=" + enc((first.isEmpty() ? "" : first + " ") + title) + "&type=1&limit=10", BROWSER);
                if (TextUtils.isEmpty(body)) {
                    return;
                }
                final JSONObject result = new JSONObject(body).optJSONObject("result");
                final JSONArray songs = result != null ? result.optJSONArray("songs") : null;
                if (songs == null) {
                    return;
                }
                final ArrayList<JSONObject> matching = new ArrayList<>();
                for (int i = 0; i < songs.length(); i++) {
                    final JSONObject so = songs.optJSONObject(i);
                    if (so == null || !titleOk(title, so.optString("name"))) {
                        continue;
                    }
                    final JSONArray ar = so.optJSONArray("artists");
                    final StringBuilder names = new StringBuilder();
                    for (int j = 0; ar != null && j < ar.length(); j++) {
                        final JSONObject x = ar.optJSONObject(j);
                        if (x != null) {
                            if (names.length() > 0) names.append(" & ");
                            names.append(x.optString("name"));
                        }
                    }
                    if (artistOk(artist, names.toString())) {
                        matching.add(so);
                    }
                }
                java.util.Collections.sort(matching, (a, b) -> Double.compare(diff(a.optDouble("duration", 0) / 1000), diff(b.optDouble("duration", 0) / 1000)));
                for (int i = 0; i < matching.size() && i < 2; i++) {
                    final JSONObject so = matching.get(i);
                    final String lb = get(NETEASE + "song/lyric/v1?id=" + so.optLong("id") + "&lv=1&yv=1", BROWSER);
                    if (TextUtils.isEmpty(lb)) {
                        continue;
                    }
                    final JSONObject answer = new JSONObject(lb);
                    final JSONObject yrc = answer.optJSONObject("yrc");
                    final JSONObject lrcOfYrc = answer.optJSONObject("lrc");
                    final String lrcText = lrcOfYrc != null ? lrcOfYrc.optString("lyric") : "";
                    // the word-timed text sometimes runs words together («I'mgoing»): the same answer's lines spell it right
                    final Lyrics words = yrc != null ? parseYrc(yrc.optString("lyric"), TextUtils.isEmpty(lrcText) ? null : parseText(lrcText, true)) : null;
                    if (words != null) {
                        offer(words, diff(so.optDouble("duration", 0) / 1000));
                        if (bestRank < 0) {
                            return; // word-timed and close in length: nothing better will come
                        }
                    }
                    if (wordsOnly) {
                        continue;
                    }
                    final JSONObject lrc = answer.optJSONObject("lrc");
                    final String text = lrc != null ? lrc.optString("lyric") : "";
                    if (TextUtils.isEmpty(text) || text.contains("纯音乐")) {
                        continue;
                    }
                    final Lyrics l = parseText(text, true);
                    if (l != null && l.lines.size() >= 4) {
                        offer(l, diff(so.optDouble("duration", 0) / 1000));
                        if (good()) {
                            return;
                        }
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        private void ovh() {
            if (first.isEmpty()) {
                return;
            }
            try {
                final String body = get(OVH + enc(first).replace("+", "%20") + "/" + enc(title).replace("+", "%20"), AGENT);
                if (TextUtils.isEmpty(body)) {
                    return;
                }
                final String text = new JSONObject(body).optString("lyrics");
                if (!TextUtils.isEmpty(text) && !text.trim().isEmpty()) {
                    offer(parseText(text.replace("\r\n", "\n").trim(), false), 0);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    private static long tagMs(Matcher m) {
        final long min = Long.parseLong(m.group(1));
        final long sec = Long.parseLong(m.group(2));
        long frac = 0;
        if (m.group(3) != null) {
            final String f = m.group(3);
            frac = Long.parseLong(f) * (f.length() == 1 ? 100 : f.length() == 2 ? 10 : 1);
        }
        return min * 60_000L + sec * 1000L + frac;
    }

    private static Lyrics parse(JSONObject o) {
        final boolean instrumental = o.optBoolean("instrumental");
        String text = o.optString("syncedLyrics");
        if (TextUtils.isEmpty(text) || "null".equals(text)) {
            text = o.optString("plainLyrics");
        }
        Lyrics l = !TextUtils.isEmpty(text) && !"null".equals(text) ? parseText(text, false) : null;
        if (l == null && instrumental) {
            l = new Lyrics();
        }
        if (l != null) {
            l.instrumental = instrumental;
        }
        return l;
    }

    // ------------------------------------------------------------------ karaoke timing

    private static final String VOWELS = "aeiouyAEIOUYаеёиоуыэюяАЕЁИОУЫЭЮЯіїєІЇЄàáâãäåèéêëìíîïòóôõöùúûüýÿæœøÀÁÂÃÄÅÈÉÊËÌÍÎÏÒÓÔÕÖÙÚÛÜÝŸÆŒØ";

    private static boolean vowel(char c) {
        return VOWELS.indexOf(c) >= 0;
    }

    private static boolean wordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '\'' || c == '’';
    }

    /** Syllables in a word, roughly: groups of vowels (at least one). */
    private static int syllables(String text, int from, int to) {
        int n = 0;
        boolean was = false;
        for (int i = from; i < to; i++) {
            final boolean v = vowel(text.charAt(i));
            if (v && !was) {
                n++;
            }
            was = v;
        }
        return Math.max(1, n);
    }

    /**
     * Spreads a word's time over its letters the way it is sung: consonants are short (≤ 70 ms each, never more than
     * 35% of the word), the vowels share the rest — so a held note stays on its vowel (the last vowel of the word,
     * where a long note usually lands, gets 1.7× the others). Non-letters (spaces, commas) take no time.
     */
    private static void spreadWord(String text, int from, int to, long start, long end, long[] ls, long[] le) {
        final long dur = Math.max(0, end - start);
        int consonants = 0, vowels = 0, lastVowel = -1;
        for (int i = from; i < to; i++) {
            final char c = text.charAt(i);
            if (!wordChar(c)) {
                continue;
            }
            if (vowel(c)) {
                vowels++;
                lastVowel = i;
            } else {
                consonants++;
            }
        }
        double consTime = 0, vowelUnit = 0, plainUnit = 0;
        if (vowels == 0) {
            plainUnit = consonants > 0 ? dur / (double) consonants : 0;
        } else {
            consTime = consonants == 0 ? 0 : Math.min(70, dur * 0.35 / consonants);
            final double vowelWeights = vowels - 1 + 1.7;
            vowelUnit = (dur - consTime * consonants) / vowelWeights;
        }
        double t = start;
        for (int i = from; i < to; i++) {
            final char c = text.charAt(i);
            double d;
            if (!wordChar(c)) {
                d = 0;
            } else if (vowels == 0) {
                d = plainUnit;
            } else if (vowel(c)) {
                d = vowelUnit * (i == lastVowel ? 1.7 : 1.0);
            } else {
                d = consTime;
            }
            ls[i] = Math.round(t);
            t += d;
            le[i] = Math.round(t);
        }
    }

    /** Fills every synced line's letter times (karaoke) from its word timing, or from its start and the next line's. */
    private static void timeLetters(Lyrics l) {
        if (!l.synced) {
            return;
        }
        for (int li = 0; li < l.lines.size(); li++) {
            final Line ln = l.lines.get(li);
            final String text = ln.text;
            final int n = text.length();
            if (ln.time < 0 || n == 0) {
                continue;
            }
            final long[] ls = new long[n], le = new long[n];
            long next = -1;
            for (int j = li + 1; j < l.lines.size(); j++) {
                if (l.lines.get(j).time > ln.time) {
                    next = l.lines.get(j).time;
                    break;
                }
            }
            if (ln.segStart != null && ln.segStart.length > 0) {
                ln.wordTimed = true;
                long prevEnd = ln.time;
                int filled = 0;
                for (int k = 0; k < ln.segStart.length; k++) {
                    final int from = Math.max(filled, ln.segFrom[k]), to = Math.max(from, ln.segTo[k]);
                    long a = Math.max(ln.segStart[k], prevEnd);
                    long b = ln.segEnd[k];
                    if (b < 0) { // the last word of an enhanced LRC line without a closing time
                        b = next > a ? Math.min(next - 100, a + 900) : a + 600;
                    }
                    b = Math.max(a, b);
                    // text between the timed words (a space, a quote) is sung when the next word starts
                    for (int i = filled; i < from; i++) {
                        ls[i] = a;
                        le[i] = a;
                    }
                    spreadWord(text, from, to, a, b, ls, le);
                    filled = Math.max(filled, to);
                    prevEnd = b;
                }
                for (int i = filled; i < n; i++) {
                    ls[i] = prevEnd;
                    le[i] = prevEnd;
                }
            } else {
                // only the line's start is known: the words are sung one after another, each for its syllables
                int syl = 0;
                for (int i = 0; i < n; ) {
                    if (!wordChar(text.charAt(i))) {
                        i++;
                        continue;
                    }
                    int j = i;
                    while (j < n && wordChar(text.charAt(j))) {
                        j++;
                    }
                    syl += syllables(text, i, j);
                    i = j;
                }
                final long gap = next > ln.time ? next - ln.time : 5000;
                long sung = ln.end > ln.time ? ln.end - ln.time : Math.min(Math.max(600, gap - 150), syl * 330L + 250);
                sung = Math.max(Math.min(gap, 400), sung);
                double unit = sung / (syl + 0.4 * Math.max(1, wordCount(text)));
                double t = ln.time;
                for (int i = 0; i < n; ) {
                    if (!wordChar(text.charAt(i))) {
                        ls[i] = Math.round(t);
                        le[i] = Math.round(t);
                        i++;
                        continue;
                    }
                    int j = i;
                    while (j < n && wordChar(text.charAt(j))) {
                        j++;
                    }
                    final double d = unit * (syllables(text, i, j) + 0.4);
                    spreadWord(text, i, j, Math.round(t), Math.round(t + d), ls, le);
                    t += d;
                    i = j;
                }
            }
            // never back in time: letters are sung one after another (the karaoke search relies on it)
            long last = ln.time;
            for (int i = 0; i < n; i++) {
                ls[i] = Math.max(ls[i], last);
                le[i] = Math.max(le[i], ls[i]);
                last = le[i];
            }
            ln.letterStart = ls;
            ln.letterEnd = le;
            ln.segStart = ln.segEnd = null;
            ln.segFrom = ln.segTo = null;
        }
    }

    private static int wordCount(String text) {
        int c = 0;
        boolean in = false;
        for (int i = 0; i < text.length(); i++) {
            final boolean w = wordChar(text.charAt(i));
            if (w && !in) {
                c++;
            }
            in = w;
        }
        return c;
    }

    /**
     * NetEase's word-timed lyrics (YRC): «[lineStart,lineDur](wordStart,wordDur,0)word(…)word…» per line (credit lines
     * are JSON objects starting with '{'). Null when there are no timed lines.
     */
    /** Letters only (no spaces): two spellings of a line «match» when these are equal. */
    private static String letters(String t) {
        final StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            final char c = t.charAt(i);
            if (!Character.isWhitespace(c)) {
                b.append(c);
            }
        }
        return b.toString();
    }

    /**
     * The same line spelt with proper spaces (from the plain timed lyrics, within 1.5 s and with the same letters), and
     * the word ranges moved onto it; null when there is none.
     */
    @Nullable
    private static String respace(String text, long time, int[] from, int[] to, @Nullable Lyrics lines) {
        if (lines == null) {
            return null;
        }
        final String want = letters(text);
        Line best = null;
        long bestD = 1500;
        for (Line o : lines.lines) {
            final long d = Math.abs(o.time - time);
            if (d <= bestD && !o.text.equals(text) && letters(o.text).equals(want)) {
                best = o;
                bestD = d;
            }
        }
        if (best == null) {
            return null;
        }
        final String to2 = best.text;
        final int[] pos = new int[want.length()];
        for (int i = 0, k = 0; i < to2.length() && k < pos.length; i++) {
            if (!Character.isWhitespace(to2.charAt(i))) {
                pos[k++] = i;
            }
        }
        for (int s = 0; s < from.length; s++) {
            final int a = lettersBefore(text, from[s]), b = lettersBefore(text, to[s]);
            from[s] = a < pos.length ? pos[a] : to2.length();
            to[s] = b == 0 ? 0 : Math.min(to2.length(), pos[Math.min(b, pos.length) - 1] + 1);
            to[s] = Math.max(from[s], to[s]);
        }
        return to2;
    }

    private static int lettersBefore(String t, int end) {
        int n = 0;
        for (int i = 0; i < end && i < t.length(); i++) {
            if (!Character.isWhitespace(t.charAt(i))) {
                n++;
            }
        }
        return n;
    }

    @Nullable
    static Lyrics parseYrc(String yrc, @Nullable Lyrics spelling) {
        if (TextUtils.isEmpty(yrc)) {
            return null;
        }
        final Lyrics l = new Lyrics();
        l.synced = true;
        for (String raw : yrc.split("\n")) {
            final Matcher head = Rx.YRC_LINE.matcher(raw);
            if (!head.find() || head.start() != 0) {
                continue;
            }
            final long start = Long.parseLong(head.group(1));
            final long dur = Long.parseLong(head.group(2));
            final Matcher w = Rx.YRC_WORD.matcher(raw);
            final StringBuilder text = new StringBuilder();
            final ArrayList<long[]> segs = new ArrayList<>();
            int pos = head.end();
            long ws = -1, wd = 0;
            while (true) {
                final boolean found = w.find(pos);
                final int stop = found ? w.start() : raw.length();
                if (ws >= 0) {
                    final int from = text.length();
                    text.append(raw, pos, stop);
                    segs.add(new long[]{ws, ws + wd, from, text.length()});
                }
                if (!found) {
                    break;
                }
                ws = Long.parseLong(w.group(1));
                wd = Long.parseLong(w.group(2));
                pos = w.end();
            }
            final String clean = text.toString();
            final String trimmed = clean.trim();
            if (trimmed.isEmpty() || Rx.CREDIT.matcher(trimmed).find()) {
                continue;
            }
            // segments keep their offsets in the untrimmed text: trim only the line's ends
            final int lead = clean.indexOf(trimmed);
            final int count = segs.size();
            final long[] ss = new long[count], se = new long[count];
            final int[] sf = new int[count], st = new int[count];
            for (int i = 0; i < count; i++) {
                final long[] sg = segs.get(i);
                ss[i] = sg[0];
                se[i] = sg[1];
                sf[i] = (int) Math.max(0, Math.min(trimmed.length(), sg[2] - lead));
                st[i] = (int) Math.max(sf[i], Math.min(trimmed.length(), sg[3] - lead));
            }
            final String spelt = respace(trimmed, start, sf, st, spelling);
            final Line ln = new Line(start, spelt != null ? spelt : trimmed);
            ln.end = start + dur;
            ln.segStart = ss;
            ln.segEnd = se;
            ln.segFrom = sf;
            ln.segTo = st;
            l.lines.add(ln);
        }
        if (l.lines.size() < 4) {
            return null;
        }
        java.util.Collections.sort(l.lines, (a, b) -> Long.compare(a.time, b.time));
        timeLetters(l);
        return l;
    }

    /** LRC (timed lines) or plain text; null when there are no lines. */
    @Nullable
    private static Lyrics parseText(String text, boolean dropCredits) {
        final Lyrics l = new Lyrics();
        final String[] rows = text.split("\n");
        boolean timed = false;
        for (String raw : rows) {
            final Matcher m = Rx.TAG.matcher(raw);
            if (m.find() && m.start() == 0) {
                timed = true;
                break;
            }
        }
        if (timed) {
            l.synced = true;
            for (String raw : rows) {
                final Matcher m = Rx.TAG.matcher(raw);
                final ArrayList<Long> times = new ArrayList<>();
                int end = 0;
                while (m.find() && m.start() == end) {
                    final long min = Long.parseLong(m.group(1));
                    final long sec = Long.parseLong(m.group(2));
                    long frac = 0;
                    if (m.group(3) != null) {
                        final String f = m.group(3);
                        frac = Long.parseLong(f) * (f.length() == 1 ? 100 : f.length() == 2 ? 10 : 1);
                    }
                    times.add(min * 60_000L + sec * 1000L + frac);
                    end = m.end();
                }
                String line = raw.substring(end).trim();
                if (dropCredits && Rx.CREDIT.matcher(line).find()) {
                    continue;
                }
                // enhanced LRC: «<mm:ss.xx>word <mm:ss.xx>word …» gives each word's start
                ArrayList<long[]> segs = null;
                final Matcher wt = Rx.WORD_TAG.matcher(line);
                if (wt.find()) {
                    segs = new ArrayList<>();
                    final StringBuilder clean = new StringBuilder();
                    int pos = 0;
                    long at = -1;
                    wt.reset();
                    while (true) {
                        final boolean found = wt.find(pos);
                        final int stop = found ? wt.start() : line.length();
                        final int from = clean.length();
                        clean.append(line, pos, stop);
                        final long t = found ? tagMs(wt) : -1;
                        if (at >= 0 && clean.length() > from) {
                            segs.add(new long[]{at, t, from, clean.length()});
                        } else if (at >= 0 && !segs.isEmpty() && segs.get(segs.size() - 1)[1] < 0) {
                            segs.get(segs.size() - 1)[1] = t;
                        }
                        if (!found) {
                            break;
                        }
                        // the previous word ends where the next tag starts
                        if (!segs.isEmpty() && segs.get(segs.size() - 1)[1] < 0) {
                            segs.get(segs.size() - 1)[1] = t;
                        }
                        at = t;
                        pos = wt.end();
                    }
                    final String c = clean.toString();
                    final String trimmed = c.trim();
                    final int lead = c.indexOf(trimmed);
                    for (long[] sg : segs) {
                        sg[2] = Math.max(0, Math.min(trimmed.length(), sg[2] - lead));
                        sg[3] = Math.max(sg[2], Math.min(trimmed.length(), sg[3] - lead));
                    }
                    line = trimmed;
                }
                for (long t : times) {
                    final Line ln = new Line(t, line);
                    if (segs != null && !segs.isEmpty()) {
                        final int count = segs.size();
                        ln.segStart = new long[count];
                        ln.segEnd = new long[count];
                        ln.segFrom = new int[count];
                        ln.segTo = new int[count];
                        final long shift = t - times.get(0); // a line repeated at several times: same rhythm, shifted
                        for (int i = 0; i < count; i++) {
                            final long[] sg = segs.get(i);
                            ln.segStart[i] = sg[0] + shift;
                            ln.segEnd[i] = sg[1] < 0 ? -1 : sg[1] + shift;
                            ln.segFrom[i] = (int) sg[2];
                            ln.segTo[i] = (int) sg[3];
                        }
                    }
                    l.lines.add(ln);
                }
            }
            java.util.Collections.sort(l.lines, (a, b) -> Long.compare(a.time, b.time));
            // leading empty lines say nothing
            while (!l.lines.isEmpty() && l.lines.get(0).text.isEmpty()) {
                l.lines.remove(0);
            }
            timeLetters(l);
        } else {
            for (String raw : rows) {
                final String line = Rx.ANY_TAG.matcher(raw).replaceAll("").trim();
                if (dropCredits && Rx.CREDIT.matcher(line).find()) {
                    continue;
                }
                l.lines.add(new Line(-1, line));
            }
            while (!l.lines.isEmpty() && l.lines.get(0).text.isEmpty()) {
                l.lines.remove(0);
            }
        }
        return l.lines.isEmpty() ? null : l;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    @Nullable
    /** The answer's body; "" when the source has nothing for it (404); null when it could not be asked. */
    private static String fetch(String url, String agent) throws Exception {
        return fetch(url, agent, 6000, 8000);
    }

    private static String fetch(String url, String agent, int connectMs, int readMs) throws Exception {
        final HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setRequestProperty("User-Agent", agent);
        c.setRequestProperty("Accept", "application/json");
        try {
            final int code = c.getResponseCode();
            if (code == 404) {
                return "";
            }
            if (code != 200) {
                return null;
            }
            try (InputStream in = c.getInputStream()) {
                return SolegramNet.readString(in, 512 * 1024);
            }
        } finally {
            c.disconnect();
        }
    }
}
