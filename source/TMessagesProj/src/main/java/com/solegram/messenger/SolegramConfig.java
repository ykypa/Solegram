/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.Iterator;
import java.util.Map;

/**
 * All Solegram preferences in one place. Values are cached in static fields because many of them
 * are read on hot paths (cell drawing, request pipeline), so reads must stay allocation free.
 */
public class SolegramConfig {

    public static final String PREFS = "solegram_config";

    // region Appearance
    /** Avatar roundness in percent: 100 = circle, 0 = square. */
    public static int avatarCorners = 100;
    /** Avatar shape (a {@link com.solegram.messenger.ui.SolegramStickerShapes} id), or -1: the corners slider decides. */
    public static int avatarShape = -1;
    // (the own profile's look — avatar shape, name emoji / effect, colours, signatures, stats.fm — is per account: SolegramOwnProfile)
    public static boolean useSystemFont;
    /** The app's font: "" = bundled Roboto, "system" = device font, "custom" = the user's chosen/loaded font. */
    public static String appFont = "";
    /** Roboto Flex: the letters' width (its wdth axis, 75–125, 100 = normal) and grade (GRAD: thicker / thinner strokes
     *  without changing the width, −100…150; the dark theme takes 25 off by itself). */
    public static int fontFlexWidth = 100;
    public static int fontFlexGrade = 0;
    /** A short display name of the chosen font (for the settings row), and a token bumped on every change so the
     *  font cache is dropped when the files change. */
    public static String appFontName = "";
    public static String appFontToken = "";
    public static boolean centerTitle;
    public static boolean hideStories;
    public static boolean hideEmojiStatus;
    public static boolean hidePhoneNumber;
    /** Own data shown as dots on the own profile / settings header, on this phone only (SolegramOwnHide; all off). */
    public static boolean captureHideUsername;
    public static boolean captureHideBio;
    public static boolean captureHideBirthday;
    /** Security: the app's screen is not shown in the recent apps (on Android 12 and older: no screenshots either). */
    public static boolean secureRecents;
    /** Security: opening an .apk or a program file asks first (always for installers, other types from non-contacts). */
    public static boolean warnDangerousFiles = true;
    /** Privacy: tracking parameters (utm_*, fbclid, YouTube's and Spotify's si...) are taken out of links sent and opened. */
    public static boolean cleanLinks = true;
    /** Landscape on a phone: chats on the left, the open chat on the right (Telegram's tablet layout). */
    public static boolean landscapeSplit = true;
    /** Privacy: photos and videos sent as files go without GPS, phone model and capture dates. */
    public static boolean stripFileMetadata = true;
    public static boolean monetAccent;
    public static boolean showSeconds;
    public static boolean disableVibration;
    /** Vibration (SolegramHaptics): style, strength 10–100, which kinds, and Solegram's own moments. */
    public static int hapticStyle = 1, hapticStrength = 70;
    public static boolean hapticTaps = true, hapticLong = true, hapticTicks = true, hapticGestures = true, hapticOther = true;
    public static boolean hapticSend = true, hapticIncoming, hapticTabs = true, hapticReactions = true, hapticCopy = true;
    public static boolean hapticProfile = true, hapticChatOpen = true, hapticScroll = true, hapticEdge = true, hapticBack = true;
    /** Avatar corners also inside chats (messages, header). Off: chats keep round avatars. */
    public static boolean avatarShapeInChats;
    /** Chats screen title, see {@link SolegramUi#TITLE_APP}. */
    public static int mainTitle;
    public static String mainTitleText = "";
    /** Icon pack, see {@link SolegramIcons#PACK_STANDARD}: Telegram's icons or one of the packs (Phosphor, Hugeicons, MingCute, Majesticons, Solar). */
    public static int iconPack;
    /** Settings icons: SolegramIcons.STYLE_* (thin lines in the theme's colour, or coloured tiles). */
    public static int settingsIconStyle = 1;
    /** {@link SolegramMonoAvatars}: 0 off, 1 letter avatars in the theme's colour, 2 photos too. */
    public static int monoAvatars;
    /** Keep the screen at its fastest refresh rate all the time (off: Android adapts it — saves battery). */
    public static boolean maxRefreshRate;
    // endregion

    // region Glass (100 = Telegram's value unless noted; the defaults are Solegram's tuned look, see writeGlassDefaults())
    public static int glassThickness = 75;
    public static int glassRefraction = 35;
    /** Refraction index x100: 150 = Telegram's 1.5. */
    public static int glassIndex = 130;
    public static int glassDispersion = 40;
    public static int glassRim = 35;
    // message bubbles (SolegramBubbles): shape, colours, look
    public static int bubbleTail = 0;          // 0 classic, 1 small, 2 none
    public static int bubbleNearRadius = -1;   // -1 auto (Telegram's min(6, radius)), else 0..17 dp
    public static int bubbleOutline = 0;       // 0 off, else tenths of a dp (5..30)
    public static boolean bubbleShadow = true;
    public static int bubbleOpacity = 100;     // 30..100 %
    public static int bubbleOutMode = 0;       // 0 theme, 1 own colour, 2 gradient
    public static int bubbleOutColor = 0xFF5E8FD8;
    public static int bubbleOutColor2 = 0xFF9B6BE0;
    public static int bubbleInMode = 0;        // 0 theme, 1 own colour
    public static int bubbleInColor = 0xFF2B2F36;
    /** Tint layer opacity in percent: 85 = Telegram's liquid glass. */
    public static int glassOpacity = 35;
    public static int glassBlur = 40;
    public static int glassHighlight = 0;
    /** Material glass (3.6.3-beta9): dense tonal frost with a thick lit rim — the «Material Glass» style, the default. */
    public static boolean glassMaterial = true;
    /** Faster transfers: 0 as Telegram, 1 fast (larger parts, more at once), 2 the most the servers take. */
    public static volatile int transferBoost = 1;
    /** The glass switch of the Glass page; off takes the glass of menus, sheets, controls and the rest with it. */
    public static boolean glassOn = true;
    public static int glassTint;
    public static int glassTintAmount = 25;
    public static boolean glassShadow = true;
    // floating glass in the iOS-like shape (SolegramSquircle)
    public static boolean glassSquircle = true;
    public static boolean glassVibrancy = false;
    /** Window blur (Android 12+) behind popup menus, dialogs and bottom sheets. */
    public static boolean glassMenus = true;
    public static boolean streaks = true;
    public static boolean newPlayer = true;
    public static boolean musicTab = false;
    /** The bottom bar's tabs after Chats, comma separated (SolegramTabs); empty: Telegram's layout. */
    public static String tabsLayout = "";
    public static boolean glassDialogs = true;
    public static boolean glassSheets = true;
    /** Switches and sliders drawn like the liquid glass demo (white pill that turns into a lens). */
    public static boolean liquidControls = true;
    /** The app's glass gets the light rim and soft shadow of the glass preview. */
    public static boolean glassPreviewLook = true;
    /** Letters fade in when typed and fade out when erased. */
    public static boolean typingAnimation = true;
    /** Loading spinners as the "bud" indicator (SolegramShapeProgress): Material 3 shapes filled as a sector. */
    public static boolean shapeProgress = true;
    /** "Translate here" in the message menu: the bubble shows the translation. */
    public static boolean translateHere = true;
    /** Headers (chat list, Feed) blur what scrolls under them, also in the light theme, with a lighter veil. */
    public static boolean frostedHeaders = true;
    /** Chats screen: no panel behind the title - the list goes under it and fades out, the buttons sit in glass bubbles. */
    public static boolean floatingHeader = true;
    /** Every header: the back button and the header buttons sit in bubbles, as in a chat. */
    public static boolean glassHeaderButtons = true;
    /** AI summary of long messages without Premium (free AI service, or the user's own). */
    public static boolean aiSummary = true;
    /** The summary button beside long messages in every chat (not only on long channel posts). */
    public static boolean aiSummaryButton = true;
    /** Solegram AI (3.3): the assistant and its features in chats. */
    public static boolean aiCatchUp = true;
    public static boolean aiReplies = true;
    public static boolean aiExplain = true;
    public static boolean aiWriter = true;
    /** SolegramSummarizer.PROVIDER_*: 2 = auto (Gemini Nano on the phone, otherwise the free service), 3 = Gemini Nano only,
     * 0 = free service (no key), 1 = the user's own OpenAI-compatible service. */
    public static int aiProvider = SolegramSummarizer.PROVIDER_AUTO;
    public static String aiBaseUrl = "";
    // Solegram security: the key is not kept in a public field (a plugin could read it with one line); it stays
    // encrypted in SolegramSecrets (a class plugins may not reach) and is read through aiApiKey()
    private static volatile boolean aiKeyLegacyPlain;
    private static volatile String aiKeyLegacy = "";

