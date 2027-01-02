/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.solegram.messenger.ApiCredentials;
import com.solegram.messenger.BackgroundConnection;
import com.solegram.messenger.GhostMode;
import com.solegram.messenger.MessageVault;
import com.solegram.messenger.MonetTheme;
import com.solegram.messenger.Solegram;
import com.solegram.messenger.SolegramConfig;
import com.solegram.messenger.SolegramProxy;
import com.solegram.messenger.plugins.PluginsController;
import com.solegram.messenger.updater.UpdateController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tlgen.*;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.ThemeActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import static org.telegram.messenger.LocaleController.getString;

/** Solegram preferences: a main page with categories and one page per category. */
public class SolegramSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    public static final int PAGE_MAIN = 0;
    public static final int PAGE_APPEARANCE = 1;
    public static final int PAGE_CHATS = 2;
    public static final int PAGE_GHOST = 3;
    public static final int PAGE_GENERAL = 4;
    public static final int PAGE_UPDATES = 5;
    public static final int PAGE_ABOUT = 6;
    public static final int PAGE_GLASS = 7;
    public static final int PAGE_AI = 8;
    public static final int PAGE_MAIN_SCREEN = 9;
    public static final int PAGE_MUSIC = 10;
    public static final int PAGE_CAMERA = 11;
    public static final int PAGE_BROWSER = 12;
    public static final int PAGE_PROXY = 13;
    public static final int PAGE_SCAM = 14;
    public static final int PAGE_PREMIUM = 15;
    public static final int PAGE_MAPS = 16;
    /** «Размер интерфейса»: the overall size, chat rows, the tab bar, messages and stickers. */
    public static final int PAGE_SIZES = 17;
    /** «Вибрация»: on/off, how it feels, its strength, where it plays and Solegram's own moments. */
    public static final int PAGE_HAPTICS = 18;
    /** «Пузырьки сообщений»: shape, tail, colours, opacity, outline and shadow of the chat bubbles, with a live preview. */
    public static final int PAGE_BUBBLES = 19;
    public static final int PAGE_CHAT_HEADER = 20;

    private final int page;

    // main
    private static final int ID_APPEARANCE = 1;
    private static final int ID_CHATS = 2;
    private static final int ID_GHOST = 3;
    private static final int ID_GENERAL = 4;
    private static final int ID_PLUGINS = 5;
    private static final int ID_UPDATES = 6;
    private static final int ID_ABOUT = 7;
    /** Only for the official channel's admins: the developer's panel. */
    private static final int ID_DEV_PANEL = 4242;
    private static final int ID_GESTURES = 4244;
    private static final int ID_EXPORT = 8;
    private static final int ID_IMPORT = 9;
    private static final int ID_RESET = 10;
    private static final int ID_GLASS_PAGE = 11;
    private static final int ID_AI_PAGE = 12;
    private static final int ID_MAIN_SCREEN = 13;
    private static final int ID_MUSIC = 14;
    private static final int ID_CAMERA = 15;
    private static final int ID_BROWSER = 16;
    private static final int ID_PROXY = 17;
    private static final int ID_FILTERS = 18;
    private static final int ID_REMINDERS = 19;
    private static final int ID_SCAM = 20;
    private static final int ID_SECURITY = 26;


    // music in the profile
    private static final int ID_NP_PROGRESS = 711;
    private static final int ID_NP_ACCENT_PLAYER = 714;
    private static final int ID_NP_BG_BLUR = 718;
    private static final int ID_NP_BG_COLORS = 719;
    private static final int ID_NP_PATTERN = 720;
    private static final int ID_NP_PATTERN_RESET = 721;

    // camera
    private static final int ID_CAMERA_FPS_AUTO = 801;
    private static final int ID_CAMERA_FPS_60 = 802;
    private static final int ID_CAMERA_FPS_30 = 803;
    private static final int ID_CAMERA_ENHANCE = 804;
    private static final int ID_CAMERA_HD = 805;
    private static final int ID_CAMERA_CONTROLS = 806;

    // browser
    private static final int ID_ADBLOCK = 901;
    private static final int ID_ADBLOCK_COSMETIC = 902;
    private static final int ID_ADBLOCK_YOUTUBE = 903;
    private static final int ID_ADBLOCK_POPUPS = 904;
    private static final int ID_ADBLOCK_TOTAL = 905;
    private static final int ID_ADBLOCK_ALLOWED = 906;
    private static final int ID_BROWSER_SETTINGS = 907;

    // anti-scam
    private static final int ID_SCAM_LINKS = 971;
    private static final int ID_SCAM_ACCOUNTS = 972;
    private static final int ID_SCAM_NANO = 973;
    private static final int ID_SCAM_SOFT = 974;
    private static final int ID_SCAM_NORMAL = 975;
    private static final int ID_SCAM_STRICT = 976;
    private static final int ID_SCAM_TRUSTED = 977;
    private static final int ID_SCAM_TRUSTED_ADD = 978;

    // proxy
    private static final int ID_PROXY_FIND = 951;
    private static final int ID_PROXY_USE = 952;
    private static final int ID_PROXY_AUTO = 953;
    private static final int ID_PROXY_LIST = 954;
    private static final int ID_PROXY_CLEAR = 955;
    private static final int ID_TRANSFER_BOOST = 956;

    // appearance
    private static final int ID_SYSTEM_FONT = 101;
    private static final int ID_CENTER_TITLE = 102;
    private static final int ID_HIDE_STORIES = 103;
    private static final int ID_HIDE_EMOJI_STATUS = 104;
    private static final int ID_HIDE_PHONE = 105;
    private static final int ID_THEMES = 107;
    private static final int ID_APP_ICON = 108;
    private static final int ID_TEXTURED_GLASS = 109;
    private static final int ID_GLASS_SETTINGS = 111;
    private static final int ID_MAIN_TITLE = 113;
    private static final int ID_SMOOTH_TRANSITIONS = 114;
    private static final int ID_LANDSCAPE_SPLIT = 4300;
    private static final int ID_STATS_FM = 4303;
    private static final int ID_STATS_FM_UNLINK = 4304;
    private static final int ID_CLEAN_LINKS = 4301;
    private static final int ID_STRIP_METADATA = 4302;
    private static final int ID_PRESS_SCALE = 115;
    private static final int ID_FLUID_TOUCH = 199;
    private static final int ID_ANIMATE_LISTS = 116;
    private static final int ID_NEUTRAL_OVERSCROLL = 117;
    private static final int ID_TYPING_ANIMATION = 118;

    // glass
    private static final int ID_GLASS_TINT = 120;
    private static final int ID_GLASS_SHADOW = 121;
    private static final int ID_GLASS_VIBRANCY = 122;
    private static final int ID_GLASS_RESTART = 123;
    private static final int ID_GLASS_MENUS = 129;
    private static final int ID_GLASS_DIALOGS = 130;
    private static final int ID_GLASS_SHEETS = 131;
    private static final int ID_LIQUID_CONTROLS = 132;
    private static final int ID_GLASS_PREVIEW_LOOK = 133;
    private static final int ID_FROSTED_HEADERS = 134;
    private static final int ID_TITLE_EMOJI = 135;
    private static final int ID_NAME_EMOJI = 1109;
    private static final int ID_GLASS_CALL = 136;
    private static final int ID_FLOATING_HEADER = 137;
    private static final int ID_HEADER_BUTTONS = 138;
    private static final int ID_LIQUID_MOTION = 139;
    private static final int ID_GLASS_RESET = 140;

    // chats
    private static final int ID_DOUBLE_TAP = 201;
    private static final int ID_HIDE_KEYBOARD = 202;
    private static final int ID_SHOW_SECONDS = 203;
    private static final int ID_NO_NEXT_CHANNEL = 204;
    private static final int ID_CONFIRM_STICKERS = 205;
    private static final int ID_CONFIRM_VOICE = 206;
    private static final int ID_HIDE_SHARE = 207;
    private static final int ID_SHOW_ID = 208;
    private static final int ID_SHOW_MESSAGE_ID = 209;
    private static final int ID_SEND_SILENTLY = 210;
    private static final int ID_SEND_RING = 4521;
    private static final int ID_HEADER_AVATAR = 4544;
    private static final int ID_HEADER_PAGE = 4546;
    private static final int ID_HEADER_NEW = 4547;
    private static final int ID_HEADER_CLASSIC = 4548;
    private static final int ID_HEADER_POS_CENTER = 4549;
    private static final int ID_HEADER_POS_LEFT = 4550;
    private static final int ID_HEADER_POS_RIGHT = 4551;
    private static final int ID_HEADER_WIDE = 4552;
    private static final int ID_HEADER_TEXT_START = 4553;
    private static final int ID_HEADER_CALL = 4554;
    private static final int ID_HEADER_SWAP = 4559;
    private static final int ID_HEADER_RESET = 4555;
    private SolegramChatHeaderPreview headerPreview;
    private static final int ID_CAPTURE_USERNAME = 4524;
    private static final int ID_CAPTURE_BIO = 4525;
    private static final int ID_CAPTURE_BIRTHDAY = 4526;
    private static final int ID_BUBBLES_PAGE = 4531;
    private static final int ID_BUBBLE_TAIL_CLASSIC = 4532;
    private static final int ID_BUBBLE_TAIL_SMALL = 4533;
    private static final int ID_BUBBLE_TAIL_NONE = 4534;
    private static final int ID_BUBBLE_OUT_THEME = 4535;
    private static final int ID_BUBBLE_OUT_COLOR = 4536;
    private static final int ID_BUBBLE_OUT_GRADIENT = 4537;
    private static final int ID_BUBBLE_OUT_PICK = 4538;
    private static final int ID_BUBBLE_IN_THEME = 4539;
    private static final int ID_BUBBLE_IN_COLOR = 4540;
    private static final int ID_BUBBLE_IN_PICK = 4541;
    private static final int ID_BUBBLE_SHADOW = 4542;
    private static final int ID_BUBBLE_RESET = 4543;
    private static final int ID_NO_LINK_PREVIEWS = 211;
    private static final int ID_VOICE_ONLY = 212;
    private static final int ID_NO_SWIPE_REPLY = 213;
    private static final int ID_CONFIRM_GIFS = 214;
    private static final int ID_MESSAGE_DETAILS = 215;
    private static final int ID_JUMP_TO_FIRST = 216;
    private static final int ID_FORWARD_NO_AUTHOR = 217;
    private static final int ID_SHOW_DC = 218;
    private static final int ID_FREE_TRANSLATE = 219;
    private static final int ID_AUTO_TRANSLATE = 220;
    private static final int ID_TRANSLATE_TO = 221;
    private static final int ID_DONT_TRANSLATE = 222;
    private static final int ID_TRANSLATE_HERE = 223;
    private static final int ID_AI_SUMMARY = 224;
    private static final int ID_AI_PROVIDER = 225;
    private static final int ID_AI_URL = 226;
    private static final int ID_AI_KEY = 227;
    private static final int ID_AI_MODEL = 228;
    private static final int ID_AI_LANGUAGE = 229;
    private static final int ID_AI_SUMMARY_BUTTON = 230;
    private static final int ID_AI_NANO = 232;
    private static final int ID_AI_REPLIES = 2901;
    private static final int ID_AI_EXPLAIN = 2902;
    private static final int ID_AI_WRITER = 2903;
    private static final int ID_AI_CATCH_UP = 2905;
    private static final int ID_AI_PRESET = 2904;
    private static final int ID_MEANING = 236;
    private static final int ID_MEANING_RERANK = 237;
    private static final int ID_IOS_INPUT_BAR = 231;
    private static final int ID_PREMIUM_PAGE = 1111;
    private static final int ID_SELF_COLORS = 1112;
    private static final int ID_SELF_COLORS_RESET = 1113;
    private static final int ID_ANIMATED_AVATARS = 1114;
    private static final int ID_LOCAL_PINS = 1115;
    private static final int ID_SAVED_TAGS = 1116;
    private static final int ID_SAVED_TAGS_OPEN = 1117;
    private static final int ID_FAVORITE_REACTIONS = 1118;
    private static final int ID_LOCAL_REPEATS = 1119;
    private static final int ID_LOCAL_REPEATS_LIST = 1120;
    private static final int ID_SAVE_STORIES = 1121;
    private static final int ID_SKIP_SILENCE = 1122;
    private static final int ID_NAME_EMOJI_SHARE = 1123;
    private static final int ID_ICONS_LINES = 4471;
    private static final int ID_ICONS_TILES = 4472;
    private static final int ID_MONO_AVATARS_OFF = 4474;
    private static final int ID_MAX_REFRESH = 4477;
    private static final int ID_GLASS_PRESET_REAL = 4478;
    private static final int ID_GLASS_PRESET_FROST = 4479;
    private static final int ID_GLASS_PRESET_SIMPLE = 4480;
    private static final int ID_GLASS_PRESET_MATERIAL = 4545;
    private static final int ID_UI_SCALE = 4481;
    private static final int ID_LAUNCH_ANIMATION = 4485;
    private static final int ID_MONO_AVATARS_LETTERS = 4475;
    private static final int ID_MONO_AVATARS_ALL = 4476;
    private static final int ID_ICONS_MONO = 4473;
    private static final int ID_PROFILE_LINKS = 250;
    private static final int ID_PROFILE_LINKS_EDIT = 251;

    // ghost
    private static final int ID_GHOST_MASTER = 301;
    private static final int ID_GHOST_TYPING = 302;
    private static final int ID_GHOST_READ = 303;
    private static final int ID_GHOST_READ_INTERACT = 304;
    private static final int ID_GHOST_OFFLINE = 305;
    private static final int ID_GHOST_STORIES = 306;
    private static final int ID_GHOST_MENU = 307;
    private static final int ID_SAVE_DELETED = 308;
    private static final int ID_SAVE_EDITS = 309;
    private static final int ID_CLEAR_VAULT = 310;

    // general
    private static final int ID_BACKGROUND = 401;
    private static final int ID_BATTERY = 402;
    private static final int ID_CONFIRM_CALLS = 403;
    private static final int ID_HIDE_PREMIUM = 404;
    private static final int ID_PREMIUM_NAGS = 4243;
    private static final int ID_PREMIUM_STICKERS = 4245;
    private static final int ID_MENTION_CARDS = 4246;
    private static final int ID_MENTION_CARDS_SHORT = 4560;
    private static final int ID_MENTION_CARDS_OFF = 4561;
    private static final int ID_TRANSLATE_ASK = 4562;
    private static final int ID_FREE_TRANSCRIBE = 4256;
    private static final int ID_NAME_EFFECT = 4247;
    private static final int ID_VOICE_PREVIEW = 4248;
    private static final int ID_VOICE_EFFECTS = 4249;
    private static final int ID_ROUND_EDITOR = 4251;
    private static final int ID_GLASS_SQUIRCLE = 4252;
    private static final int ID_SHAPE_PROGRESS = 4253;
    private static final int ID_HIDE_GIFTS = 405;
    private static final int ID_PROXIMITY = 406;
    private static final int ID_NO_VIBRATION = 407;
    private static final int ID_REMEMBER_FOLDER = 408;
    private static final int ID_MARK_ALL_READ = 409;
    private static final int ID_HIDE_CONTACTS_TAB = 410;
    private static final int ID_HIDE_PROFILE_TAB = 411;
    private static final int ID_MARK_ALL_READ_NOW = 412;
    private static final int ID_SAVED_IN_MENU = 413;
    private static final int ID_FEED_TAB = 414;
    private static final int ID_CONTACTS_SWIPE = 415;
    private static final int ID_FEED_SKIP_MUTED = 416;
    private static final int ID_FEED_RECOMMENDED = 4482;
    private static final int ID_FEED_SETTINGS = 4520;
    private static final int ID_CLOUD = 4484;
    private static final int ID_OPEN_FEED = 417;
    private static final int ID_ADD_ACCOUNT = 418;

    // updates
    private static final int ID_CHECK_UPDATE = 501;
    private static final int ID_AUTO_UPDATE = 502;
    private static final int ID_UPDATE_CHANNEL = 503;
    private static final int ID_UPDATE_SOURCE = 504;
    private static final int ID_UPDATE_REPO = 505;
    private static final int ID_UPDATE_BROWSER = 506;
    private static final int ID_UPDATE_WIFI = 507;
    private static final int ID_BETA_CODE = 1126;
    private static final int ID_BETA_ON = 1127;
    private static final int ID_BETA_LEAVE = 1128;
    private static final int ID_MAP_ENGINE = 1129;
    private static final int ID_MAPS_NAV = 1130;
    private static final int ID_CARD_PAGE = 1131;
    private static final int ID_CARD_SHOW_OTHERS = 1136;
    private static final int ID_GIFTS_ORBIT = 4305;
    private static final int ID_TEST_GIFTS = 4306;
    private static final int ID_SHARE_THEME = 4307;
    private static final int ID_SHOT_OFFER = 4308;
    private static final int ID_VIDEO_GLOW = 4486;
    private static final int ID_AURORA_WALLPAPER = 4557;
    private static final int ID_READ_AVATARS = 4558;
    private static final int ID_NY_ON = 4487;
    private static final int ID_NY_LOGO = 4488;
    private static final int ID_NY_CHATS = 4489;
    private static final int ID_NY_BAR_GARLAND = 4491;
    private static final int ID_NY_BAR_SNOW = 4492;
    private static final int ID_NY_BAR_NONE = 4493;
    private static final int ID_SIZES_PAGE = 4494;
    private static final int ID_SIZES_RESET = 4495;
    private static final int ID_SIZE_CHATS = 4496;
    private static final int ID_SIZE_TABS = 4497;
    private static final int ID_HAPTICS_PAGE = 4498;
    private static final int ID_HAPTIC_ON = 4499;
    private static final int ID_HAPTIC_CRISP = 4500;
    private static final int ID_HAPTIC_SOFT = 4501;
    private static final int ID_HAPTIC_SYSTEM = 4502;
    private static final int ID_HAPTIC_TRY = 4503;
    private static final int ID_HAPTIC_TAPS = 4504;
    private static final int ID_HAPTIC_LONG = 4505;
    private static final int ID_HAPTIC_TICKS = 4506;
    private static final int ID_HAPTIC_GESTURES = 4507;
    private static final int ID_HAPTIC_OTHER = 4508;
    private static final int ID_HAPTIC_SEND = 4509;
    private static final int ID_HAPTIC_INCOMING = 4510;
    private static final int ID_HAPTIC_TABS = 4511;
    private static final int ID_HAPTIC_REACTIONS = 4512;
    private static final int ID_HAPTIC_COPY = 4513;
    private static final int ID_HAPTIC_STRENGTH = 4514;
    private static final int ID_HAPTIC_PROFILE = 4515;
    private static final int ID_HAPTIC_CHAT = 4516;
    private static final int ID_HAPTIC_SCROLL = 4517;
    private static final int ID_HAPTIC_EDGE = 4518;
    private static final int ID_HAPTIC_BACK = 4519;
    private static final int ID_LEAVE_CHATS = 4390;
    private static final int ID_TEST_GIFTS_PICK = 4309;
    private static final int ID_STREAKS = 1140;
    private static final int ID_NEW_PLAYER = 1141;
    private static final int ID_MUSIC_TAB = 1142;
    private static final int ID_TABS_LAYOUT = 1143;
    private static final int ID_STUDIO = 1171;
    private static final int ID_TABS_SEARCH = 1172;
    private static final int ID_UNIFIED_WALLET = 1173;

    // about
    private static final int ID_SOURCE = 601;
    private static final int ID_LICENSE = 602;
    private static final int ID_CHANNEL = 603;
    private static final int ID_GITHUB = 604;

    public SolegramSettingsActivity() {
        this(PAGE_MAIN);
    }

    public SolegramSettingsActivity(int page) {
        super();
        this.page = page;
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.solegramUpdateAvailable);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.solegramPluginsChanged);
        if (page == PAGE_MUSIC) {
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.solegramNowPlayingChanged);
            // the own profile's music for the preview comes with the full user
            getNotificationCenter().addObserver(this, NotificationCenter.userInfoDidLoad);
        }
        if (page == PAGE_PROXY) {
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.solegramProxyChanged);
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxySettingsChanged);
        }
        if (page == PAGE_AI || page == PAGE_SCAM) {
            // Gemini Nano status and download progress (anti-scam shows its AI switch only where Nano is)
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.solegramGeminiNanoChanged);
        }
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        if (previewMusic != null) {
            previewMusic.detach();
        }
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.solegramUpdateAvailable);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.solegramPluginsChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.solegramNowPlayingChanged);
        getNotificationCenter().removeObserver(this, NotificationCenter.userInfoDidLoad);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.solegramProxyChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.solegramGeminiNanoChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.proxySettingsChanged);
        if (sizesChanged) {
            // the chat lists take the new row size: their cells and the archive pull are rebuilt
            sizesChanged = false;
            final org.telegram.ui.ActionBar.INavigationLayout layout = getParentLayout();
            AndroidUtilities.runOnUIThread(() -> {
                for (int a = 0; a < org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    if (org.telegram.messenger.UserConfig.getInstance(a).isClientActivated()) {
                        NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.dialogsNeedReload);
                    }
                }
                if (layout != null) {
                    layout.rebuildAllFragmentViews(false, false);
                }
            });
        }
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.solegramProxyChanged && args.length > 0 && args[0] instanceof SolegramProxy.Result) {
            showProxyResult((SolegramProxy.Result) args[0]);
        }
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(false);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        switch (page) {
            case PAGE_APPEARANCE:
                fillAppearance(items);
                break;
            case PAGE_CHATS:
                fillChats(items);
                break;
            case PAGE_GHOST:
                fillGhost(items);
                break;
            case PAGE_GENERAL:
                fillGeneral(items);
                break;
            case PAGE_UPDATES:
                fillUpdates(items);
                break;
            case PAGE_ABOUT:
                fillAbout(items);
                break;
            case PAGE_GLASS:
                fillGlass(items);
                break;
            case PAGE_AI:
                fillAi(items);
                break;
            case PAGE_MAIN_SCREEN:
                fillMainScreen(items);
                break;
            case PAGE_MUSIC:
                fillMusic(items);
                break;
            case PAGE_CAMERA:
                fillCamera(items);
                break;
            case PAGE_BROWSER:
                fillBrowser(items);
                break;
            case PAGE_PROXY:
                fillProxy(items);
                break;
            case PAGE_SCAM:
                fillScam(items);
                break;
            case PAGE_PREMIUM:
                fillPremium(items);
                break;
            case PAGE_MAPS:
                fillMaps(items);
                break;
            case PAGE_SIZES:
                fillSizes(items);
                break;
            case PAGE_HAPTICS:
                fillHaptics(items);
                break;
            case PAGE_BUBBLES:
                fillBubbles(items);
                break;
            case PAGE_CHAT_HEADER:
                fillChatHeader(items);
                break;
            default:
                fillMain(items);
        }
    }

    // region pages

    /**
     * The categories, grouped as one thinks of them: how the app looks, chatting, the app itself, extensions.
     * Every category says in a line what it holds.
     */
    private void fillMain(ArrayList<UItem> items) {
        items.add(UItem.asCustomShadow(headerView()).setChecked(true)); // full width: the haze dissolves into the page, not a card; checked = its cell does not clip (the haze reaches the top)
        items.add(UItem.asShadow(null));

        // Solegram's settings sit in Telegram's sections of the same kind (and its own features in the main
        // settings list); what stays here is the app itself
        items.add(UItem.asHeader(getString(R.string.SG_SectionApp)));
        String updateValue = UpdateController.getInstance().hasPendingUpdate() ? getString(R.string.SG_UpdateAvailableShort) : "";
        items.add(tile(UItem.asButton(ID_UPDATES, R.drawable.msg_download, getString(R.string.SG_Updates), updateValue), TILE_BLUE)
            .setSolegramSubtitle(LocaleController.formatString(R.string.SG_UpdatesSub, Solegram.getVersionName())));
        String pluginsValue = PluginsController.isEngineAvailable() ? String.valueOf(PluginsController.getInstance().getLoadedCount()) : "";
        items.add(category(ID_PLUGINS, R.drawable.sg_plugin, R.string.SG_Plugins, R.string.SG_PluginsSub, pluginsValue, TILE_ORANGE));
        // accounts: up to 16 for free (UserConfig.MAX_ACCOUNT_COUNT)
        items.add(tile(UItem.asButton(ID_ADD_ACCOUNT, R.drawable.outline_add_account, getString(R.string.SG_Accounts),
            org.telegram.messenger.UserConfig.getActivatedAccountsCount() + " / " + org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT), TILE_BLUE)
            .setSolegramSubtitle(getString(R.string.SG_AccountsSub)));
        // the Studio is for betas only: recording trailers is not a feature of the public app
        if (org.telegram.messenger.BuildConfig.SOLEGRAM_VERSION_NAME.contains("beta")) {
            items.add(category(ID_STUDIO, R.drawable.msg_camera, R.string.SG_Studio, R.string.SG_StudioSub, null, TILE_PINK));
        }
        // the developer's panel: shown only to an account that may change the official channel's info
        if (com.solegram.messenger.SolegramBadges.isAdmin(currentAccount)) {
            items.add(UItem.asButton(ID_DEV_PANEL, new SolegramBadgeDrawable(com.solegram.messenger.SolegramBadges.DEVELOPER, AndroidUtilities.dp(24)), getString(R.string.SG_DevPanel))
                .setSolegramSubtitle(getString(R.string.SG_DevPanelSub)));
        }
        items.add(UItem.asShadow(getString(R.string.SG_SettingsMovedInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_Backup)));
        items.add(tile(UItem.asButton(ID_SHARE_THEME, R.drawable.msg_theme, getString(R.string.SG_ThemeShareSend)), TILE_PURPLE)
            .setSolegramSubtitle(getString(R.string.SG_ThemeShareSendInfo)));
        items.add(tile(UItem.asButton(ID_EXPORT, R.drawable.msg_shareout, getString(R.string.SG_ExportSettings)), TILE_TEAL));
        items.add(tile(UItem.asButton(ID_IMPORT, R.drawable.msg_photo_settings, getString(R.string.SG_ImportSettings)), TILE_CYAN));
        items.add(UItem.asButton(ID_RESET, R.drawable.msg_reset, getString(R.string.SG_ResetSettings)).red());
        items.add(UItem.asShadow(getString(R.string.SG_BackupInfo)));
        items.add(tile(UItem.asButton(ID_ABOUT, R.drawable.msg_info, getString(R.string.SG_About)), TILE_GRAY));
        items.add(UItem.asShadow(null));
    }

    private UItem category(int id, int icon, int title, int subtitle, CharSequence value, int[] color) {
        final UItem item = value == null ? UItem.asButton(id, icon, getString(title)) : UItem.asButton(id, icon, getString(title), value);
        return tile(item, color).setSolegramSubtitle(getString(subtitle));
    }

    private void fillAppearance(ArrayList<UItem> items) {
        pageHeader(items, R.raw.utyan_draw, null, R.string.SG_HdrAppearance);
        // the New Year mode: only from 7 December to 17 January
        if (com.solegram.messenger.SolegramNewYear.season()) {
            items.add(UItem.asHeader(getString(R.string.SG_NewYear)));
            items.add(UItem.asButtonCheck(ID_NY_ON, getString(R.string.SG_NewYearOn), getString(R.string.SG_NewYearOnInfo))
                .setChecked(com.solegram.messenger.SolegramNewYear.switchedOn()));
            if (com.solegram.messenger.SolegramNewYear.switchedOn()) {
                items.add(UItem.asButtonCheck(ID_NY_LOGO, getString(R.string.SG_NewYearLogo), getString(R.string.SG_NewYearLogoInfo))
                    .setChecked(com.solegram.messenger.SolegramNewYear.logoSnowSetting()));
                items.add(UItem.asButtonCheck(ID_NY_CHATS, getString(R.string.SG_NewYearChats), getString(R.string.SG_NewYearChatsInfo))
                    .setChecked(com.solegram.messenger.SolegramNewYear.chatSnowSetting()));
                items.add(UItem.asShadow(null));
                items.add(UItem.asHeader(getString(R.string.SG_NewYearBar)));
                final int bar = com.solegram.messenger.SolegramNewYear.barSetting();
                items.add(UItem.asRadio(ID_NY_BAR_GARLAND, getString(R.string.SG_NewYearBarGarland))
                    .setChecked(bar == com.solegram.messenger.SolegramNewYear.BAR_GARLAND));
                items.add(UItem.asRadio(ID_NY_BAR_SNOW, getString(R.string.SG_NewYearBarSnow))
                    .setChecked(bar == com.solegram.messenger.SolegramNewYear.BAR_SNOW));
                items.add(UItem.asRadio(ID_NY_BAR_NONE, getString(R.string.SG_NewYearBarNone))
                    .setChecked(bar == com.solegram.messenger.SolegramNewYear.BAR_NONE));
            }
            items.add(UItem.asShadow(getString(R.string.SG_NewYearInfo)));
        }
        // the avatar's shape: a row of the own avatar in every shape; the corners slider only for the usual one
        items.add(UItem.asHeader(getString(R.string.SG_AvatarShape)));
        if (avatarShapePicker == null) {
            avatarShapePicker = new SolegramAvatarShapePicker(getContext(), currentAccount, shape -> {
                SolegramConfig.putInt("avatarShape", shape);
                AndroidUtilities.runOnUIThread(SolegramSettingsActivity::redrawEverything);
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
            });
        }
        items.add(UItem.asCustom(avatarShapePicker));
        if (SolegramConfig.avatarShape < 0) {
            items.add(UItem.asHeader(getString(R.string.SG_AvatarCorners)));
            items.add(UItem.asIntSlideView(1, 0, SolegramConfig.avatarCorners, 100,
                v -> v == 100 ? getString(R.string.SG_AvatarCircle) : v == 0 ? getString(R.string.SG_AvatarSquare) : v + "%",
                v -> {
                    SolegramConfig.putInt("avatarCorners", v);
                    AndroidUtilities.runOnUIThread(SolegramSettingsActivity::redrawEverything);
                    if (avatarShapePicker != null) {
                        avatarShapePicker.refresh();
                    }
                }));
            items.add(UItem.asShadow(getString(R.string.SG_AvatarCornersInfo)));
        } else {
            items.add(UItem.asShadow(getString(R.string.SG_AvatarShapeInfo)));
        }

        items.add(UItem.asHeader(getString(R.string.SG_Interface)));
        items.add(tile(UItem.asButton(ID_SIZES_PAGE, R.drawable.msg_photo_text_regular, getString(R.string.SG_UiScale),
            com.solegram.messenger.SolegramUiScale.saved() + "%"), TILE_TEAL));
        items.add(tile(UItem.asButton(ID_SYSTEM_FONT, R.drawable.msg_photo_text_regular, getString(R.string.SG_Font), fontValue()), TILE_BLUE));
        items.add(tile(UItem.asButton(ID_BUBBLES_PAGE, R.drawable.msg_msgbubble3, getString(R.string.SG_Bubbles)), TILE_GREEN));
        items.add(tile(UItem.asButton(ID_HEADER_PAGE, R.drawable.msg_customize, getString(R.string.SG_ChatHeader)), TILE_ORANGE));
        items.add(tile(UItem.asButton(ID_LAUNCH_ANIMATION, R.drawable.msg_gif, getString(R.string.SG_LaunchAnimation),
            getString(com.solegram.messenger.SolegramLaunchMedia.mode() == com.solegram.messenger.SolegramLaunchMedia.MODE_DEFAULT ? R.string.SG_LaunchDefaultShort : R.string.SG_LaunchOwnShort)), TILE_PURPLE));
        items.add(tile(UItem.asButton(ID_THEMES, R.drawable.msg_theme, getString(R.string.SG_ThemesAndIcons)), TILE_BLUE));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_IconPack)));
        if (iconPackPicker == null) {
            iconPackPicker = new SolegramIconPackPicker(getContext(), getResourceProvider(), this::setIconPack);
        }
        iconPackPicker.setSelected(SolegramConfig.iconPack);
        items.add(UItem.asCustom(iconPackPicker));
        items.add(UItem.asShadow(getString(R.string.SG_IconPackInfo)));

        // the settings rows' icons: on coloured tiles, on tiles of the theme's colour, or thin lines
        items.add(UItem.asHeader(getString(R.string.SG_SettingsIcons)));
        items.add(UItem.asRadio2(ID_ICONS_TILES, getString(R.string.SG_SettingsIconsTiles), getString(R.string.SG_SettingsIconsTilesInfo))
            .setChecked(SolegramConfig.settingsIconStyle == com.solegram.messenger.SolegramIcons.STYLE_TILES));
        items.add(UItem.asRadio2(ID_ICONS_MONO, getString(R.string.SG_SettingsIconsMono), getString(R.string.SG_SettingsIconsMonoInfo))
            .setChecked(SolegramConfig.settingsIconStyle == com.solegram.messenger.SolegramIcons.STYLE_TILES_MONO));
        items.add(UItem.asRadio2(ID_ICONS_LINES, getString(R.string.SG_SettingsIconsLines), getString(R.string.SG_SettingsIconsLinesInfo))
            .setChecked(SolegramConfig.settingsIconStyle == com.solegram.messenger.SolegramIcons.STYLE_LINES));
        items.add(UItem.asShadow(null));

        // avatars in the theme's colours (a one-colour look)
        items.add(UItem.asHeader(getString(R.string.SG_MonoAvatars)));
        items.add(UItem.asRadio(ID_MONO_AVATARS_OFF, getString(R.string.SG_MonoAvatarsOff))
            .setChecked(SolegramConfig.monoAvatars == com.solegram.messenger.SolegramMonoAvatars.OFF));
        items.add(UItem.asRadio2(ID_MONO_AVATARS_LETTERS, getString(R.string.SG_MonoAvatarsLetters), getString(R.string.SG_MonoAvatarsLettersInfo))
            .setChecked(SolegramConfig.monoAvatars == com.solegram.messenger.SolegramMonoAvatars.LETTERS));
        items.add(UItem.asRadio2(ID_MONO_AVATARS_ALL, getString(R.string.SG_MonoAvatarsAll), getString(R.string.SG_MonoAvatarsAllInfo))
            .setChecked(SolegramConfig.monoAvatars == com.solegram.messenger.SolegramMonoAvatars.ALL));
        items.add(UItem.asShadow(getString(R.string.SG_MonoAvatarsInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_LandscapeHeader)));
        items.add(UItem.asButtonCheck(ID_LANDSCAPE_SPLIT, getString(R.string.SG_LandscapeSplit), getString(R.string.SG_LandscapeSplitInfo)).setChecked(SolegramConfig.landscapeSplit));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_Animations)));
        items.add(UItem.asButtonCheck(ID_SMOOTH_TRANSITIONS, getString(R.string.SG_SmoothTransitions), getString(R.string.SG_SmoothTransitionsInfo)).setChecked(SolegramConfig.smoothTransitions));
        items.add(UItem.asButtonCheck(ID_PRESS_SCALE, getString(R.string.SG_PressScale), getString(R.string.SG_PressScaleInfo)).setChecked(SolegramConfig.pressScale));
        items.add(UItem.asButtonCheck(ID_ANIMATE_LISTS, getString(R.string.SG_AnimateLists), getString(R.string.SG_AnimateListsInfo)).setChecked(SolegramConfig.animateLists));
        items.add(UItem.asButtonCheck(ID_NEUTRAL_OVERSCROLL, getString(R.string.SG_NeutralOverscroll), getString(R.string.SG_NeutralOverscrollInfo)).setChecked(SolegramConfig.neutralOverscroll));
        items.add(UItem.asButtonCheck(ID_TYPING_ANIMATION, getString(R.string.SG_TypingAnimation), getString(R.string.SG_TypingAnimationInfo)).setChecked(SolegramConfig.typingAnimation));
        items.add(UItem.asButtonCheck(ID_SHAPE_PROGRESS, getString(R.string.SG_ShapeProgress), getString(R.string.SG_ShapeProgressInfo)).setChecked(SolegramConfig.shapeProgress));
        items.add(UItem.asButtonCheck(ID_MAX_REFRESH, getString(R.string.SG_MaxRefresh), getString(R.string.SG_MaxRefreshInfo)).setChecked(SolegramConfig.maxRefreshRate));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_HideAndDeclutter)));
        items.add(UItem.asCheck(ID_HIDE_STORIES, getString(R.string.SG_HideStories)).setChecked(SolegramConfig.hideStories));
        items.add(UItem.asCheck(ID_HIDE_EMOJI_STATUS, getString(R.string.SG_HideEmojiStatus)).setChecked(SolegramConfig.hideEmojiStatus));
        items.add(UItem.asCheck(ID_HIDE_PREMIUM, getString(R.string.SG_HidePremium)).setChecked(SolegramConfig.hidePremiumSettings));
        items.add(UItem.asCheck(ID_PREMIUM_NAGS, getString(R.string.SG_HidePremiumNags)).setChecked(SolegramConfig.hidePremiumNags));
        items.add(UItem.asCheck(ID_PREMIUM_STICKERS, getString(R.string.SG_PremiumStickersShare)).setChecked(com.solegram.messenger.SolegramPremiumStickers.enabled()));
        items.add(UItem.asCheck(ID_FREE_TRANSCRIBE, getString(R.string.SG_FreeTranscribe)).setChecked(SolegramConfig.freeTranscribe));
        items.add(UItem.asCheck(ID_VOICE_PREVIEW, getString(R.string.SG_VoicePreview)).setChecked(SolegramConfig.voicePreview));
        items.add(UItem.asCheck(ID_VOICE_EFFECTS, getString(R.string.SG_VoiceFxSetting)).setChecked(SolegramConfig.voiceEffects));
        items.add(UItem.asCheck(ID_ROUND_EDITOR, getString(R.string.SG_RoundEditorSetting)).setChecked(SolegramConfig.roundEditor));
        items.add(UItem.asCheck(ID_HIDE_GIFTS, getString(R.string.SG_HideGifts)).setChecked(SolegramConfig.hideGiftButtons));
        items.add(UItem.asShadow(null));
    }

    // the animated sticker and the line about the page at its top (one per page, kept over list updates)
    private SolegramPageHeader pageHeaderView;

    /** The top of the page: Telegram's animation (or animated emoji) that fits it and what the page is for. */
    private void pageHeader(ArrayList<UItem> items, int animation, String[] emoji, int description) {
        if (embeddedHost != null || getContext() == null) {
            return; // shown inside another screen's list (Customization): that screen has its own top
        }
        if (pageHeaderView == null) {
            pageHeaderView = animation != 0
                ? SolegramPageHeader.ofAnimation(getContext(), animation, getString(description), getResourceProvider())
                : SolegramPageHeader.ofEmoji(getContext(), emoji, getString(description), getResourceProvider());
        }
        items.add(UItem.asCustomShadow(pageHeaderView).setChecked(true));
    }

    private SolegramGlassPreview glassPreview;
    private SolegramIconPackPicker iconPackPicker;

    /**
     * Another icon pack: new views load from it at once. Theme's cached icons load again, the screens below
     * build their views again when they come back, and this list makes its rows anew (rebinding a row keeps
     * the icon it has).
     */
    private void setIconPack(int pack) {
        SolegramConfig.putInt("iconPack", pack);
        refreshIcons();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "iconPack");
        if (iconPackPicker != null) {
            iconPackPicker.setSelected(pack); // the check and the rim on the new pack, in whichever list shows it
        }
    }

    private void setMonoAvatars(int mode) {
        if (SolegramConfig.monoAvatars == mode) {
            return;
        }
        SolegramConfig.monoAvatars = mode;
        SolegramConfig.putInt("monoAvatars", mode);
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
        if (getParentActivity() instanceof LaunchActivity) {
            ((LaunchActivity) getParentActivity()).rebuildAllFragments(false);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "monoAvatars");
    }

    private void setSettingsIconStyle(int style) {
        if (SolegramConfig.settingsIconStyle == style) {
            return;
        }
        SolegramConfig.settingsIconStyle = style;
        SolegramConfig.putInt("settingsIconStyle2", style);
        refreshIcons();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "settingsIconStyle");
    }

    /** Every screen draws its icons again: the icon pack or the settings icon style changed. */
    private void refreshIcons() {
        Theme.reloadAllResources(ApplicationLoader.applicationContext);
        if (getParentActivity() instanceof LaunchActivity) {
            ((LaunchActivity) getParentActivity()).rebuildAllFragments(false);
        }
        if (listView != null && listView.adapter != null) {
            // the rows anew first: the style's two choices take their new checks
            listView.adapter.update(false);
            final androidx.recyclerview.widget.RecyclerView.LayoutManager layoutManager = listView.getLayoutManager();
            final android.os.Parcelable state = layoutManager != null ? layoutManager.onSaveInstanceState() : null;
            listView.setAdapter(listView.adapter);
            listView.getRecycledViewPool().clear();
            if (state != null) {
                layoutManager.onRestoreInstanceState(state);
            }
        }
        redrawEverything();
    }
    private org.telegram.ui.SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow titleEmojiPicker;

    private void fillGlass(ArrayList<UItem> items) {
        // preview: the top of a Telegram screen (glass buttons and the search field, Telegram's own views)
        // over chats that scroll underneath. One instance per page, so the scroll survives list updates.
        if (glassPreview == null) {
            glassPreview = new SolegramGlassPreview(getContext());
        }
        items.add(UItem.asCustom(glassPreview));
        final boolean liquid = Build.VERSION.SDK_INT >= 33 && org.telegram.messenger.LiteMode.isEnabled(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS);
        items.add(UItem.asShadow(getString(liquid ? R.string.SG_GlassPreviewInfo : R.string.SG_GlassFrostedOnlyInfo)));

        // one switch for the glass material: liquid (refraction, Android 13+) and frosted (blur) together
        items.add(UItem.asHeader(getString(R.string.SG_Glass)));
        items.add(UItem.asButtonCheck(ID_TEXTURED_GLASS, getString(R.string.SG_TexturedGlass),
                getString(texturedGlassSupported() ? R.string.SG_TexturedGlassInfo : R.string.SG_TexturedGlassUnsupported))
            .setChecked(texturedGlassSupported() && texturedGlassEnabled() && SolegramConfig.glassOn)
            .setEnabled(texturedGlassSupported()));
        items.add(UItem.asShadow(getString(R.string.SG_GlassInfo)));

        if (SolegramConfig.glassOn) {
            // ready-made looks; the sliders below fine-tune whichever is picked
            final int preset = SolegramConfig.glassPresetNow();
            items.add(UItem.asHeader(getString(R.string.SG_GlassPresets)));
            items.add(UItem.asRadio2(ID_GLASS_PRESET_MATERIAL, getString(R.string.SG_GlassPresetMaterial), getString(R.string.SG_GlassPresetMaterialInfo))
                .setChecked(preset == SolegramConfig.GLASS_MATERIAL));
            items.add(UItem.asRadio2(ID_GLASS_PRESET_REAL, getString(R.string.SG_GlassPresetReal), getString(R.string.SG_GlassPresetRealInfo))
                .setChecked(preset == SolegramConfig.GLASS_REALISTIC));
            items.add(UItem.asRadio2(ID_GLASS_PRESET_FROST, getString(R.string.SG_GlassPresetFrost), getString(R.string.SG_GlassPresetFrostInfo))
                .setChecked(preset == SolegramConfig.GLASS_FROSTED));
            items.add(UItem.asRadio2(ID_GLASS_PRESET_SIMPLE, getString(R.string.SG_GlassPresetSimple), getString(R.string.SG_GlassPresetSimpleInfo))
                .setChecked(preset == SolegramConfig.GLASS_SIMPLE));
            items.add(UItem.asShadow(getString(preset < 0 ? R.string.SG_GlassPresetOwn : R.string.SG_GlassPresetsInfo)));

            if (liquid) {
                glassSlider(items, R.string.SG_GlassThickness, "glassThickness", 25, 300, SolegramConfig.glassThickness, v -> v + "%");
                glassSlider(items, R.string.SG_GlassRefraction, "glassRefraction", 0, 300, SolegramConfig.glassRefraction, v -> v == 0 ? getString(R.string.SG_Off) : v + "%");
                glassSlider(items, R.string.SG_GlassIndex, "glassIndex", 100, 250, SolegramConfig.glassIndex, v -> String.format(java.util.Locale.US, "%.2f", v / 100f));
                glassSlider(items, R.string.SG_GlassDispersion, "glassDispersion", 0, 100, SolegramConfig.glassDispersion, v -> v == 0 ? getString(R.string.SG_Off) : v + "%");
                glassSlider(items, R.string.SG_GlassRim, "glassRim", 0, 100, SolegramConfig.glassRim, v -> v == 0 ? getString(R.string.SG_Off) : v + "%");
                items.add(UItem.asShadow(getString(R.string.SG_GlassRefractionInfo)));
            }

            glassSlider(items, R.string.SG_GlassOpacity, "glassOpacity", 10, 100, SolegramConfig.glassOpacity, v -> v + "%");
            glassSlider(items, R.string.SG_GlassBlur, "glassBlur", 0, 300, SolegramConfig.glassBlur, v -> v + "%");
            glassSlider(items, R.string.SG_GlassHighlight, "glassHighlight", 0, 300, SolegramConfig.glassHighlight, v -> v == 0 ? getString(R.string.SG_Off) : v + "%");
            items.add(UItem.asButtonCheck(ID_GLASS_PREVIEW_LOOK, getString(R.string.SG_GlassPreviewLook), getString(R.string.SG_GlassPreviewLookInfo)).setChecked(SolegramConfig.glassPreviewLook));
            items.add(UItem.asButtonCheck(ID_GLASS_SQUIRCLE, getString(R.string.SG_GlassSquircle), getString(R.string.SG_GlassSquircleInfo)).setChecked(SolegramConfig.glassSquircle));
            items.add(UItem.asCheck(ID_GLASS_SHADOW, getString(R.string.SG_GlassShadow)).setChecked(SolegramConfig.glassShadow));
            if (liquid) {
                items.add(UItem.asButtonCheck(ID_GLASS_VIBRANCY, getString(R.string.SG_GlassVibrancy), getString(R.string.SG_GlassVibrancyInfo)).setChecked(SolegramConfig.glassVibrancy));
            }
            items.add(UItem.asShadow(null));

            // with the glass switch off, the glass of the other places is off too, so their switches are not shown
            final boolean windowBlur = com.solegram.messenger.SolegramUi.canBlurWindows();
            items.add(UItem.asHeader(getString(R.string.SG_GlassElsewhere)));
            items.add(UItem.asButtonCheck(ID_LIQUID_CONTROLS, getString(R.string.SG_LiquidControls), getString(R.string.SG_LiquidControlsInfo)).setChecked(SolegramConfig.liquidControls));
            items.add(UItem.asButtonCheck(ID_HEADER_BUTTONS, getString(R.string.SG_HeaderButtons), getString(R.string.SG_HeaderButtonsInfo)).setChecked(SolegramConfig.glassHeaderButtons));
            items.add(UItem.asButtonCheck(ID_FROSTED_HEADERS, getString(R.string.SG_FrostedHeaders), getString(R.string.SG_FrostedHeadersInfo)).setChecked(SolegramConfig.frostedHeaders));
            items.add(UItem.asButtonCheck(ID_GLASS_MENUS, getString(R.string.SG_GlassMenus), getString(R.string.SG_GlassMenusInfo)).setChecked(SolegramConfig.glassMenus));
            items.add(UItem.asButtonCheck(ID_GLASS_CALL, getString(R.string.SG_GlassCallScreen), getString(R.string.SG_GlassCallScreenInfo)).setChecked(SolegramConfig.glassCallScreen));
            items.add(UItem.asShadow(getString(windowBlur ? R.string.SG_GlassElsewhereInfo : R.string.SG_GlassElsewhereUnavailable)));

            items.add(UItem.asHeader(getString(R.string.SG_GlassTint)));
            items.add(tile(UItem.asButton(ID_GLASS_TINT, R.drawable.msg_palette, getString(R.string.SG_GlassTintColor), glassTintName(SolegramConfig.glassTint)), TILE_PINK));
            if (SolegramConfig.glassTint != com.solegram.messenger.SolegramGlass.TINT_NONE) {
                glassSlider(items, R.string.SG_GlassTintAmount, "glassTintAmount", 0, 60, SolegramConfig.glassTintAmount, v -> v + "%");
            }
        }

        items.add(UItem.asShadow(getString(R.string.SG_GlassApplyInfo)));
        items.add(UItem.asButton(ID_GLASS_RESTART, R.drawable.msg_retry, getString(R.string.SG_RestartNow)).accent());
        items.add(UItem.asShadow(null));
        items.add(UItem.asButton(ID_GLASS_RESET, R.drawable.msg_reset, getString(R.string.SG_GlassResetDefaults)).red());
        items.add(UItem.asShadow(null));
    }

    // region Interface size

    private SolegramAvatarShapePicker avatarShapePicker;
    private SolegramFontPreview uiScalePreview;

    /** «Размер интерфейса»: a preview of the chosen size (two messages) and a slider in 5% steps; applied on restart. */
    private SolegramChatRowsPreview chatRowsPreview;
    private boolean sizesChanged;

    /** The «Размер интерфейса» page: overall, chat list, tab bar, messages and stickers, and a reset. */
    private void fillSizes(ArrayList<UItem> items) {
        uiScaleRows(items);

        items.add(UItem.asHeader(getString(R.string.SG_UiSizeChats)));
        if (chatRowsPreview == null) {
            chatRowsPreview = new SolegramChatRowsPreview(getContext());
        }
        items.add(UItem.asCustom(chatRowsPreview));
        final UItem rows = UItem.asIntSlideView(1, 17, SolegramConfig.chatRowScale / 5, 24,
            v -> (v * 5) + "%",
            v -> {
                if (v * 5 == SolegramConfig.chatRowScale) {
                    return;
                }
                SolegramConfig.putInt("chatRowScale", v * 5);
                sizesChanged = true;
                if (chatRowsPreview != null) {
                    chatRowsPreview.refresh();
                }
            });
        rows.id = ID_SIZE_CHATS;
        items.add(rows);
        items.add(UItem.asShadow(getString(R.string.SG_UiSizeChatsInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_UiSizeTabs)));
        final UItem tabs = UItem.asIntSlideView(1, 17, SolegramConfig.tabsScale / 5, 23,
            v -> (v * 5) + "%",
            v -> {
                if (v * 5 == SolegramConfig.tabsScale) {
                    return;
                }
                SolegramConfig.putInt("tabsScale", v * 5);
                if (org.telegram.ui.Components.Bulletin.getVisibleBulletin() == null) {
                    restartBulletin();
                }
            });
        tabs.id = ID_SIZE_TABS;
        items.add(tabs);
        items.add(UItem.asShadow(getString(R.string.SG_UiSizeTabsInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_MessageTextSize)));
        items.add(UItem.asIntSlideView(1, 12, org.telegram.messenger.SharedConfig.fontSize, 30,
            v -> String.valueOf(v),
            SolegramSettingsActivity::applyMessageTextSize));
        items.add(UItem.asHeader(getString(R.string.SG_StickerSize)));
        items.add(UItem.asIntSlideView(1, 50, SolegramConfig.stickerSize, 150,
            v -> v + "%",
            v -> SolegramConfig.putInt("stickerSize", v)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asButton(ID_SIZES_RESET, R.drawable.msg_reset, getString(R.string.SG_UiSizeReset)).red());
        items.add(UItem.asShadow(null));
    }

    /** Everything on the size page back to its usual value. */
    private void resetSizes() {
        final boolean restart = com.solegram.messenger.SolegramUiScale.saved() != 100 || SolegramConfig.tabsScale != 100;
        com.solegram.messenger.SolegramUiScale.save(100);
        sizesChanged |= SolegramConfig.chatRowScale != 100;
        SolegramConfig.putInt("chatRowScale", 100);
        SolegramConfig.putInt("tabsScale", 100);
        SolegramConfig.putInt("stickerSize", 100);
        // Telegram's own default text size (and «default» again, as if never changed)
        applyMessageTextSize(AndroidUtilities.isTablet() && !AndroidUtilities.isFold() ? 18 : 16);
        org.telegram.messenger.SharedConfig.fontSizeIsDefault = true;
        ApplicationLoader.applicationContext.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE).edit().remove("fons_size").apply();
        if (uiScalePreview != null) {
            uiScalePreview.setZoom(100f / com.solegram.messenger.SolegramUiScale.percent(getContext()));
        }
        if (chatRowsPreview != null) {
            chatRowsPreview.refresh();
        }
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
        if (restart || com.solegram.messenger.SolegramUiScale.percent(getContext()) != 100) {
            restartBulletin();
        }
    }

    /** Two chat rows drawn by the real chat cell, so the chosen row size is seen as it will be. */
    private static final class SolegramChatRowsPreview extends android.widget.LinearLayout {
        private final org.telegram.ui.Cells.DialogCell[] cells = new org.telegram.ui.Cells.DialogCell[2];
        private final org.telegram.ui.Cells.DialogCell.CustomDialog[] dialogs = new org.telegram.ui.Cells.DialogCell.CustomDialog[2];

        SolegramChatRowsPreview(Context context) {
            super(context);
            setOrientation(VERTICAL);
            final int date = (int) (System.currentTimeMillis() / 1000);
            final int[][] text = {
                {R.string.ThemePreviewDialog1, R.string.ThemePreviewDialogMessage1},
                {R.string.ThemePreviewDialog2, R.string.ThemePreviewDialogMessage2}
            };
            for (int i = 0; i < 2; i++) {
                final org.telegram.ui.Cells.DialogCell.CustomDialog d = new org.telegram.ui.Cells.DialogCell.CustomDialog();
                d.name = LocaleController.getString(text[i][0]);
                d.message = LocaleController.getString(text[i][1]);
                d.id = i;
                d.unread_count = i == 1 ? 2 : 0;
                d.pinned = i == 0;
                d.type = 0;
                d.date = date - i * 600;
                d.sent = i == 0 ? org.telegram.ui.Cells.DialogCell.SENT_STATE_READ : -1;
                dialogs[i] = d;
                cells[i] = new org.telegram.ui.Cells.DialogCell(null, context, false, false);
                cells[i].setDialog(d);
                addView(cells[i], org.telegram.ui.Components.LayoutHelper.createLinear(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT));
            }
        }

        void refresh() {
            for (int i = 0; i < 2; i++) {
                cells[i].setDialog(dialogs[i]);
                cells[i].requestLayout();
                cells[i].invalidate();
            }
            requestLayout();
        }
    }

    private void uiScaleRows(ArrayList<UItem> items) {
        final int running = com.solegram.messenger.SolegramUiScale.percent(getContext());
        final int max = com.solegram.messenger.SolegramUiScale.maxPercent();
        final int saved = Math.min(max, com.solegram.messenger.SolegramUiScale.saved());
        items.add(UItem.asHeader(getString(R.string.SG_UiScale)));
        if (uiScalePreview == null) {
            uiScalePreview = new SolegramFontPreview(getContext());
        }
        uiScalePreview.setZoom(saved / (float) running);
        items.add(UItem.asCustom(uiScalePreview));
        final int step = com.solegram.messenger.SolegramUiScale.STEP;
        final UItem slider = UItem.asIntSlideView(1, com.solegram.messenger.SolegramUiScale.MIN / step, saved / step, max / step,
            v -> (v * step) + "%",
            v -> {
                final int p = v * step;
                if (p == com.solegram.messenger.SolegramUiScale.saved()) {
                    return;
                }
                com.solegram.messenger.SolegramUiScale.save(p);
                if (uiScalePreview != null) {
                    uiScalePreview.setZoom(p / (float) com.solegram.messenger.SolegramUiScale.percent(getContext()));
                }
                if (p != com.solegram.messenger.SolegramUiScale.percent(getContext()) && org.telegram.ui.Components.Bulletin.getVisibleBulletin() == null) {
                    restartBulletin();
                }
            });
        slider.id = ID_UI_SCALE;
        items.add(slider);
        items.add(UItem.asShadow(getString(R.string.SG_UiScaleInfo)));
    }

    // endregion

    private void glassSlider(ArrayList<UItem> items, int title, String key, int min, int max, int value, org.telegram.messenger.Utilities.CallbackReturn<Integer, CharSequence> format) {
        items.add(UItem.asHeader(getString(title)));
        items.add(UItem.asIntSlideView(1, min, value, max, format, v -> {
            SolegramConfig.putInt(key, v);
            if (glassPreview != null) {
                glassPreview.refresh();
            }
        }));
    }

    /** Liquid glass needs Android 13; frosted glass needs a device fast enough for blur. */
    private static boolean texturedGlassSupported() {
        return Build.VERSION.SDK_INT >= 33 || org.telegram.messenger.SharedConfig.canBlurChat();
    }

    private static boolean texturedGlassEnabled() {
        boolean on = true;
        if (Build.VERSION.SDK_INT >= 33) {
            on = org.telegram.messenger.LiteMode.isEnabledSetting(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS);
        }
        if (org.telegram.messenger.SharedConfig.canBlurChat()) {
            on &= org.telegram.messenger.LiteMode.isEnabledSetting(org.telegram.messenger.LiteMode.FLAG_CHAT_BLUR);
        }
        return on;
    }

    public static String glassTintName(int index) {
        final int[] names = {R.string.SG_TintNone, R.string.SG_TintAccent, R.string.SG_TintPink, R.string.SG_TintPurple, R.string.SG_TintIndigo,
            R.string.SG_TintBlue, R.string.SG_TintTeal, R.string.SG_TintGreen, R.string.SG_TintOrange, R.string.SG_TintYellow,
            R.string.SG_TintWhite, R.string.SG_TintGrey, R.string.SG_TintBlack};
        return getString(names[Math.max(0, Math.min(names.length - 1, index))]);
    }

    private void showGlassTintSelector() {
        String[] names = new String[com.solegram.messenger.SolegramGlass.TINT_COLORS.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = glassTintName(i);
        }
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_GlassTintColor), SolegramConfig.glassTint, (d, which) -> {
            SolegramConfig.putInt("glassTint", which);
            listView.adapter.update(true);
        }));
    }

    public static String mainTitleName(int mode) {
        switch (mode) {
            case com.solegram.messenger.SolegramUi.TITLE_ACCOUNT:
                return getString(R.string.SG_TitleAccount);
            case com.solegram.messenger.SolegramUi.TITLE_CUSTOM:
                return TextUtils.isEmpty(SolegramConfig.mainTitleText) ? getString(R.string.SG_TitleCustom) : SolegramConfig.mainTitleText;
            case com.solegram.messenger.SolegramUi.TITLE_NONE:
                return getString(R.string.SG_TitleNone);
            default:
                return Solegram.NAME;
        }
    }

    private void showMainTitleSelector() {
        String[] names = {Solegram.NAME, getString(R.string.SG_TitleAccount), getString(R.string.SG_TitleCustom), getString(R.string.SG_TitleNone)};
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_MainTitle), SolegramConfig.mainTitle, (d, which) -> {
            if (which == com.solegram.messenger.SolegramUi.TITLE_CUSTOM) {
                askText(getString(R.string.SG_MainTitle), getString(R.string.SG_TitleCustomInfo), SolegramConfig.mainTitleText, Solegram.NAME, text -> {
                    SolegramConfig.prefs().edit().putString("mainTitleText", text).putInt("mainTitle", TextUtils.isEmpty(text) ? 0 : which).apply();
                    SolegramConfig.reload();
                    listView.adapter.update(true);
                    restartBulletin();
                });
                return;
            }
            SolegramConfig.putInt("mainTitle", which);
            listView.adapter.update(true);
            restartBulletin();
        }));
    }

    /** One-line text prompt. */
    private void askText(String title, String message, String value, String hint, org.telegram.messenger.Utilities.Callback<String> onSave) {
        askText(title, message, value, hint, false, onSave);
    }

    /** @param secret a password-style field: hidden, no suggestions, nothing learned by the keyboard */
    private void askText(String title, String message, String value, String hint, boolean secret, org.telegram.messenger.Utilities.Callback<String> onSave) {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        org.telegram.ui.Components.EditTextBoldCursor field = new org.telegram.ui.Components.EditTextBoldCursor(ctx);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintText(hint);
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setText(value);
        field.setSingleLine(true);
        if (secret) {
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                field.setImeOptions(field.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            }
        }
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        field.setBackground(null);
        FrameLayout container = new FrameLayout(ctx);
        container.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.TOP, 24, 8, 24, 8));
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, getResourceProvider());
        builder.setTitle(title);
        if (message != null) {
            builder.setMessage(message);
        }
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (d, w) -> onSave.run(field.getText() == null ? "" : field.getText().toString().trim()));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void fillChats(ArrayList<UItem> items) {
        pageHeader(items, 0, new String[]{"💬", "💭", "✉", "📨", "✍"}, R.string.SG_HdrChats);
        items.add(UItem.asHeader(getString(R.string.SG_StickerSize)));
        items.add(UItem.asIntSlideView(1, 50, SolegramConfig.stickerSize, 150,
            v -> v + "%",
            v -> SolegramConfig.putInt("stickerSize", v)));
        // shortcuts to Telegram's own message text size and bubble corner options
        items.add(UItem.asHeader(getString(R.string.SG_MessageTextSize)));
        items.add(UItem.asIntSlideView(1, 12, org.telegram.messenger.SharedConfig.fontSize, 30,
            v -> String.valueOf(v),
            SolegramSettingsActivity::applyMessageTextSize));
        items.add(UItem.asHeader(getString(R.string.SG_BubbleRadius)));
        items.add(UItem.asIntSlideView(1, 0, org.telegram.messenger.SharedConfig.bubbleRadius, 17,
            v -> v == 0 ? getString(R.string.SG_AvatarSquare) : String.valueOf(v),
            SolegramSettingsActivity::applyBubbleRadius));
        items.add(UItem.asButtonCheck(ID_AURORA_WALLPAPER, getString(R.string.SG_AuroraWallpaper), getString(R.string.SG_AuroraWallpaperInfo)).setChecked(SolegramConfig.auroraWallpaper));
        items.add(UItem.asButtonCheck(ID_READ_AVATARS, getString(R.string.SG_ReadAvatars), getString(R.string.SG_ReadAvatarsInfo)).setChecked(SolegramConfig.readAvatars));
        items.add(UItem.asButton(ID_BUBBLES_PAGE, R.drawable.msg_msgbubble3, getString(R.string.SG_BubblesMore)));
        items.add(UItem.asButton(ID_HEADER_PAGE, R.drawable.msg_customize, getString(R.string.SG_ChatHeader)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_Sending)));
        items.add(UItem.asButtonCheck(ID_IOS_INPUT_BAR, getString(R.string.SG_IosInputBar), getString(R.string.SG_IosInputBarInfo)).setChecked(SolegramConfig.iosInputBar));
        items.add(UItem.asButtonCheck(ID_SEND_SILENTLY, getString(R.string.SG_SendSilently), getString(R.string.SG_SendSilentlyInfo)).setChecked(SolegramConfig.sendSilently));
        items.add(UItem.asButtonCheck(ID_SEND_RING, getString(R.string.SG_SendRing), getString(R.string.SG_SendRingInfo)).setChecked(SolegramConfig.sendRing));
        items.add(UItem.asButtonCheck(ID_NO_LINK_PREVIEWS, getString(R.string.SG_NoLinkPreviews), getString(R.string.SG_NoLinkPreviewsInfo)).setChecked(SolegramConfig.disableLinkPreviews));
        items.add(UItem.asButtonCheck(ID_VOICE_ONLY, getString(R.string.SG_VoiceOnly), getString(R.string.SG_VoiceOnlyInfo)).setChecked(SolegramConfig.voiceOnlyRecord));
        items.add(UItem.asButtonCheck(ID_FORWARD_NO_AUTHOR, getString(R.string.SG_ForwardNoAuthor), getString(R.string.SG_ForwardNoAuthorInfo)).setChecked(SolegramConfig.forwardWithoutAuthor));
        items.add(UItem.asShadow(null));

        // in the chat: how messages look and what touching them does
        items.add(UItem.asHeader(getString(R.string.SG_InChat)));
        items.add(tile(UItem.asButton(ID_DOUBLE_TAP, R.drawable.msg_reactions2, getString(R.string.SG_DoubleTap), doubleTapName(SolegramConfig.doubleTapAction)), TILE_PINK));
        items.add(UItem.asCheck(ID_NO_SWIPE_REPLY, getString(R.string.SG_NoSwipeReply)).setChecked(SolegramConfig.disableSwipeToReply));
        items.add(UItem.asCheck(ID_SHOW_SECONDS, getString(R.string.SG_ShowSeconds)).setChecked(SolegramConfig.showSeconds));
        items.add(UItem.asCheck(ID_SHOW_MESSAGE_ID, getString(R.string.SG_ShowMessageId)).setChecked(SolegramConfig.showMessageId));
        items.add(UItem.asCheck(ID_HIDE_KEYBOARD, getString(R.string.SG_HideKeyboardOnScroll)).setChecked(SolegramConfig.hideKeyboardOnScroll));
        items.add(UItem.asButtonCheck(ID_STREAKS, getString(R.string.SG_Streaks), getString(R.string.SG_StreaksInfo)).setChecked(SolegramConfig.streaks));
        items.add(UItem.asShadow(null));

        // the small profile of someone a message mentions
        items.add(UItem.asHeader(getString(R.string.SG_MentionCards)));
        items.add(UItem.asRadio2(ID_MENTION_CARDS, getString(R.string.SG_MentionCardsFull), getString(R.string.SG_MentionCardsFullInfo))
            .setChecked(SolegramConfig.mentionCards && !SolegramConfig.mentionCardsShort));
        items.add(UItem.asRadio2(ID_MENTION_CARDS_SHORT, getString(R.string.SG_MentionCardsShort), getString(R.string.SG_MentionCardsShortInfo))
            .setChecked(SolegramConfig.mentionCards && SolegramConfig.mentionCardsShort));
        items.add(UItem.asRadio2(ID_MENTION_CARDS_OFF, getString(R.string.SG_MentionCardsOff), getString(R.string.SG_MentionCardsOffInfo))
            .setChecked(!SolegramConfig.mentionCards));
        items.add(UItem.asShadow(null));

        // the menu of a message
        items.add(UItem.asHeader(getString(R.string.SG_MessageMenu)));
        items.add(UItem.asButtonCheck(ID_MESSAGE_DETAILS, getString(R.string.SG_MessageDetailsItem), getString(R.string.SG_MessageDetailsItemInfo)).setChecked(SolegramConfig.messageDetails));
        items.add(UItem.asButtonCheck(ID_SHOT_OFFER, getString(R.string.SG_ShotOffer), getString(R.string.SG_ShotOfferInfo)).setChecked(SolegramConfig.shotOffer));
        items.add(UItem.asButtonCheck(ID_VIDEO_GLOW, getString(R.string.SG_VideoGlow), getString(R.string.SG_VideoGlowInfo)).setChecked(SolegramConfig.videoGlow));
        items.add(UItem.asButtonCheck(ID_JUMP_TO_FIRST, getString(R.string.SG_JumpToFirstItem), getString(R.string.SG_JumpToFirstItemInfo)).setChecked(SolegramConfig.jumpToFirstInMenu));
        items.add(UItem.asShadow(null));

        // channels
        items.add(UItem.asHeader(getString(R.string.SG_ChannelsHeader)));
        items.add(UItem.asCheck(ID_NO_NEXT_CHANNEL, getString(R.string.SG_NoNextChannel)).setChecked(SolegramConfig.disableJumpToNextChannel));
        items.add(UItem.asCheck(ID_HIDE_SHARE, getString(R.string.SG_HideShareButton)).setChecked(SolegramConfig.hideShareButton));
        items.add(UItem.asButton(ID_LEAVE_CHATS, getString(R.string.SG_LeaveChats)).red());
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_Confirmations)));
        items.add(UItem.asCheck(ID_CONFIRM_STICKERS, getString(R.string.SG_ConfirmStickers)).setChecked(SolegramConfig.confirmStickers));
        items.add(UItem.asCheck(ID_CONFIRM_GIFS, getString(R.string.SG_ConfirmGifs)).setChecked(SolegramConfig.confirmGifs));
        items.add(UItem.asCheck(ID_CONFIRM_VOICE, getString(R.string.SG_ConfirmVoice)).setChecked(SolegramConfig.confirmVoice));
        items.add(UItem.asCheck(ID_CONFIRM_CALLS, getString(R.string.SG_ConfirmCalls)).setChecked(SolegramConfig.confirmCalls));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_PremiumChats)));
        items.add(UItem.asButtonCheck(ID_LOCAL_PINS, getString(R.string.SG_LocalPins), getString(R.string.SG_LocalPinsInfo)).setChecked(SolegramConfig.localPins));
        items.add(UItem.asButtonCheck(ID_SAVED_TAGS, getString(R.string.SG_SavedTags), getString(R.string.SG_SavedTagsSwitchInfo)).setChecked(SolegramConfig.localSavedTags));
        if (SolegramConfig.localSavedTags) {
            items.add(tile(UItem.asButton(ID_SAVED_TAGS_OPEN, R.drawable.menu_tag_filter, getString(R.string.SG_SavedTagsOpen)), TILE_ORANGE));
        }
        final int favorites = com.solegram.messenger.SolegramFavoriteReactions.get().size();
        items.add(tile(UItem.asButton(ID_FAVORITE_REACTIONS, R.drawable.msg_reactions2, getString(R.string.SG_FavoriteReactions),
            favorites == 0 ? getString(R.string.SG_TitleEmojiNone) : String.valueOf(favorites)), TILE_RED));
        items.add(UItem.asButtonCheck(ID_LOCAL_REPEATS, getString(R.string.SG_LocalRepeats), getString(R.string.SG_LocalRepeatsInfo)).setChecked(SolegramConfig.localRepeats));
        final int repeats = com.solegram.messenger.SolegramRepeats.rules().size();
        if (SolegramConfig.localRepeats && repeats > 0) {
            items.add(tile(UItem.asButton(ID_LOCAL_REPEATS_LIST, R.drawable.msg_calendar2, getString(R.string.SG_LocalRepeatsList), String.valueOf(repeats)), TILE_TEAL));
        }
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_PremiumMedia)));
        items.add(UItem.asButtonCheck(ID_SAVE_STORIES, getString(R.string.SG_SaveStories), getString(R.string.SG_SaveStoriesInfo)).setChecked(SolegramConfig.saveStories));
        items.add(UItem.asButtonCheck(ID_SKIP_SILENCE, getString(R.string.SG_SkipSilence), getString(R.string.SG_SkipSilenceInfo)).setChecked(SolegramConfig.voiceSkipSilence));
        items.add(UItem.asShadow(getString(R.string.SG_PremiumSoundsInfo)));
    }

    // the AI page's own views, made once: the list keeps them over its updates (no rebuilding, no flashes)
    private void fillAi(ArrayList<UItem> items) {
        // Solegram AI in chats: each of its tasks with its switch
        items.add(UItem.asHeader(getString(R.string.SG_AiTitle)));
        items.add(UItem.asButtonCheck(ID_AI_CATCH_UP, getString(R.string.SG_AiCatchUpMenu), getString(R.string.SG_AiCatchUpInfo)).setChecked(SolegramConfig.aiCatchUp));
        items.add(UItem.asButtonCheck(ID_AI_REPLIES, getString(R.string.SG_AiRepliesFeature), getString(R.string.SG_AiRepliesInfo)).setChecked(SolegramConfig.aiReplies));
        items.add(UItem.asButtonCheck(ID_AI_EXPLAIN, getString(R.string.SG_AiExplainFeature), getString(R.string.SG_AiExplainInfo)).setChecked(SolegramConfig.aiExplain));
        items.add(UItem.asButtonCheck(ID_AI_WRITER, getString(R.string.SG_AiWriterFeature), getString(R.string.SG_AiWriterInfo)).setChecked(SolegramConfig.aiWriter));
        items.add(UItem.asShadow(getString(R.string.SG_AiFeaturesInfo)));

        // the summary of long messages
        items.add(UItem.asHeader(getString(R.string.SG_AiSummaryHeader)));
        items.add(UItem.asButtonCheck(ID_AI_SUMMARY, getString(R.string.SG_AiSummary), getString(R.string.SG_AiSummaryInfo)).setChecked(SolegramConfig.aiSummary));
        if (SolegramConfig.aiSummary) {
            items.add(UItem.asButtonCheck(ID_AI_SUMMARY_BUTTON, getString(R.string.SG_AiSummaryButton), getString(R.string.SG_AiSummaryButtonInfo)).setChecked(SolegramConfig.aiSummaryButton));
            items.add(tile(UItem.asButton(ID_AI_LANGUAGE, R.drawable.msg_language, getString(R.string.SG_AiLanguage),
                SolegramConfig.aiSummaryLanguage == 1 ? translateTargetName() : getString(R.string.SG_AiLanguageMessage)), TILE_TEAL));
        }
        items.add(UItem.asShadow(null));

        // the model: where Solegram AI thinks
        items.add(UItem.asHeader(getString(R.string.SG_AiModelHeader)));
        final boolean own = com.solegram.messenger.SolegramSummarizer.usesOwnService();
        items.add(tile(UItem.asButton(ID_AI_PROVIDER, R.drawable.sg_ai_spark, getString(R.string.SG_AiProvider), aiProviderName(SolegramConfig.aiProvider)), TILE_PURPLE));
        if (com.solegram.messenger.SolegramSummarizer.usesNano()) {
            items.add(tile(UItem.asButton(ID_AI_NANO, R.drawable.msg_newphone, getString(R.string.SG_NanoTitle), nanoStatusText()), TILE_INDIGO));
        }
        if (own) {
            items.add(tile(UItem.asButton(ID_AI_PRESET, R.drawable.msg_bots, getString(R.string.SG_AiPreset), aiPresetName()), TILE_ORANGE));
            items.add(tile(UItem.asButton(ID_AI_URL, R.drawable.msg_link, getString(R.string.SG_AiUrl),
                TextUtils.isEmpty(SolegramConfig.aiBaseUrl) ? getString(R.string.SG_AiNotSet) : aiHost()), TILE_BLUE));
            items.add(tile(UItem.asButton(ID_AI_KEY, R.drawable.msg_permissions, getString(R.string.SG_AiKey),
                getString(TextUtils.isEmpty(SolegramConfig.aiApiKey()) ? R.string.SG_AiNotSet : R.string.SG_AiKeySet)), TILE_GRAY));
            items.add(tile(UItem.asButton(ID_AI_MODEL, R.drawable.msg_bots, getString(R.string.SG_AiModel),
                TextUtils.isEmpty(SolegramConfig.aiModel) ? "gpt-4o-mini" : SolegramConfig.aiModel), TILE_INDIGO));
        }
        items.add(UItem.asShadow(getString(aiPrivacyText(SolegramConfig.aiProvider))));

        fillMeaningSearch(items);

        // translation
        items.add(UItem.asHeader(getString(R.string.SG_Translation)));
        items.add(UItem.asButtonCheck(ID_TRANSLATE_HERE, getString(R.string.SG_TranslateHereItem), getString(R.string.SG_TranslateHereItemInfo)).setChecked(SolegramConfig.translateHere));
        items.add(UItem.asButtonCheck(ID_TRANSLATE_ASK, getString(R.string.SG_TranslateAsk), getString(R.string.SG_TranslateAskInfo)).setChecked(SolegramLanguagePicker.enabled()));
        items.add(tile(UItem.asButton(ID_TRANSLATE_TO, R.drawable.msg_translate, getString(R.string.SG_TranslateTo), translateTargetName()), TILE_BLUE));
        items.add(UItem.asButtonCheck(ID_FREE_TRANSLATE, getString(R.string.SG_FreeTranslate), getString(R.string.SG_FreeTranslateInfo)).setChecked(SolegramConfig.freeTranslate));
        if (SolegramConfig.freeTranslate) {
            items.add(UItem.asButtonCheck(ID_AUTO_TRANSLATE, getString(R.string.SG_AutoTranslate), getString(R.string.SG_AutoTranslateInfo)).setChecked(SolegramConfig.autoTranslate));
            items.add(tile(UItem.asButton(ID_DONT_TRANSLATE, R.drawable.msg_block2, getString(R.string.DoNotTranslate)), TILE_RED));
        }
        items.add(UItem.asShadow(getString(R.string.SG_TranslationInfo)));
    }

    /** Services one's own key works with: base address and a good model for Solegram AI. */
    private static final String[][] AI_PRESETS = {
        {"Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", "https://aistudio.google.com/apikey"},
        {"OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", "https://platform.openai.com/api-keys"},
        {"OpenRouter", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash", "https://openrouter.ai/keys"},
        {"Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "https://console.groq.com/keys"},
        {"DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", "https://platform.deepseek.com/api_keys"},
    };

    private String aiPresetName() {
        for (String[] p : AI_PRESETS) {
            if (p[1].equals(SolegramConfig.aiBaseUrl)) {
                return p[0];
            }
        }
        return getString(TextUtils.isEmpty(SolegramConfig.aiBaseUrl) ? R.string.SG_AiNotSet : R.string.SG_AiPresetCustom);
    }

    private void showAiPresetPicker() {
        if (getParentActivity() == null) {
            return;
        }
        final String[] names = new String[AI_PRESETS.length + 1];
        int selected = AI_PRESETS.length;
        for (int i = 0; i < AI_PRESETS.length; i++) {
            names[i] = i == 0 ? AI_PRESETS[i][0] + " · " + getString(R.string.SG_AiPresetFreeKey) : AI_PRESETS[i][0];
            if (AI_PRESETS[i][1].equals(SolegramConfig.aiBaseUrl)) {
                selected = i;
            }
        }
        names[AI_PRESETS.length] = getString(R.string.SG_AiPresetCustom);
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_AiPreset), selected, (d, which) -> {
            if (which >= AI_PRESETS.length) {
                askAiUrl();
                return;
            }
            final String[] p = AI_PRESETS[which];
            SolegramConfig.prefs().edit().putString("aiBaseUrl", p[1]).putString("aiModel", p[2]).apply();
            SolegramConfig.reload();
            listView.adapter.update(true);
            // the key comes next: where to get one
            askText(getString(R.string.SG_AiKey), LocaleController.formatString(R.string.SG_AiPresetKeyInfo, p[0], p[3]), SolegramConfig.aiApiKey(), "", true, text -> {
                SolegramConfig.setAiApiKey(text);
                SolegramConfig.reload();
                listView.adapter.update(true);
            });
        }));
    }

    /** "Search by meaning" in the chat list search; the on-device reranking only where Gemini Nano is. */
    private void fillMeaningSearch(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.SG_MeaningSearch)));
        items.add(UItem.asButtonCheck(ID_MEANING, getString(R.string.SG_MeaningSearch), getString(R.string.SG_MeaningSearchInfo)).setChecked(SolegramConfig.meaningSearch));
        if (SolegramConfig.meaningSearch && com.solegram.messenger.SolegramMeaningSearch.rerankAvailable()) {
            items.add(UItem.asButtonCheck(ID_MEANING_RERANK, getString(R.string.SG_MeaningRerank), getString(R.string.SG_MeaningRerankInfo)).setChecked(SolegramConfig.meaningRerank));
        }
        items.add(UItem.asShadow(SolegramConfig.meaningSearch ? getString(R.string.SG_MeaningPrivacy) : null));
    }

    // region settings search

    /** Shows one row of the page (opened from the settings search). */
    public void highlightItem(int itemId) {
        if (listView == null) {
            return;
        }
        int position = listView.findPositionByItemId(itemId);
        if (position < 0) {
            // a row shown only while its main switch is on: point at the switch
            final int parent = parentRow(itemId);
            if (parent != 0) {
                position = listView.findPositionByItemId(parent);
            }
        }
        if (position < 0) {
            return;
        }
        final int row = position;
        listView.highlightRow(() -> {
            listView.layoutManager.scrollToPositionWithOffset(row, AndroidUtilities.dp(60));
            return row;
        });
    }

    /** The switch that shows a row (searchable rows only), or 0. */
    private static int parentRow(int itemId) {
        switch (itemId) {
            case ID_AI_SUMMARY_BUTTON:
            case ID_AI_PROVIDER:
            case ID_AI_NANO:
                return ID_AI_SUMMARY;
            case ID_MEANING_RERANK:
                return ID_MEANING;
            case ID_ADBLOCK_YOUTUBE:
            case ID_ADBLOCK_POPUPS:
                return ID_ADBLOCK;
            default:
                return 0;
        }
    }

    /** Not a page of this activity: the plugins screen (PluginsActivity), reachable from the settings search. */
    private static final int PAGE_PLUGINS = 50;
    /** Not a page of this activity either: the message filters (SolegramFiltersActivity). */
    private static final int PAGE_FILTERS = 51;
    /** Nor this: the reminders (SolegramRemindersActivity). */
    private static final int PAGE_REMINDERS = 52;
    /** Nor this: the hidden chats (SolegramHiddenSettingsActivity, under Security). */
    private static final int PAGE_HIDDEN_CHATS = 53;

    /** {page, item id (0 = the page itself), title, keywords (an index into SEARCH_KEYWORDS, -1 = none)} */
    private static final int[][] SEARCH = {
        {PAGE_MAIN, 0, R.string.SG_SettingsTitle, 0},
        {PAGE_APPEARANCE, 0, R.string.SG_Appearance, -1},
        {PAGE_APPEARANCE, 0, R.string.SG_IconPack, 18},
        {PAGE_APPEARANCE, ID_ICONS_TILES, R.string.SG_SettingsIcons, 18},
        {PAGE_APPEARANCE, ID_MONO_AVATARS_LETTERS, R.string.SG_MonoAvatars, -1},
        {PAGE_APPEARANCE, ID_SYSTEM_FONT, R.string.SG_Font, -1},
        {PAGE_APPEARANCE, ID_LAUNCH_ANIMATION, R.string.SG_LaunchAnimation, -1},
        {PAGE_SIZES, ID_UI_SCALE, R.string.SG_UiScale, -1},
        {PAGE_BUBBLES, 0, R.string.SG_Bubbles, -1},
        {PAGE_CHAT_HEADER, 0, R.string.SG_ChatHeader, -1},
        {PAGE_CHATS, ID_MENTION_CARDS, R.string.SG_MentionCards, -1},
        {PAGE_CHAT_HEADER, ID_HEADER_NEW, R.string.SG_ChatHeaderAvatar, -1},
        {PAGE_CHAT_HEADER, ID_HEADER_POS_CENTER, R.string.SG_ChatHeaderPillPos, -1},
        {PAGE_BUBBLES, ID_BUBBLE_TAIL_CLASSIC, R.string.SG_BubbleTail, -1},
        {PAGE_BUBBLES, ID_BUBBLE_OUT_THEME, R.string.SG_BubbleOut, -1},
        {PAGE_BUBBLES, ID_BUBBLE_SHADOW, R.string.SG_BubbleShadow, -1},
        {PAGE_APPEARANCE, 0, R.string.SG_AvatarShape, -1},
        {PAGE_MAIN_SCREEN, ID_MAIN_TITLE, R.string.SG_MainTitle, -1},
        {PAGE_MAIN_SCREEN, ID_TITLE_EMOJI, R.string.SG_TitleEmoji, -1},
        {PAGE_PREMIUM, ID_NAME_EFFECT, R.string.SG_NameEffect, -1},
        {PAGE_MAIN_SCREEN, ID_CENTER_TITLE, R.string.SG_CenterTitle, -1},
        {PAGE_APPEARANCE, ID_SMOOTH_TRANSITIONS, R.string.SG_SmoothTransitions, -1},
        {PAGE_APPEARANCE, ID_MAX_REFRESH, R.string.SG_MaxRefresh, -1},
        {PAGE_APPEARANCE, ID_LANDSCAPE_SPLIT, R.string.SG_LandscapeSplit, -1},
        {PAGE_APPEARANCE, ID_PRESS_SCALE, R.string.SG_PressScale, -1},
        {PAGE_APPEARANCE, ID_ANIMATE_LISTS, R.string.SG_AnimateLists, -1},
        {PAGE_APPEARANCE, ID_NEUTRAL_OVERSCROLL, R.string.SG_NeutralOverscroll, -1},
        {PAGE_APPEARANCE, ID_TYPING_ANIMATION, R.string.SG_TypingAnimation, -1},
        {PAGE_APPEARANCE, ID_SHAPE_PROGRESS, R.string.SG_ShapeProgress, -1},
        {PAGE_APPEARANCE, ID_HIDE_STORIES, R.string.SG_HideStories, -1},
        {PAGE_APPEARANCE, ID_HIDE_EMOJI_STATUS, R.string.SG_HideEmojiStatus, -1},
        {PAGE_APPEARANCE, ID_HIDE_PREMIUM, R.string.SG_HidePremium, -1},
        {PAGE_APPEARANCE, ID_HIDE_GIFTS, R.string.SG_HideGifts, -1},
        {PAGE_GLASS, 0, R.string.SG_GlassSettings, 1},
        {PAGE_GLASS, ID_TEXTURED_GLASS, R.string.SG_TexturedGlass, 1},
        {PAGE_GLASS, ID_LIQUID_CONTROLS, R.string.SG_LiquidControls, -1},
        {PAGE_GLASS, ID_HEADER_BUTTONS, R.string.SG_HeaderButtons, -1},
        {PAGE_GLASS, ID_FROSTED_HEADERS, R.string.SG_FrostedHeaders, -1},
        {PAGE_GLASS, ID_GLASS_MENUS, R.string.SG_GlassMenus, -1},
        {PAGE_GLASS, ID_GLASS_CALL, R.string.SG_GlassCallScreen, -1},
        {PAGE_GLASS, ID_GLASS_TINT, R.string.SG_GlassTintColor, -1},
        {PAGE_GLASS, ID_GLASS_SHADOW, R.string.SG_GlassShadow, -1},
        {PAGE_GLASS, ID_GLASS_SQUIRCLE, R.string.SG_GlassSquircle, -1},
        {PAGE_CHATS, 0, R.string.SG_Chats, -1},
        {PAGE_CHATS, ID_DOUBLE_TAP, R.string.SG_DoubleTap, -1},
        {PAGE_CHATS, ID_IOS_INPUT_BAR, R.string.SG_IosInputBar, -1},
        {PAGE_CHATS, ID_SHOW_SECONDS, R.string.SG_ShowSeconds, -1},
        {PAGE_CHATS, ID_LEAVE_CHATS, R.string.SG_LeaveChats, -1},
        {PAGE_CHATS, ID_STREAKS, R.string.SG_Streaks, -1},
        {PAGE_MUSIC, ID_NEW_PLAYER, R.string.SG_NewPlayer, -1},
        {PAGE_MUSIC, ID_MUSIC_TAB, R.string.SG_MusicTab, -1},
        {PAGE_MAIN_SCREEN, ID_TABS_LAYOUT, R.string.SG_TabsLayout, -1},
        {PAGE_CHATS, ID_SHOW_MESSAGE_ID, R.string.SG_ShowMessageId, -1},
        {PAGE_CHATS, ID_HIDE_KEYBOARD, R.string.SG_HideKeyboardOnScroll, -1},
        {PAGE_CHATS, ID_NO_NEXT_CHANNEL, R.string.SG_NoNextChannel, -1},
        {PAGE_CHATS, ID_HIDE_SHARE, R.string.SG_HideShareButton, -1},
        {PAGE_CHATS, ID_MESSAGE_DETAILS, R.string.SG_MessageDetailsItem, -1},
        {PAGE_CHATS, ID_JUMP_TO_FIRST, R.string.SG_JumpToFirstItem, -1},
        {PAGE_CHATS, ID_FORWARD_NO_AUTHOR, R.string.SG_ForwardNoAuthor, -1},
        {PAGE_CHATS, ID_SEND_SILENTLY, R.string.SG_SendSilently, -1},
        {PAGE_CHATS, ID_NO_LINK_PREVIEWS, R.string.SG_NoLinkPreviews, -1},
        {PAGE_CHATS, ID_VOICE_ONLY, R.string.SG_VoiceOnly, -1},
        {PAGE_CHATS, ID_NO_SWIPE_REPLY, R.string.SG_NoSwipeReply, -1},
        {PAGE_CHATS, ID_CONFIRM_STICKERS, R.string.SG_ConfirmStickers, -1},
        {PAGE_CHATS, ID_CONFIRM_GIFS, R.string.SG_ConfirmGifs, -1},
        {PAGE_CHATS, ID_CONFIRM_VOICE, R.string.SG_ConfirmVoice, -1},
        {PAGE_PREMIUM, ID_SHOW_ID, R.string.SG_ShowId, -1},
        {PAGE_PREMIUM, ID_PROFILE_LINKS, R.string.SG_ProfileLinksShow, 17},
        {PAGE_PREMIUM, ID_PROFILE_LINKS_EDIT, R.string.SG_ProfileLinksMine, 17},
        {PAGE_AI, 0, R.string.SG_AiPage, 2},
        {PAGE_AI, ID_TRANSLATE_HERE, R.string.SG_TranslateHereItem, 3},
        {PAGE_AI, ID_TRANSLATE_ASK, R.string.SG_TranslateAsk, 3},
        {PAGE_AI, ID_TRANSLATE_TO, R.string.SG_TranslateTo, 3},
        {PAGE_AI, ID_FREE_TRANSLATE, R.string.SG_FreeTranslate, 3},
        {PAGE_AI, ID_AI_SUMMARY, R.string.SG_AiSummary, 2},
        {PAGE_AI, ID_AI_SUMMARY_BUTTON, R.string.SG_AiSummaryButton, 2},
        {PAGE_AI, ID_AI_PROVIDER, R.string.SG_AiProviderSearch, 13},
        {PAGE_AI, ID_AI_NANO, R.string.SG_NanoTitle, 13},
        {PAGE_AI, ID_MEANING, R.string.SG_MeaningSearch, 22},
        {PAGE_AI, ID_MEANING_RERANK, R.string.SG_MeaningRerank, 22},
        {PAGE_MUSIC, 0, R.string.SG_NowPlaying, 4},
        {PAGE_PREMIUM, 0, R.string.SG_ProfilePage, -1},
        {PAGE_PREMIUM, ID_SELF_COLORS, R.string.SG_SelfColors, -1},
        {PAGE_PREMIUM, ID_ANIMATED_AVATARS, R.string.SG_AnimatedAvatars, -1},
        {PAGE_PREMIUM, ID_NAME_EMOJI_SHARE, R.string.SG_NameEmojiShare, -1},
        {PAGE_PREMIUM, ID_CLOUD, R.string.SG_Cloud, -1},
        {PAGE_CHATS, ID_LOCAL_PINS, R.string.SG_LocalPins, -1},
        {PAGE_CHATS, ID_SAVED_TAGS, R.string.SG_SavedTags, -1},
        {PAGE_CHATS, ID_FAVORITE_REACTIONS, R.string.SG_FavoriteReactions, -1},
        {PAGE_CHATS, ID_LOCAL_REPEATS, R.string.SG_LocalRepeats, -1},
        {PAGE_CHATS, ID_SAVE_STORIES, R.string.SG_SaveStories, -1},
        {PAGE_CHATS, ID_SKIP_SILENCE, R.string.SG_SkipSilence, -1},
        {PAGE_MUSIC, ID_STATS_FM, R.string.SG_StatsFm, 4},
        {PAGE_MAIN_SCREEN, 0, R.string.SG_MainScreen, -1},
        {PAGE_MAIN_SCREEN, ID_REMEMBER_FOLDER, R.string.SG_RememberFolder, -1},
        {PAGE_MAIN_SCREEN, ID_MARK_ALL_READ, R.string.SG_MarkAllReadInMenu, -1},
        {PAGE_MAIN_SCREEN, ID_SAVED_IN_MENU, R.string.SG_SavedInMenu, -1},
        {PAGE_MAIN_SCREEN, ID_HIDE_PROFILE_TAB, R.string.SG_HideProfileTab, -1},
        {PAGE_MAIN_SCREEN, ID_FEED_TAB, R.string.SG_FeedTab, -1},
        {PAGE_MAIN_SCREEN, ID_CONTACTS_SWIPE, R.string.SG_ContactsSwipe, -1},
        {PAGE_MAIN_SCREEN, ID_FEED_SKIP_MUTED, R.string.SG_FeedSkipMuted, -1},
        {PAGE_GHOST, 0, R.string.SG_Privacy, 5},
        {PAGE_GHOST, ID_GHOST_MASTER, R.string.SG_GhostMode, 5},
        {PAGE_GHOST, ID_GHOST_TYPING, R.string.SG_GhostTyping, 5},
        {PAGE_GHOST, ID_GHOST_READ, R.string.SG_GhostRead, 5},
        {PAGE_GHOST, ID_GHOST_OFFLINE, R.string.SG_GhostOffline, 5},
        {PAGE_GHOST, ID_GHOST_STORIES, R.string.SG_GhostStories, 5},
        {PAGE_GHOST, ID_SAVE_DELETED, R.string.SG_SaveDeleted, 6},
        {PAGE_GHOST, ID_SAVE_EDITS, R.string.SG_SaveEdits, 6},
        {PAGE_GHOST, ID_HIDE_PHONE, R.string.SG_CapturePhone, -1},
        {PAGE_GHOST, ID_CAPTURE_USERNAME, R.string.SG_CaptureHeader, -1},
        {PAGE_GHOST, ID_CLEAN_LINKS, R.string.SG_SecCleanLinks, -1},
        {PAGE_GHOST, ID_STRIP_METADATA, R.string.SG_SecStripMeta, -1},
        {PAGE_CAMERA, 0, R.string.SG_Camera, 7},
        {PAGE_CAMERA, ID_CAMERA_ENHANCE, R.string.SG_CameraEnhance, 7},
        {PAGE_CAMERA, ID_CAMERA_HD, R.string.SG_CameraHd, 7},
        {PAGE_CAMERA, ID_CAMERA_CONTROLS, R.string.SG_CameraControls, 7},
        {PAGE_CAMERA, ID_CAMERA_FPS_AUTO, R.string.SG_CameraFps, 7},
        {PAGE_BROWSER, 0, R.string.SG_Browser, 8},
        {PAGE_BROWSER, ID_ADBLOCK, R.string.SG_AdBlock, 8},
        {PAGE_BROWSER, ID_ADBLOCK_YOUTUBE, R.string.SG_AdBlockYouTube, 8},
        {PAGE_BROWSER, ID_ADBLOCK_POPUPS, R.string.SG_AdBlockPopups, 8},
        {PAGE_PROXY, 0, R.string.SG_Proxy, 11},
        {PAGE_PROXY, ID_PROXY_FIND, R.string.SG_ProxyFind, 11},
        {PAGE_PROXY, ID_PROXY_AUTO, R.string.SG_ProxyAuto, 11},
        {PAGE_PROXY, ID_PROXY_USE, R.string.SG_ProxyUse, 11},
        {PAGE_PROXY, ID_PROXY_CLEAR, R.string.SG_ProxyClear, 11},
        {PAGE_PROXY, ID_TRANSFER_BOOST, R.string.SG_TransferBoost, 11},
        {PAGE_GENERAL, 0, R.string.SG_BackgroundAndSound, -1},
        {PAGE_MAPS, 0, R.string.SG_Maps, -1},
        {PAGE_GENERAL, ID_BACKGROUND, R.string.SG_BackgroundConnection, -1},
        {PAGE_GENERAL, ID_BATTERY, R.string.SG_BatteryOptimization, -1},
        {PAGE_CHATS, ID_CONFIRM_CALLS, R.string.SG_ConfirmCalls, -1},
        {PAGE_GENERAL, ID_PROXIMITY, R.string.SG_DisableProximity, -1},
        {PAGE_HAPTICS, ID_HAPTIC_ON, R.string.SG_Haptics, -1},
        {PAGE_HAPTICS, ID_HAPTIC_STRENGTH, R.string.SG_HapticStrength, -1},
        {PAGE_HAPTICS, ID_HAPTIC_SEND, R.string.SG_HapticMoments, -1},
        {PAGE_MAIN, ID_ADD_ACCOUNT, R.string.SG_Accounts, -1},
        {PAGE_UPDATES, 0, R.string.SG_Updates, 9},
        {PAGE_UPDATES, ID_AUTO_UPDATE, R.string.SG_AutoUpdate, 9},
        {PAGE_UPDATES, ID_BETA_CODE, R.string.SG_Beta, 9},
        {PAGE_MAPS, ID_MAP_ENGINE, R.string.SG_MapEngine, -1},
        {PAGE_MAPS, ID_MAPS_NAV, R.string.SG_MapsNavApp, -1},
        {PAGE_MAIN, ID_EXPORT, R.string.SG_ExportSettings, 10},
        {PAGE_MAIN, ID_IMPORT, R.string.SG_ImportSettings, 10},
        {PAGE_PLUGINS, 0, R.string.SG_Plugins, 14},
        {PAGE_PLUGINS, PluginsActivity.ID_SCAN, R.string.SG_SecScanBeforeInstall, 14},
        {PAGE_PLUGINS, PluginsActivity.ID_BLOCK_DANGEROUS, R.string.SG_SecBlockDangerous, 14},
        {PAGE_PLUGINS, PluginsActivity.ID_SAFE_MODE, R.string.SG_SafeMode, 14},
        {PAGE_PLUGINS, PluginsActivity.ID_DEV_MODE, R.string.SG_DevMode, 14},
        {PAGE_FILTERS, 0, R.string.SG_Filters, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_MODE_HIDE, R.string.SG_FiltersLook, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_PRESET_ADS, R.string.SG_FilterPresetAds, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_PRESET_JUNK, R.string.SG_FilterPresetJunk, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_PRESET_INVITES, R.string.SG_FilterPresetInvites, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_HIDE_SPONSORED, R.string.SG_HideSponsored, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_ADD, R.string.SG_FilterAdd, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_STATS_TODAY, R.string.SG_FiltersStats, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_EXCLUDED, R.string.SG_FiltersExcluded, 15},
        {PAGE_FILTERS, SolegramFiltersActivity.ID_EXPORT, R.string.SG_FiltersExport, 15},
        {PAGE_REMINDERS, 0, R.string.SG_Reminders, 16},
        {PAGE_REMINDERS, SolegramRemindersActivity.ID_AI, R.string.SG_ReminderAiSetting, 16},
        {PAGE_REMINDERS, SolegramRemindersActivity.ID_MORNING, R.string.SG_ReminderMorningTime, 16},
        {PAGE_REMINDERS, SolegramRemindersActivity.ID_EVENING, R.string.SG_ReminderEveningTime, 16},
        {PAGE_REMINDERS, SolegramRemindersActivity.ID_EXACT, R.string.SG_ReminderExact, 16},
        {PAGE_REMINDERS, SolegramRemindersActivity.ID_SOUND, R.string.SG_ReminderSound, 16},
        {PAGE_SCAM, 0, R.string.SG_Scam, 19},
        {PAGE_SCAM, ID_SCAM_LINKS, R.string.SG_ScamLinks, 19},
        {PAGE_SCAM, ID_SCAM_ACCOUNTS, R.string.SG_ScamAccounts, 19},
        {PAGE_SCAM, ID_SCAM_NANO, R.string.SG_ScamNano, 19},
        {PAGE_SCAM, ID_SCAM_NORMAL, R.string.SG_ScamSensitivity, 19},
        {PAGE_SCAM, ID_SCAM_TRUSTED, R.string.SG_ScamTrusted, 19},
        {PAGE_HIDDEN_CHATS, 0, R.string.SG_HiddenChats, 21},
        {PAGE_HIDDEN_CHATS, SolegramHiddenSettingsActivity.ID_OPEN, R.string.SG_HiddenOpen, 21},
        {PAGE_HIDDEN_CHATS, SolegramHiddenSettingsActivity.ID_NOTIFY_NORMAL, R.string.SG_HiddenNotify, 21},
        {PAGE_HIDDEN_CHATS, SolegramHiddenSettingsActivity.ID_GESTURE, R.string.SG_HiddenGesture, 21},
    };

    private static final String[] SEARCH_KEYWORDS = {
        "solegram солеграм солеграмм",
        "liquid glass жидкое стекло стекло матовое blur fluid motion капли анимации вытекают",
        "ai ии пересказ summary gpt нейросеть",
        "перевод переводчик translate translation",
        "spotify soundcloud спотифай саундклауд музыка music трек слушаю",
        "ghost призрак невидимка прочитано онлайн",
        "удалённые удаленные изменённые deleted edits история",
        "fps кадры кадров кружки видео камера",
        "adblock adguard ublock реклама блокировщик браузер",
        "обновления update версия",
        "резервная копия backup экспорт импорт",
        "прокси proxy mtproto socks блокировка блокировки обход vpn впн не подключается соединение",
        "расшифровка голосовых голосовые транскрипция распознавание речи текст кружки speech to text transcribe voice whisper",
        "gemini nano джемини гемини нано на устройстве офлайн без интернета on-device offline aicore ии ai пересказ summary сервис",
        "плагины plugins extera ayugram безопасность проверка вредоносный вирус опасные блокировка security malware",
        "фильтры фильтр сообщений скрыть спрятать реклама спам мат слова регулярные выражения regex zalgo erid ayugram swiftgram filter hide спонсорские sponsored ads",
        "напоминания напоминание напомнить напоминалка будильник позже отложить дела задачи remind reminder reminders alarm later snooze todo",
        "ссылки ссылка профили соцсети социальные сети о себе био инстаграм тикток ютуб гитхаб вк твич дискорд стим сайт links bio instagram tiktok youtube github vk twitch discord steam x twitter website",
        "иконки значки иконка набор пак стиль тонкие линейные заливка залитые phosphor icons icon pack thin outline filled",
        "мошенники мошенник мошенничество скам скамер обман развод фишинг подозрительные ссылки опасные ссылки аккаунты безопасность защита антискам доверенные сайты scam scammer phishing fraud suspicious links anti-scam safety trusted sites",
        "", // (was SoleDrop: the rows below refer to their keywords by position)
        "скрытые чаты скрыть чат спрятать тайные секретные невидимые папка отпечаток пальца жест блокировка hidden chats hide chat secret private folder fingerprint biometric gesture lock",
        "поиск по смыслу смысл найти переписку вопрос похожие слова синонимы где мы обсуждали умный поиск семантический semantic search meaning smart search ai ии gemini nano",
    };

    /** Solegram's pages and settings as results of Telegram's settings search. */
    public static org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult[] getSearchResults(org.telegram.ui.ActionBar.BaseFragment fragment) {
        final ArrayList<org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult> results = new ArrayList<>();
        final String root = LocaleController.getString(R.string.SG_SettingsTitle);
        for (int[] entry : SEARCH) {
            final int page = entry[0], itemId = entry[1];
            final String title = LocaleController.getString(entry[2]);
            final String pageTitle = pageTitle(page);
            final Runnable open = () -> {
                if (page == PAGE_FILTERS) {
                    final SolegramFiltersActivity filters = new SolegramFiltersActivity();
                    fragment.presentFragment(filters);
                    if (itemId != 0) {
                        filters.highlightItem(itemId);
                    }
                    return;
                }
                if (page == PAGE_HIDDEN_CHATS) {
                    final SolegramHiddenSettingsActivity hidden = new SolegramHiddenSettingsActivity();
                    fragment.presentFragment(hidden);
                    if (itemId != 0) {
                        hidden.highlightItem(itemId);
                    }
                    return;
                }
                if (page == PAGE_REMINDERS) {
                    final SolegramRemindersActivity reminders = new SolegramRemindersActivity();
                    fragment.presentFragment(reminders);
                    if (itemId != 0) {
                        reminders.highlightItem(itemId);
                    }
                    return;
                }
                if (page == PAGE_PLUGINS) {
                    final PluginsActivity plugins = new PluginsActivity();
                    fragment.presentFragment(plugins);
                    if (itemId != 0) {
                        plugins.highlightItem(itemId);
                    }
                    return;
                }
                if (page == PAGE_MAIN && itemId == 0) {
                    fragment.presentFragment(new SolegramSettingsActivity(PAGE_MAIN));
                    return;
                }
                final SolegramSettingsActivity activity = new SolegramSettingsActivity(page);
                fragment.presentFragment(activity);
                if (itemId != 0) {
                    activity.highlightItem(itemId);
                }
            };
            // stable ids, far above Telegram's own, so recent searches keep them
            final int guid = 20000 + page * 1000 + itemId;
            final org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult result;
            if (page == PAGE_MAIN && itemId == 0) {
                result = new org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult(guid, title, null, null, null, R.drawable.sg_settings_mark, open);
            } else if (itemId == 0) {
                result = new org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult(guid, title, null, root, null, R.drawable.sg_settings_mark, open);
            } else {
                result = new org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult(guid, title, null, root, page == PAGE_MAIN ? null : pageTitle, R.drawable.sg_settings_mark, open);
            }
            if (entry[3] >= 0) {
                result.withKeywords(SEARCH_KEYWORDS[entry[3]]);
            }
            results.add(result);
        }
        return results.toArray(new org.telegram.ui.ProfileActivity.SearchAdapter.SearchResult[0]);
    }

    private static String pageTitle(int page) {
        switch (page) {
            case PAGE_APPEARANCE:
                return LocaleController.getString(R.string.SG_Appearance);
            case PAGE_CHATS:
                return LocaleController.getString(R.string.SG_Chats);
            case PAGE_GHOST:
                return LocaleController.getString(R.string.SG_Privacy);
            case PAGE_GENERAL:
                return LocaleController.getString(R.string.SG_BackgroundAndSound);
            case PAGE_MAPS:
                return LocaleController.getString(R.string.SG_Maps);
            case PAGE_SIZES:
                return LocaleController.getString(R.string.SG_UiScale);
            case PAGE_HAPTICS:
                return LocaleController.getString(R.string.SG_Haptics);
            case PAGE_BUBBLES:
                return LocaleController.getString(R.string.SG_Bubbles);
            case PAGE_CHAT_HEADER:
                return LocaleController.getString(R.string.SG_ChatHeader);
            case PAGE_UPDATES:
                return LocaleController.getString(R.string.SG_Updates);
            case PAGE_ABOUT:
                return LocaleController.getString(R.string.SG_About);
            case PAGE_GLASS:
                return LocaleController.getString(R.string.SG_GlassSettings);
            case PAGE_AI:
                return LocaleController.getString(R.string.SG_AiPage);
            case PAGE_MAIN_SCREEN:
                return LocaleController.getString(R.string.SG_MainScreen);
            case PAGE_MUSIC:
                return LocaleController.getString(R.string.SG_NowPlaying);
            case PAGE_CAMERA:
                return LocaleController.getString(R.string.SG_Camera);
            case PAGE_BROWSER:
                return LocaleController.getString(R.string.SG_Browser);
            case PAGE_PROXY:
                return LocaleController.getString(R.string.SG_Proxy);
            case PAGE_PLUGINS:
                return LocaleController.getString(R.string.SG_Plugins);
            case PAGE_FILTERS:
                return LocaleController.getString(R.string.SG_Filters);
            case PAGE_REMINDERS:
                return LocaleController.getString(R.string.SG_Reminders);
            case PAGE_SCAM:
                return LocaleController.getString(R.string.SG_Scam);
            case PAGE_HIDDEN_CHATS:
                return LocaleController.getString(R.string.SG_HiddenChats);
            case PAGE_PREMIUM:
                return LocaleController.getString(R.string.SG_ProfilePage);
            default:
                return LocaleController.getString(R.string.SG_SettingsTitle);
        }
    }

    @Override
    public View createView(Context context) {
        super.createView(context);
        // rounded section cards, as in Telegram's own settings
        listView.setSections();
        return fragmentView;
    }

    @Override
    protected CharSequence getTitle() {
        return pageTitle(page);
    }
    // endregion

    // region Premium without Premium

    /** What Premium has that Solegram does on the phone: in one place, each with its switch. */
    /** The cloud row's value: when the own look last reached the server, or what went wrong. */
    private String cloudValue() {
        final com.solegram.messenger.SolegramCloud.Status st = com.solegram.messenger.SolegramCloud.status(currentAccount);
        if (st.error != null) {
            return getString(R.string.SG_CloudFailed);
        }
        if (st.nothing && st.okAt == 0) {
            return getString(R.string.SG_CloudNothing);
        }
        if (st.okAt == 0) {
            return getString(R.string.SG_CloudNever);
        }
        return LocaleController.formatString(R.string.SG_CloudSynced, LocaleController.stringForMessageListDate(st.okAt / 1000));
    }

    /** What an error code means, in words (the code stays for reports). */
    private String cloudError(String code) {
        final com.solegram.messenger.SolegramCloud.Status st = com.solegram.messenger.SolegramCloud.status(currentAccount);
        if ("LOGIN_FAILED".equals(code)) {
            final String why = st.loginWhy != null ? st.loginWhy : code;
            if (why.contains("unreachable")) {
                return getString(R.string.SG_CloudErrNetwork);
            }
            return LocaleController.formatString(R.string.SG_CloudErrLogin, why);
        }
        if ("NETWORK".equals(code)) {
            return getString(R.string.SG_CloudErrNetwork);
        }
        return code;
    }

    private boolean cloudSyncing;

    /** «Solegram cloud»: the login is tried again at once and the own look sent again; the result in a bulletin. */
    private void syncCloudNow() {
        if (cloudSyncing) {
            return;
        }
        cloudSyncing = true;
        BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.forward, getString(R.string.SG_CloudSyncing)).show();
        // a banner card an older version kept only in the channel's pinned post is read (and sent) too
        final long self = getUserConfig().getClientUserId();
        final TLGen_UserFull full = getMessagesController().getUserFull(self);
        if (full != null && TextUtils.isEmpty(com.solegram.messenger.SolegramCloud.cardOf(self))) {
            com.solegram.messenger.SolegramProfileCard.forget(self);
            com.solegram.messenger.SolegramProfileCard.load(currentAccount, self, full, () -> { });
        }
        com.solegram.messenger.SolegramCloud.syncNow(currentAccount, err -> {
            cloudSyncing = false;
            if (fragmentView == null || isFinishing()) {
                return;
            }
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
            final com.solegram.messenger.SolegramCloud.Status st = com.solegram.messenger.SolegramCloud.status(currentAccount);
            if (err != null) {
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, LocaleController.formatString(R.string.SG_CloudErrorInfo, cloudError(err))).show();
            } else if (st.nothing && st.okAt == 0) {
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.chats_infotip, getString(R.string.SG_CloudNothingInfo)).show();
            } else {
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.contact_check, getString(R.string.SG_CloudDone)).show();
            }
        });
    }

    private void fillPremium(ArrayList<UItem> items) {
        pageHeader(items, R.raw.wallet_diamond_blue, null, R.string.SG_HdrPremium);
        items.add(UItem.asHeader(getString(R.string.SG_PremiumLook)));
        items.add(tile(UItem.asButton(ID_CARD_PAGE, R.drawable.msg_photos, getString(R.string.SG_ProfileCard)), TILE_ORANGE)
            .setSolegramSubtitle(getString(R.string.SG_ProfileCardSub)));
        items.add(tile(UItem.asButton(ID_SELF_COLORS, R.drawable.msg_palette, getString(R.string.SG_SelfColors),
            getString(com.solegram.messenger.SolegramOwnProfile.ofAccount(currentAccount).colorsSet ? R.string.SG_TitleEmojiSet : R.string.SG_TitleEmojiNone)), TILE_INDIGO));
        if (com.solegram.messenger.SolegramOwnProfile.ofAccount(currentAccount).colorsSet) {
            items.add(UItem.asButton(ID_SELF_COLORS_RESET, R.drawable.msg_reset, getString(R.string.SG_SelfColorsReset)));
        }
        final int nameEffect = com.solegram.messenger.SolegramNameEffect.own(currentAccount);
        items.add(tile(UItem.asButton(ID_NAME_EFFECT, R.drawable.msg2_animations, getString(R.string.SG_NameEffect),
            getString(com.solegram.messenger.SolegramNameEffect.nameOf(com.solegram.messenger.SolegramNameEffect.kindOf(nameEffect)))), TILE_PURPLE));
        items.add(UItem.asButtonCheck(ID_NAME_EMOJI_SHARE, getString(R.string.SG_NameEmojiShare), getString(R.string.SG_NameEmojiShareInfo)).setChecked(SolegramConfig.nameEmojiShare));
        items.add(UItem.asButtonCheck(ID_CARD_SHOW_OTHERS, getString(R.string.SG_CardShowOthers), getString(R.string.SG_CardShowOthersInfo)).setChecked(SolegramConfig.profileCards));
        items.add(UItem.asButtonCheck(ID_GIFTS_ORBIT, getString(R.string.SG_GiftsOrbit), getString(R.string.SG_GiftsOrbitInfo)).setChecked(SolegramConfig.profileGiftsOrbit));
        if (org.telegram.messenger.BuildConfig.SOLEGRAM_VERSION_NAME.contains("beta")) {
            // betas only: the developer checks how gifts look without having them
            items.add(UItem.asButtonCheck(ID_TEST_GIFTS, getString(R.string.SG_TestGifts), getString(R.string.SG_TestGiftsInfo)).setChecked(SolegramConfig.devTestGifts));
            items.add(UItem.asButton(ID_TEST_GIFTS_PICK, R.drawable.msg_gift_premium, getString(R.string.SG_TestGiftsPick),
                LocaleController.formatString(R.string.SG_TestGiftsCount, SolegramConfig.devTestGiftCount)));
        }
        items.add(UItem.asButtonCheck(ID_ANIMATED_AVATARS, getString(R.string.SG_AnimatedAvatars), getString(R.string.SG_AnimatedAvatarsInfo)).setChecked(SolegramConfig.animatedAvatars));
        items.add(UItem.asShadow(getString(R.string.SG_PremiumLookInfo)));

        // the cloud: its own card, with the small print about the hidden bot login under it
        items.add(tile(UItem.asButton(ID_CLOUD, R.drawable.msg_retry, getString(R.string.SG_Cloud), cloudValue()), TILE_BLUE)
            .setSolegramSubtitle(getString(R.string.SG_CloudSub)));
        items.add(UItem.asShadow(getString(R.string.SG_CloudBotInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_Profiles)));
        items.add(UItem.asButtonCheck(ID_SHOW_ID, getString(R.string.SG_ShowId), getString(R.string.SG_ShowIdInfo)).setChecked(SolegramConfig.showUserId));
        if (SolegramConfig.showUserId) {
            items.add(UItem.asButtonCheck(ID_SHOW_DC, getString(R.string.SG_ShowDc), getString(R.string.SG_ShowDcInfo)).setChecked(SolegramConfig.showDcInProfile));
        }
        items.add(UItem.asButtonCheck(ID_PROFILE_LINKS, getString(R.string.SG_ProfileLinksShow), getString(R.string.SG_ProfileLinksShowInfo)).setChecked(SolegramConfig.profileLinks));
        items.add(tile(UItem.asButton(ID_PROFILE_LINKS_EDIT, R.drawable.sg_brand_link, getString(R.string.SG_ProfileLinksMine)), TILE_BLUE));
        items.add(UItem.asShadow(null));
    }

    /** Favourite reactions: a tap adds one at the end (its number shows the order) or takes it away. */
    private void showFavoriteReactionsPicker() {
        if (getParentActivity() == null) {
            return;
        }
        final java.util.List<TLGen_AvailableReaction> available = getMediaDataController().getReactionsList();
        final ArrayList<String> chosen = com.solegram.messenger.SolegramFavoriteReactions.get();
        final android.widget.GridLayout grid = new android.widget.GridLayout(getParentActivity());
        grid.setColumnCount(6);
        grid.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8), AndroidUtilities.dp(16), AndroidUtilities.dp(4));
        final int accent = Theme.getColor(Theme.key_featuredStickers_addButton, getResourceProvider());
        final ArrayList<TextView> cells = new ArrayList<>();
        final ArrayList<String> emojis = new ArrayList<>();
        final Runnable refresh = () -> {
            for (int i = 0; i < cells.size(); i++) {
                final int index = chosen.indexOf(emojis.get(i));
                cells.get(i).setBackground(index >= 0 ? Theme.createRoundRectDrawable(AndroidUtilities.dp(14), Theme.multAlpha(accent, 0.22f)) : null);
                cells.get(i).setText(index >= 0 ? emojis.get(i) + "\n" + (index + 1) : emojis.get(i));
            }
        };
        for (int i = 0; available != null && i < available.size(); i++) {
            final TLGen_AvailableReaction r = available.get(i);
            if (r == null || r.inactive || TextUtils.isEmpty(r.reaction)) {
                continue;
            }
            final TextView cell = new TextView(getParentActivity());
            cell.setGravity(android.view.Gravity.CENTER);
            cell.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 20);
            cell.setLineSpacing(0, 0.8f);
            cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, getResourceProvider()));
            final String emoji = r.reaction;
            cell.setOnClickListener(v -> {
                if (!chosen.remove(emoji)) {
                    chosen.add(emoji);
                }
                refresh.run();
            });
            final android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
            lp.width = AndroidUtilities.dp(46);
            lp.height = AndroidUtilities.dp(52);
            lp.setMargins(AndroidUtilities.dp(2), AndroidUtilities.dp(2), AndroidUtilities.dp(2), AndroidUtilities.dp(2));
            grid.addView(cell, lp);
            cells.add(cell);
            emojis.add(emoji);
        }
        refresh.run();
        final android.widget.ScrollView scroll = new android.widget.ScrollView(getParentActivity());
        scroll.addView(grid);
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.SG_FavoriteReactions));
        builder.setMessage(getString(R.string.SG_FavoriteReactionsInfo));
        builder.setView(scroll);
        builder.setPositiveButton(getString(R.string.Save), (d, w) -> {
            com.solegram.messenger.SolegramFavoriteReactions.set(chosen);
            listView.adapter.update(true);
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    /** The repeats kept on this device; a tap stops one. */
    private void showRepeats() {
        if (getParentActivity() == null) {
            return;
        }
        final ArrayList<com.solegram.messenger.SolegramRepeats.Rule> rules = com.solegram.messenger.SolegramRepeats.rules();
        if (rules.isEmpty()) {
            return;
        }
        final CharSequence[] names = new CharSequence[rules.size()];
        for (int i = 0; i < rules.size(); i++) {
            final com.solegram.messenger.SolegramRepeats.Rule r = rules.get(i);
            String chat = "";
            final org.telegram.messenger.MessagesController mc = org.telegram.messenger.MessagesController.getInstance(r.account);
            if (r.dialogId > 0) {
                final TLGen_User u = mc.getUser(r.dialogId);
                chat = u != null ? org.telegram.messenger.UserObject.getUserName(u) : "";
            } else {
                final TLGen_Chat c = mc.getChat(-r.dialogId);
                chat = c != null ? c.title : "";
            }
            String text = r.text.replace('\n', ' ');
            if (text.length() > 60) {
                text = text.substring(0, 60) + "…";
            }
            names[i] = repeatName(r.period) + " · " + chat + "\n" + text;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.SG_LocalRepeatsList));
        builder.setItems(names, (d, which) -> {
            final AlertDialog.Builder confirm = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
            confirm.setTitle(getString(R.string.SG_LocalRepeatsStop));
            confirm.setMessage(getString(R.string.SG_LocalRepeatsStopInfo));
            confirm.setPositiveButton(getString(R.string.SG_LocalRepeatsStop), (d2, w2) -> {
                com.solegram.messenger.SolegramRepeats.remove(which);
                listView.adapter.update(true);
            });
            confirm.setNegativeButton(getString(R.string.Cancel), null);
            showDialog(confirm.create());
        });
        builder.setNegativeButton(getString(R.string.Close), null);
        showDialog(builder.create());
    }

    private static String repeatName(int period) {
        if (period == 86400) {
            return LocaleController.getString(R.string.MessageScheduledRepeatOptionDaily);
        } else if (period == 7 * 86400) {
            return LocaleController.getString(R.string.MessageScheduledRepeatOptionWeekly);
        } else if (period == 14 * 86400) {
            return LocaleController.getString(R.string.MessageScheduledRepeatOptionBiweekly);
        } else if (period == 30 * 86400) {
            return LocaleController.getString(R.string.MessageScheduledRepeatOptionMonthly);
        }
        return LocaleController.formatPluralString("Days", period / 86400);
    }
    // endregion

    // region music, camera, browser

    private SolegramNowPlayingView nowPlayingPreview;

    private void fillMusic(ArrayList<UItem> items) {
        pageHeader(items, 0, new String[]{"🎧", "🎶", "🎵", "🎸", "🎤", "🎹", "🥁"}, R.string.SG_HdrMusic);
        items.add(UItem.asHeader(getString(R.string.SG_PlayerSection)));
        items.add(UItem.asButtonCheck(ID_NEW_PLAYER, getString(R.string.SG_NewPlayer), getString(R.string.SG_NewPlayerInfo)).setChecked(SolegramConfig.newPlayer));
        items.add(tile(UItem.asButton(ID_MUSIC_TAB, R.drawable.files_music, getString(R.string.SG_MusicTab), getString(com.solegram.messenger.SolegramTabs.current().contains(com.solegram.messenger.SolegramTabs.MUSIC) ? R.string.SG_TabInBar : R.string.SG_TabNotInBar)), TILE_PINK));
        items.add(UItem.asShadow(null));
        // the music on the profile: a glass line under the status (Telegram's own music, or what plays on stats.fm)
        items.add(UItem.asHeader(getString(R.string.SG_StatsFmHeader)));
        final String statsFm = com.solegram.messenger.SolegramStatsFm.clean(com.solegram.messenger.SolegramOwnProfile.ofAccount(currentAccount).statsFm);
        items.add(tile(UItem.asButton(ID_STATS_FM, R.drawable.files_music, getString(R.string.SG_StatsFm),
            statsFm != null ? statsFm : getString(R.string.SG_StatsFmNone)), TILE_GREEN));
        if (statsFm != null) {
            items.add(UItem.asButton(ID_STATS_FM_UNLINK, R.drawable.msg_delete, getString(R.string.SG_StatsFmUnlink)).red());
        }
        items.add(UItem.asShadow(getString(R.string.SG_StatsFmInfo)));
    }

    /** Links a stats.fm profile: its name or link is checked with stats.fm, then saved and put on the own card. */
    private void linkStatsFm() {
        askText(getString(R.string.SG_StatsFm), getString(R.string.SG_StatsFmAsk), com.solegram.messenger.SolegramOwnProfile.ofAccount(currentAccount).statsFm,
            getString(R.string.SG_StatsFmHint), value -> {
                final String id = com.solegram.messenger.SolegramStatsFm.clean(value);
                if (id == null) {
                    if (!TextUtils.isEmpty(value)) {
                        BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, getString(R.string.SG_StatsFmNotFound)).show();
                    }
                    return;
                }
                com.solegram.messenger.SolegramStatsFm.check(id, name -> {
                    if (name == null) {
                        BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, getString(R.string.SG_StatsFmNotFound)).show();
                        return;
                    }
                    com.solegram.messenger.SolegramOwnProfile.edit(currentAccount).putString(com.solegram.messenger.SolegramOwnProfile.STATS_FM, id).apply();
                    // on the own card, so everyone with Solegram sees it
                    com.solegram.messenger.SolegramProfileCard.syncProfileStyle(currentAccount);
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "statsFmUser");
                    if (listView != null && listView.adapter != null) {
                        listView.adapter.update(true);
                    }
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.done,
                        LocaleController.formatString(R.string.SG_StatsFmLinked, TextUtils.isEmpty(name) ? id : name)).show();
                });
            });
    }

    /** The music on the own profile for the preview (its cover is loaded, it plays here), else a sample. */
    private SolegramProfileMusic previewMusic;

    private void updateMusicPreview() {
        if (nowPlayingPreview == null) {
            return;
        }
        final long self = getUserConfig().getClientUserId();
        final TLGen_UserFull full = getMessagesController().getUserFull(self);
        if (full == null) {
            getMessagesController().loadFullUser(getUserConfig().getCurrentUser(), getClassGuid(), true);
        }
        if (full != null && full.saved_music != null) {
            if (previewMusic == null) {
                previewMusic = new SolegramProfileMusic(currentAccount, () -> AndroidUtilities.runOnUIThread(this::updateMusicPreview));
                previewMusic.attach();
            }
            previewMusic.setDocument(full.saved_music);
            nowPlayingPreview.setTrack(previewMusic.track(), false);
        } else {
            // no music on the own profile yet: a sample that plays, so the look shows in full
            nowPlayingPreview.setTrack(com.solegram.messenger.SolegramNowPlaying.pinned(getString(R.string.SG_ProfileMusicSampleTitle), Solegram.NAME,
                214_000, true, 63_000, null), false);
        }
    }

    private void fillCamera(ArrayList<UItem> items) {
        pageHeader(items, R.raw.utyan_gallery, null, R.string.SG_HdrCamera);
        items.add(UItem.asHeader(getString(R.string.SG_CameraScreen)));
        items.add(UItem.asCheck(ID_CAMERA_CONTROLS, getString(R.string.SG_CameraControls)).setChecked(SolegramConfig.cameraControls));
        items.add(UItem.asShadow(getString(R.string.SG_CameraControlsInfo2)));

        items.add(UItem.asHeader(getString(R.string.SG_CameraPhotos)));
        items.add(UItem.asCheck(ID_CAMERA_ENHANCE, getString(R.string.SG_CameraEnhance)).setChecked(SolegramConfig.cameraEnhance));
        // the same setting as the HDR button on the camera screen
        items.add(UItem.asShadow(SolegramConfig.cameraControls ? getString(R.string.SG_CameraEnhanceInfo) + "\n\n" + getString(R.string.SG_CameraEnhanceHdr) : getString(R.string.SG_CameraEnhanceInfo)));
        items.add(UItem.asCheck(ID_CAMERA_HD, getString(R.string.SG_CameraHd)).setChecked(SolegramConfig.cameraHd));
        items.add(UItem.asShadow(getString(R.string.SG_CameraHdInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_CameraFps)));
        items.add(UItem.asRadio(ID_CAMERA_FPS_AUTO, getString(R.string.SG_CameraFpsAuto)).setChecked(SolegramConfig.cameraFps == 0));
        items.add(UItem.asRadio(ID_CAMERA_FPS_60, LocaleController.formatString(R.string.SG_CameraFpsValue, 60)).setChecked(SolegramConfig.cameraFps == 60));
        items.add(UItem.asRadio(ID_CAMERA_FPS_30, LocaleController.formatString(R.string.SG_CameraFpsValue, 30)).setChecked(SolegramConfig.cameraFps == 30));
        items.add(UItem.asShadow(getString(R.string.SG_CameraFpsInfo)));
    }

    private String cameraFpsName() {
        return SolegramConfig.cameraFps == 0 ? getString(R.string.SG_CameraFpsAuto) : LocaleController.formatString(R.string.SG_CameraFpsValue, SolegramConfig.cameraFps);
    }

    private void fillBrowser(ArrayList<UItem> items) {
        pageHeader(items, 0, new String[]{"🌍", "🌎", "🌏", "🌐", "🧭"}, R.string.SG_HdrBrowser);
        items.add(UItem.asRippleCheck(ID_ADBLOCK, getString(R.string.SG_AdBlock)).setChecked(SolegramConfig.adBlock));
        items.add(UItem.asShadow(getString(R.string.SG_AdBlockInfo)));
        if (SolegramConfig.adBlock) {
            items.add(UItem.asButtonCheck(ID_ADBLOCK_COSMETIC, getString(R.string.SG_AdBlockCosmetic), getString(R.string.SG_AdBlockCosmeticInfo)).setChecked(SolegramConfig.adBlockCosmetic));
            items.add(UItem.asButtonCheck(ID_ADBLOCK_YOUTUBE, getString(R.string.SG_AdBlockYouTube), getString(R.string.SG_AdBlockYouTubeInfo)).setChecked(SolegramConfig.adBlockYouTube));
            items.add(UItem.asButtonCheck(ID_ADBLOCK_POPUPS, getString(R.string.SG_AdBlockPopups), getString(R.string.SG_AdBlockPopupsInfo)).setChecked(SolegramConfig.adBlockPopups));
            items.add(UItem.asShadow(null));
            final int allowed = com.solegram.messenger.SolegramAdBlock.allowedCount();
            items.add(tile(UItem.asButton(ID_ADBLOCK_TOTAL, R.drawable.msg_block2, getString(R.string.SG_AdBlockTotal),
                LocaleController.formatNumber(com.solegram.messenger.SolegramAdBlock.getTotal(), ' ')), TILE_RED));
            items.add(tile(UItem.asButton(ID_ADBLOCK_ALLOWED, R.drawable.msg_language, getString(R.string.SG_AdBlockAllowed),
                allowed == 0 ? getString(R.string.SG_AdBlockAllowedNone) : String.valueOf(allowed)), TILE_TEAL));
            items.add(UItem.asShadow(null));
        }
        items.add(tile(UItem.asButton(ID_BROWSER_SETTINGS, R.drawable.msg_settings, getString(R.string.SG_AdBlockOpenBrowserSettings)), TILE_GRAY));
        items.add(UItem.asShadow(null));
    }

    private void showAllowedSites() {
        final String[] sites = com.solegram.messenger.SolegramAdBlock.getAllowed();
        if (sites == null || sites.length == 0 || getParentActivity() == null) {
            return;
        }
        final org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.SG_AdBlockAllowed));
        builder.setMessage(TextUtils.join("\n", sites));
        builder.setPositiveButton(getString(R.string.SG_AdBlockClearAllowed), (d, w) -> {
            com.solegram.messenger.SolegramAdBlock.clearAllowed();
            listView.adapter.update(true);
        });
        builder.setNegativeButton(getString(R.string.Close), null);
        showDialog(builder.create());
    }


    private void fillScam(ArrayList<UItem> items) {
        pageHeader(items, R.raw.utyan_private, null, R.string.SG_HdrScam);
        items.add(UItem.asRippleCheck(ID_SCAM_LINKS, getString(R.string.SG_ScamLinks)).setChecked(SolegramConfig.scamLinks));
        items.add(UItem.asShadow(getString(R.string.SG_ScamLinksInfo)));
        items.add(UItem.asRippleCheck(ID_SCAM_ACCOUNTS, getString(R.string.SG_ScamAccounts)).setChecked(SolegramConfig.scamAccounts));
        items.add(UItem.asShadow(getString(R.string.SG_ScamAccountsInfo)));
        // only where Gemini Nano is on the phone: nothing else ever looks automatically
        if (com.solegram.messenger.SolegramGeminiNano.isAvailable()) {
            items.add(UItem.asButtonCheck(ID_SCAM_NANO, getString(R.string.SG_ScamNano), getString(R.string.SG_ScamNanoInfo)).setChecked(SolegramConfig.scamNano));
            items.add(UItem.asShadow(null));
        }

        final int sensitivity = SolegramConfig.scamSensitivity;
        items.add(UItem.asHeader(getString(R.string.SG_ScamSensitivity)));
        items.add(UItem.asRadio2(ID_SCAM_SOFT, getString(R.string.SG_ScamSoft), getString(R.string.SG_ScamSoftInfo))
            .setChecked(sensitivity == com.solegram.messenger.SolegramScamRules.SENSITIVITY_SOFT));
        items.add(UItem.asRadio2(ID_SCAM_NORMAL, getString(R.string.SG_ScamNormal), getString(R.string.SG_ScamNormalInfo))
            .setChecked(sensitivity == com.solegram.messenger.SolegramScamRules.SENSITIVITY_NORMAL));
        items.add(UItem.asRadio2(ID_SCAM_STRICT, getString(R.string.SG_ScamStrict), getString(R.string.SG_ScamStrictInfo))
            .setChecked(sensitivity == com.solegram.messenger.SolegramScamRules.SENSITIVITY_STRICT));
        items.add(UItem.asShadow(null));

        final int trusted = com.solegram.messenger.SolegramScamGuard.getTrustedSites().length;
        items.add(tile(UItem.asButton(ID_SCAM_TRUSTED, R.drawable.msg_language, getString(R.string.SG_ScamTrusted),
            trusted == 0 ? getString(R.string.SG_ScamTrustedNone) : String.valueOf(trusted)), TILE_TEAL));
        items.add(tile(UItem.asButton(ID_SCAM_TRUSTED_ADD, R.drawable.msg_add, getString(R.string.SG_ScamTrustedAdd)), TILE_BLUE));
        items.add(UItem.asShadow(getString(R.string.SG_ScamPrivacyInfo)));
    }

    /** The trusted sites: a tap on one offers to remove it. */
    private void showTrustedSites() {
        if (getParentActivity() == null) {
            return;
        }
        final String[] sites = com.solegram.messenger.SolegramScamGuard.getTrustedSites();
        final org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.SG_ScamTrusted));
        if (sites.length == 0) {
            builder.setMessage(getString(R.string.SG_ScamTrustedEmptyHint));
            builder.setPositiveButton(getString(R.string.OK), null);
            showDialog(builder.create());
            return;
        }
        builder.setItems(sites, (d, which) -> {
            final String site = sites[which];
            confirm(getString(R.string.SG_ScamTrusted), LocaleController.formatString(R.string.SG_ScamTrustedRemove, site), getString(R.string.Delete), () -> {
                com.solegram.messenger.SolegramScamGuard.untrustSite(site);
                listView.adapter.update(true);
            });
        });
        builder.setPositiveButton(getString(R.string.SG_ScamTrustedClear), (d, w) -> {
            com.solegram.messenger.SolegramScamGuard.clearTrustedSites();
            listView.adapter.update(true);
        });
        builder.setNegativeButton(getString(R.string.Close), null);
        showDialog(builder.create());
    }

    public static String transferBoostName(int value) {
        return getString(value >= 2 ? R.string.SG_TransferBoostMax : value == 1 ? R.string.SG_TransferBoostFast : R.string.SG_TransferBoostOff);
    }

    private void showTransferBoostSelector() {
        final String[] names = {transferBoostName(0), transferBoostName(1), transferBoostName(2)};
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_TransferBoost), SolegramConfig.transferBoost, (d, which) -> {
            SolegramConfig.putInt("transferBoost", which);
            listView.adapter.update(true);
        }));
    }

    private void fillProxy(ArrayList<UItem> items) {
        pageHeader(items, R.raw.utyan_passcode, null, R.string.SG_HdrProxy);
        final int phase = SolegramProxy.getPhase();
        final CharSequence status;
        if (phase == SolegramProxy.PHASE_DOWNLOADING) {
            status = getString(R.string.SG_ProxyLoading);
        } else if (phase == SolegramProxy.PHASE_CHECKING) {
            status = LocaleController.formatString(R.string.SG_ProxyChecking, SolegramProxy.getProgress(), SolegramProxy.getProgressTotal());
        } else if (phase == SolegramProxy.PHASE_TRYING) {
            status = LocaleController.formatString(R.string.SG_ProxyTrying, SolegramProxy.getProgress(), SolegramProxy.getProgressTotal());
        } else if (SolegramProxy.getLastHost() != null) {
            final long ping = SolegramProxy.getLastPing();
            status = ping > 0
                ? LocaleController.formatString(R.string.SG_ProxyLast, SolegramProxy.getLastHost(), (int) ping, SolegramProxy.getLastWorking())
                : LocaleController.formatString(R.string.SG_ProxyLastNoPing, SolegramProxy.getLastHost());
        } else {
            status = getString(R.string.SG_ProxyFindSub);
        }
        // while searching the value says how to stop it
        final UItem find = phase == SolegramProxy.PHASE_IDLE
            ? UItem.asButton(ID_PROXY_FIND, R.drawable.msg_search, getString(R.string.SG_ProxyFind))
            : UItem.asButton(ID_PROXY_FIND, R.drawable.msg_search, getString(R.string.SG_ProxyFind), getString(R.string.Cancel));
        items.add(tile(find, TILE_GREEN).setSolegramSubtitle(status));
        final String host = SolegramProxy.getCurrentHost();
        items.add(UItem.asButtonCheck(ID_PROXY_USE, getString(R.string.SG_ProxyUse),
            host != null ? LocaleController.formatString(R.string.SG_ProxyVia, host) : getString(R.string.SG_ProxyDirect)).setChecked(host != null));
        items.add(UItem.asShadow(null));

        items.add(UItem.asButtonCheck(ID_PROXY_AUTO, getString(R.string.SG_ProxyAuto), getString(R.string.SG_ProxyAutoSub)).setChecked(SolegramConfig.proxyAuto));
        items.add(UItem.asShadow(getString(R.string.SG_ProxyAutoInfo)));

        items.add(tile(UItem.asButton(ID_PROXY_LIST, R.drawable.msg2_data, getString(R.string.SG_ProxyAll),
            String.valueOf(org.telegram.messenger.SharedConfig.proxyList.size())), TILE_BLUE));
        final int added = SolegramProxy.getAddedCount();
        if (added > 0) {
            items.add(UItem.asButton(ID_PROXY_CLEAR, R.drawable.msg_delete, getString(R.string.SG_ProxyClear), String.valueOf(added)).red());
        }
        items.add(UItem.asShadow(getString(R.string.SG_ProxyInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_TransferSpeed)));
        items.add(tile(UItem.asButton(ID_TRANSFER_BOOST, R.drawable.msg_download, getString(R.string.SG_TransferBoost), transferBoostName(SolegramConfig.transferBoost)), TILE_GREEN));
        items.add(UItem.asShadow(getString(R.string.SG_TransferBoostInfo)));
    }

    private void showProxyResult(SolegramProxy.Result r) {
        if (getParentActivity() == null) {
            return;
        }
        switch (r.code) {
            case SolegramProxy.RESULT_OK: {
                final String text = r.ping > 0
                    ? LocaleController.formatString(R.string.SG_ProxyFound, r.host, (int) r.ping, r.working)
                    : LocaleController.formatString(R.string.SG_ProxyFoundNoPing, r.host);
                if (r.fromCache) {
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.done, text, getString(R.string.SG_ProxyFromCache)).show();
                } else {
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.done, text).show();
                }
                break;
            }
            case SolegramProxy.RESULT_NO_LIST:
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, getString(R.string.SG_ProxyNoList), 5).show();
                break;
            case SolegramProxy.RESULT_NONE_WORKING:
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, LocaleController.formatString(R.string.SG_ProxyNoneWorking, r.checked), 5).show();
                break;
            case SolegramProxy.RESULT_CANCELLED:
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.info, getString(R.string.SG_ProxyStopped)).show();
                break;
        }
    }

    private void setCameraFps(int fps) {
        SolegramConfig.putInt("cameraFps", fps);
        listView.adapter.update(true);
    }

    /** The card's look changed: the preview and every open profile draw it anew. */
    private void musicLookChanged() {
        listView.adapter.update(true);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramNowPlayingChanged);
    }

    // endregion

    private static String aiHost() {
        try {
            final String host = android.net.Uri.parse(SolegramConfig.aiBaseUrl.trim()).getHost();
            return TextUtils.isEmpty(host) ? SolegramConfig.aiBaseUrl : host;
        } catch (Exception e) {
            return SolegramConfig.aiBaseUrl;
        }
    }

    // the picker lists the modes in this order; the values stay those saved by older versions
    private static final int[] AI_PROVIDER_ORDER = {
        com.solegram.messenger.SolegramSummarizer.PROVIDER_AUTO,
        com.solegram.messenger.SolegramSummarizer.PROVIDER_NANO,
        com.solegram.messenger.SolegramSummarizer.PROVIDER_FREE,
        com.solegram.messenger.SolegramSummarizer.PROVIDER_OWN,
    };

    private String aiProviderName(int provider) {
        switch (provider) {
            case com.solegram.messenger.SolegramSummarizer.PROVIDER_AUTO:
                return getString(R.string.SG_AiProviderAuto);
            case com.solegram.messenger.SolegramSummarizer.PROVIDER_NANO:
                return getString(R.string.SG_AiProviderNano);
            case com.solegram.messenger.SolegramSummarizer.PROVIDER_OWN:
                return getString(R.string.SG_AiProviderOwn);
            default:
                return getString(R.string.SG_AiProviderFree);
        }
    }

    private static int aiPrivacyText(int provider) {
        switch (provider) {
            case com.solegram.messenger.SolegramSummarizer.PROVIDER_AUTO:
                return R.string.SG_AiPrivacyAuto;
            case com.solegram.messenger.SolegramSummarizer.PROVIDER_NANO:
                return R.string.SG_AiPrivacyNano;
            case com.solegram.messenger.SolegramSummarizer.PROVIDER_OWN:
                return R.string.SG_AiPrivacyOwn;
            default:
                return R.string.SG_AiPrivacyFree;
        }
    }

    /** "Ready", "Downloading 42%", "Download"... for the Gemini Nano row. */
    private String nanoStatusText() {
        switch (com.solegram.messenger.SolegramGeminiNano.status()) {
            case com.solegram.messenger.SolegramGeminiNano.STATUS_AVAILABLE: {
                final String model = com.solegram.messenger.SolegramGeminiNano.modelName();
                return TextUtils.isEmpty(model) ? getString(R.string.SG_NanoReady) : getString(R.string.SG_NanoReady) + " · " + model;
            }
            case com.solegram.messenger.SolegramGeminiNano.STATUS_DOWNLOADING: {
                final int percent = com.solegram.messenger.SolegramGeminiNano.downloadPercent();
                return percent < 0 ? getString(R.string.SG_NanoDownloadingNow) : LocaleController.formatString(R.string.SG_NanoDownloading, percent);
            }
            case com.solegram.messenger.SolegramGeminiNano.STATUS_DOWNLOADABLE:
                return getString(com.solegram.messenger.SolegramGeminiNano.lastDownloadFailed() ? R.string.SG_NanoDownloadRetry : R.string.SG_NanoDownload);
            case com.solegram.messenger.SolegramGeminiNano.STATUS_CHECKING:
                return getString(R.string.SG_NanoChecking);
            default:
                return getString(R.string.SG_NanoUnsupportedShort);
        }
    }

    private void onNanoClick() {
        if (getParentActivity() == null) {
            return;
        }
        final int status = com.solegram.messenger.SolegramGeminiNano.status();
        if (status == com.solegram.messenger.SolegramGeminiNano.STATUS_DOWNLOADABLE) {
            if (com.solegram.messenger.SolegramGeminiNano.onUnmeteredNetwork()) {
                startNanoDownload();
                return;
            }
            // mobile data: the model is a few gigabytes, so ask first
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.SG_NanoDownloadTitle))
                .setMessage(getString(R.string.SG_NanoDownloadMetered))
                .setPositiveButton(getString(R.string.SG_NanoDownloadAction), (d, w) -> startNanoDownload())
                .setNegativeButton(getString(R.string.Cancel), null)
                .create());
        } else if (status == com.solegram.messenger.SolegramGeminiNano.STATUS_UNSUPPORTED) {
            // Android may have received its AI configuration since the last look
            com.solegram.messenger.SolegramGeminiNano.refresh(true);
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.SG_NanoTitle))
                .setMessage(getString(R.string.SG_NanoUnsupportedInfo))
                .setPositiveButton(getString(R.string.OK), null)
                .create());
        } else {
            com.solegram.messenger.SolegramGeminiNano.refresh(true);
        }
    }

    private void startNanoDownload() {
        if (com.solegram.messenger.SolegramGeminiNano.download()) {
            BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.ic_download, getString(R.string.SG_NanoDownloadStarted)).show();
        }
        listView.adapter.update(true);
    }

    private void showAiProviderPicker() {
        if (getParentActivity() == null) {
            return;
        }
        final boolean nanoSupported = com.solegram.messenger.SolegramGeminiNano.isSupported();
        final String[] names = new String[AI_PROVIDER_ORDER.length];
        int selected = 0;
        for (int i = 0; i < AI_PROVIDER_ORDER.length; i++) {
            final int provider = AI_PROVIDER_ORDER[i];
            switch (provider) {
                case com.solegram.messenger.SolegramSummarizer.PROVIDER_AUTO:
                    names[i] = getString(R.string.SG_AiProviderAutoLong);
                    break;
                case com.solegram.messenger.SolegramSummarizer.PROVIDER_NANO:
                    names[i] = getString(R.string.SG_AiProviderNanoLong)
                        + (nanoSupported ? "" : " (" + getString(R.string.SG_NanoUnsupportedShort).toLowerCase(java.util.Locale.getDefault()) + ")");
                    break;
                case com.solegram.messenger.SolegramSummarizer.PROVIDER_OWN:
                    names[i] = getString(R.string.SG_AiProviderOwnLong);
                    break;
                default:
                    names[i] = getString(R.string.SG_AiProviderFreeLong);
                    break;
            }
            if (provider == SolegramConfig.aiProvider) {
                selected = i;
            }
        }
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_AiProvider), selected, (d, which) -> {
            final int provider = AI_PROVIDER_ORDER[which];
            if (provider == com.solegram.messenger.SolegramSummarizer.PROVIDER_NANO && !com.solegram.messenger.SolegramGeminiNano.isSupported()) {
                // nothing would ever be summarized: say why instead of switching
                com.solegram.messenger.SolegramGeminiNano.refresh(true);
                showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(getString(R.string.SG_NanoTitle))
                    .setMessage(getString(R.string.SG_NanoUnsupportedInfo))
                    .setPositiveButton(getString(R.string.OK), null)
                    .create());
                return;
            }
            SolegramConfig.putInt("aiMode", provider);
            if (com.solegram.messenger.SolegramSummarizer.usesNano()) {
                // picking Nano is the consent to fetch it; on mobile data the row offers the download instead
                com.solegram.messenger.SolegramGeminiNano.downloadIfUnmetered();
            }
            listView.adapter.update(true);
            if (provider == com.solegram.messenger.SolegramSummarizer.PROVIDER_OWN && TextUtils.isEmpty(SolegramConfig.aiBaseUrl)) {
                askAiUrl();
            }
        }));
    }

    private void askAiUrl() {
        askText(getString(R.string.SG_AiUrl), getString(R.string.SG_AiUrlInfo), SolegramConfig.aiBaseUrl, "https://", text -> {
            String url = text.trim();
            if (!url.isEmpty() && !url.startsWith("https://") && !url.startsWith("http://")) {
                url = "https://" + url;
            }
            if (url.startsWith("http://") && !com.solegram.messenger.SolegramSummarizer.isLocalHttp(url)) {
                // the key would go in the clear: only a server on this phone / the home network may use plain http
                url = "https://" + url.substring(7);
            }
            SolegramConfig.prefs().edit().putString("aiBaseUrl", url).apply();
            SolegramConfig.reload();
            listView.adapter.update(true);
        });
    }

    private void showAiLanguagePicker() {
        if (getParentActivity() == null) {
            return;
        }
        final String[] names = {getString(R.string.SG_AiLanguageMessage), getString(R.string.SG_AiLanguageTarget) + " (" + translateTargetName() + ")"};
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_AiLanguage), SolegramConfig.aiSummaryLanguage, (d, which) -> {
            SolegramConfig.putInt("aiSummaryLanguage", which);
            listView.adapter.update(true);
        }));
    }

    private static String translateTargetName() {
        final String code = org.telegram.ui.Components.TranslateAlert2.getToLanguage();
        final String name = org.telegram.ui.Components.TranslateAlert2.languageName(code);
        return name == null ? code : org.telegram.ui.Components.TranslateAlert2.capitalFirst(name);
    }

    private void showTranslateTargetPicker() {
        if (getParentActivity() == null) {
            return;
        }
        final ArrayList<org.telegram.messenger.TranslateController.Language> languages = org.telegram.messenger.TranslateController.getLanguages();
        final String current = org.telegram.ui.Components.TranslateAlert2.getToLanguage();
        final CharSequence[] names = new CharSequence[languages.size()];
        for (int i = 0; i < languages.size(); i++) {
            final org.telegram.messenger.TranslateController.Language l = languages.get(i);
            final boolean selected = l.code.equals(current) || "nb".equals(l.code) && "no".equals(current);
            names[i] = (selected ? "✓  " : "") + l.displayName + (l.ownDisplayName != null && !l.ownDisplayName.equals(l.displayName) ? " · " + l.ownDisplayName : "");
        }
        final org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.SG_TranslateTo));
        builder.setItems(names, (d, which) -> {
            org.telegram.ui.Components.TranslateAlert2.setToLanguage(languages.get(which).code);
            listView.adapter.update(true);
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void fillGhost(ArrayList<UItem> items) {
        items.add(UItem.asRippleCheck(ID_GHOST_MASTER, getString(R.string.SG_GhostMode)).setChecked(SolegramConfig.isGhostModeActive()));
        items.add(UItem.asShadow(getString(R.string.SG_GhostModeInfo)));
        items.add(UItem.asHeader(getString(R.string.SG_GhostOptions)));
        items.add(UItem.asCheck(ID_GHOST_TYPING, getString(R.string.SG_GhostTyping)).setChecked(SolegramConfig.ghostNoTyping));
        items.add(UItem.asCheck(ID_GHOST_READ, getString(R.string.SG_GhostRead)).setChecked(SolegramConfig.ghostNoRead));
        if (SolegramConfig.ghostNoRead) {
            items.add(UItem.asButtonCheck(ID_GHOST_READ_INTERACT, getString(R.string.SG_GhostReadOnInteract), getString(R.string.SG_GhostReadOnInteractInfo)).setChecked(SolegramConfig.ghostReadOnInteract));
        }
        items.add(UItem.asCheck(ID_GHOST_OFFLINE, getString(R.string.SG_GhostOffline)).setChecked(SolegramConfig.ghostOffline));
        items.add(UItem.asCheck(ID_GHOST_STORIES, getString(R.string.SG_GhostStories)).setChecked(SolegramConfig.ghostNoStoryRead));
        items.add(UItem.asCheck(ID_GHOST_MENU, getString(R.string.SG_GhostInMenu)).setChecked(SolegramConfig.ghostInDrawer));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_History)));
        items.add(UItem.asButtonCheck(ID_SAVE_DELETED, getString(R.string.SG_SaveDeleted), getString(R.string.SG_SaveDeletedInfo)).setChecked(SolegramConfig.saveDeletedMessages));
        items.add(UItem.asButtonCheck(ID_SAVE_EDITS, getString(R.string.SG_SaveEdits), getString(R.string.SG_SaveEditsInfo)).setChecked(SolegramConfig.saveEditsHistory));
        items.add(UItem.asButton(ID_CLEAR_VAULT, R.drawable.msg_clear, getString(R.string.SG_ClearVault), String.valueOf(MessageVault.deletedCount())).red());
        items.add(UItem.asShadow(getString(R.string.SG_HistoryInfo)));

        // local hiding of the own data (SolegramOwnHide): dots on this phone only, all off by default
        items.add(UItem.asHeader(getString(R.string.SG_CaptureHeader)));
        items.add(UItem.asCheck(ID_HIDE_PHONE, getString(R.string.SG_CapturePhone)).setChecked(SolegramConfig.hidePhoneNumber));
        items.add(UItem.asCheck(ID_CAPTURE_USERNAME, getString(R.string.SG_CaptureUsername)).setChecked(SolegramConfig.captureHideUsername));
        items.add(UItem.asCheck(ID_CAPTURE_BIO, getString(R.string.SG_CaptureBio)).setChecked(SolegramConfig.captureHideBio));
        items.add(UItem.asCheck(ID_CAPTURE_BIRTHDAY, getString(R.string.SG_CaptureBirthday)).setChecked(SolegramConfig.captureHideBirthday));
        items.add(UItem.asShadow(getString(R.string.SG_CaptureInfo)));

        // no traces in what is sent: tracking tags of links, the place and phone in photos and videos
        items.add(UItem.asHeader(getString(R.string.SG_PrivacyTraces)));
        items.add(UItem.asButtonCheck(ID_CLEAN_LINKS, getString(R.string.SG_SecCleanLinks), getString(R.string.SG_SecCleanLinksInfo))
            .setChecked(SolegramConfig.cleanLinks));
        items.add(UItem.asButtonCheck(ID_STRIP_METADATA, getString(R.string.SG_SecStripMeta), getString(R.string.SG_SecStripMetaInfo))
            .setChecked(SolegramConfig.stripFileMetadata));
        items.add(UItem.asShadow(null));
    }

    private void fillGeneral(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.SG_Notifications)));
        items.add(UItem.asButtonCheck(ID_BACKGROUND, getString(R.string.SG_BackgroundConnection), getString(R.string.SG_BackgroundConnectionInfo)).setChecked(SolegramConfig.backgroundConnection));
        items.add(tile(UItem.asButton(ID_BATTERY, R.drawable.msg2_battery, getString(R.string.SG_BatteryOptimization), isIgnoringBatteryOptimizations() ? getString(R.string.SG_Off) : getString(R.string.SG_On)), TILE_GREEN));
        items.add(UItem.asShadow(getString(R.string.SG_NotificationsInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_SoundAndVibration)));
        items.add(UItem.asCheck(ID_PROXIMITY, getString(R.string.SG_DisableProximity)).setChecked(SolegramConfig.disableProximitySensor));

        items.add(UItem.asShadow(null));

    }

    // region bubbles

    private org.telegram.ui.Cells.ThemePreviewMessagesCell bubblePreview;
    private Runnable bubbleColorsApply;

    // region The chat header page: the new look (back · name · avatar) or Telegram's own, and where everything goes
    private void fillChatHeader(ArrayList<UItem> items) {
        if (headerPreview == null && getContext() != null) {
            headerPreview = new SolegramChatHeaderPreview(getContext());
            headerPreview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        if (headerPreview != null) {
            items.add(UItem.asCustom(headerPreview));
        }
        items.add(UItem.asShadow(null));
        final boolean isNew = SolegramConfig.chatHeaderAvatar;
        items.add(UItem.asHeader(getString(R.string.SG_ChatHeaderStyle)));
        items.add(UItem.asRadio2(ID_HEADER_NEW, getString(R.string.SG_ChatHeaderNew), getString(R.string.SG_ChatHeaderNewInfo)).setChecked(isNew));
        items.add(UItem.asRadio2(ID_HEADER_CLASSIC, getString(R.string.SG_ChatHeaderClassic), getString(R.string.SG_ChatHeaderClassicInfo)).setChecked(!isNew));
        items.add(UItem.asShadow(getString(isNew ? R.string.SG_ChatHeaderNewHint : R.string.SG_ChatHeaderClassicHint)));
        if (isNew) {
            // the name pill: full width or where it stands, and where its text sits
            items.add(UItem.asHeader(getString(R.string.SG_ChatHeaderLook)));
            items.add(UItem.asButtonCheck(ID_HEADER_WIDE, getString(R.string.SG_ChatHeaderWide), getString(R.string.SG_ChatHeaderWideInfo)).setChecked(SolegramConfig.chatHeaderWide));
            items.add(UItem.asButtonCheck(ID_HEADER_TEXT_START, getString(R.string.SG_ChatHeaderTextStart), getString(R.string.SG_ChatHeaderTextStartInfo)).setChecked(SolegramConfig.chatHeaderTextStart));
            items.add(UItem.asShadow(null));
            items.add(UItem.asHeader(getString(R.string.SG_ChatHeaderSides)));
            items.add(UItem.asButtonCheck(ID_HEADER_SWAP, getString(R.string.SG_ChatHeaderSwap), getString(R.string.SG_ChatHeaderSwapInfo)).setChecked(SolegramConfig.chatHeaderSwap));
            items.add(UItem.asShadow(null));
            if (!SolegramConfig.chatHeaderWide) {
                final int pos = SolegramConfig.chatHeaderPillPos;
                items.add(UItem.asHeader(getString(R.string.SG_ChatHeaderPillPos)));
                items.add(UItem.asRadio(ID_HEADER_POS_CENTER, getString(R.string.SG_ChatHeaderPosCenter)).setChecked(pos == 0));
                items.add(UItem.asRadio(ID_HEADER_POS_LEFT, getString(SolegramConfig.chatHeaderSwap ? R.string.SG_ChatHeaderPosBackRight : R.string.SG_ChatHeaderPosLeft)).setChecked(pos == 1));
                items.add(UItem.asRadio(ID_HEADER_POS_RIGHT, getString(SolegramConfig.chatHeaderSwap ? R.string.SG_ChatHeaderPosAvatarLeft : R.string.SG_ChatHeaderPosRight)).setChecked(pos == 2));
                items.add(UItem.asShadow(null));
            }
            items.add(UItem.asHeader(getString(SolegramConfig.chatHeaderSwap ? R.string.SG_ChatHeaderAvatarPill : R.string.SG_ChatHeaderRight)));
            items.add(UItem.asButtonCheck(ID_HEADER_CALL, getString(R.string.SG_ChatHeaderCall), getString(R.string.SG_ChatHeaderCallInfo)).setChecked(SolegramConfig.chatHeaderCall));
            items.add(UItem.asShadow(getString(R.string.SG_ChatHeaderLiveInfo)));
        }
        items.add(UItem.asButton(ID_HEADER_RESET, R.drawable.msg_reset, getString(R.string.SG_ChatHeaderReset)).red());
        items.add(UItem.asShadow(null));
    }

    /** A header setting changed: saved, the list and the preview re-drawn, open chats told. */
    private void headerChanged(Runnable change) {
        change.run();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
        if (headerPreview != null) {
            headerPreview.refresh(); // the pills glide to their new places
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "chatHeader");
    }
    // endregion

    private void fillBubbles(ArrayList<UItem> items) {
        if (bubblePreview == null && getContext() != null) {
            bubblePreview = new org.telegram.ui.Cells.ThemePreviewMessagesCell(getContext(), getParentLayout(), 0);
            bubblePreview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        if (bubblePreview != null) {
            items.add(UItem.asCustom(bubblePreview));
        }
        items.add(UItem.asShadow(null));

        // shape
        items.add(UItem.asHeader(getString(R.string.SG_BubbleRadius)));
        items.add(UItem.asIntSlideView(1, 0, org.telegram.messenger.SharedConfig.bubbleRadius, 17,
            v -> v == 0 ? getString(R.string.SG_AvatarSquare) : String.valueOf(v),
            v -> {
                applyBubbleRadius(v);
                bubbleShapeChanged();
            }));
        items.add(UItem.asHeader(getString(R.string.SG_BubbleNearRadius)));
        items.add(UItem.asIntSlideView(1, -1, SolegramConfig.bubbleNearRadius, 17,
            v -> v < 0 ? getString(R.string.SG_BubbleAuto) : v == 0 ? getString(R.string.SG_AvatarSquare) : String.valueOf(v),
            v -> bubbleIntQuiet("bubbleNearRadius", v)));
        items.add(UItem.asShadow(getString(R.string.SG_BubbleNearRadiusInfo)));

        final int tail = SolegramConfig.bubbleTail;
        items.add(UItem.asHeader(getString(R.string.SG_BubbleTail)));
        items.add(UItem.asRadio(ID_BUBBLE_TAIL_CLASSIC, getString(R.string.SG_BubbleTailClassic)).setChecked(tail == 0));
        items.add(UItem.asRadio(ID_BUBBLE_TAIL_SMALL, getString(R.string.SG_BubbleTailSmall)).setChecked(tail == 1));
        items.add(UItem.asRadio(ID_BUBBLE_TAIL_NONE, getString(R.string.SG_BubbleTailNone)).setChecked(tail == 2));
        items.add(UItem.asShadow(null));

        // colours
        final int outMode = SolegramConfig.bubbleOutMode;
        items.add(UItem.asHeader(getString(R.string.SG_BubbleOut)));
        items.add(UItem.asRadio(ID_BUBBLE_OUT_THEME, getString(R.string.SG_BubbleFromTheme)).setChecked(outMode == 0));
        items.add(UItem.asRadio(ID_BUBBLE_OUT_COLOR, getString(R.string.SG_BubbleOwnColor)).setChecked(outMode == 1));
        items.add(UItem.asRadio(ID_BUBBLE_OUT_GRADIENT, getString(R.string.SG_BubbleGradient)).setChecked(outMode == 2));
        if (outMode != 0) {
            items.add(UItem.asButton(ID_BUBBLE_OUT_PICK, bubbleSwatch(SolegramConfig.bubbleOutColor, outMode == 2 ? SolegramConfig.bubbleOutColor2 : 0),
                getString(outMode == 2 ? R.string.SG_BubblePickColors : R.string.SG_BubblePickColor)));
        }
        items.add(UItem.asShadow(null));

        final int inMode = SolegramConfig.bubbleInMode;
        items.add(UItem.asHeader(getString(R.string.SG_BubbleIn)));
        items.add(UItem.asRadio(ID_BUBBLE_IN_THEME, getString(R.string.SG_BubbleFromTheme)).setChecked(inMode == 0));
        items.add(UItem.asRadio(ID_BUBBLE_IN_COLOR, getString(R.string.SG_BubbleOwnColor)).setChecked(inMode == 1));
        if (inMode != 0) {
            items.add(UItem.asButton(ID_BUBBLE_IN_PICK, bubbleSwatch(SolegramConfig.bubbleInColor, 0), getString(R.string.SG_BubblePickColor)));
        }
        items.add(UItem.asShadow(getString(R.string.SG_BubbleColorsInfo)));

        // look
        items.add(UItem.asHeader(getString(R.string.SG_BubbleOpacity)));
        items.add(UItem.asIntSlideView(1, 30, SolegramConfig.bubbleOpacity, 100,
            v -> v + "%",
            v -> bubbleIntQuiet("bubbleOpacity", v)));
        items.add(UItem.asHeader(getString(R.string.SG_BubbleOutline)));
        items.add(UItem.asIntSlideView(1, 0, SolegramConfig.bubbleOutline, 30,
            v -> v == 0 ? getString(R.string.SG_Off) : String.format(java.util.Locale.US, "%.1f", v / 10f),
            v -> bubbleIntQuiet("bubbleOutline", v)));
        items.add(UItem.asCheck(ID_BUBBLE_SHADOW, getString(R.string.SG_BubbleShadow)).setChecked(SolegramConfig.bubbleShadow));
        items.add(UItem.asShadow(getString(R.string.SG_BubbleLookInfo)));

        items.add(UItem.asButton(ID_BUBBLE_RESET, R.drawable.msg_reset, getString(R.string.SG_BubblesReset)).red());
        items.add(UItem.asShadow(null));
    }

    /** A round swatch of one colour, or of two (a diagonal gradient). */
    private android.graphics.drawable.Drawable bubbleSwatch(int c1, int c2) {
        final android.graphics.drawable.GradientDrawable d = c2 != 0
            ? new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{c1 | 0xFF000000, c2 | 0xFF000000})
            : new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        if (c2 == 0) {
            d.setColor(c1 | 0xFF000000);
        }
        d.setStroke(AndroidUtilities.dp(1), 0x33808080);
        d.setSize(AndroidUtilities.dp(24), AndroidUtilities.dp(24));
        return d;
    }

    /** A radio choice: saved, the list re-built (rows come and go), shape or colours re-applied. */
    private void bubbleInt(String key, int value, boolean shape) {
        SolegramConfig.putInt(key, value);
        if (shape) {
            bubbleShapeChanged();
        } else {
            bubbleColorsChanged();
        }
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    /** A slider step: saved without re-building the list. */
    private void bubbleIntQuiet(String key, int value) {
        SolegramConfig.prefs().edit().putInt(key, value).apply();
        switch (key) {
            case "bubbleNearRadius": SolegramConfig.bubbleNearRadius = value; break;
            case "bubbleOpacity": SolegramConfig.bubbleOpacity = value; break;
            case "bubbleOutline": SolegramConfig.bubbleOutline = value; break;
        }
        com.solegram.messenger.SolegramBubbles.changed();
        bubbleShapeChanged();
    }

    private static final Runnable sgRedrawLater = SolegramSettingsActivity::redrawEverything;

    private void bubbleShapeChanged() {
        // the preview follows every step at once; the rest of the app once the slider rests (not ~60 times a second)
        AndroidUtilities.cancelRunOnUIThread(sgRedrawLater);
        AndroidUtilities.runOnUIThread(sgRedrawLater, 150);
        if (bubblePreview != null) {
            for (org.telegram.ui.Cells.ChatMessageCell cell : bubblePreview.getCells()) {
                if (cell == null || cell.getMessageObject() == null) {
                    continue;
                }
                cell.getMessageObject().resetLayout();
                cell.forceResetMessageObject();
                cell.requestLayout();
                cell.invalidate();
            }
            bubblePreview.invalidate();
        }
    }

    /** The colours go into the theme's colour table (at most every 60 ms while a picker is dragged). */
    private void bubbleColorsChanged() {
        if (bubbleColorsApply != null) {
            return;
        }
        bubbleColorsApply = () -> {
            bubbleColorsApply = null;
            Theme.refreshThemeColors(false, true);
            if (bubblePreview != null) {
                bubblePreview.invalidate();
                for (org.telegram.ui.Cells.ChatMessageCell cell : bubblePreview.getCells()) {
                    if (cell != null) {
                        cell.invalidate();
                    }
                }
            }
        };
        AndroidUtilities.runOnUIThread(bubbleColorsApply, 60);
    }

    private void pickBubbleColors(boolean out) {
        if (getContext() == null) {
            return;
        }
        final org.telegram.ui.ActionBar.BottomSheet sheet;
        if (out && SolegramConfig.bubbleOutMode == 2) {
            sheet = new SolegramGradientPickerSheet(getContext(), getResourceProvider(), SolegramConfig.bubbleOutColor, SolegramConfig.bubbleOutColor2, (top, bottom) -> {
                SolegramConfig.bubbleOutColor = top | 0xFF000000;
                SolegramConfig.bubbleOutColor2 = bottom | 0xFF000000;
                SolegramConfig.prefs().edit().putInt("bubbleOutColor", SolegramConfig.bubbleOutColor).putInt("bubbleOutColor2", SolegramConfig.bubbleOutColor2).apply();
                bubbleColorsChanged();
            }).labels(getString(R.string.SG_BubbleOut), getString(R.string.SG_BubbleGradientFirst), getString(R.string.SG_BubbleGradientSecond));
        } else {
            final int start = out ? SolegramConfig.bubbleOutColor : SolegramConfig.bubbleInColor;
            sheet = SolegramGradientPickerSheet.single(getContext(), getResourceProvider(), start, getString(out ? R.string.SG_BubbleOut : R.string.SG_BubbleIn), c -> {
                final int color = c | 0xFF000000;
                if (out) {
                    SolegramConfig.bubbleOutColor = color;
                    SolegramConfig.prefs().edit().putInt("bubbleOutColor", color).apply();
                } else {
                    SolegramConfig.bubbleInColor = color;
                    SolegramConfig.prefs().edit().putInt("bubbleInColor", color).apply();
                }
                bubbleColorsChanged();
            });
        }
        sheet.setOnDismissListener(d -> {
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
        });
        sheet.show();
    }

    // endregion

    private void fillHaptics(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.SG_Haptics)));
        items.add(UItem.asButtonCheck(ID_HAPTIC_ON, getString(R.string.SG_HapticOn), getString(R.string.SG_HapticOnInfo))
            .setChecked(!SolegramConfig.disableVibration));
        items.add(UItem.asShadow(null));
        if (SolegramConfig.disableVibration) {
            return;
        }
        items.add(UItem.asHeader(getString(R.string.SG_HapticStyle)));
        items.add(UItem.asRadio2(ID_HAPTIC_CRISP, getString(R.string.SG_HapticCrisp), getString(R.string.SG_HapticCrispInfo))
            .setChecked(SolegramConfig.hapticStyle == com.solegram.messenger.SolegramHaptics.STYLE_CRISP));
        items.add(UItem.asRadio2(ID_HAPTIC_SOFT, getString(R.string.SG_HapticSoft), getString(R.string.SG_HapticSoftInfo))
            .setChecked(SolegramConfig.hapticStyle == com.solegram.messenger.SolegramHaptics.STYLE_SOFT));
        items.add(UItem.asRadio2(ID_HAPTIC_SYSTEM, getString(R.string.SG_HapticSystem), getString(R.string.SG_HapticSystemInfo))
            .setChecked(SolegramConfig.hapticStyle == com.solegram.messenger.SolegramHaptics.STYLE_SYSTEM));
        items.add(UItem.asShadow(null));
        if (SolegramConfig.hapticStyle != com.solegram.messenger.SolegramHaptics.STYLE_SYSTEM) {
            items.add(UItem.asHeader(getString(R.string.SG_HapticStrength)));
            final UItem strength = UItem.asIntSlideView(1, 1, SolegramConfig.hapticStrength / 10, 10,
                v -> (v * 10) + "%",
                v -> {
                    if (v * 10 == SolegramConfig.hapticStrength) {
                        return;
                    }
                    SolegramConfig.putInt("hapticStrength", v * 10);
                    com.solegram.messenger.SolegramHaptics.playAny(com.solegram.messenger.SolegramHaptics.KIND_CLICK);
                });
            strength.id = ID_HAPTIC_STRENGTH;
            items.add(strength);
        }
        items.add(tile(UItem.asButton(ID_HAPTIC_TRY, R.drawable.sg_vibration, getString(R.string.SG_HapticTry)), TILE_PINK));
        items.add(UItem.asShadow(getString(R.string.SG_HapticStrengthInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_HapticWhere)));
        items.add(UItem.asButtonCheck(ID_HAPTIC_TAPS, getString(R.string.SG_HapticTaps), getString(R.string.SG_HapticTapsInfo)).setChecked(SolegramConfig.hapticTaps));
        items.add(UItem.asButtonCheck(ID_HAPTIC_LONG, getString(R.string.SG_HapticLong), getString(R.string.SG_HapticLongInfo)).setChecked(SolegramConfig.hapticLong));
        items.add(UItem.asButtonCheck(ID_HAPTIC_TICKS, getString(R.string.SG_HapticTicks), getString(R.string.SG_HapticTicksInfo)).setChecked(SolegramConfig.hapticTicks));
        items.add(UItem.asButtonCheck(ID_HAPTIC_GESTURES, getString(R.string.SG_HapticGestures), getString(R.string.SG_HapticGesturesInfo)).setChecked(SolegramConfig.hapticGestures));
        items.add(UItem.asButtonCheck(ID_HAPTIC_OTHER, getString(R.string.SG_HapticOther), getString(R.string.SG_HapticOtherInfo)).setChecked(SolegramConfig.hapticOther));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SG_HapticMoments)));
        items.add(UItem.asCheck(ID_HAPTIC_SEND, getString(R.string.SG_HapticSend)).setChecked(SolegramConfig.hapticSend));
        items.add(UItem.asCheck(ID_HAPTIC_INCOMING, getString(R.string.SG_HapticIncoming)).setChecked(SolegramConfig.hapticIncoming));
        items.add(UItem.asCheck(ID_HAPTIC_TABS, getString(R.string.SG_HapticTabs)).setChecked(SolegramConfig.hapticTabs));
        items.add(UItem.asCheck(ID_HAPTIC_REACTIONS, getString(R.string.SG_HapticReactions)).setChecked(SolegramConfig.hapticReactions));
        items.add(UItem.asCheck(ID_HAPTIC_COPY, getString(R.string.SG_HapticCopy)).setChecked(SolegramConfig.hapticCopy));
        items.add(UItem.asCheck(ID_HAPTIC_PROFILE, getString(R.string.SG_HapticProfile)).setChecked(SolegramConfig.hapticProfile));
        items.add(UItem.asCheck(ID_HAPTIC_CHAT, getString(R.string.SG_HapticChatOpen)).setChecked(SolegramConfig.hapticChatOpen));
        items.add(UItem.asCheck(ID_HAPTIC_SCROLL, getString(R.string.SG_HapticScroll)).setChecked(SolegramConfig.hapticScroll));
        items.add(UItem.asCheck(ID_HAPTIC_EDGE, getString(R.string.SG_HapticEdge)).setChecked(SolegramConfig.hapticEdge));
        items.add(UItem.asCheck(ID_HAPTIC_BACK, getString(R.string.SG_HapticBack)).setChecked(SolegramConfig.hapticBack));
        items.add(UItem.asShadow(getString(R.string.SG_HapticMomentsInfo)));
    }

    /** A vibration setting changed: the hooks follow at once, the page re-lists when its rows change. */
    private void hapticChanged(boolean relist) {
        com.solegram.messenger.Solegram.applyVibrationSetting();
        if (relist && listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void fillMaps(ArrayList<UItem> items) {
        pageHeader(items, 0, new String[]{"🗺", "📍", "🧭", "🌍"}, R.string.SG_HdrMaps);
        // maps: the map in the app and the app routes open in
        items.add(UItem.asHeader(getString(R.string.SG_Maps)));
        items.add(tile(UItem.asButton(ID_MAP_ENGINE, R.drawable.msg_location, getString(R.string.SG_MapEngine), com.solegram.messenger.maps.SolegramMaps.engineName(SolegramConfig.mapEngine)), TILE_GREEN));
        items.add(tile(UItem.asButton(ID_MAPS_NAV, R.drawable.msg_shareout, getString(R.string.SG_MapsNavApp), com.solegram.messenger.maps.SolegramMaps.navName(SolegramConfig.mapsNavApp)), TILE_BLUE));
        items.add(UItem.asShadow(getString(R.string.SG_MapsInfo)));
    }

    private void fillMainScreen(ArrayList<UItem> items) {
        // the title of the chat list: what it says, its emoji, where it sits (were in Appearance)
        items.add(UItem.asHeader(getString(R.string.SG_MainTitleHeader)));
        items.add(tile(UItem.asButton(ID_MAIN_TITLE, R.drawable.msg_edit, getString(R.string.SG_MainTitle), mainTitleName(SolegramConfig.mainTitle)), TILE_ORANGE));
        items.add(tile(UItem.asButton(ID_TITLE_EMOJI, R.drawable.msg2_smile_status, getString(R.string.SG_TitleEmoji),
            getString(com.solegram.messenger.SolegramTitleEmoji.get() != 0 ? R.string.SG_TitleEmojiSet : R.string.SG_TitleEmojiNone)), TILE_YELLOW));
        items.add(UItem.asCheck(ID_CENTER_TITLE, getString(R.string.SG_CenterTitle)).setChecked(SolegramConfig.centerTitle));
        items.add(UItem.asShadow(getString(R.string.SG_NameEmojiInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_ChatsScreen)));
        items.add(UItem.asButtonCheck(ID_REMEMBER_FOLDER, getString(R.string.SG_RememberFolder), getString(R.string.SG_RememberFolderInfo)).setChecked(SolegramConfig.rememberFolder));
        items.add(UItem.asCheck(ID_MARK_ALL_READ, getString(R.string.SG_MarkAllReadInMenu)).setChecked(SolegramConfig.markAllReadInMenu));
        items.add(UItem.asCheck(ID_SAVED_IN_MENU, getString(R.string.SG_SavedInMenu)).setChecked(SolegramConfig.savedInMenu));
        items.add(tile(UItem.asButton(ID_TABS_LAYOUT, R.drawable.msg_list, getString(R.string.SG_TabsLayout), getString(com.solegram.messenger.SolegramTabs.isCustom() ? R.string.SG_TabsCustom : R.string.SG_TabsTelegram)), TILE_BLUE));
        items.add(UItem.asButtonCheck(ID_TABS_SEARCH, getString(R.string.SG_TabsSearchButton), getString(R.string.SG_TabsSearchButtonInfo)).setChecked(SolegramConfig.tabsSearchButton));
        if (!com.solegram.messenger.SolegramTabs.isCustom()) {
            items.add(UItem.asCheck(ID_HIDE_CONTACTS_TAB, getString(SolegramConfig.feedInsteadOfContacts ? R.string.SG_HideFeedTab : R.string.SG_HideContactsTab)).setChecked(SolegramConfig.hideContactsTab));
            items.add(UItem.asCheck(ID_HIDE_PROFILE_TAB, getString(R.string.SG_HideProfileTab)).setChecked(SolegramConfig.hideProfileTab));
        }
        items.add(tile(UItem.asButton(ID_MARK_ALL_READ_NOW, R.drawable.msg_markread, getString(R.string.SG_MarkAllRead)), TILE_BLUE));
        items.add(UItem.asShadow(getString(R.string.SG_ChatsScreenInfo)));

        items.add(UItem.asHeader(getString(R.string.SG_Feed)));
        items.add(UItem.asButtonCheck(ID_FEED_TAB, getString(R.string.SG_FeedTab), getString(R.string.SG_FeedTabInfo)).setChecked(SolegramConfig.feedInsteadOfContacts));
        items.add(UItem.asButtonCheck(ID_CONTACTS_SWIPE, getString(R.string.SG_ContactsSwipe), getString(R.string.SG_ContactsSwipeInfo)).setChecked(SolegramConfig.contactsSwipe));
        items.add(UItem.asCheck(ID_FEED_SKIP_MUTED, getString(R.string.SG_FeedSkipMuted)).setChecked(SolegramConfig.feedSkipMuted));
        items.add(UItem.asButtonCheck(ID_FEED_RECOMMENDED, getString(R.string.SG_FeedRecommendations), getString(R.string.SG_FeedRecommendationsInfo)).setChecked(SolegramConfig.feedRecommendations));
        items.add(UItem.asButton(ID_FEED_SETTINGS, R.drawable.msg_settings, getString(R.string.SG_FeedSettings)));
        items.add(tile(UItem.asButton(ID_OPEN_FEED, R.drawable.msg_channel, getString(R.string.SG_OpenFeed)), TILE_BLUE));
        items.add(UItem.asShadow(getString(R.string.SG_FeedInfo)));

    }

    private void fillUpdates(ArrayList<UItem> items) {
        UpdateController uc = UpdateController.getInstance();
        items.add(UItem.asCustomShadow(headerView()).setChecked(true)); // full width: the haze dissolves into the page, not a card; checked = its cell does not clip (the haze reaches the top)
        items.add(UItem.asShadow(null));
        String value;
        if (uc.isChecking()) {
            value = getString(R.string.SG_Checking);
        } else if (uc.hasPendingUpdate()) {
            value = uc.getPendingVersionName();
        } else {
            value = "";
        }
        // what the updater is doing reads under the main row, as on a phone's "Software update" page
        final String status = com.solegram.messenger.updater.AutoUpdater.getStatusText();
        final int statusBreak = status != null ? status.indexOf('\n') : -1;
        final String statusLine = status == null ? null : statusBreak >= 0 ? status.substring(0, statusBreak) : status;
        final boolean pending = uc.hasPendingUpdate();
        final UItem checkItem = tile(UItem.asButton(ID_CHECK_UPDATE, R.drawable.msg_download, pending ? getString(R.string.SG_InstallUpdate) : getString(R.string.SG_CheckUpdates), value), pending ? TILE_GREEN : TILE_BLUE);
        if (!TextUtils.isEmpty(statusLine)) {
            checkItem.setSolegramSubtitle(statusLine.substring(0, 1).toUpperCase(LocaleController.getInstance().getCurrentLocale()) + statusLine.substring(1));
        }
        items.add(pending ? checkItem.accent() : checkItem);
        items.add(tile(UItem.asButton(ID_UPDATE_BROWSER, R.drawable.msg_language, getString(R.string.SG_UpdateInBrowser)), TILE_TEAL));
        items.add(UItem.asShadow(null));

        items.add(UItem.asButtonCheck(ID_AUTO_UPDATE, getString(R.string.SG_UpdateCheckAuto), getString(R.string.SG_UpdateCheckAutoInfo))
            .setChecked(SolegramConfig.autoUpdateMode != SolegramConfig.AUTO_UPDATE_OFF));
        final boolean github = SolegramConfig.updateSource == SolegramConfig.UPDATE_SOURCE_GITHUB;
        items.add(tile(UItem.asButton(ID_UPDATE_SOURCE, R.drawable.msg_download_settings, getString(R.string.SG_UpdateSource), getString(github ? R.string.SG_UpdateSourceGithub : R.string.SG_UpdateSourceTelegram)), TILE_INDIGO));
        if (github) {
            items.add(tile(UItem.asButton(ID_UPDATE_REPO, R.drawable.msg_link, getString(R.string.SG_UpdateRepo), SolegramConfig.getUpdateRepo()), TILE_GRAY));
        } else {
            items.add(tile(UItem.asButton(ID_UPDATE_CHANNEL, R.drawable.msg_channel, getString(R.string.SG_UpdateChannel), "@" + SolegramConfig.getUpdateChannel()), TILE_CYAN));
        }
        String last = SolegramConfig.lastUpdateCheck > 0 ? LocaleController.formatDateAudio(SolegramConfig.lastUpdateCheck / 1000, true) : getString(R.string.SG_Never);
        String info = LocaleController.formatString(R.string.SG_UpdatesInfo, last);
        if (statusBreak >= 0) {
            info += "\n" + status.substring(statusBreak + 1); // what automatic install still needs
        }
        items.add(UItem.asShadow(info));

        if (github) {
            // betas: early builds for those with the access code
            items.add(UItem.asHeader(getString(R.string.SG_Beta)));
            if (!com.solegram.messenger.updater.BetaChannel.hasAccess()) {
                items.add(tile(UItem.asButton(ID_BETA_CODE, R.drawable.sg_beta_flask, getString(R.string.SG_BetaEnterCode)), TILE_PURPLE));
                items.add(UItem.asShadow(getString(R.string.SG_BetaInfo)));
            } else {
                items.add(UItem.asButtonCheck(ID_BETA_ON, getString(R.string.SG_BetaReceive), betaStatusText()).setChecked(SolegramConfig.betaUpdates));
                items.add(UItem.asButton(ID_BETA_LEAVE, getString(R.string.SG_BetaLeave)).red());
                items.add(UItem.asShadow(getString(R.string.SG_BetaInfoMember)));
            }
        }
    }

    private String betaStatusText() {
        if (!SolegramConfig.betaUpdates) {
            return getString(R.string.SG_BetaStatusReady);
        }
        switch (com.solegram.messenger.updater.BetaChannel.status) {
            case com.solegram.messenger.updater.BetaChannel.STATUS_OK:
                return LocaleController.formatString(R.string.SG_BetaStatusLatest, com.solegram.messenger.updater.BetaChannel.latestVersion);
            case com.solegram.messenger.updater.BetaChannel.STATUS_NONE:
                return getString(R.string.SG_BetaStatusNone);
            case com.solegram.messenger.updater.BetaChannel.STATUS_WRONG_CODE:
                return getString(R.string.SG_BetaStatusWrong);
            default:
                return getString(R.string.SG_BetaStatusReady);
        }
    }

    /** A typed access code is checked against the beta channel before it is kept. */
    private void askBetaCode() {
        askText(getString(R.string.SG_BetaCodeTitle), getString(R.string.SG_BetaCodeMessage), "", "XXXX-XXXX-XXXX", code -> {
            if (TextUtils.isEmpty(code) || getParentActivity() == null) {
                return;
            }
            final AlertDialog progress = new AlertDialog(getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
            progress.showDelayed(200);
            com.solegram.messenger.updater.BetaChannel.verifyCode(code, result -> AndroidUtilities.runOnUIThread(() -> {
                try {
                    progress.dismiss();
                } catch (Exception ignore) {
                }
                if (result == com.solegram.messenger.updater.BetaChannel.STATUS_OK) {
                    com.solegram.messenger.updater.BetaChannel.setCode(code);
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.done, getString(R.string.SG_BetaWelcome)).show();
                    UpdateController.getInstance().checkNow(null, false);
                } else {
                    final int text = result == com.solegram.messenger.updater.BetaChannel.STATUS_WRONG_CODE ? R.string.SG_BetaWrongCode
                        : result == com.solegram.messenger.updater.BetaChannel.STATUS_NONE ? R.string.SG_BetaNoChannel : R.string.SG_BetaCheckFailed;
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, getString(text)).show();
                }
                if (listView != null) {
                    listView.adapter.update(true);
                }
            }));
        });
    }

    private void fillAbout(ArrayList<UItem> items) {
        items.add(UItem.asCustomShadow(headerView()).setChecked(true)); // full width: the haze dissolves into the page, not a card; checked = its cell does not clip (the haze reaches the top)
        items.add(UItem.asShadow(getString(R.string.SG_AboutText)));
        items.add(tile(UItem.asButton(ID_GITHUB, R.drawable.msg_link2, getString(R.string.SG_Github), SolegramConfig.getUpdateRepo()), TILE_INDIGO));
        items.add(tile(UItem.asButton(ID_CHANNEL, R.drawable.msg_channel, getString(R.string.SG_Channel), "@" + SolegramConfig.getUpdateChannel()), TILE_BLUE));
        items.add(tile(UItem.asButton(ID_SOURCE, R.drawable.msg_link, getString(R.string.SG_SourceCode)), TILE_GRAY));
        items.add(tile(UItem.asButton(ID_LICENSE, R.drawable.msg_info, getString(R.string.SG_License), "GPL-2.0"), TILE_GRAY));
        items.add(UItem.asShadow(getString(R.string.SG_Credits) + " " + getString(R.string.SG_CreditsIcons)));
    }
    // endregion

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            // new categories
            case ID_GLASS_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_GLASS));
                return;
            case ID_SIZES_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_SIZES));
                return;
            case ID_BUBBLES_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_BUBBLES));
                return;
            case ID_BUBBLE_TAIL_CLASSIC:
            case ID_BUBBLE_TAIL_SMALL:
            case ID_BUBBLE_TAIL_NONE:
                bubbleInt("bubbleTail", item.id - ID_BUBBLE_TAIL_CLASSIC, true);
                return;
            case ID_BUBBLE_OUT_THEME:
            case ID_BUBBLE_OUT_COLOR:
            case ID_BUBBLE_OUT_GRADIENT:
                bubbleInt("bubbleOutMode", item.id - ID_BUBBLE_OUT_THEME, false);
                return;
            case ID_BUBBLE_IN_THEME:
            case ID_BUBBLE_IN_COLOR:
                bubbleInt("bubbleInMode", item.id - ID_BUBBLE_IN_THEME, false);
                return;
            case ID_BUBBLE_OUT_PICK:
                pickBubbleColors(true);
                return;
            case ID_BUBBLE_IN_PICK:
                pickBubbleColors(false);
                return;
            case ID_BUBBLE_SHADOW:
                SolegramConfig.putBoolean("bubbleShadow", !SolegramConfig.bubbleShadow);
                if (view instanceof org.telegram.ui.Cells.TextCheckCell) {
                    ((org.telegram.ui.Cells.TextCheckCell) view).setChecked(SolegramConfig.bubbleShadow);
                }
                bubbleShapeChanged();
                return;
            case ID_BUBBLE_RESET:
                confirm(getString(R.string.SG_BubblesReset), getString(R.string.SG_BubblesResetConfirm), getString(R.string.SG_Reset), () -> {
                    com.solegram.messenger.SolegramBubbles.reset();
                    bubbleColorsChanged();
                    bubbleShapeChanged();
                    if (listView != null && listView.adapter != null) {
                        listView.adapter.update(true);
                    }
                });
                return;
            case ID_HAPTICS_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_HAPTICS));
                return;
            case ID_HAPTIC_ON:
                SolegramConfig.putBoolean("disableVibration", !SolegramConfig.disableVibration);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(!SolegramConfig.disableVibration);
                } else if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(!SolegramConfig.disableVibration);
                }
                hapticChanged(true);
                if (!SolegramConfig.disableVibration) {
                    com.solegram.messenger.SolegramHaptics.playAny(com.solegram.messenger.SolegramHaptics.KIND_CONFIRM);
                }
                return;
            case ID_HAPTIC_CRISP:
            case ID_HAPTIC_SOFT:
            case ID_HAPTIC_SYSTEM: {
                final int style = item.id == ID_HAPTIC_CRISP ? com.solegram.messenger.SolegramHaptics.STYLE_CRISP
                    : item.id == ID_HAPTIC_SOFT ? com.solegram.messenger.SolegramHaptics.STYLE_SOFT : com.solegram.messenger.SolegramHaptics.STYLE_SYSTEM;
                if (style != SolegramConfig.hapticStyle) {
                    SolegramConfig.putInt("hapticStyle", style);
                    hapticChanged(true);
                    com.solegram.messenger.SolegramHaptics.playAny(com.solegram.messenger.SolegramHaptics.KIND_CLICK);
                }
                return;
            }
            case ID_HAPTIC_TRY:
                com.solegram.messenger.SolegramHaptics.demo();
                return;
            case ID_HAPTIC_TAPS:
                toggleCheck(view, "hapticTaps");
                hapticChanged(false);
                return;
            case ID_HAPTIC_LONG:
                toggleCheck(view, "hapticLong");
                hapticChanged(false);
                return;
            case ID_HAPTIC_TICKS:
                toggleCheck(view, "hapticTicks");
                hapticChanged(false);
                return;
            case ID_HAPTIC_GESTURES:
                toggleCheck(view, "hapticGestures");
                hapticChanged(false);
                return;
            case ID_HAPTIC_OTHER:
                toggleCheck(view, "hapticOther");
                hapticChanged(false);
                return;
            case ID_HAPTIC_SEND:
                toggleCheck(view, "hapticSend");
                return;
            case ID_HAPTIC_INCOMING:
                toggleCheck(view, "hapticIncoming");
                return;
            case ID_HAPTIC_TABS:
                toggleCheck(view, "hapticTabs");
                return;
            case ID_HAPTIC_REACTIONS:
                toggleCheck(view, "hapticReactions");
                return;
            case ID_HAPTIC_COPY:
                toggleCheck(view, "hapticCopy");
                return;
            case ID_HAPTIC_PROFILE:
                toggleCheck(view, "hapticProfile");
                return;
            case ID_HAPTIC_CHAT:
                toggleCheck(view, "hapticChatOpen");
                return;
            case ID_HAPTIC_SCROLL:
                toggleCheck(view, "hapticScroll");
                return;
            case ID_HAPTIC_EDGE:
                toggleCheck(view, "hapticEdge");
                return;
            case ID_HAPTIC_BACK:
                toggleCheck(view, "hapticBack");
                return;
            case ID_SIZES_RESET:
                resetSizes();
                return;
            case ID_AI_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_AI));
                return;
            case ID_MAIN_SCREEN:
                presentFragment(new SolegramSettingsActivity(PAGE_MAIN_SCREEN));
                return;
            case ID_MUSIC:
                presentFragment(new SolegramSettingsActivity(PAGE_MUSIC));
                return;
            case ID_PREMIUM_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_PREMIUM));
                return;
            case ID_SELF_COLORS:
                presentFragment(new org.telegram.ui.PeerColorActivity(0).setOnApplied(this));
                return;
            case ID_SELF_COLORS_RESET:
                com.solegram.messenger.SolegramSelfColors.reset(currentAccount);
                com.solegram.messenger.SolegramProfileCard.syncProfileStyle(currentAccount); // the banner card carries them too
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.updateInterfaces, org.telegram.messenger.MessagesController.UPDATE_MASK_ALL);
                listView.adapter.update(true);
                return;
            case ID_ANIMATED_AVATARS:
                toggleCheck(view, "animatedAvatars");
                return;
            case ID_LOCAL_PINS:
                toggleCheck(view, "localPins");
                getMessagesController().sortDialogs(null);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.dialogsNeedReload);
                return;
            case ID_SAVED_TAGS:
                toggleCheck(view, "localSavedTags");
                listView.adapter.update(true);
                return;
            case ID_SAVED_TAGS_OPEN:
                presentFragment(new SolegramSavedTagsActivity());
                return;
            case ID_FAVORITE_REACTIONS:
                showFavoriteReactionsPicker();
                return;
            case ID_LOCAL_REPEATS:
                toggleCheck(view, "localRepeats");
                listView.adapter.update(true);
                return;
            case ID_LOCAL_REPEATS_LIST:
                showRepeats();
                return;
            case ID_SAVE_STORIES:
                toggleCheck(view, "saveStories");
                return;
            case ID_ICONS_TILES:
                setSettingsIconStyle(com.solegram.messenger.SolegramIcons.STYLE_TILES);
                return;
            case ID_ICONS_MONO:
                setSettingsIconStyle(com.solegram.messenger.SolegramIcons.STYLE_TILES_MONO);
                return;
            case ID_ICONS_LINES:
                setSettingsIconStyle(com.solegram.messenger.SolegramIcons.STYLE_LINES);
                return;
            case ID_MONO_AVATARS_OFF:
                setMonoAvatars(com.solegram.messenger.SolegramMonoAvatars.OFF);
                return;
            case ID_MONO_AVATARS_LETTERS:
                setMonoAvatars(com.solegram.messenger.SolegramMonoAvatars.LETTERS);
                return;
            case ID_MONO_AVATARS_ALL:
                setMonoAvatars(com.solegram.messenger.SolegramMonoAvatars.ALL);
                return;
            case ID_SKIP_SILENCE:
                toggleCheck(view, "voiceSkipSilence");
                return;
            case ID_NAME_EMOJI_SHARE:
                toggleCheck(view, "nameEmojiShare");
                com.solegram.messenger.SolegramNameEmojiShare.scheduleSync();
                if (SolegramConfig.nameEmojiShare && com.solegram.messenger.SolegramNameEmoji.get(currentAccount) != 0) {
                    final TLGen_UserFull full = getMessagesController().getUserFull(getUserConfig().getClientUserId());
                    if (full != null && com.solegram.messenger.SolegramNameEmojiShare.tooLong(currentAccount, full.about)) {
                        org.telegram.ui.Components.BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.error, getString(R.string.SG_NameEmojiShareTooLong)).show();
                    }
                }
                return;
            case ID_CAMERA:
                presentFragment(new SolegramSettingsActivity(PAGE_CAMERA));
                return;
            case ID_BROWSER:
                presentFragment(new SolegramSettingsActivity(PAGE_BROWSER));
                return;
            case ID_PROXY:
                presentFragment(new SolegramSettingsActivity(PAGE_PROXY));
                return;
            case ID_FILTERS:
                presentFragment(new SolegramFiltersActivity());
                return;
            case ID_REMINDERS:
                presentFragment(new SolegramRemindersActivity());
                return;
            case ID_SCAM:
                presentFragment(new SolegramSettingsActivity(PAGE_SCAM));
                return;
            case ID_SECURITY:
                presentFragment(new SolegramSecurityActivity(false));
                return;

            // anti-scam
            case ID_SCAM_LINKS:
                toggleCheck(view, "scamLinks");
                com.solegram.messenger.SolegramScamGuard.onSettingsChanged();
                return;
            case ID_SCAM_ACCOUNTS:
                toggleCheck(view, "scamAccounts");
                return;
            case ID_SCAM_NANO:
                toggleCheck(view, "scamNano");
                return;
            case ID_SCAM_SOFT:
            case ID_SCAM_NORMAL:
            case ID_SCAM_STRICT:
                SolegramConfig.putInt("scamSensitivity", item.id == ID_SCAM_SOFT ? com.solegram.messenger.SolegramScamRules.SENSITIVITY_SOFT
                    : item.id == ID_SCAM_STRICT ? com.solegram.messenger.SolegramScamRules.SENSITIVITY_STRICT : com.solegram.messenger.SolegramScamRules.SENSITIVITY_NORMAL);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "scamSensitivity");
                com.solegram.messenger.SolegramScamGuard.onSettingsChanged();
                listView.adapter.update(true);
                return;
            case ID_SCAM_TRUSTED:
                showTrustedSites();
                return;
            case ID_SCAM_TRUSTED_ADD:
                askText(getString(R.string.SG_ScamTrustedAdd), getString(R.string.SG_ScamTrustedAddInfo), "", "example.com", text -> {
                    if (com.solegram.messenger.SolegramScamGuard.normalizeSite(text) != null) {
                        com.solegram.messenger.SolegramScamGuard.trustSite(text);
                        listView.adapter.update(true);
                    }
                });
                return;

            // music on the profile
            case ID_NP_BG_BLUR:
            case ID_NP_BG_COLORS:
                SolegramConfig.prefs().edit().putBoolean("nowPlayingBlurBackground", item.id == ID_NP_BG_BLUR).apply();
                SolegramConfig.reload();
                musicLookChanged();
                return;
            case ID_NP_PATTERN:
                if (titleEmojiPicker == null || !titleEmojiPicker.isShowing()) {
                    titleEmojiPicker = com.solegram.messenger.SolegramTitleEmoji.showPicker(this, view, 0, 0, null, null, null,
                        com.solegram.messenger.SolegramOwnProfile.ofAccount(currentAccount).musicEmoji, id -> {
                            com.solegram.messenger.SolegramOwnProfile.edit(currentAccount).putLong(com.solegram.messenger.SolegramOwnProfile.MUSIC_EMOJI, id == null ? 0 : id).apply();
                            if (nowPlayingPreview != null) {
                                nowPlayingPreview.setPatternEmoji(id == null ? 0 : id);
                            }
                            // others read the emoji from the profile card: it goes there at once
                            com.solegram.messenger.SolegramProfileCard.syncMusicEmoji(currentAccount, () ->
                                org.telegram.ui.Components.BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.SG_MusicEmojiNeedsCard)).show());
                        }, this::musicLookChanged);
                }
                return;
            case ID_NP_PATTERN_RESET:
                com.solegram.messenger.SolegramOwnProfile.edit(currentAccount).putLong(com.solegram.messenger.SolegramOwnProfile.MUSIC_EMOJI, 0).apply();
                if (nowPlayingPreview != null) {
                    nowPlayingPreview.setPatternEmoji(0);
                }
                com.solegram.messenger.SolegramProfileCard.syncMusicEmoji(currentAccount, null);
                musicLookChanged();
                return;
            case ID_NP_PROGRESS:
                toggleCheck(view, "nowPlayingProgress");
                musicLookChanged();
                return;
            // camera
            case ID_CAMERA_FPS_AUTO:
                setCameraFps(0);
                return;
            case ID_CAMERA_FPS_60:
                setCameraFps(60);
                return;
            case ID_CAMERA_FPS_30:
                setCameraFps(30);
                return;
            case ID_CAMERA_ENHANCE:
                toggleCheck(view, "cameraEnhance");
                return;
            case ID_CAMERA_HD:
                toggleCheck(view, "cameraHd");
                return;
            case ID_CAMERA_CONTROLS:
                toggleCheck(view, "cameraControls");
                listView.adapter.update(true);
                return;

            // browser
            case ID_ADBLOCK:
                toggleCheck(view, "adBlock");
                listView.adapter.update(true);
                return;
            case ID_ADBLOCK_COSMETIC:
                toggleCheck(view, "adBlockCosmetic");
                return;
            case ID_ADBLOCK_YOUTUBE:
                toggleCheck(view, "adBlockYouTube");
                return;
            case ID_ADBLOCK_POPUPS:
                toggleCheck(view, "adBlockPopups");
                return;
            case ID_ADBLOCK_ALLOWED:
                showAllowedSites();
                return;
            case ID_BROWSER_SETTINGS:
                presentFragment(new org.telegram.ui.web.WebBrowserSettings(null));
                return;

            // proxy
            case ID_PROXY_FIND:
                if (SolegramProxy.isSearching()) {
                    SolegramProxy.cancel();
                } else {
                    SolegramProxy.search(true);
                }
                listView.adapter.update(true);
                return;
            case ID_PROXY_USE:
                // nothing to turn on yet: find one
                if (!SolegramProxy.setProxyEnabled(!org.telegram.messenger.SharedConfig.isProxyEnabled())) {
                    SolegramProxy.search(true);
                }
                listView.adapter.update(true);
                return;
            case ID_PROXY_AUTO:
                toggleCheck(view, "proxyAuto");
                SolegramProxy.onAutoChanged();
                return;
            case ID_PROXY_LIST:
                presentFragment(new org.telegram.ui.ProxyListActivity());
                return;
            case ID_PROXY_CLEAR:
                confirm(getString(R.string.SG_ProxyClear), LocaleController.formatString(R.string.SG_ProxyClearConfirm, SolegramProxy.getAddedCount()),
                    getString(R.string.Delete), () -> {
                        SolegramProxy.removeAdded();
                        listView.adapter.update(true);
                        BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.done, getString(R.string.SG_ProxyCleared)).show();
                    });
                return;

            // main
            case ID_APPEARANCE:
                presentFragment(new SolegramSettingsActivity(PAGE_APPEARANCE));
                return;
            case ID_CHATS:
                presentFragment(new SolegramSettingsActivity(PAGE_CHATS));
                return;
            case ID_GHOST:
                presentFragment(new SolegramSettingsActivity(PAGE_GHOST));
                return;
            case ID_GENERAL:
                presentFragment(new SolegramSettingsActivity(PAGE_GENERAL));
                return;
            case ID_PLUGINS:
                presentFragment(new PluginsActivity());
                return;
            case ID_STUDIO:
                presentFragment(new com.solegram.messenger.studio.StudioActivity());
                return;
            case ID_UPDATES:
                presentFragment(new SolegramSettingsActivity(PAGE_UPDATES));
                return;
            case ID_ABOUT:
                presentFragment(new SolegramSettingsActivity(PAGE_ABOUT));
                return;
            case ID_GESTURES:
                presentFragment(new SolegramGesturesActivity());
                return;
            case ID_DEV_PANEL:
                if (com.solegram.messenger.SolegramBadges.isAdmin(currentAccount)) {
                    presentFragment(new SolegramDevPanelActivity());
                }
                return;
            case ID_EXPORT:
                exportSettings();
                return;
            case ID_SHARE_THEME:
                shareTheme();
                return;
            case ID_IMPORT:
                importSettings();
                return;
            case ID_RESET:
                confirm(getString(R.string.SG_ResetSettings), getString(R.string.SG_ResetSettingsConfirm), getString(R.string.SG_Reset), () -> {
                    SolegramConfig.resetAll();
                    listView.adapter.update(true);
                    restartBulletin();
                });
                return;

            // appearance
            case ID_TEXTURED_GLASS: {
                if (!item.enabled) {
                    return;
                }
                final boolean value = !(texturedGlassEnabled() && SolegramConfig.glassOn);
                // one switch for all the glass: menus, sheets, controls, headers and the call screen follow it
                SolegramConfig.putBoolean("glassOn", value);
                if (Build.VERSION.SDK_INT >= 33) {
                    org.telegram.messenger.LiteMode.toggleFlag(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS, value);
                }
                if (org.telegram.messenger.SharedConfig.canBlurChat()) {
                    org.telegram.messenger.LiteMode.toggleFlag(org.telegram.messenger.LiteMode.FLAG_CHAT_BLUR, value);
                }
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(value);
                } else if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(value);
                }
                // tabs and headers build their glass when created: reopen the app to see it everywhere
                if (listView != null && listView.adapter != null && page == PAGE_GLASS) {
                    listView.adapter.update(true);
                }
                restartBulletin();
                return;
            }
            case ID_GLASS_SETTINGS:
                presentFragment(new SolegramSettingsActivity(PAGE_GLASS));
                return;
            case ID_SMOOTH_TRANSITIONS:
                toggleCheck(view, "smoothTransitions");
                return;
            case ID_CLEAN_LINKS:
                toggleCheck(view, "cleanLinks");
                return;
            case ID_STRIP_METADATA:
                toggleCheck(view, "stripFileMetadata");
                return;
            case ID_STATS_FM:
                linkStatsFm();
                return;
            case ID_STATS_FM_UNLINK:
                com.solegram.messenger.SolegramOwnProfile.edit(currentAccount).putString(com.solegram.messenger.SolegramOwnProfile.STATS_FM, "").apply();
                com.solegram.messenger.SolegramProfileCard.syncProfileStyle(currentAccount);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "statsFmUser");
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
                return;
            case ID_LANDSCAPE_SPLIT:
                toggleCheck(view, "landscapeSplit");
                // the layout follows right away when the phone is on its side now
                if (org.telegram.ui.LaunchActivity.instance != null) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (org.telegram.ui.LaunchActivity.instance != null) {
                            org.telegram.ui.LaunchActivity.instance.solegramRecheckTabletMode();
                        }
                    }, 250);
                }
                return;
            case ID_PRESS_SCALE:
                toggleCheck(view, "pressScale");
                return;
            case ID_FLUID_TOUCH:
                toggleCheck(view, "fluidTouch");
                return;
            case ID_ANIMATE_LISTS:
                toggleCheck(view, "animateLists");
                return;
            case ID_TYPING_ANIMATION:
                toggleCheck(view, "typingAnimation");
                return;
            case ID_SHAPE_PROGRESS:
                toggleCheck(view, "shapeProgress");
                return;
            case ID_MAX_REFRESH:
                toggleCheck(view, "maxRefreshRate");
                if (getParentActivity() != null) {
                    com.solegram.messenger.SolegramRefreshRate.apply(getParentActivity().getWindow());
                }
                return;
            case ID_NEUTRAL_OVERSCROLL:
                toggleCheck(view, "neutralOverscroll");
                restartBulletin();
                return;
            case ID_FROSTED_HEADERS:
                toggleCheck(view, "frostedHeaders");
                return;
            case ID_FLOATING_HEADER:
            case ID_HEADER_BUTTONS:
                // headers are built once per screen
                toggleCheck(view, item.id == ID_FLOATING_HEADER ? "floatingHeader" : "glassHeaderButtons");
                restartBulletin();
                return;
            case ID_TRANSLATE_ASK:
                toggleCheck(view, "translatePickLanguage");
                return;
            case ID_TRANSLATE_HERE:
                toggleCheck(view, "translateHere");
                return;
            case ID_AI_SUMMARY:
                toggleCheck(view, "aiSummary");
                listView.adapter.update(true);
                return;
            case ID_AI_SUMMARY_BUTTON:
                toggleCheck(view, "aiSummaryButton");
                return;
            case ID_STREAKS:
                toggleCheck(view, "streaks");
                return;
            case ID_NEW_PLAYER:
                toggleCheck(view, "newPlayer");
                return;
            case ID_MUSIC_TAB:
            case ID_TABS_LAYOUT:
                SolegramTabsSheet.show(this, () -> {
                    listView.adapter.update(true);
                    restartBulletin();
                });
                return;
            case ID_AI_CATCH_UP:
                toggleCheck(view, "aiCatchUp");
                return;
            case ID_AI_REPLIES:
                toggleCheck(view, "aiReplies");
                return;
            case ID_AI_EXPLAIN:
                toggleCheck(view, "aiExplain");
                return;
            case ID_AI_WRITER:
                toggleCheck(view, "aiWriter");
                return;
            case ID_MEANING:
                toggleCheck(view, "meaningSearch");
                listView.adapter.update(true);
                return;
            case ID_MEANING_RERANK:
                toggleCheck(view, "meaningRerank");
                return;
            case ID_AI_PROVIDER:
                showAiProviderPicker();
                return;
            case ID_AI_PRESET:
                showAiPresetPicker();
                return;
            case ID_AI_NANO:
                onNanoClick();
                return;
            case ID_AI_URL:
                askAiUrl();
                return;
            case ID_AI_KEY:
                askText(getString(R.string.SG_AiKey), getString(R.string.SG_AiKeyInfo), SolegramConfig.aiApiKey(), "sk-...", true, text -> {
                    SolegramConfig.setAiApiKey(text); // encrypted, see SolegramSecrets
                    SolegramConfig.reload();
                    listView.adapter.update(true);
                });
                return;
            case ID_AI_MODEL:
                askText(getString(R.string.SG_AiModel), getString(R.string.SG_AiModelInfo), SolegramConfig.aiModel, "gpt-4o-mini", text -> {
                    SolegramConfig.prefs().edit().putString("aiModel", text.trim()).apply();
                    SolegramConfig.reload();
                    listView.adapter.update(true);
                });
                return;
            case ID_AI_LANGUAGE:
                showAiLanguagePicker();
                return;
            case ID_LIQUID_MOTION:
                toggleCheck(view, "liquidMotion");
                return;
            case ID_LIQUID_CONTROLS:
                toggleCheck(view, "liquidControls");
                listView.adapter.update(true);
                return;
            case ID_GLASS_CALL:
                // read when the call screen opens
                toggleCheck(view, "glassCallScreen");
                return;
            case ID_GLASS_MENUS:
            case ID_GLASS_DIALOGS:
            case ID_GLASS_SHEETS:
                if (!item.enabled) {
                    return;
                }
                toggleCheck(view, item.id == ID_GLASS_MENUS ? "glassMenus" : item.id == ID_GLASS_DIALOGS ? "glassDialogs" : "glassSheets");
                return;
            case ID_TITLE_EMOJI:
                // Telegram's emoji status picker; the emoji shows next to the title on the chats screen
                if (titleEmojiPicker == null || !titleEmojiPicker.isShowing()) {
                    titleEmojiPicker = com.solegram.messenger.SolegramTitleEmoji.showPicker(this, view, 0, 0, null, null, null, () -> listView.adapter.update(true));
                }
                return;
            case ID_NAME_EFFECT:
                presentFragment(new SolegramNameEffectActivity());
                return;
            case ID_NAME_EMOJI:
                // the same picker; the emoji shows next to the own name and only on this device
                if (titleEmojiPicker == null || !titleEmojiPicker.isShowing()) {
                    titleEmojiPicker = com.solegram.messenger.SolegramTitleEmoji.showPicker(this, view, 0, 0, null, null, null,
                        com.solegram.messenger.SolegramNameEmoji.get(currentAccount), id -> com.solegram.messenger.SolegramNameEmoji.set(currentAccount, id == null ? 0 : id), () -> listView.adapter.update(true));
                }
                return;
            case ID_MAIN_TITLE:
                showMainTitleSelector();
                return;

            // glass
            case ID_GLASS_TINT:
                showGlassTintSelector();
                return;
            case ID_TRANSFER_BOOST:
                showTransferBoostSelector();
                return;
            case ID_GLASS_PREVIEW_LOOK:
                toggleCheck(view, "glassPreviewLook");
                if (glassPreview != null) {
                    glassPreview.refresh();
                }
                restartBulletin();
                return;
            case ID_GLASS_SQUIRCLE:
                // every glass checks the switch when it draws and makes its shape again
                toggleCheck(view, "glassSquircle");
                if (glassPreview != null) {
                    glassPreview.refresh();
                }
                redrawEverything();
                return;
            case ID_GLASS_SHADOW:
                toggleCheck(view, "glassShadow");
                if (glassPreview != null) {
                    glassPreview.refresh();
                }
                return;
            case ID_GLASS_VIBRANCY:
                toggleCheck(view, "glassVibrancy");
                restartBulletin();
                return;
            case ID_GLASS_RESTART:
                Solegram.restartApp(getParentActivity());
                return;
            case ID_GLASS_PRESET_REAL:
            case ID_GLASS_PRESET_FROST:
            case ID_GLASS_PRESET_SIMPLE:
            case ID_GLASS_PRESET_MATERIAL: {
                final int preset = item.id == ID_GLASS_PRESET_MATERIAL ? SolegramConfig.GLASS_MATERIAL
                    : item.id == ID_GLASS_PRESET_REAL ? SolegramConfig.GLASS_REALISTIC
                    : item.id == ID_GLASS_PRESET_FROST ? SolegramConfig.GLASS_FROSTED : SolegramConfig.GLASS_SIMPLE;
                if (SolegramConfig.glassPresetNow() != preset) {
                    SolegramConfig.applyGlassPreset(preset);
                    if (glassPreview != null) {
                        glassPreview.refresh();
                    }
                    listView.adapter.update(true);
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "glassPreset");
                    restartBulletin();
                }
                return;
            }
            case ID_GLASS_RESET:
                confirm(getString(R.string.SG_GlassResetDefaults), getString(R.string.SG_GlassResetConfirm), getString(R.string.SG_Reset), () -> {
                    // Solegram's look again, textured glass included (where the device can draw it)
                    SolegramConfig.resetGlass();
                    if (glassPreview != null) {
                        glassPreview.refresh();
                    }
                    listView.adapter.update(true);
                    restartBulletin();
                });
                return;
            case ID_LAUNCH_ANIMATION:
                presentFragment(new SolegramLaunchAnimationActivity());
                return;
            case ID_SYSTEM_FONT:
                // the bundled font, the phone's, or one the user added (with a preview)
                presentFragment(new SolegramFontsActivity());
                return;
            case ID_CENTER_TITLE:
                toggleCheck(view, "centerTitle");
                restartBulletin();
                return;
            case ID_THEMES:
                presentFragment(new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC));
                return;
            case ID_HIDE_STORIES:
                toggleCheck(view, "hideStories");
                redrawEverything();
                return;
            case ID_HIDE_EMOJI_STATUS:
                toggleCheck(view, "hideEmojiStatus");
                redrawEverything();
                return;
            case ID_HIDE_PHONE:
                toggleCheck(view, "hidePhoneNumber");
                return;

            // chats
            case ID_DOUBLE_TAP:
                showDoubleTapSelector();
                return;
            case ID_IOS_INPUT_BAR:
                toggleCheck(view, "iosInputBar");
                return;
            case ID_SHOW_SECONDS:
                toggleCheck(view, "showSeconds");
                redrawEverything();
                return;
            case ID_SHOW_MESSAGE_ID:
                toggleCheck(view, "showMessageId");
                redrawEverything();
                return;
            case ID_HIDE_KEYBOARD:
                toggleCheck(view, "hideKeyboardOnScroll");
                return;
            case ID_NO_NEXT_CHANNEL:
                toggleCheck(view, "disableJumpToNextChannel");
                return;
            case ID_HIDE_SHARE:
                toggleCheck(view, "hideShareButton");
                redrawEverything();
                return;
            case ID_CONFIRM_STICKERS:
                toggleCheck(view, "confirmStickers");
                return;
            case ID_CONFIRM_VOICE:
                toggleCheck(view, "confirmVoice");
                return;
            case ID_SHOW_ID:
                toggleCheck(view, "showUserId");
                listView.adapter.update(true);
                return;
            case ID_SEND_SILENTLY:
                toggleCheck(view, "sendSilently");
                return;
            case ID_SEND_RING:
                toggleCheck(view, "sendRing");
                return;
            case ID_HEADER_AVATAR:
                toggleCheck(view, "chatHeaderAvatar");
                return;
            case ID_HEADER_PAGE:
                presentFragment(new SolegramSettingsActivity(PAGE_CHAT_HEADER));
                return;
            case ID_HEADER_NEW:
            case ID_HEADER_CLASSIC:
                headerChanged(() -> SolegramConfig.putBoolean("chatHeaderAvatar", item.id == ID_HEADER_NEW));
                return;
            case ID_HEADER_POS_CENTER:
            case ID_HEADER_POS_LEFT:
            case ID_HEADER_POS_RIGHT:
                headerChanged(() -> SolegramConfig.putInt("chatHeaderPillPos", item.id - ID_HEADER_POS_CENTER));
                return;
            case ID_HEADER_WIDE:
                headerChanged(() -> SolegramConfig.putBoolean("chatHeaderWide", !SolegramConfig.chatHeaderWide));
                return;
            case ID_HEADER_TEXT_START:
                headerChanged(() -> SolegramConfig.putBoolean("chatHeaderTextStart", !SolegramConfig.chatHeaderTextStart));
                return;
            case ID_HEADER_CALL:
                headerChanged(() -> SolegramConfig.putBoolean("chatHeaderCall", !SolegramConfig.chatHeaderCall));
                return;
            case ID_HEADER_SWAP:
                headerChanged(() -> SolegramConfig.putBoolean("chatHeaderSwap", !SolegramConfig.chatHeaderSwap));
                return;
            case ID_HEADER_RESET:
                headerChanged(() -> {
                    SolegramConfig.putBoolean("chatHeaderAvatar", true);
                    SolegramConfig.putInt("chatHeaderPillPos", 0);
                    SolegramConfig.putBoolean("chatHeaderWide", false);
                    SolegramConfig.putBoolean("chatHeaderTextStart", false);
                    SolegramConfig.putBoolean("chatHeaderCall", false);
                    SolegramConfig.putBoolean("chatHeaderSwap", false);
                });
                return;
            case ID_CAPTURE_USERNAME:
                toggleCheck(view, "captureHideUsername");
                return;
            case ID_CAPTURE_BIO:
                toggleCheck(view, "captureHideBio");
                return;
            case ID_CAPTURE_BIRTHDAY:
                toggleCheck(view, "captureHideBirthday");
                return;
            case ID_NO_LINK_PREVIEWS:
                toggleCheck(view, "disableLinkPreviews");
                return;
            case ID_VOICE_ONLY:
                toggleCheck(view, "voiceOnlyRecord");
                return;
            case ID_NO_SWIPE_REPLY:
                toggleCheck(view, "disableSwipeToReply");
                return;
            case ID_CONFIRM_GIFS:
                toggleCheck(view, "confirmGifs");
                return;
            case ID_MESSAGE_DETAILS:
                toggleCheck(view, "messageDetails");
                return;
            case ID_SHOT_OFFER:
                toggleCheck(view, "shotOffer");
                return;
            case ID_VIDEO_GLOW:
                toggleCheck(view, "videoGlow");
                return;
            case ID_READ_AVATARS:
                toggleCheck(view, "readAvatars");
                return;
            case ID_AURORA_WALLPAPER:
                toggleCheck(view, "auroraWallpaper");
                Theme.reloadWallpaper(true);
                return;
            case ID_NY_ON:
                com.solegram.messenger.SolegramNewYear.setOn(!com.solegram.messenger.SolegramNewYear.switchedOn());
                sgNewYearSwitch(view, com.solegram.messenger.SolegramNewYear.switchedOn(), true);
                return;
            case ID_NY_LOGO:
                com.solegram.messenger.SolegramNewYear.setLogoSnow(!com.solegram.messenger.SolegramNewYear.logoSnowSetting());
                sgNewYearSwitch(view, com.solegram.messenger.SolegramNewYear.logoSnowSetting(), false);
                return;
            case ID_NY_CHATS:
                com.solegram.messenger.SolegramNewYear.setChatSnow(!com.solegram.messenger.SolegramNewYear.chatSnowSetting());
                sgNewYearSwitch(view, com.solegram.messenger.SolegramNewYear.chatSnowSetting(), false);
                return;
            case ID_NY_BAR_GARLAND:
                com.solegram.messenger.SolegramNewYear.setBar(com.solegram.messenger.SolegramNewYear.BAR_GARLAND);
                sgNewYearChanged();
                return;
            case ID_NY_BAR_SNOW:
                com.solegram.messenger.SolegramNewYear.setBar(com.solegram.messenger.SolegramNewYear.BAR_SNOW);
                sgNewYearChanged();
                return;
            case ID_NY_BAR_NONE:
                com.solegram.messenger.SolegramNewYear.setBar(com.solegram.messenger.SolegramNewYear.BAR_NONE);
                sgNewYearChanged();
                return;
            case ID_LEAVE_CHATS:
                presentFragment(new SolegramLeaveChatsActivity());
                return;
            case ID_REMEMBER_FOLDER:
                toggleCheck(view, "rememberFolder");
                return;
            case ID_MARK_ALL_READ:
                toggleCheck(view, "markAllReadInMenu");
                return;
            case ID_HIDE_CONTACTS_TAB:
                toggleCheck(view, "hideContactsTab");
                restartBulletin();
                return;
            case ID_HIDE_PROFILE_TAB:
                toggleCheck(view, "hideProfileTab");
                restartBulletin();
                return;
            case ID_TABS_SEARCH:
                toggleCheck(view, "tabsSearchButton");
                restartBulletin();
                return;
            case ID_UNIFIED_WALLET:
                toggleCheck(view, "unifiedWallet");
                return;
            case ID_MARK_ALL_READ_NOW:
                com.solegram.messenger.SolegramUi.markAllRead(this);
                return;
            case ID_SAVED_IN_MENU:
                toggleCheck(view, "savedInMenu");
                return;
            case ID_FEED_TAB:
                toggleCheck(view, "feedInsteadOfContacts");
                listView.adapter.update(true);
                restartBulletin();
                return;
            case ID_CONTACTS_SWIPE:
                toggleCheck(view, "contactsSwipe");
                return;
            case ID_FEED_RECOMMENDED:
                toggleCheck(view, "feedRecommendations");
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> com.solegram.messenger.FeedController.getInstance(currentAccount).onRecommendationsSwitched());
                break;
            case ID_FEED_SKIP_MUTED:
                toggleCheck(view, "feedSkipMuted");
                com.solegram.messenger.FeedController.getInstance(currentAccount).reload();
                return;
            case ID_FEED_SETTINGS:
                presentFragment(new FeedSettingsActivity());
                return;
            case ID_OPEN_FEED:
                presentFragment(new FeedActivity(new android.os.Bundle()));
                return;
            case ID_JUMP_TO_FIRST:
                toggleCheck(view, "jumpToFirstInMenu");
                return;
            case ID_FORWARD_NO_AUTHOR:
                toggleCheck(view, "forwardWithoutAuthor");
                return;
            case ID_PROFILE_LINKS:
                toggleCheck(view, "profileLinks");
                return;
            case ID_PROFILE_LINKS_EDIT:
                SolegramProfileLinksSheet.show(this);
                return;
            case ID_SHOW_DC:
                toggleCheck(view, "showDcInProfile");
                return;
            case ID_FREE_TRANSLATE:
                toggleCheck(view, "freeTranslate");
                listView.adapter.update(true);
                return;
            case ID_AUTO_TRANSLATE:
                toggleCheck(view, "autoTranslate");
                return;
            case ID_TRANSLATE_TO:
                showTranslateTargetPicker();
                return;
            case ID_DONT_TRANSLATE:
                presentFragment(new org.telegram.ui.RestrictedLanguagesSelectActivity());
                return;

            // ghost
            case ID_GHOST_MASTER: {
                boolean enable = !SolegramConfig.isGhostModeActive();
                SolegramConfig.setGhostMode(enable);
                if (view instanceof TextCheckCell) {
                    TextCheckCell cell = (TextCheckCell) view;
                    cell.setChecked(enable);
                    cell.setBackgroundColorAnimated(enable, Theme.getColor(enable ? Theme.key_windowBackgroundChecked : Theme.key_windowBackgroundUnchecked));
                }
                listView.adapter.update(true);
                return;
            }
            case ID_GHOST_TYPING:
                toggleCheck(view, "ghostNoTyping");
                listView.adapter.update(true);
                return;
            case ID_GHOST_READ:
                toggleCheck(view, "ghostNoRead");
                listView.adapter.update(true);
                return;
            case ID_GHOST_READ_INTERACT:
                toggleCheck(view, "ghostReadOnInteract");
                return;
            case ID_GHOST_OFFLINE:
                toggleCheck(view, "ghostOffline");
                GhostMode.onGhostModeChanged();
                listView.adapter.update(true);
                return;
            case ID_GHOST_STORIES:
                toggleCheck(view, "ghostNoStoryRead");
                listView.adapter.update(true);
                return;
            case ID_GHOST_MENU:
                toggleCheck(view, "ghostInDrawer");
                return;
            case ID_SAVE_DELETED:
                toggleCheck(view, "saveDeletedMessages");
                redrawEverything();
                return;
            case ID_SAVE_EDITS:
                toggleCheck(view, "saveEditsHistory");
                return;
            case ID_CLEAR_VAULT:
                confirm(getString(R.string.SG_ClearVault), getString(R.string.SG_ClearVaultConfirm), getString(R.string.Clear), () -> MessageVault.clearAll(() -> {
                    listView.adapter.update(true);
                    redrawEverything();
                }));
                return;

            // general
            case ID_BACKGROUND:
                toggleCheck(view, "backgroundConnection");
                BackgroundConnection.start(ApplicationLoader.applicationContext);
                BackgroundConnection.applyPushConnection();
                return;
            case ID_BATTERY:
                openBatterySettings();
                return;
            case ID_CONFIRM_CALLS:
                toggleCheck(view, "confirmCalls");
                return;
            case ID_PROXIMITY:
                toggleCheck(view, "disableProximitySensor");
                return;
            case ID_NO_VIBRATION:
                toggleCheck(view, "disableVibration");
                com.solegram.messenger.Solegram.applyVibrationSetting();
                return;
            case ID_ADD_ACCOUNT: {
                final int slot = org.telegram.messenger.UserConfig.getFreeAccountSlot();
                if (slot >= 0) {
                    presentFragment(new org.telegram.ui.LoginActivity(slot));
                } else {
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.info, getString(R.string.SG_AccountsInfo)).show();
                }
                return;
            }
            case ID_HIDE_PREMIUM:
                toggleCheck(view, "hidePremiumSettings");
                return;
            case ID_PREMIUM_NAGS:
                toggleCheck(view, "hidePremiumNags");
                return;
            case ID_VOICE_PREVIEW:
                toggleCheck(view, "voicePreview");
                return;
            case ID_VOICE_EFFECTS:
                toggleCheck(view, "voiceEffects");
                return;
            case ID_ROUND_EDITOR:
                toggleCheck(view, "roundEditor");
                return;
            case ID_MENTION_CARDS:
            case ID_MENTION_CARDS_SHORT:
            case ID_MENTION_CARDS_OFF:
                if (item.id != ID_MENTION_CARDS_OFF) {
                    SolegramConfig.putBoolean("mentionCardsShort", item.id == ID_MENTION_CARDS_SHORT);
                }
                SolegramConfig.putBoolean("mentionCards", item.id != ID_MENTION_CARDS_OFF);
                listView.adapter.update(true);
                relayoutMentions();
                redrawEverything();
                return;
            case ID_FREE_TRANSCRIBE:
                toggleCheck(view, "freeTranscribe");
                return;
            case ID_PREMIUM_STICKERS: {
                final boolean on = !com.solegram.messenger.SolegramPremiumStickers.enabled();
                SolegramConfig.prefs().edit().putBoolean("premiumStickersShare", on).apply();
                if (view instanceof org.telegram.ui.Cells.TextCheckCell) {
                    ((org.telegram.ui.Cells.TextCheckCell) view).setChecked(on);
                } else if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
                return;
            }
            case ID_HIDE_GIFTS:
                toggleCheck(view, "hideGiftButtons");
                return;

            // updates
            case ID_CHECK_UPDATE: {
                UpdateController uc = UpdateController.getInstance();
                if (uc.hasPendingUpdate()) {
                    uc.showUpdateSheet(this);
                } else {
                    uc.checkNow(this, true);
                    listView.adapter.update(true);
                }
                return;
            }
            case ID_AUTO_UPDATE: {
                final boolean on = SolegramConfig.autoUpdateMode == SolegramConfig.AUTO_UPDATE_OFF;
                SolegramConfig.putInt("autoUpdateMode", on ? SolegramConfig.AUTO_UPDATE_NOTIFY : SolegramConfig.AUTO_UPDATE_OFF);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(on);
                } else if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(on);
                }
                item.setChecked(on);
                com.solegram.messenger.updater.AutoUpdater.onSettingsChanged();
                return;
            }
            case ID_UPDATE_BROWSER:
                UpdateController.getInstance().openInBrowser(getParentActivity());
                return;
            case ID_BETA_CODE:
                askBetaCode();
                return;
            case ID_CARD_PAGE:
                // one place for the whole profile's look: Telegram's profile customization with Solegram's parts in it
                presentFragment(new org.telegram.ui.PeerColorActivity(0).startOnProfile());
                return;
            case ID_CARD_SHOW_OTHERS:
                toggleCheck(view, "profileCards");
                return;
            case ID_CLOUD:
                syncCloudNow();
                return;
            case ID_GIFTS_ORBIT:
                toggleCheck(view, "profileGiftsOrbit");
                return;
            case ID_TEST_GIFTS:
                toggleCheck(view, "devTestGifts");
                return;
            case ID_TEST_GIFTS_PICK:
                SolegramTestGiftsSheet.show(this);
                return;
            case ID_MAP_ENGINE: {
                final String[] names = new String[3];
                for (int i = 0; i < names.length; i++) {
                    names[i] = com.solegram.messenger.maps.SolegramMaps.engineName(i);
                }
                showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_MapEngine), SolegramConfig.mapEngine, (d, which) -> {
                    SolegramConfig.putInt("mapEngine", which);
                    listView.adapter.update(true);
                }));
                return;
            }
            case ID_MAPS_NAV: {
                final String[] names = new String[com.solegram.messenger.maps.SolegramMaps.NAV_COUNT];
                for (int i = 0; i < names.length; i++) {
                    names[i] = com.solegram.messenger.maps.SolegramMaps.navName(i)
                        + (com.solegram.messenger.maps.SolegramMaps.installed(i) ? "" : " · " + getString(R.string.SG_MapsNotInstalled));
                }
                showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_MapsNavApp), SolegramConfig.mapsNavApp, (d, which) -> {
                    SolegramConfig.putInt("mapsNavApp", which);
                    listView.adapter.update(true);
                }));
                return;
            }
            case ID_BETA_ON: {
                final boolean on = !SolegramConfig.betaUpdates;
                SolegramConfig.putBoolean("betaUpdates", on);
                if (on) {
                    UpdateController.getInstance().checkNow(null, false);
                }
                listView.adapter.update(true);
                return;
            }
            case ID_BETA_LEAVE: {
                AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
                builder.setTitle(getString(R.string.SG_BetaLeave));
                builder.setMessage(getString(R.string.SG_BetaLeaveConfirm));
                builder.setPositiveButton(getString(R.string.SG_BetaLeave), (d, w) -> {
                    com.solegram.messenger.updater.BetaChannel.setCode("");
                    listView.adapter.update(true);
                });
                builder.setNegativeButton(getString(R.string.Cancel), null);
                AlertDialog dialog = builder.create();
                showDialog(dialog);
                final android.view.View button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
                if (button instanceof TextView) {
                    ((TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
                }
                return;
            }
            case ID_UPDATE_CHANNEL:
                askUpdateChannel();
                return;
            case ID_UPDATE_SOURCE: {
                String[] names = {getString(R.string.SG_UpdateSourceGithub), getString(R.string.SG_UpdateSourceTelegram)};
                showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_UpdateSource), SolegramConfig.updateSource, (d, which) -> {
                    SolegramConfig.putInt("updateSource", which);
                    listView.adapter.update(true);
                }));
                return;
            }
            case ID_UPDATE_REPO:
                askText(getString(R.string.SG_UpdateRepo), getString(R.string.SG_UpdateRepoInfo), SolegramConfig.getUpdateRepo(), Solegram.GITHUB_REPO, text -> {
                    SolegramConfig.putString("updateRepo", text);
                    listView.adapter.update(true);
                });
                return;

            // about
            case ID_CHANNEL:
                Browser.openUrl(getParentActivity(), "https://t.me/" + SolegramConfig.getUpdateChannel());
                return;
            case ID_GITHUB:
                Browser.openUrl(getParentActivity(), "https://github.com/" + SolegramConfig.getUpdateRepo());
                return;
            case ID_SOURCE:
                Browser.openUrl(getParentActivity(), Solegram.SOURCE_URL);
                return;
            case ID_LICENSE:
                Browser.openUrl(getParentActivity(), "https://www.gnu.org/licenses/old-licenses/gpl-2.0.html");
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_CLOUD) {
            // a report for support: checks the server now and copies what it found
            BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.forward, getString(R.string.SG_CloudChecking)).show();
            com.solegram.messenger.SolegramCloud.diagnostics(currentAccount, report -> {
                AndroidUtilities.addToClipboard(report);
                if (fragmentView != null && !isFinishing()) {
                    BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.copy, getString(R.string.SG_CloudReportCopied)).show();
                }
            });
            return true;
        }
        return false;
    }

    // region helpers

    /**
     * A New Year switch was tapped: the switch itself moves (its liquid glass animation, as every other switch here);
     * when the main switch adds or removes rows, the list changes only after the switch has moved.
     */
    private void sgNewYearSwitch(View view, boolean value, boolean relist) {
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        } else if (view instanceof NotificationsCheckCell) {
            ((NotificationsCheckCell) view).setChecked(value);
        }
        redrawEverything();
        if (relist) {
            AndroidUtilities.runOnUIThread(() -> {
                if (listView != null && listView.adapter != null) {
                    listView.adapter.update(true);
                }
            }, 260);
        }
    }

    /** A New Year switch changed: the page shows it, the bar and the logos redraw. */
    private void sgNewYearChanged() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
        redrawEverything();
    }

    private void toggleCheck(View view, String key) {
        boolean value = SolegramConfig.toggle(key);
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        } else if (view instanceof NotificationsCheckCell) {
            ((NotificationsCheckCell) view).setChecked(value);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, key);
    }

    /** Same as the text size slider in Telegram's chat settings. */
    private static void applyMessageTextSize(int size) {
        org.telegram.messenger.SharedConfig.fontSize = size;
        org.telegram.messenger.SharedConfig.fontSizeIsDefault = false;
        ApplicationLoader.applicationContext.getSharedPreferences("mainconfig", Activity.MODE_PRIVATE).edit().putInt("fons_size", size).apply();
        Theme.createCommonMessageResources();
        redrawEverything();
    }

    /** Same as the corner radius slider in Telegram's chat settings. */
    private static void applyBubbleRadius(int radius) {
        org.telegram.messenger.SharedConfig.bubbleRadius = radius;
        org.telegram.messenger.MessagesController.getGlobalMainSettings().edit().putInt("bubbleRadius", radius).apply();
        redrawEverything();
    }

    /** Solegram Studio changed a look (the avatar shape): the picker and the rows show it now. */
    public void solegramStudioRefresh() {
        if (avatarShapePicker != null) {
            avatarShapePicker.refresh();
        }
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    /** Open chats lay their mention cards out again: in this window's layout and in the other panes (a tablet, landscape). */
    private void relayoutMentions() {
        final java.util.LinkedHashSet<org.telegram.ui.ActionBar.INavigationLayout> layouts = new java.util.LinkedHashSet<>();
        layouts.add(getParentLayout());
        final org.telegram.ui.LaunchActivity launch = org.telegram.ui.LaunchActivity.instance;
        if (launch != null) {
            layouts.add(launch.getActionBarLayout());
            layouts.add(launch.getRightActionBarLayout());
            layouts.add(launch.getLayersActionBarLayout());
        }
        for (org.telegram.ui.ActionBar.INavigationLayout layout : layouts) {
            if (layout == null || layout.getFragmentStack() == null) {
                continue;
            }
            for (org.telegram.ui.ActionBar.BaseFragment f : layout.getFragmentStack()) {
                if (f instanceof org.telegram.ui.ChatActivity) {
                    ((org.telegram.ui.ChatActivity) f).solegramRelayoutMentions();
                }
            }
        }
    }

    /** Forces every visible chat/dialog cell to redraw so appearance options apply instantly. */
    public static void redrawEverything() {
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramSettingsChanged, "redraw");
        for (int a = 0; a < org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (org.telegram.messenger.UserConfig.getInstance(a).isClientActivated()) {
                NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces, org.telegram.messenger.MessagesController.UPDATE_MASK_ALL);
            }
        }
    }

    /** The screen this page is shown inside of (Customization shows Appearance in its own list), or null. */
    private org.telegram.ui.ActionBar.BaseFragment embeddedHost;

    private org.telegram.ui.ActionBar.BaseFragment bulletinHost() {
        return embeddedHost != null ? embeddedHost : this;
    }

    private static String fontValue() {
        if ("system".equals(SolegramConfig.appFont)) {
            return getString(R.string.SG_FontSystem);
        }
        if ("custom".equals(SolegramConfig.appFont) && !TextUtils.isEmpty(SolegramConfig.appFontName)) {
            return SolegramConfig.appFontName;
        }
        if ("flex".equals(SolegramConfig.appFont) && android.os.Build.VERSION.SDK_INT >= 26) {
            return "Roboto Flex";
        }
        return "Roboto";
    }

    private void restartBulletin() {
        BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.info, getString(R.string.SG_RestartRequired), getString(R.string.SG_Restart), () -> Solegram.restartApp(getParentActivity())).show();
    }

    private void confirm(String title, String message, String action, Runnable onConfirm) {
        AlertDialog dialog = new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(action, (d, w) -> onConfirm.run())
            .setNegativeButton(getString(R.string.Cancel), null)
            .create();
        showDialog(dialog);
        android.widget.TextView button = (android.widget.TextView) dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button != null) {
            button.setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }

    public static String doubleTapName(int action) {
        switch (action) {
            case SolegramConfig.DoubleTap.REPLY:
                return getString(R.string.Reply);
            case SolegramConfig.DoubleTap.COPY:
                return getString(R.string.Copy);
            case SolegramConfig.DoubleTap.FORWARD:
                return getString(R.string.Forward);
            case SolegramConfig.DoubleTap.EDIT:
                return getString(R.string.Edit);
            case SolegramConfig.DoubleTap.SAVE:
                return getString(R.string.SG_SaveToSaved);
            case SolegramConfig.DoubleTap.DELETE:
                return getString(R.string.Delete);
            case SolegramConfig.DoubleTap.NONE:
                return getString(R.string.SG_Nothing);
            default:
                return getString(R.string.SG_Reaction);
        }
    }

    private void showDoubleTapSelector() {
        String[] names = new String[SolegramConfig.DoubleTap.NONE + 1];
        for (int i = 0; i < names.length; i++) {
            names[i] = doubleTapName(i);
        }
        showDialog(org.telegram.ui.Components.AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.SG_DoubleTap), SolegramConfig.doubleTapAction, (d, which) -> {
            SolegramConfig.putInt("doubleTapAction", which);
            listView.adapter.update(true);
        }));
    }

    private void askUpdateChannel() {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        org.telegram.ui.Components.EditTextBoldCursor field = new org.telegram.ui.Components.EditTextBoldCursor(ctx);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintText("@username");
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setText("@" + SolegramConfig.getUpdateChannel());
        field.setSingleLine(true);
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        field.setBackground(null);
        FrameLayout container = new FrameLayout(ctx);
        container.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.TOP, 24, 8, 24, 8));
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, getResourceProvider());
        builder.setTitle(getString(R.string.SG_UpdateChannel));
        builder.setMessage(getString(R.string.SG_UpdateChannelInfo));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (d, w) -> {
            String text = field.getText() == null ? "" : field.getText().toString().trim();
            SolegramConfig.putString("updateChannel", text);
            listView.adapter.update(true);
        });
        builder.setNeutralButton(getString(R.string.SG_Default), (d, w) -> {
            SolegramConfig.putString("updateChannel", "");
            listView.adapter.update(true);
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private boolean isIgnoringBatteryOptimizations() {
        try {
            PowerManager pm = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(ApplicationLoader.applicationContext.getPackageName());
        } catch (Throwable e) {
            return false;
        }
    }

    private void openBatterySettings() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        try {
            Intent intent;
            if (!isIgnoringBatteryOptimizations()) {
                intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + activity.getPackageName()));
            } else {
                intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            }
            activity.startActivity(intent);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** The look as a theme file, sent to a chat picked here (the receiver taps it to see and put it on). */
    private void shareTheme() {
        final TLGen_User me = getUserConfig().getCurrentUser();
        final String suggested = LocaleController.formatString(R.string.SG_ThemeShareDefaultName,
            me != null ? org.telegram.messenger.UserObject.getFirstName(me) : "Solegram");
        askText(getString(R.string.SG_ThemeShareSend), getString(R.string.SG_ThemeShareNameInfo), suggested, getString(R.string.SG_ThemeShareNameHint), name -> {
            final File file = com.solegram.messenger.SolegramThemeShare.exportFile(TextUtils.isEmpty(name) ? suggested : name.trim());
            if (file == null) {
                BulletinFactory.of(bulletinHost()).createErrorBulletin(getString(R.string.UnknownError)).show();
                return;
            }
            final android.os.Bundle args = new android.os.Bundle();
            args.putBoolean("onlySelect", true);
            args.putInt("dialogsType", org.telegram.ui.DialogsActivity.DIALOGS_TYPE_FORWARD);
            args.putBoolean("allowGlobalSearch", false);
            final org.telegram.ui.DialogsActivity picker = new org.telegram.ui.DialogsActivity(args);
            picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                if (dids != null) {
                    for (int i = 0; i < dids.size(); i++) {
                        org.telegram.messenger.SendMessagesHelper.prepareSendingDocument(org.telegram.messenger.AccountInstance.getInstance(currentAccount),
                            file.getAbsolutePath(), file.getAbsolutePath(), null, null, com.solegram.messenger.SolegramThemeShare.MIME,
                            dids.get(i).dialogId, null, null, null, null, null, notify, scheduleDate, null, null, false);
                    }
                }
                fragment.finishFragment();
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.forward, getString(R.string.SG_ThemeShareSent)).show();
                return true;
            });
            presentFragment(picker);
        });
    }

    private void exportSettings() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        try {
            File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), "solegram");
            dir.mkdirs();
            File file = new File(dir, "solegram-settings.json");
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(SolegramConfig.exportToJson().getBytes(StandardCharsets.UTF_8));
            }
            Uri uri = androidx.core.content.FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, getString(R.string.SG_ExportSettings)));
        } catch (Throwable e) {
            FileLog.e(e);
            BulletinFactory.of(bulletinHost()).createErrorBulletin(e.getMessage()).show();
        }
    }

    private static final int REQUEST_IMPORT = 0x5051;

    private void importSettings() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_IMPORT || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        try (java.io.InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(data.getData())) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while (in != null && (r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                if (out.size() > 1024 * 1024) {
                    // a settings file is a few kilobytes: a huge file is not one
                    break;
                }
            }
            int count = out.size() > 1024 * 1024 ? -1 : SolegramConfig.importFromJson(out.toString("UTF-8"));
            if (count < 0) {
                BulletinFactory.of(bulletinHost()).createErrorBulletin(getString(R.string.SG_ImportFailed)).show();
            } else {
                listView.adapter.update(true);
                BulletinFactory.of(bulletinHost()).createSimpleBulletin(R.raw.done, LocaleController.formatString(R.string.SG_Imported, count), getString(R.string.SG_Restart), () -> Solegram.restartApp(getParentActivity())).show();
            }
        } catch (Throwable e) {
            FileLog.e(e);
            BulletinFactory.of(bulletinHost()).createErrorBulletin(getString(R.string.SG_ImportFailed)).show();
        }
    }

    private View headerView;

    /** One banner per page: the Updates page refreshes several times a second while a download runs. */
    private View headerView() {
        if (headerView == null) {
            headerView = createHeaderView(getContext());
        }
        return headerView;
    }

    /** Logo, name and version over the flowing theme-colour haze; only on the Updates and About pages. */
    public static View createHeaderView(Context context) {
        // the hero shows the app icon the user picked for the launcher
        int bg = R.drawable.sg_icon_bg_sunset, fg = R.drawable.sg_icon_fg_sunset;
        for (org.telegram.ui.LauncherIconController.LauncherIcon icon : org.telegram.ui.LauncherIconController.LauncherIcon.values()) {
            if (org.telegram.ui.LauncherIconController.isEnabled(icon)) {
                bg = icon.background;
                fg = icon.foreground;
                break;
            }
        }
        return new SolegramFlowHeader(context, Solegram.NAME,
            LocaleController.formatString(R.string.SG_VersionLine, Solegram.getVersionName(), Solegram.getBuild(), org.telegram.messenger.BuildConfig.BUILD_VERSION_STRING),
            bg, fg);
    }

    // Apple HIG system colors (light, dark): tiles read as one family in both themes.
    private static final int[] TILE_INDIGO = {0xFF5856D6, 0xFF5E5CE6};
    private static final int[] TILE_GREEN = {0xFF34C759, 0xFF30D158};
    private static final int[] TILE_PURPLE = {0xFFAF52DE, 0xFFBF5AF2};
    private static final int[] TILE_GRAY = {0xFF8E8E93, 0xFF8E8E93};
    private static final int[] TILE_ORANGE = {0xFFFF9500, 0xFFFF9F0A};
    private static final int[] TILE_BLUE = {0xFF007AFF, 0xFF0A84FF};
    private static final int[] TILE_TEAL = {0xFF30B0C7, 0xFF40C8E0};
    private static final int[] TILE_CYAN = {0xFF32ADE6, 0xFF64D2FF};
    private static final int[] TILE_YELLOW = {0xFFFFB800, 0xFFFFC70A};
    private static final int[] TILE_RED = {0xFFFF3B30, 0xFFFF453A};
    private static final int[] TILE_PINK = {0xFFFF2D55, 0xFFFF375F};

    /** Colored rounded tile behind the row icon: a lighter top fading into the system color. */
    private UItem tile(UItem item, int[] color) {
        final int base = Theme.isCurrentThemeDark() ? color[1] : color[0];
        return item.setIconTile(androidx.core.graphics.ColorUtils.blendARGB(base, 0xFFFFFFFF, 0.18f), base);
    }

    // endregion
}