    /** The key of the user's own AI service ("" when not set). */
    public static String aiApiKey() {
        // never to a plugin: Python's calls into Java come through Chaquopy's bridge
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            if (e.getClassName().startsWith("com.chaquo.python.")) {
                return "";
            }
        }
        if (aiKeyLegacyPlain) {
            return aiKeyLegacy;
        }
        final String v = SolegramSecrets.get("aiApiKey");
        return v == null ? "" : v;
    }
    public static String aiModel = "";
    /** 0 = in the language of the message, 1 = in the translation language. */
    public static int aiSummaryLanguage = 0;
    /** The user agreed once that message text goes to the free AI service when a summary is asked for. */
    public static boolean aiConsent = false;
    /** "Search by meaning" in the search of the chat list (SolegramMeaningSearch). */
    public static boolean meaningSearch = true;
    /** Gemini Nano reorders the best results of a search by meaning, where it is on the phone. */
    public static boolean meaningRerank = true;
    /** Video profile photos move in the chat list for everyone, not only for Premium users' photos. */
    public static boolean animatedAvatars = true;
    /** Pauses in voice messages are skipped while they play. */
    public static boolean voiceSkipSilence = false;
    /** Pinning past Telegram's limit keeps the extra chats on top on this device. */
    public static boolean localPins = true;
    /** Stories that may be shared are saved to the gallery without Premium. */
    public static boolean saveStories = true;
    /** Repeating scheduled messages without Premium, scheduled from this device. */
    public static boolean localRepeats = true;
    /** Tags for Saved Messages without Premium, kept on this device. */
    public static boolean localSavedTags = true;
    /** Custom emoji next to the chats screen title, kept on this device (0 = none). */
    public static long titleEmoji = 0;
    /** The name emoji is shown to other Solegram users (an invisible mark at the end of the bio). */
    public static boolean nameEmojiShare = true;
    /** The call screen with the glass sheet (controls at the bottom in the app's glass). */
    public static boolean glassCallScreen = true;
    // endregion

    // region Liquid motion
    /** Menus and buttons flow out of the button that opens them, like drops of liquid, and flow back in. */
    public static boolean liquidMotion = true;
    /** The chat input as on iOS: emoji in a round button on the left, the text capsule, voice/send on the right. */
    public static boolean iosInputBar = true;
    // endregion

    // region Music in the profile
    /** What plays now in Spotify or SoundCloud shows as a card in the profile. */
    public static boolean nowPlaying = true;
    public static boolean nowPlayingSpotify = true;
    public static boolean nowPlayingSoundCloud = true;
    /** Others see it too: the track goes into the profile's bio while it plays (the bio comes back after). */
    public static boolean nowPlayingShareBio = false;
    /** The profile player: NOW_PLAYING_STYLE_* (the cover's colours, frosted glass of the cover, one slim line). */
    public static int nowPlayingStyle = 0;
    /** How profiles show their music: Solegram's card in one of its looks (0..2, as nowPlayingStyle) or 3, Telegram's line under the photo. */
    public static int profileMusicStyle = 0;
    /** The music island's background: the cover blurred (true) or its colours. */
    public static boolean nowPlayingBlurBackground = true;
    /** The cover as a rounded square, or as a record that turns while the music plays. */
    public static boolean nowPlayingVinyl = false;
    /** The song's progress and time on the own card. */
    public static boolean nowPlayingProgress = true;
    /** The little equalizer next to «Listening now». */
    public static boolean nowPlayingEqualizer = true;
    /** The card's accent: 0 = from the cover, 1 = the player's own colour, 2 = the theme's accent. */
    public static int nowPlayingAccent = 1;
    // endregion

    // region Profile links
    /** Links to profiles on other platforms in a bio show as buttons with the platform's mark (SolegramProfileLinks). */
    public static boolean profileLinks = true;
    // endregion

    // region In-app browser
    /** Ads and trackers of web pages are not loaded (a domain list, page cleanup, YouTube ads, pop-ups). */
    public static boolean adBlock = true;
    public static boolean adBlockCosmetic = true;
    public static boolean adBlockYouTube = true;
    public static boolean adBlockPopups = true;
    /** Sites where the blocker is off, one host per line. */
    public static String adBlockAllowed = "";
    // endregion

    // region Anti-scam
    /** Suspicious links in messages are marked, and opening one asks first (SolegramScamGuard). */
    public static boolean scamLinks = true;
    /** A stranger who looks like a scammer gets a warning over the chat and in the profile. */
    public static boolean scamAccounts = true;
    /** Borderline links and strangers are checked again by Gemini Nano right on the phone, where it exists. */
    public static boolean scamNano = true;
    /** How many signs it takes to warn: SolegramScamRules.SENSITIVITY_SOFT / NORMAL / STRICT. */
    public static int scamSensitivity = SolegramScamRules.SENSITIVITY_NORMAL;
    /** Sites the user trusts, one per line: never warned about. */
    public static String scamTrustedSites = "";
    // endregion

    // region Camera
    /** Frame rate of recorded videos and round videos: 0 = the most the camera gives (up to 60), or 30 / 60. */
    public static int cameraFps = 0;
    /** Photos from the in-app camera get Solegram's processing (tone, noise, detail, colour). */
    public static boolean cameraEnhance = true;
    /** Photos from the in-app camera are sent in HD (2560 px) unless switched off in the editor. */
    public static boolean cameraHd = true;
    /** The attach camera with Solegram's controls on the viewfinder (flash, HDR, timer, frame, grid, zoom, exposure). */
    public static boolean cameraControls = true;
    /** 3x3 grid over the viewfinder (attach camera and stories). */
    public static boolean cameraGrid;
    /** Self-timer of the attach camera in seconds: 0, 3 or 10. */
    public static int cameraTimer;
    /** Frame of attach camera photos: 0 = 4:3, 1 = 16:9, 2 = 1:1 (the middle of 4:3), 3 = the whole screen (default). */
    public static int cameraAspect;
    public static final int CAMERA_ASPECT_4_3 = 0, CAMERA_ASPECT_16_9 = 1, CAMERA_ASPECT_1_1 = 2, CAMERA_ASPECT_FULL = 3;
    // endregion

    // region Animations
    public static boolean smoothTransitions = true;
    public static boolean pressScale = true;
    /** Fluid touch: what the finger holds follows it and stretches, with a light under the finger. */
    public static boolean fluidTouch = true;
    public static boolean animateLists = true;
    public static boolean neutralOverscroll = true;
    // endregion

    // region Chats
    /** Sticker size in percent of the default size (50..150). */
    public static int stickerSize = 100;
    /** «Размер интерфейса»: the chat list's rows (85–120 %) and the bottom tab bar (85–115 %). */
    public static int chatRowScale = 100;
    public static int tabsScale = 100;
    public static boolean hideKeyboardOnScroll;
    public static int doubleTapAction = DoubleTap.REACTION;
    public static boolean disableJumpToNextChannel;
    public static boolean confirmStickers;
    public static boolean confirmVoice;
    public static boolean hideShareButton;
    public static boolean showMessageId;
    public static boolean showUserId = true;
    public static boolean sendSilently;
    /** The send button's long press opens the actions as a ring round it (SolegramSendRing). */
    public static boolean sendRing = true;
    public static boolean chatHeaderAvatar = true; // the person's avatar on the right of the chat's header (opens the menu)
    /** The new header's name pill: 0 in the middle of the screen, 1 at the left (by the back button), 2 at the right. */
    public static int chatHeaderPillPos = 0;
    /** The name pill fills the room between the side pills (else it hugs the name). */
    public static boolean chatHeaderWide = false;
    /** The name and status start at the pill's left (else centred). */
    public static boolean chatHeaderTextStart = false;
    /** The call button stays in the new header (beside the avatar). */
    public static boolean chatHeaderCall = false;
    /** New chat header: the avatar on the left, the back button on the right. */
    public static boolean chatHeaderSwap = false;
    public static boolean disableLinkPreviews;
    public static boolean voiceOnlyRecord;
    public static boolean disableSwipeToReply;
    public static boolean confirmGifs;
    public static boolean messageDetails = true;
    public static boolean jumpToFirstInMenu = true;
    public static boolean showDcInProfile = true;
    public static boolean forwardWithoutAuthor;
    // endregion

    // region Message filters
    /** Messages matching the user's filters or the presets are folded or hidden (see SolegramMessageFilters). */
    public static boolean messageFilters;
    /** SolegramMessageFilters.MODE_*: 0 = folded to a slim line that opens on tap, 1 = not shown at all. */
    public static int messageFiltersMode;
    /** Presets: advertising law marks in channels, zalgo and junk text, invite link spam in groups. */
    public static boolean filterAds;
    public static boolean filterJunk;
    public static boolean filterInvites;
    /** The ads preset also hides posts with several weak signs together (a tracked link, a call to act, an offer). */
    public static boolean filterAdsStrict;
    /**
     * Telegram's own sponsored messages (the "Ad" block under channel posts, in bots, in the video player and in
     * search) are not requested at all. Off by default: the Telegram API terms ask apps to show them.
     */
    public static boolean hideSponsored;
    // endregion

    // region Chats screen
    public static boolean rememberFolder;
    public static boolean markAllReadInMenu = true;
    public static boolean hideContactsTab;
    public static boolean hideProfileTab;
    /** A round glass search button beside the tab bar, as on iOS. */
    public static boolean tabsSearchButton;
    /** Telegram's wallet (Grams) inside SoleWallet instead of its own item in the settings. */
    public static boolean unifiedWallet;
    public static boolean savedInMenu = true;
    /** Bottom tab "Feed" (posts of subscribed channels) takes the place of Contacts. */
    public static boolean feedInsteadOfContacts = true;
    /** Swipe right on the first chat folder opens Contacts. */
    public static boolean contactsSwipe = true;
    public static boolean feedSkipMuted;
    /** Posts from channels similar to the followed ones, now and then between the followed posts. */
    public static boolean feedRecommendations = true;
    // feed amounts (FeedSettingsActivity): a recommended post after every N own ones, how many similar channels,
    // posts per similar channel, posts per own channel; per kind of post: all / about half / none
    public static final int FEED_ALL = 0, FEED_HALF = 1, FEED_NONE = 2;
    public static int feedRecEvery = 3;
    public static int feedRecChannels = 24;
    public static int feedRecPosts = 3;
    public static int feedPostsPerChannel = 10;
    public static int feedMediaPosts = FEED_ALL;
    public static int feedTextPosts = FEED_ALL;
    public static int feedReposts = FEED_ALL;
    /** Chat translation (the banner in foreign chats) without Premium, through Google Translate. */
    public static boolean freeTranslate = true;
    /** Chats in other languages open already translated. */
    public static boolean autoTranslate;
    // endregion

    // region Reminders
    /** The text of a reminder made from messages is composed by AI (the AI choice of "Translation and AI"). */
    public static boolean reminderAi = true;
    /** Times of the "this evening" / "tomorrow morning" choices, in minutes after midnight. */
    public static int reminderMorning = 9 * 60;
    public static int reminderEvening = 19 * 60;
    /** Why exact alarms help was explained once (Android 12+ without the permission). */
    public static boolean reminderExactAsked;
    // endregion

    // region Ghost mode & history
    public static boolean ghostNoTyping;
    public static boolean ghostNoRead;
    public static boolean ghostReadOnInteract = true;
    public static boolean ghostOffline;
    public static boolean ghostNoStoryRead;
    public static boolean saveDeletedMessages;
    public static boolean saveEditsHistory;
    public static boolean ghostInDrawer = true;
    // endregion

    // region General
    public static boolean backgroundConnection = true;
    public static boolean confirmCalls;
    public static boolean disableProximitySensor;
    public static boolean hidePremiumSettings;
    /** Without Premium: no Premium stickers, locks and offers to buy Premium (Telegram's own mode for where Premium is not sold). */
    public static boolean hidePremiumNags;
    /** A message that mentions someone (@name) shows their small profile card in the bubble. */
    public static boolean mentionCards;
    /** That card is short: one row with the avatar, the name and the username (no banner, bio and links). */
    public static boolean mentionCardsShort;
    /** Voice messages and round videos transcribed on the phone, free, without Premium (SolegramVoiceTranscriber). */
    public static boolean freeTranscribe = true;
    /** A voice message is not sent when the button is let go: it waits to be heard (and given an effect). */
    public static boolean voicePreview;
    /** Voice effects in that preview. */
    public static boolean voiceEffects;
    /** Round videos open in an editor before sending: trim, face masks, filters, voice effects. */
    public static boolean roundEditor;
    public static boolean hideGiftButtons;
    // endregion

    // region Proxy
    /** When Telegram cannot connect, a working public proxy is found and turned on (see SolegramProxy). */
    public static boolean proxyAuto;
    // endregion

    // region Plugins
    public static boolean pluginsEngine = true;
    public static boolean pluginsSafeMode;
    public static boolean pluginsDevMode;
    /** Show the security report (permissions, verdict) before installing, updating or enabling a plugin. */
    public static boolean pluginsScanBeforeInstall = true;
    /** Refuse plugins rated dangerous instead of only warning. */
    public static boolean pluginsBlockDangerous;
    /** How much a plugin may do at run time beyond what its file showed (PluginRuntimeGuard): soft, medium, strict. */
    public static final int PLUGINS_GUARD_SOFT = 0, PLUGINS_GUARD_MEDIUM = 1, PLUGINS_GUARD_STRICT = 2;
    public static int pluginsGuardLevel = PLUGINS_GUARD_MEDIUM;
    /** Plugins may pay (Stars, gifts, chat ownership): off, see PluginRuntimeGuard. */
    public static boolean pluginsAllowPayments;
    // endregion

    // region Updates
    /** Derived from {@link #autoUpdateMode}: anything but off checks by itself. */
    public static boolean autoUpdateCheck = true;
    public static final int AUTO_UPDATE_OFF = 0;
    public static final int AUTO_UPDATE_NOTIFY = 1;
    public static final int AUTO_UPDATE_INSTALL = 2;
    /** Off / only tell about a new version / download and install it by itself (updater.AutoUpdater). */
    public static int autoUpdateMode = AUTO_UPDATE_NOTIFY;
    /** Updates download by themselves only over Wi-Fi (an unmetered network). */
    public static boolean updateWifiOnly = true;
    /** 0 = GitHub repository (update.json), 1 = Telegram channel. */
    public static int updateSource;
    public static String updateRepo = "";
    /** Solegram betas (updater.BetaChannel): looked for while on and an access code is saved. */
    public static boolean betaUpdates;
    /** maps.SolegramMaps: the map in the app (auto, Google, OpenStreetMap) and the app routes open in. */
    public static int mapEngine;
    public static int mapsNavApp = 1;
    /** SolegramProfileCard: banners and tile layouts of Solegram users' profiles are shown. */
    public static boolean profileCards = true;
    /** ProfileGiftsView: the gifts on the profile fly round the avatar (and hop to the beat of its own music). */
    public static boolean profileGiftsOrbit = true;
    /** Betas only: test gifts on the own profile, only on this phone (to see how gifts look). */
    public static boolean devTestGifts;
    /** Betas: how many test gifts, and which (catalog gift ids, comma separated; empty: the catalog's first). */
    public static int devTestGiftCount = 9;
    public static String devTestGiftIds = "";

    public static java.util.List<Long> devTestGiftIdList() {
        final java.util.ArrayList<Long> ids = new java.util.ArrayList<>();
        if (devTestGiftIds != null && !devTestGiftIds.isEmpty()) {
            for (String part : devTestGiftIds.split(",")) {
                try {
                    ids.add(Long.parseLong(part.trim()));
                } catch (NumberFormatException ignore) {
                }
            }
        }
        return ids;
    }
    /** A screenshot in a chat offers the «beautiful screenshot» editor (Android 14+). */
    public static boolean shotOffer = true;
    /** A soft glow round a video in the viewer, in the colours near its edges (like YouTube's ambient mode). */
    public static boolean videoGlow = true;
    /** Solegram's own default chat wallpaper in the theme's colours (SolegramAuroraWallpaper). */
    public static boolean auroraWallpaper = true;
    /** Readers' avatars under my messages in groups (SolegramReadAvatars). */
    public static boolean readAvatars = true;
    public static String updateChannel = "";
    public static long lastUpdateCheck;
    public static int skippedUpdateBuild;
    // endregion

    public static final class DoubleTap {
        public static final int REACTION = 0;
        public static final int REPLY = 1;
        public static final int COPY = 2;
        public static final int FORWARD = 3;
        public static final int EDIT = 4;
        public static final int SAVE = 5;
        public static final int DELETE = 6;
        public static final int NONE = 7;
    }

    private static volatile boolean loaded;

    public static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
    }

    public static void load() {
        if (loaded) {
            return;
        }
        synchronized (SolegramConfig.class) {
            if (loaded) {
                return;
            }
            // a new install (nothing saved yet): the theme starts in the phone's own colours (Material You), which the
            // person can change later in the theme settings
            final boolean freshInstall = prefs().getAll().isEmpty();
            migrateGlassDefaults();
            if (freshInstall && MonetTheme.isSupported()) {
                prefs().edit().putBoolean("monetAccent", true).apply();
            }
            SolegramOwnProfile.migrate(); // once: the own profile's look goes from the whole app to one account
            reload();
            loaded = true;
        }
    }

    /** Incremented on every change so screens can re-layout content built with old values. */
    public static volatile int version;

    public static void reload() {
        version++;
        SolegramOwnProfile.forget();
        SolegramSignature.forgetOwn();
        SharedPreferences p = prefs();
        avatarCorners = clamp(p.getInt("avatarCorners", 100), 0, 100);
        avatarShape = p.getInt("avatarShape", -1);
        useSystemFont = p.getBoolean("useSystemFont", false);
        // Roboto Flex is the base font: new installs start with it, and once for everyone who was on the old default
        // (the bundled Roboto) — a font someone picked themselves (the phone's, an added one) stays
        if (!p.getBoolean("fontFlexDefault", false)) {
            final String was = p.getString("appFont", null);
            final SharedPreferences.Editor e = p.edit().putBoolean("fontFlexDefault", true);
            if ((was == null && !useSystemFont) || "".equals(was)) {
                e.putString("appFont", "flex").putString("appFontToken", Long.toString(System.currentTimeMillis()));
            }
            e.apply();
        }
        appFont = p.getString("appFont", useSystemFont && !p.contains("appFont") ? "system" : "flex");
        if ("custom".equals(appFont) && !p.contains("appFontId")) {
            // a font of the 3.4.1 betas (those were removed): back to the bundled font, its files go
            appFont = "";
            useSystemFont = false;
            p.edit().putString("appFont", "").remove("appFontName").putBoolean("useSystemFont", false)
                .putString("appFontToken", Long.toString(System.currentTimeMillis())).apply();
            SolegramFonts.deleteCustom();
        }
        if ("custom".equals(appFont) && !SolegramFonts.customReady()) {
            appFont = ""; // the added font's file is gone
        }
        if (!appFont.isEmpty() && !"system".equals(appFont) && !"custom".equals(appFont) && !"flex".equals(appFont)) {
            appFont = "";
        }
        fontFlexWidth = clamp(p.getInt("fontFlexWidth", 100), 75, 125);
        fontFlexGrade = clamp(p.getInt("fontFlexGrade", 0), -100, 150);
        appFontName = p.getString("appFontName", "");
        appFontToken = p.getString("appFontToken", "");
        centerTitle = p.getBoolean("centerTitle", false);
        hideStories = p.getBoolean("hideStories", false);
        hideEmojiStatus = p.getBoolean("hideEmojiStatus", false);
        hidePhoneNumber = p.getBoolean("hidePhoneNumber", false);
        captureHideUsername = p.getBoolean("captureHideUsername", false);
        captureHideBio = p.getBoolean("captureHideBio", false);
        captureHideBirthday = p.getBoolean("captureHideBirthday", false);
        secureRecents = p.getBoolean("secureRecents", false);
        warnDangerousFiles = p.getBoolean("warnDangerousFiles", true);
        cleanLinks = p.getBoolean("cleanLinks", true);
        landscapeSplit = p.getBoolean("landscapeSplit", true);
        stripFileMetadata = p.getBoolean("stripFileMetadata", true);
        monetAccent = p.getBoolean("monetAccent", false);
        showSeconds = p.getBoolean("showSeconds", false);
        disableVibration = p.getBoolean("disableVibration", false);
        hapticStyle = clamp(p.getInt("hapticStyle", 1), 0, 2);
        hapticStrength = clamp(p.getInt("hapticStrength", 70), 10, 100);
        hapticTaps = p.getBoolean("hapticTaps", true);
        hapticLong = p.getBoolean("hapticLong", true);
        hapticTicks = p.getBoolean("hapticTicks", true);
        hapticGestures = p.getBoolean("hapticGestures", true);
        hapticOther = p.getBoolean("hapticOther", true);
        hapticSend = p.getBoolean("hapticSend", true);
        hapticIncoming = p.getBoolean("hapticIncoming", false);
        hapticTabs = p.getBoolean("hapticTabs", true);
        hapticReactions = p.getBoolean("hapticReactions", true);
        hapticCopy = p.getBoolean("hapticCopy", true);
        hapticProfile = p.getBoolean("hapticProfile", true);
        hapticChatOpen = p.getBoolean("hapticChatOpen", true);
        hapticScroll = p.getBoolean("hapticScroll", true);
        hapticEdge = p.getBoolean("hapticEdge", true);
        hapticBack = p.getBoolean("hapticBack", true);
        avatarShapeInChats = true; // the avatar shape is everywhere, chats included (the switch is gone)
        mainTitle = clamp(p.getInt("mainTitle", 0), 0, 3);
        mainTitleText = p.getString("mainTitleText", "");
        // the old two packs (1 thin, 2 filled) both were Phosphor: they become the Phosphor pack
        if (!p.getBoolean("iconPacksV2", false)) {
            final int was = p.getInt("iconPack", 0);
            p.edit().putBoolean("iconPacksV2", true).putInt("iconPack", was == 2 ? SolegramIcons.PACK_PHOSPHOR : was).apply();
        }
        // Solar became the default pack: once, those still on Telegram's icons get it (they can choose Telegram's again)
        if (!p.getBoolean("iconSolarDefault", false)) {
            final SharedPreferences.Editor e = p.edit().putBoolean("iconSolarDefault", true);
            if (p.getInt("iconPack", 0) == SolegramIcons.PACK_STANDARD) {
                e.putInt("iconPack", SolegramIcons.PACK_SOLAR);
            }
            e.apply();
        }
        // Solar by default; Telegram's own icons stay one of the choices
        iconPack = clamp(p.getInt("iconPack", SolegramIcons.PACK_SOLAR), 0, SolegramIcons.PACK_COUNT - 1);
        // settings icons: coloured tiles (default again since 3.5.4-beta4), thin lines, or one-colour tiles
        // coloured tiles are the main look: once (3.5.4-beta6) everyone is put on them; the other styles stay a choice
        if (!p.getBoolean("settingsTilesMain", false)) {
            p.edit().putBoolean("settingsTilesMain", true).putInt("settingsIconStyle2", SolegramIcons.STYLE_TILES).apply();
        }
        if (!p.getBoolean("settingsTilesMono", false)) {
            // one-colour tiles are the main look (owner's request, once for everyone on coloured tiles; the choice stays)
            final SharedPreferences.Editor e = p.edit().putBoolean("settingsTilesMono", true);
            if (p.getInt("settingsIconStyle2", SolegramIcons.STYLE_TILES) == SolegramIcons.STYLE_TILES) {
                e.putInt("settingsIconStyle2", SolegramIcons.STYLE_TILES_MONO);
            }
            e.apply();
        }
        settingsIconStyle = clamp(p.getInt("settingsIconStyle2", SolegramIcons.STYLE_TILES_MONO), 0, 2);
        monoAvatars = clamp(p.getInt("monoAvatars", 0), 0, 2);
        maxRefreshRate = p.getBoolean("maxRefreshRate", false);
        SolegramIcons.setPack(iconPack);

        glassThickness = clamp(p.getInt("glassThickness", 75), 25, 300);
        glassRefraction = clamp(p.getInt("glassRefraction", 35), 0, 300);
        glassIndex = clamp(p.getInt("glassIndex", 130), 100, 250);
        glassDispersion = clamp(p.getInt("glassDispersion", 40), 0, 100);
        glassRim = clamp(p.getInt("glassRim", 35), 0, 100);
        bubbleTail = clamp(p.getInt("bubbleTail", 0), 0, 2);
        bubbleNearRadius = clamp(p.getInt("bubbleNearRadius", -1), -1, 17);
        bubbleOutline = clamp(p.getInt("bubbleOutline", 0), 0, 30);
        bubbleShadow = p.getBoolean("bubbleShadow", true);
        bubbleOpacity = clamp(p.getInt("bubbleOpacity", 100), 30, 100);
        bubbleOutMode = clamp(p.getInt("bubbleOutMode", 0), 0, 2);
        bubbleOutColor = p.getInt("bubbleOutColor", 0xFF5E8FD8) | 0xFF000000;
        bubbleOutColor2 = p.getInt("bubbleOutColor2", 0xFF9B6BE0) | 0xFF000000;
        bubbleInMode = clamp(p.getInt("bubbleInMode", 0), 0, 1);
        bubbleInColor = p.getInt("bubbleInColor", 0xFF2B2F36) | 0xFF000000;
        com.solegram.messenger.SolegramBubbles.changed();
        glassOpacity = clamp(p.getInt("glassOpacity", 35), 10, 100);
        glassBlur = clamp(p.getInt("glassBlur", 40), 0, 300);
        transferBoost = clamp(p.getInt("transferBoost", 1), 0, 2);
        glassHighlight = clamp(p.getInt("glassHighlight", 0), 0, 300);
        glassMaterial = p.getBoolean("glassMaterial", true);
        glassOn = p.getBoolean("glassOn", true);
        glassTint = clamp(p.getInt("glassTint", 0), 0, SolegramGlass.TINT_COLORS.length - 1);
        glassTintAmount = clamp(p.getInt("glassTintAmount", 25), 0, 60);
        glassShadow = p.getBoolean("glassShadow", true);
        glassSquircle = p.getBoolean("glassSquircle", true);
        glassVibrancy = p.getBoolean("glassVibrancy", false);
        glassMenus = p.getBoolean("glassMenus", true);
        streaks = p.getBoolean("streaks", true);
        newPlayer = p.getBoolean("newPlayer", true);
        musicTab = p.getBoolean("musicTab", false);
        tabsLayout = p.getString("tabsLayout", "");
        // the sheets that slide up are Telegram's plain panels (their glass was a frosted blur, not the liquid glass);
        // dialogs (3.6.2-beta3) are the menus' live glass again, with the menus' switch
        glassDialogs = glassMenus;
        glassSheets = false;
        liquidControls = p.getBoolean("liquidControls", true);
        glassPreviewLook = p.getBoolean("glassPreviewLook", true);
        typingAnimation = p.getBoolean("typingAnimation", true);
        shapeProgress = p.getBoolean("shapeProgress", true);
        translateHere = p.getBoolean("translateHere", true);
        frostedHeaders = p.getBoolean("frostedHeaders", true);
        floatingHeader = true;  // always: the bar behind the title is gone for good, the list fades under it
        glassHeaderButtons = p.getBoolean("glassHeaderButtons", true);
        aiSummary = p.getBoolean("aiSummary", true);
        aiSummaryButton = p.getBoolean("aiSummaryButton", true);
        aiCatchUp = p.getBoolean("aiCatchUp", true);
        aiReplies = p.getBoolean("aiReplies", true);
        aiExplain = p.getBoolean("aiExplain", true);
        aiWriter = p.getBoolean("aiWriter", true);
        // "aiMode" replaced "aiProvider" (free/own) when Gemini Nano came: one's own service stays, the free one becomes auto
        aiProvider = p.contains("aiMode") ? clamp(p.getInt("aiMode", SolegramSummarizer.PROVIDER_AUTO), 0, 3)
            : p.getInt("aiProvider", 0) == SolegramSummarizer.PROVIDER_OWN ? SolegramSummarizer.PROVIDER_OWN : SolegramSummarizer.PROVIDER_AUTO;
        aiBaseUrl = p.getString("aiBaseUrl", "");
        // kept encrypted (SolegramSecrets); a plain key of an older version is moved there here
        // moves a plain key of an older version into SolegramSecrets; kept only where the Keystore fails
        // (only when a plain copy is there: otherwise the Keystore is not touched at start, aiApiKey() reads it lazily)
        final String migratedKey = p.contains("aiApiKey") ? SolegramSecrets.migrate(p, "aiApiKey") : null;
        aiKeyLegacyPlain = p.contains("aiApiKey");
        aiKeyLegacy = aiKeyLegacyPlain ? (migratedKey == null ? "" : migratedKey) : "";
        aiModel = p.getString("aiModel", "");
        aiSummaryLanguage = p.getInt("aiSummaryLanguage", 0);
        aiConsent = p.getBoolean("aiConsent", false);
        meaningSearch = p.getBoolean("meaningSearch", true);
        meaningRerank = p.getBoolean("meaningRerank", true);
        animatedAvatars = p.getBoolean("animatedAvatars", true);
        voiceSkipSilence = p.getBoolean("voiceSkipSilence", false);
        localPins = p.getBoolean("localPins", true);
        saveStories = p.getBoolean("saveStories", true);
        localRepeats = p.getBoolean("localRepeats", true);
        localSavedTags = p.getBoolean("localSavedTags", true);
        titleEmoji = readLong(p, "titleEmoji");
        nameEmojiShare = p.getBoolean("nameEmojiShare", true);
        glassCallScreen = p.getBoolean("glassCallScreen", true);
        if (!glassOn) {
            // glass switched off on the Glass page: off everywhere, the separate switches keep their values for later
            glassMenus = glassDialogs = glassSheets = liquidControls = frostedHeaders = glassHeaderButtons = glassCallScreen = false;
        }
        liquidMotion = p.getBoolean("liquidMotion", true);
        iosInputBar = p.getBoolean("iosInputBar", true);
        // "now playing" (players on the phone, the track in the bio) is gone: Telegram's own music on the profile
        // has Solegram's card instead (profileMusicStyle)
        nowPlaying = false;
        nowPlayingSpotify = p.getBoolean("nowPlayingSpotify", true);
        nowPlayingSoundCloud = p.getBoolean("nowPlayingSoundCloud", true);
        nowPlayingShareBio = p.getBoolean("nowPlayingShareBio", false);
        // one look only: the island in Telegram's style (4); the other cards and Telegram's plain line are gone
        nowPlayingStyle = 4;
        // the music is a line of its own under the status (Telegram's place), in Solegram's glass look
        profileMusicStyle = 3;
        nowPlayingBlurBackground = p.getBoolean("nowPlayingBlurBackground", true);
        nowPlayingVinyl = p.getBoolean("nowPlayingVinyl", false);
        nowPlayingProgress = p.getBoolean("nowPlayingProgress", true);
        nowPlayingEqualizer = p.getBoolean("nowPlayingEqualizer", true);
        nowPlayingAccent = clamp(p.getInt("nowPlayingAccent", 1), 0, 2);
        profileLinks = p.getBoolean("profileLinks", true);
        adBlock = p.getBoolean("adBlock", true);
        adBlockCosmetic = p.getBoolean("adBlockCosmetic", true);
        adBlockYouTube = p.getBoolean("adBlockYouTube", true);
        adBlockPopups = p.getBoolean("adBlockPopups", true);
        adBlockAllowed = p.getString("adBlockAllowed", "");
        scamLinks = p.getBoolean("scamLinks", true);
        scamAccounts = p.getBoolean("scamAccounts", true);
        scamNano = p.getBoolean("scamNano", true);
        scamSensitivity = clamp(p.getInt("scamSensitivity", SolegramScamRules.SENSITIVITY_NORMAL), SolegramScamRules.SENSITIVITY_SOFT, SolegramScamRules.SENSITIVITY_STRICT);
        scamTrustedSites = p.getString("scamTrustedSites", "");
        cameraFps = p.getInt("cameraFps", 0);
        cameraEnhance = p.getBoolean("cameraEnhance", true);
        cameraHd = p.getBoolean("cameraHd", true);
        cameraControls = p.getBoolean("cameraControls", true);
        cameraGrid = p.getBoolean("cameraGrid", false);
        cameraTimer = p.getInt("cameraTimer", 0);
        if (cameraTimer != 3 && cameraTimer != 10) {
            cameraTimer = 0;
        }
        cameraAspect = clamp(p.getInt("cameraAspect", CAMERA_ASPECT_FULL), CAMERA_ASPECT_4_3, CAMERA_ASPECT_FULL);

        smoothTransitions = p.getBoolean("smoothTransitions", true);
        pressScale = p.getBoolean("pressScale", true);
        fluidTouch = p.getBoolean("fluidTouch", true);
        animateLists = p.getBoolean("animateLists", true);
        neutralOverscroll = p.getBoolean("neutralOverscroll", true);

        stickerSize = clamp(p.getInt("stickerSize", 100), 50, 150);
        chatRowScale = clamp(p.getInt("chatRowScale", 100), 85, 120);
        tabsScale = clamp(p.getInt("tabsScale", 100), 85, 115);
        hideKeyboardOnScroll = p.getBoolean("hideKeyboardOnScroll", false);
        doubleTapAction = clamp(p.getInt("doubleTapAction", DoubleTap.REACTION), 0, DoubleTap.NONE);
        disableJumpToNextChannel = p.getBoolean("disableJumpToNextChannel", false);
        confirmStickers = p.getBoolean("confirmStickers", false);
        confirmVoice = p.getBoolean("confirmVoice", false);
        hideShareButton = p.getBoolean("hideShareButton", false);
        showMessageId = p.getBoolean("showMessageId", false);
        showUserId = p.getBoolean("showUserId", true);
        sendSilently = p.getBoolean("sendSilently", false);
        sendRing = p.getBoolean("sendRing", true);
        chatHeaderAvatar = p.getBoolean("chatHeaderAvatar", true);
        chatHeaderPillPos = clamp(p.getInt("chatHeaderPillPos", 0), 0, 2);
        chatHeaderWide = p.getBoolean("chatHeaderWide", false);
        chatHeaderTextStart = p.getBoolean("chatHeaderTextStart", false);
        chatHeaderCall = p.getBoolean("chatHeaderCall", false);
        chatHeaderSwap = p.getBoolean("chatHeaderSwap", false);
        disableLinkPreviews = p.getBoolean("disableLinkPreviews", false);
        voiceOnlyRecord = p.getBoolean("voiceOnlyRecord", false);
        disableSwipeToReply = p.getBoolean("disableSwipeToReply", false);
        confirmGifs = p.getBoolean("confirmGifs", false);
        messageDetails = p.getBoolean("messageDetails", true);
        jumpToFirstInMenu = p.getBoolean("jumpToFirstInMenu", true);
        showDcInProfile = p.getBoolean("showDcInProfile", true);
        forwardWithoutAuthor = p.getBoolean("forwardWithoutAuthor", false);

        messageFilters = p.getBoolean("messageFilters", false);
        messageFiltersMode = clamp(p.getInt("messageFiltersMode", 0), 0, 1);
        filterAds = p.getBoolean("filterAds", false);
        filterJunk = p.getBoolean("filterJunk", false);
        filterInvites = p.getBoolean("filterInvites", false);
        filterAdsStrict = p.getBoolean("filterAdsStrict", false);
        hideSponsored = p.getBoolean("hideSponsored", true);

        rememberFolder = p.getBoolean("rememberFolder", false);
        markAllReadInMenu = p.getBoolean("markAllReadInMenu", true);
        hideContactsTab = p.getBoolean("hideContactsTab", false);
        hideProfileTab = p.getBoolean("hideProfileTab", false);
        tabsSearchButton = p.getBoolean("tabsSearchButton", false);
        unifiedWallet = false; // SoleWallet is gone: Telegram's wallet has its own item in the settings again
        savedInMenu = p.getBoolean("savedInMenu", true);
        feedInsteadOfContacts = p.getBoolean("feedInsteadOfContacts", true);
        contactsSwipe = p.getBoolean("contactsSwipe", true);
        feedSkipMuted = p.getBoolean("feedSkipMuted", false);
        feedRecommendations = p.getBoolean("feedRecommendations", true);
        feedRecEvery = clamp(p.getInt("feedRecEvery", 3), 1, 10);
        feedRecChannels = clamp(p.getInt("feedRecChannels", 24), 4, 40);
        feedRecPosts = clamp(p.getInt("feedRecPosts", 3), 1, 6);
        feedPostsPerChannel = clamp(p.getInt("feedPostsPerChannel", 10), 3, 20);
        feedMediaPosts = clamp(p.getInt("feedMediaPosts", FEED_ALL), FEED_ALL, FEED_NONE);
        feedTextPosts = clamp(p.getInt("feedTextPosts", FEED_ALL), FEED_ALL, FEED_NONE);
        feedReposts = clamp(p.getInt("feedReposts", FEED_ALL), FEED_ALL, FEED_NONE);
        freeTranslate = p.getBoolean("freeTranslate", true);
        autoTranslate = p.getBoolean("autoTranslate", false);

        reminderAi = p.getBoolean("reminderAi", true);
        reminderMorning = clamp(p.getInt("reminderMorning", 9 * 60), 0, 24 * 60 - 1);
        reminderEvening = clamp(p.getInt("reminderEvening", 19 * 60), 0, 24 * 60 - 1);
        reminderExactAsked = p.getBoolean("reminderExactAsked", false);

        ghostNoTyping = p.getBoolean("ghostNoTyping", false);
        ghostNoRead = p.getBoolean("ghostNoRead", false);
        ghostReadOnInteract = p.getBoolean("ghostReadOnInteract", true);
        ghostOffline = p.getBoolean("ghostOffline", false);
        ghostNoStoryRead = p.getBoolean("ghostNoStoryRead", false);
        saveDeletedMessages = p.getBoolean("saveDeletedMessages", false);
        saveEditsHistory = p.getBoolean("saveEditsHistory", false);
        ghostInDrawer = p.getBoolean("ghostInDrawer", true);

        backgroundConnection = p.getBoolean("backgroundConnection", true);
        confirmCalls = p.getBoolean("confirmCalls", false);
        disableProximitySensor = p.getBoolean("disableProximitySensor", false);
        hidePremiumSettings = p.getBoolean("hidePremiumSettings", false);
        hidePremiumNags = p.getBoolean("hidePremiumNags", true);
        mentionCards = p.getBoolean("mentionCards", true);
        mentionCardsShort = p.getBoolean("mentionCardsShort", false);
        freeTranscribe = p.getBoolean("freeTranscribe", true);
        voicePreview = p.getBoolean("voicePreview", true);
        voiceEffects = p.getBoolean("voiceEffects", true);
        roundEditor = p.getBoolean("roundEditor", true);
        hideGiftButtons = p.getBoolean("hideGiftButtons", false);

        proxyAuto = p.getBoolean("proxyAuto", false);

        pluginsEngine = p.getBoolean("pluginsEngine", true);
        pluginsSafeMode = p.getBoolean("pluginsSafeMode", false);
        pluginsDevMode = p.getBoolean("pluginsDevMode", false);
        pluginsScanBeforeInstall = p.getBoolean("pluginsScanBeforeInstall", true);
        // plugin security v2: dangerous plugins are blocked unless the user turns it off (once on for everyone)
        if (!p.getBoolean("pluginsSecurityV2", false)) {
            p.edit().putBoolean("pluginsSecurityV2", true).putBoolean("pluginsBlockDangerous", true).apply();
        }
        pluginsBlockDangerous = p.getBoolean("pluginsBlockDangerous", true);
        pluginsAllowPayments = p.getBoolean("pluginsAllowPayments", false);
        // beta4 had a strict on/off switch: whoever turned it on keeps the strict level
        if (!p.contains("pluginsGuardLevel") && p.getBoolean("pluginsStrictGuard", false)) {
            p.edit().putInt("pluginsGuardLevel", PLUGINS_GUARD_STRICT).apply();
        }
        pluginsGuardLevel = Math.max(PLUGINS_GUARD_SOFT, Math.min(PLUGINS_GUARD_STRICT, p.getInt("pluginsGuardLevel", PLUGINS_GUARD_MEDIUM)));

        // before the modes there was only the check switch: whoever turned it off keeps updates off
        // automatic installing is gone: who had it is told about new versions instead, and installs them himself
        autoUpdateMode = p.contains("autoUpdateMode") ? clamp(p.getInt("autoUpdateMode", AUTO_UPDATE_NOTIFY), AUTO_UPDATE_OFF, AUTO_UPDATE_NOTIFY)
            : p.getBoolean("autoUpdateCheck", true) ? AUTO_UPDATE_NOTIFY : AUTO_UPDATE_OFF;
        autoUpdateCheck = autoUpdateMode != AUTO_UPDATE_OFF;
        updateWifiOnly = p.getBoolean("updateWifiOnly", true);
        updateSource = clamp(p.getInt("updateSource", 0), 0, 1);
        updateRepo = p.getString("updateRepo", "");
        betaUpdates = p.getBoolean("betaUpdates", false);
        mapEngine = clamp(p.getInt("mapEngine", 0), 0, 2);
        mapsNavApp = clamp(p.getInt("mapsNavApp", 1), 0, 7);
        profileCards = p.getBoolean("profileCards", true);
        profileGiftsOrbit = p.getBoolean("profileGiftsOrbit", true);
        devTestGifts = p.getBoolean("devTestGifts", false);
        devTestGiftCount = clamp(p.getInt("devTestGiftCount", 9), 1, 9);
        devTestGiftIds = p.getString("devTestGiftIds", "");
        shotOffer = p.getBoolean("shotOffer", true);
        videoGlow = p.getBoolean("videoGlow", true);
        auroraWallpaper = p.getBoolean("auroraWallpaper", true);
        readAvatars = p.getBoolean("readAvatars", true);
        updateChannel = p.getString("updateChannel", "");
        lastUpdateCheck = readLong(p, "lastUpdateCheck");
        skippedUpdateBuild = p.getInt("skippedUpdateBuild", 0);
    }

    /** True when any ghost-mode option is active. */
    public static boolean isGhostModeActive() {
        return ghostNoTyping || ghostNoRead || ghostOffline || ghostNoStoryRead;
    }

    /** Toggles the full ghost mode set (typing, read receipts, online, stories) at once. */
    public static void setGhostMode(boolean enabled) {
        prefs().edit()
            .putBoolean("ghostNoTyping", enabled)
            .putBoolean("ghostNoRead", enabled)
            .putBoolean("ghostOffline", enabled)
            .putBoolean("ghostNoStoryRead", enabled)
            .apply();
        ghostNoTyping = ghostNoRead = ghostOffline = ghostNoStoryRead = enabled;
        GhostMode.onGhostModeChanged();
    }

    /** Sets the app's font. mode: "flex" (bundled Roboto Flex, the base), "" (bundled Roboto), "system", or "custom" (files
     *  already in SolegramFonts.dir()).
     *  The token changes every time so the font cache is dropped. */
    public static void setAppFont(String mode, String name) {
        appFont = mode == null ? "" : mode;
        appFontName = name == null ? "" : name;
        appFontToken = Long.toString(System.currentTimeMillis());
        useSystemFont = "system".equals(appFont);
        prefs().edit()
            .putString("appFont", appFont)
            .putString("appFontName", appFontName)
            .putString("appFontToken", appFontToken)
            .putBoolean("useSystemFont", useSystemFont)
            .apply();
        // the bold face is cached once; drop it so new views pick up the chosen font (the rest follows on restart)
        try {
            org.telegram.messenger.AndroidUtilities.mediumTypeface = null;
        } catch (Throwable ignore) {
        }
        version++;
    }

    public static final int UPDATE_SOURCE_GITHUB = 0;
    public static final int UPDATE_SOURCE_TELEGRAM = 1;

    /** owner/name of the update repository; accepts a pasted github.com link. */
    public static String getUpdateRepo() {
        String repo = updateRepo == null ? "" : updateRepo.trim();
        if (repo.isEmpty()) {
            return Solegram.GITHUB_REPO;
        }
        repo = repo.replaceFirst("^(?i)https?://", "").replaceFirst("^(?i)(www\\.)?github\\.com/", "");
        if (repo.endsWith(".git")) {
            repo = repo.substring(0, repo.length() - 4);
        }
        String[] parts = repo.split("/");
        if (parts.length < 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            return Solegram.GITHUB_REPO;
        }
        // GitHub names only: the result is put into update links as it is
        if (!parts[0].matches("[A-Za-z0-9-]{1,39}") || !parts[1].matches("[A-Za-z0-9._-]{1,100}") || parts[1].matches("\\.+")) {
            return Solegram.GITHUB_REPO;
        }
        // the project's old account name (renamed): it may be taken by anyone now, so it means the project's repo
        if (parts[0].equalsIgnoreCase("SBLauncherRBLX") && parts[1].equalsIgnoreCase("Solegram")) {
            return Solegram.GITHUB_REPO;
        }
        return parts[0] + "/" + parts[1];
    }

    /** The key of the user's own AI service: encrypted with a Keystore key; as plain text only where the Keystore fails. */
    public static void setAiApiKey(String key) {
        final String value = key == null ? "" : key.trim();
        if (SolegramSecrets.put("aiApiKey", value)) {
            prefs().edit().remove("aiApiKey").commit();
            aiKeyLegacyPlain = false;
            aiKeyLegacy = "";
        } else {
            prefs().edit().putString("aiApiKey", value).commit();
            aiKeyLegacyPlain = true;
            aiKeyLegacy = value;
        }
    }

    public static String getUpdateBranch() {
        return "main";
    }

    public static String getUpdateChannel() {
        String channel = updateChannel;
        if (channel == null || channel.trim().isEmpty()) {
            channel = org.telegram.messenger.BuildConfig.SOLEGRAM_UPDATE_CHANNEL;
        }
        channel = channel.trim();
        if (channel.startsWith("https://t.me/")) {
            channel = channel.substring("https://t.me/".length());
        } else if (channel.startsWith("t.me/")) {
            channel = channel.substring("t.me/".length());
        }
        if (channel.startsWith("@")) {
            channel = channel.substring(1);
        }
        int slash = channel.indexOf('/');
        if (slash >= 0) {
            channel = channel.substring(0, slash);
        }
        return channel;
    }

    public static void putBoolean(String key, boolean value) {
        prefs().edit().putBoolean(key, value).apply();
        reload();
    }

    public static boolean toggle(String key) {
        boolean value = !prefs().getBoolean(key, defaultBoolean(key));
        putBoolean(key, value);
        return value;
    }

    public static void putInt(String key, int value) {
        prefs().edit().putInt(key, value).apply();
        reload();
    }

    public static void putLong(String key, long value) {
        prefs().edit().putLong(key, value).apply();
        reload();
    }

    public static void putString(String key, String value) {
        prefs().edit().putString(key, value).apply();
        reload();
    }

    public static boolean getBoolean(String key) {
        return prefs().getBoolean(key, defaultBoolean(key));
    }

    /** Keys stored as long: a backup file turns small numbers into ints, so they are read as any number. */
    private static final java.util.List<String> LONG_KEYS = java.util.Arrays.asList("titleEmoji", "lastUpdateCheck");

    private static long readLong(SharedPreferences p, String key) {
        // (no getAll(): it copies the whole settings file, big caches included, on every reload)
        try {
            return p.getLong(key, 0);
        } catch (ClassCastException notLong) {
            try {
                return p.getInt(key, 0);
            } catch (ClassCastException other) {
                return 0;
            }
        }
    }

    private static boolean defaultBoolean(String key) {
        switch (key) {
            case "bubbleShadow":
            case "translatePickLanguage":
            case "sendRing":
            case "chatHeaderAvatar":
            case "hapticTaps":
            case "hapticLong":
            case "hapticTicks":
            case "hapticGestures":
            case "hapticOther":
            case "hapticSend":
            case "hapticTabs":
            case "hapticReactions":
            case "hapticCopy":
            case "hapticProfile":
            case "hapticChatOpen":
            case "hapticScroll":
            case "hapticEdge":
            case "hapticBack":
            case "hidePremiumNags":
            case "mentionCards":
            case "freeTranscribe":
            case "voicePreview":
            case "voiceEffects":
            case "roundEditor":
            case "unifiedWallet":
            case "profileCards":
            case "profileGiftsOrbit":
            case "shotOffer":
            case "videoGlow":
            case "auroraWallpaper":
            case "readAvatars":
            case "ghostReadOnInteract":
            case "ghostInDrawer":
            case "backgroundConnection":
            case "pluginsEngine":
            case "pluginsScanBeforeInstall":
            case "pluginsBlockDangerous":
            case "hideSponsored":
            case "autoUpdateCheck":
            case "updateWifiOnly":
            case "showUserId":
            case "glassShadow":
            case "glassSquircle":
            case "glassMenus":
            case "streaks":
            case "newPlayer":
            case "nowPlayingBlurBackground":
            case "glassDialogs":
            case "glassSheets":
            case "messageDetails":
            case "markAllReadInMenu":
            case "jumpToFirstInMenu":
            case "showDcInProfile":
            case "savedInMenu":
            case "feedInsteadOfContacts":
            case "contactsSwipe":
            case "freeTranslate":
            case "liquidControls":
            case "glassPreviewLook":
            case "typingAnimation":
            case "shapeProgress":
            case "translateHere":
            case "frostedHeaders":
            case "floatingHeader":
            case "glassHeaderButtons":
            case "aiSummary":
            case "aiSummaryButton":
            case "aiCatchUp":
            case "aiReplies":
            case "aiExplain":
            case "aiWriter":
            case "meaningSearch":
            case "meaningRerank":
            case "animatedAvatars":
            case "localPins":
            case "saveStories":
            case "localRepeats":
            case "localSavedTags":
            case "nameEmojiShare":
            case "glassCallScreen":
            case "liquidMotion":
            case "iosInputBar":
            case "nowPlaying":
            case "nowPlayingSpotify":
            case "nowPlayingSoundCloud":
            case "nowPlayingProgress":
            case "nowPlayingEqualizer":
            case "profileLinks":
            case "adBlock":
            case "adBlockCosmetic":
            case "adBlockYouTube":
            case "adBlockPopups":
            case "scamLinks":
            case "scamAccounts":
            case "scamNano":
            case "smoothTransitions":
            case "pressScale":
            case "fluidTouch":
            case "animateLists":
            case "neutralOverscroll":
            case "cameraEnhance":
            case "cameraHd":
            case "cameraControls":
            case "reminderAi":
            case "warnDangerousFiles":
            case "cleanLinks":
            case "landscapeSplit":
            case "stripFileMetadata":
                return true;
            default:
                return false;
        }
    }

    // region Backup
    // the AI key is a secret: it stays on this device, a backup file must not carry it
    private static final String[] NOT_EXPORTED = {"lastUpdateCheck", "skippedUpdateBuild", "aiApiKey", "aiBaseUrl", "aiConsent",
        "nowPlayingBio", "nowPlayingBioWritten", "adBlockTotal", "reminderExactAsked", "betaUpdates", "betaCode"};
    // where message text is sent for AI summaries is chosen on the device, never taken from a settings file
    // changing the public bio is decided on the device too
    // where updates come from is chosen on the device too: a settings file must not point the updater elsewhere
    private static final java.util.List<String> NOT_IMPORTED = java.util.Arrays.asList("aiApiKey", "aiBaseUrl", "aiProvider", "aiMode", "aiConsent", "transcribeEngine",
        "nowPlayingShareBio", "nowPlayingBio", "nowPlayingBioWritten", "adBlockTotal", "updateRepo", "updateChannel", "updateSource",
        "pluginsDevMode", "betaUpdates", "betaCode");

    // a settings file somebody sent may only make protection stronger: these switches are taken from it only when they
    // turn protection on (or, for the plugins' payments, off); the trusted sites and the scam sensitivity stay
    private static final java.util.List<String> PROTECTION_ON = java.util.Arrays.asList("pluginsBlockDangerous", "pluginsSafeMode",
        "pluginsScanBeforeInstall", "pluginsSecurityV2", "scamAccounts", "scamLinks", "scamNano", "warnDangerousFiles", "secureRecents",
        "cleanLinks", "stripFileMetadata");
    // the automatic proxy routes the account's traffic through public proxies of strangers: a settings file may turn it off, never on
    private static final java.util.List<String> PROTECTION_OFF = java.util.Arrays.asList("pluginsAllowPayments", "proxyAuto");
    private static final java.util.List<String> PROTECTION_KEPT = java.util.Arrays.asList("pluginsGuardLevel", "pluginsStrictGuard", "scamTrustedSites", "scamSensitivity", "adBlockAllowed");

    /**
     * What is not a setting but this device's / this account's data: never written into a settings file (people share
     * those files) and never taken from one (a crafted file must not schedule messages, point gestures at links or
     * chats, or turn updates off).
     */
    private static boolean privateKey(String key) {
        if (key == null) {
            return true;
        }
        for (String p : PRIVATE_PREFIXES) {
            if (key.startsWith(p)) {
                return true;
            }
        }
        // a gesture's target link / chat (the gesture's kind of action stays a setting)
        return key.startsWith("gesture") && (key.endsWith("Link") || key.endsWith("Peer"));
    }

    private static final String[] PRIVATE_PREFIXES = {
        "scheduledRepeats", "localPins_", "savedTags", "favoriteReactions", "shared", "bioClean_", "card_", "tok_", "hasTok_", "loginWhy_",
        "themePreviewSnapshot", "autoUpdate", "monetSeed", "pluginsEngine", "devTestGift", "nowPlayingBio", "lastUpdateCheck",
        "skippedUpdateBuild", "dock", SolegramOwnProfile.MIGRATED};

    public static String exportToJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("format", "solegram-settings");
            root.put("version", 1);
            JSONObject values = new JSONObject();
            for (Map.Entry<String, ?> e : prefs().getAll().entrySet()) {
                // the bio kept while music is shared belongs to this device and account
                // (the own profile's look is written below, for the account open now and without user ids)
                boolean skip = e.getKey().startsWith("nowPlayingBio") || privateKey(e.getKey()) || SolegramOwnProfile.isOwnKey(e.getKey());
                for (String k : NOT_EXPORTED) {
                    if (k.equals(e.getKey())) {
                        skip = true;
                        break;
                    }
                }
                if (!skip) {
                    values.put(e.getKey(), e.getValue());
                }
            }
            SolegramOwnProfile.exportTo(values);
            root.put("values", values);
            return root.toString(2);
        } catch (Exception e) {
            FileLog.e(e);
            return "{}";
        }
    }

    /** @return number of imported values, or -1 if the json is not a Solegram backup */
    public static int importFromJson(String json) {
        try {
            JSONObject root = new JSONObject(json);
            if (!"solegram-settings".equals(root.optString("format"))) {
                return -1;
            }
            JSONObject values = root.getJSONObject("values");
            SharedPreferences.Editor editor = prefs().edit();
            int count = 0;
            for (Iterator<String> it = values.keys(); it.hasNext(); ) {
                String key = it.next();
                if (NOT_IMPORTED.contains(key) || key.startsWith("nowPlayingBio") || privateKey(key)) {
                    continue;
                }
                Object v = values.get(key);
                if (SolegramOwnProfile.isOwnKey(key)) {
                    // the own profile's look: to the account open now only
                    if (SolegramOwnProfile.importValue(editor, key, v)) {
                        count++;
                    }
                    continue;
                }
                if (PROTECTION_KEPT.contains(key)
                        || (PROTECTION_ON.contains(key) && !Boolean.TRUE.equals(v))
                        || (PROTECTION_OFF.contains(key) && !Boolean.FALSE.equals(v))) {
                    continue;
                }
                if (LONG_KEYS.contains(key)) {
                    if (v instanceof Number) {
                        editor.putLong(key, ((Number) v).longValue());
                        count++;
                    }
                    continue;
                }
                if (v instanceof Boolean) {
                    editor.putBoolean(key, (Boolean) v);
                } else if (v instanceof Integer) {
                    editor.putInt(key, (Integer) v);
                } else if (v instanceof Long) {
                    editor.putLong(key, (Long) v);
                } else if (v instanceof Double) {
                    editor.putFloat(key, ((Double) v).floatValue());
                } else if (v instanceof String) {
                    editor.putString(key, (String) v);
                } else {
                    continue;
                }
                count++;
            }
            editor.commit();
            reload();
            return count;
        } catch (Exception e) {
            FileLog.e(e);
            return -1;
        }
    }

    public static void resetAll() {
        final SharedPreferences.Editor editor = prefs().edit();
        for (String key : prefs().getAll().keySet()) {
            // what the music in the bio needs to give the user's own bio back stays
            if (!key.startsWith("nowPlayingBio") && !key.equals(SolegramOwnProfile.MIGRATED)) {
                editor.remove(key);
            }
        }
        editor.commit();
        SolegramSecrets.put("aiApiKey", "");
        reload();
    }

    /** Raised when Solegram's glass look changes: everyone gets the new look once, then their own changes stay. */
    private static final int GLASS_DEFAULTS_VERSION = 2; // 3.3: thinner, clearer glass without the edge highlight

    /** Everything on the Glass page, written out with Solegram's look (the same values as the defaults above). */
    private static void writeGlassDefaults(SharedPreferences.Editor editor) {
        editor.putInt("glassThickness", 75)
            .putInt("glassRefraction", 35)
            .putInt("glassIndex", 130)
            .putInt("glassDispersion", 40)
            .putInt("glassRim", 35)
            .putInt("glassOpacity", 35)
            .putInt("glassBlur", 40)
            .putInt("glassHighlight", 0)
            .putBoolean("glassPreviewLook", true)
            .putBoolean("glassVibrancy", false)
            .putBoolean("glassOn", true)
            .putInt("glassTint", 0)
            .putInt("glassTintAmount", 25)
            .putBoolean("glassShadow", true)
            .putBoolean("glassSquircle", true)
            .putBoolean("liquidControls", true)
            .putBoolean("floatingHeader", true)
            .putBoolean("glassHeaderButtons", true)
            .putBoolean("frostedHeaders", true)
            .putBoolean("glassMenus", true)
            .putBoolean("glassDialogs", true)
            .putBoolean("glassSheets", true)
            .putBoolean("glassCallScreen", true);
    }

    /** Once after the update that brought the new look: every user gets it, later changes are theirs to keep. */
    private static void migrateGlassDefaults() {
        try {
            final SharedPreferences p = prefs();
            if (p.getInt("glassDefaultsVersion", 0) < GLASS_DEFAULTS_VERSION) {
                final SharedPreferences.Editor editor = p.edit();
                writeGlassDefaults(editor);
                editor.putInt("glassDefaultsVersion", GLASS_DEFAULTS_VERSION).commit();
                // textured glass is Telegram's own setting: switched on a moment later, once the app is up
                new android.os.Handler(android.os.Looper.getMainLooper()).post(SolegramConfig::enableTexturedGlass);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        migrateMaterialGlass(); // last: a fresh install gets the defaults above, then the Material look over them
    }

    /** Once (3.6.3-beta9): everyone gets the Material Glass look; the other styles stay a tap away on the Glass page. */
    private static void migrateMaterialGlass() {
        try {
            final SharedPreferences p = prefs();
            if (p.getBoolean("glassMaterialDefault", false)) {
                // 3.6.3-beta10: the Material edge is thinner (80); beta9's untouched 150 follows
                if (!p.getBoolean("glassMaterialEdge80", false)) {
                    final SharedPreferences.Editor e = p.edit().putBoolean("glassMaterialEdge80", true);
                    if (p.getBoolean("glassMaterial", false) && p.getInt("glassThickness", 0) == 150) {
                        e.putInt("glassThickness", 80);
                    }
                    e.commit();
                }
                return;
            }
            // only the look (sliders + material): glass switched off for speed stays off
            final SharedPreferences.Editor editor = p.edit();
            for (int i = 0; i < GLASS_PRESET_KEYS.length; i++) {
                editor.putInt(GLASS_PRESET_KEYS[i], GLASS_PRESETS[GLASS_MATERIAL][i]);
            }
            editor.putBoolean("glassMaterial", true).putBoolean("glassMaterialDefault", true).putBoolean("glassMaterialEdge80", true).commit();
            if (p.getBoolean("glassOn", true)) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(SolegramConfig::enableTexturedGlass);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** Textured glass (liquid on Android 13+, frosted where the device can blur) on, where the device can draw it. */
    public static void enableTexturedGlass() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                org.telegram.messenger.LiteMode.toggleFlag(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS, true);
            }
            if (org.telegram.messenger.SharedConfig.canBlurChat()) {
                org.telegram.messenger.LiteMode.toggleFlag(org.telegram.messenger.LiteMode.FLAG_CHAT_BLUR, true);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /**
     * Glass presets: «Реалистик» = Solegram's former look, «Фростед» = more blur, little refraction, «Симпл» = nearly plain
     * panels, «Material Glass» = dense tonal frost with a thick lit rim (the shader's material mode), the default since 3.6.3.
     */
    public static final int GLASS_REALISTIC = 0, GLASS_FROSTED = 1, GLASS_SIMPLE = 2, GLASS_MATERIAL = 3;
    // thickness, refraction, index, dispersion, rim, opacity, blur, highlight
    private static final int[][] GLASS_PRESETS = {
        {75, 35, 130, 40, 35, 35, 40, 0},
        {55, 8, 115, 0, 25, 55, 150, 0},
        {25, 0, 100, 0, 0, 90, 130, 0},
        {80, 110, 140, 0, 60, 42, 80, 0},
    };
    private static final String[] GLASS_PRESET_KEYS = {"glassThickness", "glassRefraction", "glassIndex", "glassDispersion",
        "glassRim", "glassOpacity", "glassBlur", "glassHighlight"};

    public static void applyGlassPreset(int preset) {
        if (preset < 0 || preset >= GLASS_PRESETS.length) {
            return;
        }
        final SharedPreferences.Editor editor = prefs().edit();
        writeGlassPreset(editor, preset);
        editor.commit();
        reload();
    }

    private static void writeGlassPreset(SharedPreferences.Editor editor, int preset) {
        for (int i = 0; i < GLASS_PRESET_KEYS.length; i++) {
            editor.putInt(GLASS_PRESET_KEYS[i], GLASS_PRESETS[preset][i]);
        }
        editor.putBoolean("glassOn", true)
            .putBoolean("glassPreviewLook", preset != GLASS_SIMPLE)
            .putBoolean("glassVibrancy", false)
            .putBoolean("glassMaterial", preset == GLASS_MATERIAL);
    }

    /** The preset the glass sliders match now, or -1 (the user's own mix). */
    public static int glassPresetNow() {
        final int[] now = {glassThickness, glassRefraction, glassIndex, glassDispersion, glassRim, glassOpacity, glassBlur, glassHighlight};
        for (int p = 0; p < GLASS_PRESETS.length; p++) {
            if ((p == GLASS_MATERIAL) == glassMaterial && java.util.Arrays.equals(now, GLASS_PRESETS[p])) {
                return p;
            }
        }
        return -1;
    }

    /** The Glass page's reset: Solegram's look again, textured glass included. */
    public static void resetGlass() {
        final SharedPreferences.Editor editor = prefs().edit();
        writeGlassDefaults(editor);
        writeGlassPreset(editor, GLASS_MATERIAL); // the default look since 3.6.3
        editor.commit();
        reload();
        enableTexturedGlass();
    }
    // endregion

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private SolegramConfig() {
    }
}
