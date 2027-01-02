/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.plugins;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.solegram.messenger.SolegramConfig;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Plugin manager compatible with the exteraGram / AyuGram plugin format (single .plugin / .py file
 * with top-level metadata and a BasePlugin subclass). The code execution itself is delegated to a
 * {@link PluginEngine}; this class owns state, persistence, the hook registry and dispatching.
 */
public class PluginsController {

    public static final String APP_EVENT_START = "START";
    public static final String APP_EVENT_STOP = "STOP";
    public static final String APP_EVENT_PAUSE = "PAUSE";
    public static final String APP_EVENT_RESUME = "RESUME";

    public static final DispatchQueue pluginsQueue = new DispatchQueue("pluginsQueue");

    private static volatile PluginsController instance;
    private static volatile PluginEngine engine;

    private static volatile boolean hasHooks;
    private static volatile boolean hasSendHooks;
    private static volatile boolean hasUpdatesHooks;

    private final Map<String, PluginMeta> plugins = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Object hooksLock = new Object();
    /** pluginId -> hook registrations */
    private final Map<String, List<HookEntry>> hooksByPlugin = new HashMap<>();
    /** Immutable view of the request/update hooks; swapped atomically so readers never mix old and new state. */
    private static final class HookSnapshot {
        final Map<String, List<HookEntry>> exact;
        final List<HookEntry> substring;
        final ConcurrentHashMap<String, List<HookEntry>> resolved = new ConcurrentHashMap<>();

        HookSnapshot(Map<String, List<HookEntry>> exact, List<HookEntry> substring) {
            this.exact = exact;
            this.substring = substring;
        }
    }

    private volatile HookSnapshot hookSnapshot = new HookSnapshot(Collections.emptyMap(), Collections.emptyList());
    /** Send-message hooks sorted by priority; replaced as a whole, never mutated in place. */
    private volatile List<HookEntry> sendHooks = Collections.emptyList();
    private final CopyOnWriteArrayList<String> updatesHookPlugins = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<PluginMenuItem> menuItems = new CopyOnWriteArrayList<>();

    private volatile boolean started;
    private volatile boolean engineFailed;
    private volatile String engineError;

    private static final class HookEntry {
        final String pluginId;
        final String name;
        /** As the plugin wrote it (an old class name perhaps): its hook is called with this one. */
        final String asked;
        final boolean substring;
        final int priority;

        HookEntry(String pluginId, String name, boolean substring, int priority) {
            this.pluginId = pluginId;
            this.asked = name;
            this.name = substring ? name : TlNames.current(name);
            this.substring = substring;
            this.priority = priority;
        }

        /** Whether it catches {@code name}, by the name it has now or had before. */
        boolean catches(String name) {
            if (!substring) {
                return this.name.equals(name);
            }
            final String old = TlNames.old(name);
            return name.contains(this.name) || old != null && old.contains(this.name);
        }

        String nameFor(String name) {
            if (!substring) {
                return asked;
            }
            final String old = TlNames.old(name);
            return old == null || name.contains(this.name) ? name : old;
        }
    }

    public static PluginsController getInstance() {
        if (instance == null) {
            synchronized (PluginsController.class) {
                if (instance == null) {
                    instance = new PluginsController();
                }
            }
        }
        return instance;
    }

    public static void setEngine(PluginEngine pluginEngine) {
        engine = pluginEngine;
    }

    public static PluginEngine getEngine() {
        return engine;
    }

    public static boolean isEngineAvailable() {
        return engine != null;
    }

    public static boolean hasRequestHooks() {
        return hasHooks;
    }

    public static boolean hasUpdateHooks() {
        return hasHooks || hasUpdatesHooks;
    }

    public static boolean hasSendMessageHooks() {
        return hasSendHooks;
    }

    // region Files & preferences

    public static File getPluginsDir() {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "plugins");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static SharedPreferences statePrefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("solegram_plugins", Context.MODE_PRIVATE);
    }

    private static SharedPreferences settingsPrefs(String pluginId) {
        return ApplicationLoader.applicationContext.getSharedPreferences("solegram_plugin_" + pluginId, Context.MODE_PRIVATE);
    }

    public boolean isEnabledInPrefs(String pluginId) {
        return statePrefs().getBoolean("enabled_" + pluginId, true);
    }

    /**
     * A plugin's settings are its own: a call made while another plugin's code runs (by its Python frames) is refused.
     * The Python SDK checks the same (plugin_settings), this holds for a plugin that reached the class another way.
     */
    private static boolean otherPluginsSettings(String pluginId, String what) {
        final String plugin;
        try {
            plugin = PluginRuntimeGuard.callingPlugin();
        } catch (Throwable e) {
            return false;
        }
        if (plugin == null || plugin.equals(pluginId)) {
            return false;
        }
        PluginRuntimeGuard.onBlockedHook("PluginsController." + what + " of another plugin");
        return true;
    }

    /** Raw JSON-encoded setting value, or null. Used by the Python SDK (plugin_settings). */
    public static String getSettingJson(String pluginId, String key) {
        if (otherPluginsSettings(pluginId, "getSettingJson")) {
            return null;
        }
        return settingsPrefs(pluginId).getString(key, null);
    }

    public static void setSettingJson(String pluginId, String key, String json) {
        if (otherPluginsSettings(pluginId, "setSettingJson")) {
            return;
        }
        SharedPreferences.Editor e = settingsPrefs(pluginId).edit();
        if (json == null) {
            e.remove(key);
        } else {
            e.putString(key, json);
        }
        e.apply();
    }

    /** All settings of a plugin as a JSON object {key: json-value-string}. */
    public static String getAllSettingsJson(String pluginId) {
        if (otherPluginsSettings(pluginId, "getAllSettingsJson")) {
            return "{}";
        }
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, ?> entry : settingsPrefs(pluginId).getAll().entrySet()) {
                obj.put(entry.getKey(), String.valueOf(entry.getValue()));
            }
            return obj.toString();
        } catch (Exception e) {
            FileLog.e(e);
            return "{}";
        }
    }

    public static void clearSettings(String pluginId) {
        if (otherPluginsSettings(pluginId, "clearSettings")) {
            return;
        }
        settingsPrefs(pluginId).edit().clear().apply();
    }

    public static void notifySettingsReload(String pluginId) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramPluginsChanged, pluginId, "settings"));
    }
    // endregion

    // region Lifecycle

    /** Boots the engine and loads enabled plugins in the background. */
    public void init() {
        if (started) {
            return;
        }
        started = true;
        pluginsQueue.postRunnable(() -> {
            scanPlugins();
            if (!SolegramConfig.pluginsEngine || engine == null) {
                return;
            }
            SharedPreferences prefs = statePrefs();
            checkCrashLoop(prefs);
            PluginGuard.refreshBlocklist(false, null);
            if (SolegramConfig.pluginsSafeMode) {
                return;
            }
            boolean anyEnabled = false;
            for (PluginMeta meta : getPlugins()) {
                if (meta.enabled) {
                    anyEnabled = true;
                    break;
                }
            }
            if (!anyEnabled && !SolegramConfig.pluginsDevMode) {
                // The Python runtime is started lazily when a plugin is installed or enabled.
                return;
            }
            if (!startEngine()) {
                return;
            }
            prefs.edit().putBoolean("loading_in_progress", true).commit();
            String lastLoaded = null;
            for (PluginMeta meta : getPlugins()) {
                if (meta.enabled) {
                    // committed before the plugin runs: a crash inside it names the culprit next time
                    prefs.edit().putString("loading_plugin", meta.id).commit();
                    loadInternal(meta);
                    if (meta.loaded) {
                        lastLoaded = meta.id;
                    }
                }
            }
            prefs.edit()
                .putBoolean("loading_in_progress", false)
                .putString("last_loaded_plugin", lastLoaded)
                .putBoolean("boot_window", lastLoaded != null)
                .putLong("boot_time", System.currentTimeMillis())
                .putBoolean("crashed", false)
                .commit();
            if (lastLoaded != null) {
                watchStartup();
            }
            dispatchAppEvent(APP_EVENT_START);
        });
    }

    public boolean wasSafeModeEnabledAutomatically() {
        return statePrefs().getBoolean("safe_mode_auto", false);
    }

    public void clearAutoSafeModeFlag() {
        statePrefs().edit().remove("safe_mode_auto").remove("safe_mode_plugin").remove("safe_mode_reason").apply();
    }

    public static final int SAFE_MODE_CRASH_WHILE_LOADING = 1;
    public static final int SAFE_MODE_CRASH_LOOP = 2;

    /** Plugin that was loading (or loaded last) when the crash that turned safe mode on happened, or null. */
    public String getSafeModePlugin() {
        return statePrefs().getString("safe_mode_plugin", null);
    }

    /** SAFE_MODE_CRASH_*, or 0 when safe mode was not turned on automatically. */
    public int getSafeModeReason() {
        return statePrefs().getInt("safe_mode_reason", 0);
    }

    // region Crash-loop protection
    // A start that crashes while loading a plugin turns safe mode on at once. A start that crashes within
    // STABLE_AFTER of loading plugins is a strike; two strikes in a row turn safe mode on as well.

    private static final long STABLE_AFTER = 20_000;
    private static final int STRIKES_FOR_SAFE_MODE = 2;
    private static volatile boolean crashHandlerInstalled;

    private void checkCrashLoop(SharedPreferences prefs) {
        if (prefs.getBoolean("loading_in_progress", false)) {
            FileLog.e("Solegram: previous plugin load did not finish, enabling safe mode");
            enterSafeMode(prefs, prefs.getString("loading_plugin", null), SAFE_MODE_CRASH_WHILE_LOADING);
            return;
        }
        if (!prefs.getBoolean("boot_window", false)) {
            return;
        }
        // the previous start loaded plugins and ended before it was stable: count it only if it really crashed
        boolean crashed = prefs.getBoolean("crashed", false) || PluginGuard.lastExitWasCrash(prefs.getLong("boot_time", 0));
        int strikes = crashed ? prefs.getInt("crash_strikes", 0) + 1 : 0;
        prefs.edit().putInt("crash_strikes", strikes).putBoolean("boot_window", false).putBoolean("crashed", false).commit();
        if (strikes >= STRIKES_FOR_SAFE_MODE) {
            FileLog.e("Solegram: " + strikes + " crashes in a row after loading plugins, enabling safe mode");
            enterSafeMode(prefs, prefs.getString("last_loaded_plugin", null), SAFE_MODE_CRASH_LOOP);
        }
    }

    private void enterSafeMode(SharedPreferences prefs, String pluginId, int reason) {
        SolegramConfig.putBoolean("pluginsSafeMode", true);
        SharedPreferences.Editor e = prefs.edit()
            .putBoolean("loading_in_progress", false)
            .putBoolean("boot_window", false)
            .putInt("crash_strikes", 0)
            .putBoolean("safe_mode_auto", true)
            .putInt("safe_mode_reason", reason);
        if (pluginId != null) {
            e.putString("safe_mode_plugin", pluginId);
        } else {
            e.remove("safe_mode_plugin");
        }
        e.commit();
        // the plugins page explains which plugin and offers to turn it off
        AndroidUtilities.runOnUIThread(com.solegram.messenger.ui.PluginSecuritySheet::showSafeModeNotice, 2500);
    }

    /** Marks crashes during the first seconds after plugins loaded, then declares the start stable. */
    private void watchStartup() {
        if (!crashHandlerInstalled) {
            crashHandlerInstalled = true;
            final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                try {
                    SharedPreferences prefs = statePrefs();
                    if (prefs.getBoolean("boot_window", false)) {
                        prefs.edit().putBoolean("crashed", true).commit();
                    }
                } catch (Throwable ignore) {
                }
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                }
            });
        }
        pluginsQueue.postRunnable(() -> statePrefs().edit().putBoolean("boot_window", false).putInt("crash_strikes", 0).apply(), STABLE_AFTER);
    }
    // endregion

    private boolean startEngine() {
        if (engineFailed) {
            return false;
        }
        try {
            engine.start();
            return true;
        } catch (Throwable e) {
            FileLog.e(e);
            engineFailed = true;
            engineError = e.getMessage();
            return false;
        }
    }

    public String getEngineError() {
        return engineError;
    }

    public boolean isEngineRunning() {
        return engine != null && !engineFailed && SolegramConfig.pluginsEngine && !SolegramConfig.pluginsSafeMode;
    }

    private void scanPlugins() {
        // before the integrity check, plugins that were on had been accepted without a stored hash: they are
        // trusted once, as they are now
        final boolean integrityMigrated = statePrefs().getBoolean("integrity_v1", false);
        if (!integrityMigrated) {
            statePrefs().edit().putBoolean("integrity_v1", true).apply();
        }
        File[] files = getPluginsDir().listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName();
            if (name.startsWith(".incoming-") && f.isFile()) {
                // a copy of an archive whose install was cut off (the app was killed): never installed
                f.delete();
                continue;
            }
            // installed Elyx archives are <id>.elyx; dot-files are temporary copies of an install in progress
            if (!f.isFile() || name.startsWith(".") || !(name.endsWith(".py") || name.endsWith(".plugin") || name.endsWith(ElyxArchive.INSTALLED_EXT))) {
                continue;
            }
            try {
                PluginMeta meta = readMetadata(f);
                if (meta == null || !meta.isIdValid()) {
                    continue;
                }
                meta.enabled = isEnabledInPrefs(meta.id);
                updateReport(meta, false);
                if (!integrityMigrated && meta.enabled && meta.report != null && !PluginGuard.isReviewed(meta.id, meta.report.sha256)) {
                    PluginGuard.markReviewed(meta.id, meta.report.sha256);
                }
                meta.blocked = PluginGuard.blockReason(meta.report);
                plugins.put(meta.id, meta);
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
        postChanged(null);
    }

    private PluginMeta readMetadata(File f) throws Exception {
        // by content, not by name: a .plugin (or any name) that is really a zip with a refmap is an Elyx archive
        if (ElyxArchive.isElyxArchive(f)) {
            try {
                // the names only: the security scan and the unpacking read (and check) every byte
                return ElyxArchive.readMeta(f).toMeta(f);
            } catch (ElyxArchive.ElyxException e) {
                throw new Exception(elyxError(e), e);
            }
        }
        PluginMeta meta = PluginMetaParser.parse(f);
        if ((meta == null || meta.id == null) && engine != null) {
            meta = engine.readMetadata(f);
        }
        if (meta != null) {
            meta.file = f;
        }
        return meta;
    }

    public List<PluginMeta> getPlugins() {
        synchronized (plugins) {
            ArrayList<PluginMeta> list = new ArrayList<>(plugins.values());
            Collections.sort(list, (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name != null ? a.name : a.id, b.name != null ? b.name : b.id));
            return list;
        }
    }

    public PluginMeta getPlugin(String id) {
        return plugins.get(id);
    }

    private void loadInternal(PluginMeta meta) {
        if (meta.loaded || engine == null) {
            return;
        }
        if (!passesSecurity(meta)) {
            return;
        }
        try {
            meta.error = null;
            if (meta.requirements != null && !meta.requirements.isEmpty()) {
                String err = engine.installRequirements(meta);
                if (err != null) {
                    meta.error = err;
                    postChanged(meta.id);
                    return;
                }
            }
            if (meta.elyx && meta.sha256 == null) {
                // no report could be made of the archive: nothing to compare the unpacked files with, so nothing runs
                throw new SecurityException(LocaleController.getString(R.string.SG_ElyxChanged));
            }
            if (meta.elyx) {
                // unpacked (again validated) from exactly the archive whose report was accepted: its SHA-256 is checked
                try {
                    meta.elyxRoot = ElyxArchive.extract(meta.file, getPluginsDir(), meta.id, meta.sha256);
                } catch (ElyxArchive.ElyxException e) {
                    throw new Exception(elyxError(e), e);
                }
            }
            // what the plugin may do while it runs: what its accepted report shows (PluginRuntimeGuard)
            PluginRuntimeGuard.register(meta);
            meta.handle = engine.load(meta);
            meta.loaded = true;
            if (meta.elyx) {
                // the new version runs: unpacked copies of older ones are not needed any more
                ElyxArchive.cleanupOld(getPluginsDir(), meta.id, meta.elyxRoot);
            }
        } catch (Throwable e) {
            FileLog.e(e);
            meta.error = describeError(e);
            meta.loaded = false;
            meta.handle = null;
            removeAllFor(meta.id);
            PluginRuntimeGuard.unregister(meta.id);
        }
        postChanged(meta.id);
    }

    // region Security

    /** (Re)computes the security report of the plugin's current file; cheap when the file did not change. */
    private void updateReport(PluginMeta meta, boolean force) {
        if (meta.file == null || !meta.file.exists()) {
            return;
        }
        try {
            PluginSecurity.Report report = PluginGuard.scan(meta.file, force);
            meta.report = report;
            meta.sha256 = report.sha256;
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    /** Checked right before a plugin's code would run: refuses blocklisted and (if so set) dangerous plugins. */
    private boolean passesSecurity(PluginMeta meta) {
        updateReport(meta, false);
        int block = PluginGuard.blockReason(meta.report);
        // the file must be the one the user accepted (by its SHA-256): a plugin changed on disk since (by another
        // plugin, by anything) does not run until the user has looked at it again
        if (block == PluginGuard.BLOCK_NONE && meta.report != null && !PluginGuard.isReviewed(meta.id, meta.report.sha256)) {
            block = PluginGuard.BLOCK_CHANGED;
        }
        meta.blocked = block;
        if (block == PluginGuard.BLOCK_NONE) {
            return true;
        }
        // refused plugins stay off until the user decides otherwise
        boolean wasEnabled = meta.enabled;
        meta.enabled = false;
        statePrefs().edit().putBoolean("enabled_" + meta.id, false).apply();
        postChanged(meta.id);
        if (wasEnabled) {
            String name = meta.name != null ? meta.name : meta.id;
            final int reason = block;
            AndroidUtilities.runOnUIThread(() -> com.solegram.messenger.ui.PluginSecuritySheet.showRefusedNotice(name, reason));
        }
        return false;
    }

    /** The blocklist changed: installed plugins that are now on it are stopped and turned off. */
    void onBlocklistUpdated() {
        pluginsQueue.postRunnable(() -> {
            for (PluginMeta meta : getPlugins()) {
                if (meta.sha256 == null || !PluginGuard.isBlocklisted(meta.sha256)) {
                    if (meta.blocked == PluginGuard.BLOCK_LIST) {
                        meta.blocked = PluginGuard.blockReason(meta.report);
                        postChanged(meta.id);
                    }
                    continue;
                }
                meta.blocked = PluginGuard.BLOCK_LIST;
                boolean wasEnabled = meta.enabled;
                unloadInternal(meta);
                meta.enabled = false;
                statePrefs().edit().putBoolean("enabled_" + meta.id, false).apply();
                postChanged(meta.id);
                if (wasEnabled) {
                    String name = meta.name != null ? meta.name : meta.id;
                    AndroidUtilities.runOnUIThread(() -> com.solegram.messenger.ui.PluginSecuritySheet.showRefusedNotice(name, PluginGuard.BLOCK_LIST));
                }
            }
        });
    }

    /**
     * Installing, deleting, enabling plugins or changing the protection: only the user (the app's own screens), never a
     * plugin. The Python guard keeps plugins away from these methods too, but a plugin that reached the real class
     * (an SDK module's reference, reflection) would get here; this check is in Java, on the calling thread's frames.
     * The dev server's connection the user allowed (developer mode) is the one exception.
     */
    private static boolean refusedForPlugin(String what) {
        if (PluginDevGate.isDevThread()) {
            return false; // the dev server's own connection, allowed by the user (not any plugin while dev mode is on)
        }
        final String plugin;
        try {
            plugin = PluginRuntimeGuard.callingPlugin();
        } catch (Throwable e) {
            return false;
        }
        if (plugin == null) {
            return false;
        }
        PluginRuntimeGuard.onBlockedHook("PluginsController." + what);
        return true;
    }

    /** "Block dangerous plugins" changed: running plugins that are now refused are stopped and turned off. */
    public void applySecurityPolicy() {
        if (refusedForPlugin("applySecurityPolicy")) {
            return;
        }
        pluginsQueue.postRunnable(() -> {
            for (PluginMeta meta : getPlugins()) {
                meta.blocked = PluginGuard.blockReason(meta.report);
                if (meta.blocked != PluginGuard.BLOCK_NONE && meta.enabled) {
                    unloadInternal(meta);
                    passesSecurity(meta);
                } else if (meta.enabled && meta.blocked == PluginGuard.BLOCK_NONE) {
                    // the strict check switched: a running plugin gets its run-time rights anew
                    PluginRuntimeGuard.register(meta);
                }
            }
            postChanged(null);
        });
    }

    public interface RescanCallback {
        void onResult(PluginMeta meta);
    }

    /** "Check again": analyzes the file anew and downloads the blocklist now. Callback on the UI thread. */
    public void rescan(String id, RescanCallback callback) {
        if (refusedForPlugin("rescan")) {
            return;
        }
        PluginMeta meta = plugins.get(id);
        if (meta == null) {
            return;
        }
        PluginGuard.runInBackground(() -> {
            updateReport(meta, true);
            // loads the cached list here, so the check below on the UI thread reads no file
            PluginGuard.blockReason(meta.report);
            PluginGuard.refreshBlocklist(true, () -> {
                meta.blocked = PluginGuard.blockReason(meta.report);
                if (meta.blocked == PluginGuard.BLOCK_LIST && meta.enabled) {
                    setEnabled(meta.id, false);
                }
                postChanged(meta.id);
                callback.onResult(meta);
            });
        });
    }
    // endregion

    private void unloadInternal(PluginMeta meta) {
        if (!meta.loaded) {
            return;
        }
        // Detach first so network/update threads stop calling into the plugin while it unloads.
        PluginHandle handle = meta.handle;
        removeAllFor(meta.id);
        meta.loaded = false;
        meta.handle = null;
        try {
            if (engine != null) {
                engine.unload(meta, handle);
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        // threads the plugin left behind keep running its code: they get no permissions any more
        PluginRuntimeGuard.unregister(meta.id);
        postChanged(meta.id);
    }

    public void setEnabled(String id, boolean enabled) {
        if (refusedForPlugin("setEnabled")) {
            return;
        }
        PluginMeta meta = plugins.get(id);
        if (meta == null) {
            return;
        }
        meta.enabled = enabled;
        statePrefs().edit().putBoolean("enabled_" + id, enabled).apply();
        pluginsQueue.postRunnable(() -> {
            if (enabled) {
                if (isEngineRunningOrStart()) {
                    loadInternal(meta);
                }
            } else {
                unloadInternal(meta);
            }
        });
    }

    private boolean isEngineRunningOrStart() {
        if (engine == null || !SolegramConfig.pluginsEngine || SolegramConfig.pluginsSafeMode) {
            return false;
        }
        return startEngine();
    }

    public void reloadPlugin(String id) {
        if (refusedForPlugin("reloadPlugin")) {
            return;
        }
        PluginMeta meta = plugins.get(id);
        if (meta == null) {
            return;
        }
        pluginsQueue.postRunnable(() -> {
            unloadInternal(meta);
            try {
                PluginMeta fresh = readMetadata(meta.file);
                if (fresh != null) {
                    copyMeta(fresh, meta);
                }
                updateReport(meta, false);
            } catch (Throwable e) {
                meta.error = describeError(e);
            }
            if (meta.enabled && isEngineRunningOrStart()) {
                loadInternal(meta);
            }
        });
    }

    /** Applies the engine on/off and safe mode switches. */
    public void applyEngineState() {
        pluginsQueue.postRunnable(() -> {
            boolean shouldRun = SolegramConfig.pluginsEngine && !SolegramConfig.pluginsSafeMode;
            for (PluginMeta meta : getPlugins()) {
                if (shouldRun && meta.enabled) {
                    if (isEngineRunningOrStart()) {
                        loadInternal(meta);
                    }
                } else {
                    unloadInternal(meta);
                }
            }
        });
    }

    public interface InstallCallback {
        void onResult(PluginMeta meta, String error);
    }

    /** Reads metadata of a candidate file without installing it. */
    public void inspect(File source, InstallCallback callback) {
        pluginsQueue.postRunnable(() -> {
            PluginMeta meta = null;
            String error = null;
            try {
                meta = readMetadata(source);
                if (meta == null || !meta.isIdValid()) {
                    error = "invalid_id";
                }
            } catch (Throwable e) {
                FileLog.e(e);
                error = describeError(e);
            }
            final PluginMeta m = meta;
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> callback.onResult(m, err));
        });
    }

    /** Copies the plugin into the plugins directory and enables it. */
    public void install(File source, InstallCallback callback) {
        install(source, false, callback);
    }

    /**
     * @param reviewed the user has seen and accepted the security report of this file, so enabling it
     *                 later does not ask again
     */
    public void install(File source, boolean reviewed, InstallCallback callback) {
        if (refusedForPlugin("install")) {
            AndroidUtilities.runOnUIThread(() -> callback.onResult(null, "refused"));
            return;
        }
        pluginsQueue.postRunnable(() -> {
            String error = null;
            PluginMeta meta = null;
            File incoming = null;
            try {
                PluginMeta parsed = readMetadata(source);
                if (parsed == null || !parsed.isIdValid()) {
                    throw new IllegalArgumentException("invalid_id");
                }
                // Solegram: verified before the installed version is touched, whoever asks (UI, dev server, another plugin)
                PluginSecurity.Report report = PluginGuard.scan(source, false);
                if (PluginGuard.isBlocklisted(report.sha256)) {
                    throw new SecurityException(PluginGuard.ERROR_BLOCKLISTED);
                }
                if (SolegramConfig.pluginsBlockDangerous && report.verdict == PluginSecurity.VERDICT_DANGER) {
                    throw new SecurityException(PluginGuard.ERROR_DANGEROUS);
                }
                File target = new File(getPluginsDir(), parsed.elyx ? ElyxArchive.installedName(parsed.id) : parsed.id + ".py");
                if (parsed.elyx) {
                    // copied next to its place first and checked to be the very bytes that were scanned: an archive is
                    // installed as it was reviewed or not at all (the old version stays until then)
                    incoming = new File(getPluginsDir(), ".incoming-" + System.nanoTime() + ElyxArchive.INSTALLED_EXT);
                    copyFile(source, incoming);
                    if (!report.sha256.equals(ElyxArchive.sha256(incoming))) {
                        throw new SecurityException(LocaleController.getString(R.string.SG_ElyxChanged));
                    }
                }
                PluginMeta existing = plugins.get(parsed.id);
                if (existing != null) {
                    unloadInternal(existing);
                    if (existing.file != null && existing.file.exists()) {
                        existing.file.delete();
                    }
                }
                // the same id in another format (a .py replaced by an archive or back): one plugin per id
                for (String ext : new String[]{".py", ".plugin", ElyxArchive.INSTALLED_EXT}) {
                    File other = new File(getPluginsDir(), parsed.id + ext);
                    if (!other.equals(target) && other.exists()) {
                        other.delete();
                    }
                }
                ElyxArchive.deleteAll(getPluginsDir(), parsed.id);
                if (incoming != null) {
                    if (!incoming.renameTo(target)) {
                        target.delete();
                        if (!incoming.renameTo(target)) {
                            throw new IllegalStateException("rename failed");
                        }
                    }
                    incoming = null;
                } else {
                    copyFile(source, target);
                }
                // an archive was read whole already (and its bytes are the target's, checked above)
                meta = parsed.elyx ? parsed : readMetadata(target);
                meta.file = target;
                meta.enabled = true;
                meta.report = report;
                meta.sha256 = report.sha256;
                if (reviewed || !SolegramConfig.pluginsScanBeforeInstall) {
                    PluginGuard.markReviewed(meta.id, report.sha256);
                }
                statePrefs().edit().putBoolean("enabled_" + meta.id, true).apply();
                plugins.put(meta.id, meta);
                if (isEngineRunningOrStart()) {
                    loadInternal(meta);
                }
                error = meta.error;
            } catch (Throwable e) {
                FileLog.e(e);
                error = describeError(e);
            } finally {
                if (incoming != null) {
                    incoming.delete();
                }
            }
            final PluginMeta m = meta;
            final String err = error;
            postChanged(m != null ? m.id : null);
            AndroidUtilities.runOnUIThread(() -> callback.onResult(m, err));
        });
    }

    /** The user-facing wording of an archive problem (the technical detail stays at the end). */
    static String elyxError(ElyxArchive.ElyxException e) {
        switch (e.code) {
            case ElyxArchive.ERROR_ENCRYPTED:
                return LocaleController.getString(R.string.SG_ElyxEncrypted);
            case ElyxArchive.ERROR_NATIVE:
                return LocaleController.formatString(R.string.SG_ElyxNativeCode, e.detail);
            case ElyxArchive.ERROR_METAINFO_PY:
                return LocaleController.getString(R.string.SG_ElyxMetainfoPy);
            case ElyxArchive.ERROR_TOO_BIG:
                return LocaleController.formatString(R.string.SG_ElyxTooBig, e.detail);
            case ElyxArchive.ERROR_CHANGED:
                return LocaleController.getString(R.string.SG_ElyxChanged);
            case ElyxArchive.ERROR_SOURCE:
                return LocaleController.formatString(R.string.SG_ElyxSourceEncoding, e.detail);
            case ElyxArchive.ERROR_PYC:
                return LocaleController.formatString(R.string.SG_ElyxPycNoSource, e.detail);
            case ElyxArchive.ERROR_NAME_ENCODING:
                return LocaleController.getString(R.string.SG_ElyxNameEncoding);
            default:
                return LocaleController.formatString(R.string.SG_ElyxInvalid, e.detail);
        }
    }

    public void delete(String id, Runnable done) {
        if (refusedForPlugin("delete")) {
            return;
        }
        PluginMeta meta = plugins.get(id);
        if (meta == null) {
            return;
        }
        pluginsQueue.postRunnable(() -> {
            unloadInternal(meta);
            if (meta.file != null) {
                meta.file.delete();
            }
            // an Elyx archive's unpacked files (and leftovers of one, whatever the plugin's format now)
            ElyxArchive.deleteAll(getPluginsDir(), id);
            plugins.remove(id);
            clearSettings(id);
            if (engine != null && !engineFailed) {
                try {
                    engine.onPluginDeleted(id);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            statePrefs().edit().remove("enabled_" + id).apply();
            PluginGuard.forget(id);
            postChanged(id);
            if (done != null) {
                AndroidUtilities.runOnUIThread(done);
            }
        });
    }

    public static boolean isPluginFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(java.util.Locale.ROOT).trim();
        // a .plugin file (exteraGram / AyuGram), also named «name.plugin.py»; a plain .py only after its text is checked;
        // structured Elyx archives (.elyx / .eaf, also zipped once more as .elyx.zip / .eaf.zip)
        return lower.endsWith(".plugin") || lower.endsWith(".plugin.py") || ElyxArchive.isElyxName(lower);
    }

    /** A zip with a refmap at its root (by content, whatever the name): installed as a structured Elyx plugin. */
    public static boolean isElyxArchive(File file) {
        return ElyxArchive.isElyxArchive(file);
    }

    /** A Python source that may be a plugin ({@link #looksLikePlugin} decides). */
    public static boolean isPythonName(String fileName) {
        return fileName != null && fileName.toLowerCase(java.util.Locale.ROOT).trim().endsWith(".py");
    }

    /** A .zip that may hold a plugin ({@link #zipHasPlugin} decides). */
    public static boolean isPluginArchiveName(String fileName) {
        return fileName != null && fileName.toLowerCase(java.util.Locale.ROOT).trim().endsWith(".zip");
    }

    private static final int HEAD_BYTES = 64 * 1024;
    private static final int ZIP_MAX_ENTRIES = 200;
    private static final int ZIP_MAX_CANDIDATES = 20;
    private static final long ZIP_MAX_SOURCE = 8L * 1024 * 1024;
    private static final long ZIP_BUDGET = 16L * 1024 * 1024;
    private static final long ZIP_MAX_FILE = 32L * 1024 * 1024;

    /** Whether a plain Python file is a plugin: its beginning declares __id__ (an ordinary script opens as usual). */
    public static boolean looksLikePlugin(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        try (InputStream in = new FileInputStream(file)) {
            final byte[] head = readCapped(in, HEAD_BYTES, true);
            return head != null && hasId(head);
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean hasId(byte[] text) {
        return new String(text, java.nio.charset.StandardCharsets.UTF_8).contains("__id__");
    }

    /** Up to {@code cap} bytes; null when there are more (unless {@code truncate}: then the first {@code cap}). */
    private static byte[] readCapped(InputStream in, long cap, boolean truncate) throws java.io.IOException {
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        final byte[] buf = new byte[8192];
        long total = 0;
        int r;
        while ((r = in.read(buf)) > 0) {
            if (total + r > cap) {
                if (!truncate) {
                    return null;
                }
                out.write(buf, 0, (int) (cap - total));
                break;
            }
            total += r;
            out.write(buf, 0, r);
        }
        return out.toByteArray();
    }

    /** Whether the file starts with a zip header. */
    public static boolean isZip(File file) {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] m = new byte[4];
            return in.read(m) == 4 && m[0] == 'P' && m[1] == 'K' && m[2] == 3 && m[3] == 4;
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean zipCandidate(java.util.zip.ZipEntry e) {
        final String name = e.getName() == null ? "" : e.getName().replace('\\', '/');
        final String base = name.substring(name.lastIndexOf('/') + 1);
        return !e.isDirectory() && !name.startsWith("__MACOSX/") && !base.startsWith("._") && (isPluginFileName(base) || isPythonName(base));
    }

    /**
     * The plugin sources in a zip (entries whose text declares __id__), read from the archive's directory — entries
     * that aren't .py / .plugin are never inflated. {@code headOnly}: only the first 64 KB of each are looked at (a
     * quick check on the UI thread). Null when the archive is unusable or too big.
     */
    @SuppressWarnings("unchecked")
    private static ArrayList<byte[]> zipPlugins(File file, boolean headOnly) {
        if (file == null || !file.isFile() || file.length() > ZIP_MAX_FILE || !isZip(file)) {
            return null;
        }
        final ArrayList<byte[]> found = new ArrayList<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            if (zip.size() > ZIP_MAX_ENTRIES) {
                return null;
            }
            long budget = ZIP_BUDGET;
            int candidates = 0;
            final java.util.Enumeration<? extends java.util.zip.ZipEntry> all = zip.entries();
            while (all.hasMoreElements()) {
                final java.util.zip.ZipEntry e = all.nextElement();
                if (!zipCandidate(e)) {
                    continue;
                }
                if (++candidates > ZIP_MAX_CANDIDATES) {
                    return null;
                }
                final long cap = headOnly ? HEAD_BYTES : Math.min(ZIP_MAX_SOURCE, budget);
                final byte[] bytes;
                try (InputStream in = zip.getInputStream(e)) {
                    bytes = readCapped(in, cap, headOnly);
                }
                if (bytes == null) {
                    return null; // a source over the limits
                }
                budget -= bytes.length;
                if (hasId(bytes)) {
                    found.add(bytes);
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
        return found;
    }

    /** Quick check (first 64 KB of the .py / .plugin entries only): the zip holds exactly one plugin. */
    public static boolean zipHasPlugin(File file) {
        final ArrayList<byte[]> found = zipPlugins(file, true);
        return found != null && found.size() == 1;
    }

    /** The one plugin inside a zip, or null when there is none or more than one. Not on the UI thread. */
    public static byte[] pluginInZip(File file) {
        final ArrayList<byte[]> found = zipPlugins(file, false);
        return found != null && found.size() == 1 ? found.get(0) : null;
    }

    /**
     * Turns an imported file into the single plugin source the installer expects: a zip gives up its one plugin
     * (written next to it as a .plugin file), anything else is returned as it is (the installer reads it as text and
     * refuses what isn't a plugin). The security scan then runs on exactly the bytes that get installed. Not on the
     * UI thread.
     */
    public static File prepareImport(File file) throws Exception {
        if (file == null || !isZip(file)) {
            return file;
        }
        if (ElyxArchive.isElyxArchive(file)) {
            // a structured plugin is the archive itself: it is installed (and scanned) whole, never reduced to one file
            return file;
        }
        final byte[] bytes = pluginInZip(file);
        if (bytes == null) {
            throw new Exception(LocaleController.getString(R.string.SG_PluginZipNoPlugin));
        }
        final File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), "solegram_plugins_import");
        dir.mkdirs();
        final File out = new File(dir, "unzipped_" + System.currentTimeMillis() + ".plugin");
        try (OutputStream os = new FileOutputStream(out)) {
            os.write(bytes);
        }
        return out;
    }

    private static void copyFile(File from, File to) throws Exception {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
            }
        }
    }

    private static void copyMeta(PluginMeta from, PluginMeta to) {
        to.name = from.name;
        to.description = from.description;
        to.author = from.author;
        to.version = from.version;
        to.icon = from.icon;
        to.appVersion = from.appVersion;
        to.sdkVersion = from.sdkVersion;
        to.requirements = from.requirements;
    }

    private static String describeError(Throwable e) {
        if (e instanceof ElyxArchive.ElyxException) {
            return elyxError((ElyxArchive.ElyxException) e);
        }
        String msg = e.getMessage();
        if (TextUtils.isEmpty(msg)) {
            msg = e.getClass().getSimpleName();
        }
        // Python tracebacks are long: keep the last meaningful line for the UI.
        String[] lines = msg.trim().split("\n");
        return lines[lines.length - 1].trim();
    }

    private void postChanged(String pluginId) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.solegramPluginsChanged, pluginId, "state"));
    }

    public void applyDevMode() {
        boolean enabled = SolegramConfig.pluginsDevMode;
        PluginDevGate.reset(); // a dev connection allowed before must be allowed again
        pluginsQueue.postRunnable(() -> {
            if (engine == null || engineFailed) {
                return;
            }
            if (enabled && isEngineRunningOrStart()) {
                // a fresh start already picks the flag up; setDevMode is idempotent
                engine.setDevMode(true);
            } else if (!enabled) {
                engine.setDevMode(false);
            }
        });
    }

    public void dispatchAppEvent(String event) {
        if (!hasLoadedPlugins()) {
            return;
        }
        pluginsQueue.postRunnable(() -> {
            for (PluginMeta meta : getPlugins()) {
                PluginHandle h = meta.handle;
                if (meta.loaded && h != null) {
                    try {
                        h.onAppEvent(event);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
            }
        });
    }

    public boolean hasLoadedPlugins() {
        synchronized (plugins) {
            for (PluginMeta meta : plugins.values()) {
                if (meta.loaded) {
                    return true;
                }
            }
        }
        return false;
    }

    public int getLoadedCount() {
        int c = 0;
        synchronized (plugins) {
            for (PluginMeta meta : plugins.values()) {
                if (meta.loaded) {
                    c++;
                }
            }
        }
        return c;
    }
    // endregion

    // region Hook registry (called from the plugin SDK)

    public static void registerHook(String pluginId, String name, boolean matchSubstring, int priority) {
        final HookEntry entry = new HookEntry(pluginId, name, matchSubstring, priority);
        PluginsController c = getInstance();
        synchronized (c.hooksLock) {
            List<HookEntry> list = c.hooksByPlugin.get(pluginId);
            if (list == null) {
                list = new ArrayList<>();
                c.hooksByPlugin.put(pluginId, list);
            }
            for (Iterator<HookEntry> it = list.iterator(); it.hasNext(); ) {
                if (it.next().name.equals(entry.name)) {
                    it.remove();
                }
            }
            list.add(entry);
            c.rebuildHooks();
        }
    }

    public static void unregisterHook(String pluginId, String name) {
        PluginsController c = getInstance();
        synchronized (c.hooksLock) {
            List<HookEntry> list = c.hooksByPlugin.get(pluginId);
            if (list != null) {
                final String current = TlNames.current(name);
                for (Iterator<HookEntry> it = list.iterator(); it.hasNext(); ) {
                    final HookEntry e = it.next();
                    if (e.name.equals(name) || e.name.equals(current)) {
                        it.remove();
                    }
                }
            }
            c.rebuildHooks();
        }
    }

    public static void registerSendMessageHook(String pluginId, int priority) {
        PluginsController c = getInstance();
        synchronized (c.hooksLock) {
            ArrayList<HookEntry> list = new ArrayList<>();
            for (HookEntry e : c.sendHooks) {
                if (!e.pluginId.equals(pluginId)) {
                    list.add(e);
                }
            }
            list.add(new HookEntry(pluginId, "send_message", false, priority));
            Collections.sort(list, (a, b) -> Integer.compare(b.priority, a.priority));
            c.sendHooks = Collections.unmodifiableList(list);
            hasSendHooks = !list.isEmpty();
        }
    }

    public static void unregisterSendMessageHook(String pluginId) {
        PluginsController c = getInstance();
        synchronized (c.hooksLock) {
            ArrayList<HookEntry> list = new ArrayList<>();
            for (HookEntry e : c.sendHooks) {
                if (!e.pluginId.equals(pluginId)) {
                    list.add(e);
                }
            }
            c.sendHooks = Collections.unmodifiableList(list);
            hasSendHooks = !list.isEmpty();
        }
    }

    /** Plugins overriding on_updates_hook receive every update container. */
    public static void setUpdatesHook(String pluginId, boolean enabled) {
        PluginsController c = getInstance();
        c.updatesHookPlugins.remove(pluginId);
        if (enabled) {
            c.updatesHookPlugins.add(pluginId);
        }
        hasUpdatesHooks = !c.updatesHookPlugins.isEmpty();
    }

    private void rebuildHooks() {
        HashMap<String, List<HookEntry>> exact = new HashMap<>();
        ArrayList<HookEntry> substr = new ArrayList<>();
        for (List<HookEntry> list : hooksByPlugin.values()) {
            for (HookEntry e : list) {
                if (e.substring) {
                    substr.add(e);
                } else {
                    List<HookEntry> l = exact.get(e.name);
                    if (l == null) {
                        l = new ArrayList<>();
                        exact.put(e.name, l);
                    }
                    l.add(e);
                }
            }
        }
        hookSnapshot = new HookSnapshot(exact, substr);
        hasHooks = !exact.isEmpty() || !substr.isEmpty();
    }

    private void removeAllFor(String pluginId) {
        synchronized (hooksLock) {
            hooksByPlugin.remove(pluginId);
            rebuildHooks();
        }
        unregisterSendMessageHook(pluginId);
        setUpdatesHook(pluginId, false);
        for (PluginMenuItem item : menuItems) {
            if (pluginId.equals(item.pluginId)) {
                menuItems.remove(item);
            }
        }
    }

    private static final List<HookEntry> NO_HOOKS = Collections.emptyList();

    private List<HookEntry> hooksFor(String name) {
        HookSnapshot snap = hookSnapshot;
        List<HookEntry> cached = snap.resolved.get(name);
        if (cached != null) {
            return cached;
        }
        ArrayList<HookEntry> result = new ArrayList<>();
        List<HookEntry> exact = snap.exact.get(name);
        if (exact != null) {
            result.addAll(exact);
        }
        for (HookEntry e : snap.substring) {
            if (e.catches(name)) {
                result.add(e);
            }
        }
        Collections.sort(result, (a, b) -> Integer.compare(b.priority, a.priority));
        List<HookEntry> value = result.isEmpty() ? NO_HOOKS : result;
        snap.resolved.put(name, value);
        return value;
    }

    private PluginHandle handleOf(String pluginId) {
        PluginMeta meta = plugins.get(pluginId);
        return meta != null && meta.loaded ? meta.handle : null;
    }
    // endregion

    // region Misbehaving plugins
    // A plugin whose hooks keep failing (or keep holding the thread they run on) is switched off by itself, and the
    // user is told: a broken plugin must not break messaging.

    private static final int ERROR_LIMIT = 15;
    private static final long ERROR_WINDOW_MS = 60_000;
    private static final long SLOW_HOOK_MS = 1500;
    private final ConcurrentHashMap<String, long[]> hookErrors = new ConcurrentHashMap<>();

    /** A Python method hook of the plugin failed (called from the engine). */
    public static void reportHookError(String pluginId, String error) {
        if (pluginId != null) {
            getInstance().onHookFailed(pluginId, error);
        }
    }

    void onHookFailed(String pluginId, String error) {
        final PluginMeta meta = plugins.get(pluginId);
        if (meta == null || !meta.enabled) {
            return;
        }
        if (error != null) {
            meta.error = error.length() > 300 ? error.substring(0, 300) : error;
        }
        final long now = android.os.SystemClock.elapsedRealtime();
        final long[] w = hookErrors.compute(pluginId, (k, v) -> v == null || now - v[0] > ERROR_WINDOW_MS ? new long[]{now, 1} : new long[]{v[0], v[1] + 1});
        if (w[1] >= ERROR_LIMIT) {
            hookErrors.remove(pluginId);
            FileLog.e("Solegram: plugin " + pluginId + " failed " + w[1] + " times in a minute, switching it off");
            AndroidUtilities.runOnUIThread(() -> {
                if (!meta.enabled) {
                    return;
                }
                setEnabled(pluginId, false);
                final org.telegram.ui.ActionBar.BaseFragment fragment = org.telegram.ui.LaunchActivity.getSafeLastFragment();
                if (fragment != null) {
                    org.telegram.ui.Components.BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error,
                        LocaleController.formatString(R.string.SG_PluginAutoDisabled, meta.name != null ? meta.name : pluginId)).show();
                }
            });
        }
    }

    void onHookDone(String pluginId, long startedAt) {
        final long took = android.os.SystemClock.elapsedRealtime() - startedAt;
        if (took > SLOW_HOOK_MS) {
            onHookFailed(pluginId, "hook took " + took + " ms");
        }
    }
    // endregion

    // region Dispatch

    private static final ConcurrentHashMap<Class<?>, String> tlNames = new ConcurrentHashMap<>();

    /**
     * Canonical exteraGram-style TL name: TLRPC.TL_messages_sendMessage -> "TL_messages_sendMessage",
     * TLMethod_account_updateStatus -> "TL_account_updateStatus".
     */
    public static String tlName(Object obj) {
        if (obj == null) {
            return "null";
        }
        Class<?> cls = obj.getClass();
        String name = tlNames.get(cls);
        if (name != null) {
            return name;
        }
        String simple = cls.getSimpleName();
        if (simple.startsWith("TL_")) {
            name = simple;
        } else if (simple.startsWith("TLMethod_") || simple.startsWith("TLGen_")) {
            name = TlNames.canonical(simple); // 13.5: generated classes under the names plugins know
        } else {
            Class<?> outer = cls.getEnclosingClass();
            if (outer != null && outer.getSimpleName().startsWith("TL_")) {
                name = "TL_" + outer.getSimpleName().substring(3) + "_" + simple;
            } else {
                name = simple;
            }
        }
        tlNames.put(cls, name);
        return name;
    }

    public HookResult dispatchPreRequest(int account, Object request) {
        String name = tlName(request);
        List<HookEntry> hooks = hooksFor(name);
        if (hooks.isEmpty()) {
            return null;
        }
        Object current = request;
        HookResult acc = null;
        for (HookEntry e : hooks) {
            PluginHandle h = handleOf(e.pluginId);
            if (h == null) {
                continue;
            }
            HookResult r;
            final long sgStarted = android.os.SystemClock.elapsedRealtime();
            try {
                r = h.preRequestHook(e.nameFor(name), account, current);
            } catch (Throwable t) {
                FileLog.e(t);
                onHookFailed(e.pluginId, t.toString());
                continue;
            }
            onHookDone(e.pluginId, sgStarted);
            if (r == null || r.isDefault()) {
                continue;
            }
            if (r.isCancel()) {
                return r;
            }
            if (r.request != null) {
                if (PluginRuntimeGuard.blockSwap(e.pluginId, current, r.request)) {
                    continue;
                }
                current = r.request;
            }
            acc = new HookResult(HookResult.MODIFY);
            acc.request = current;
            if (r.strategy == HookResult.MODIFY_FINAL) {
                break;
            }
        }
        return acc;
    }

    public HookResult dispatchPostRequest(int account, Object request, Object response, Object error) {
        String name = tlName(request);
        List<HookEntry> hooks = hooksFor(name);
        if (hooks.isEmpty()) {
            return null;
        }
        Object curResponse = response;
        Object curError = error;
        HookResult acc = null;
        for (HookEntry e : hooks) {
            PluginHandle h = handleOf(e.pluginId);
            if (h == null) {
                continue;
            }
            HookResult r;
            final long sgStarted = android.os.SystemClock.elapsedRealtime();
            try {
                r = h.postRequestHook(e.nameFor(name), account, curResponse, curError);
            } catch (Throwable t) {
                FileLog.e(t);
                onHookFailed(e.pluginId, t.toString());
                continue;
            }
            onHookDone(e.pluginId, sgStarted);
            if (r == null || r.isDefault()) {
                continue;
            }
            if (r.isCancel()) {
                return r;
            }
            if (r.response != null) {
                curResponse = r.response;
            }
            if (r.error != null) {
                curError = r.error;
            }
            acc = new HookResult(HookResult.MODIFY);
            acc.response = curResponse;
            acc.error = curError;
            if (r.strategy == HookResult.MODIFY_FINAL) {
                break;
            }
        }
        return acc;
    }

    public HookResult dispatchUpdate(int account, Object update) {
        if (!hasHooks) {
            return null;
        }
        String name = tlName(update);
        List<HookEntry> hooks = hooksFor(name);
        if (hooks.isEmpty()) {
            return null;
        }
        Object current = update;
        HookResult acc = null;
        for (HookEntry e : hooks) {
            PluginHandle h = handleOf(e.pluginId);
            if (h == null) {
                continue;
            }
            HookResult r;
            final long sgStarted = android.os.SystemClock.elapsedRealtime();
            try {
                r = h.onUpdateHook(e.nameFor(name), account, current);
            } catch (Throwable t) {
                FileLog.e(t);
                onHookFailed(e.pluginId, t.toString());
                continue;
            }
            onHookDone(e.pluginId, sgStarted);
            if (r == null || r.isDefault()) {
                continue;
            }
            if (r.isCancel()) {
                return r;
            }
            if (r.update != null) {
                current = r.update;
            }
            acc = new HookResult(HookResult.MODIFY);
            acc.update = current;
            if (r.strategy == HookResult.MODIFY_FINAL) {
                break;
            }
        }
        return acc;
    }

    public HookResult dispatchUpdates(int account, Object updates) {
        String name = tlName(updates);
        ArrayList<String> targets = new ArrayList<>(updatesHookPlugins);
        for (HookEntry e : hooksFor(name)) {
            if (!targets.contains(e.pluginId)) {
                targets.add(e.pluginId);
            }
        }
        if (targets.isEmpty()) {
            return null;
        }
        Object current = updates;
        HookResult acc = null;
        for (String pluginId : targets) {
            PluginHandle h = handleOf(pluginId);
            if (h == null) {
                continue;
            }
            HookResult r;
            final long sgStarted = android.os.SystemClock.elapsedRealtime();
            try {
                r = h.onUpdatesHook(name, account, current);
            } catch (Throwable t) {
                FileLog.e(t);
                onHookFailed(pluginId, t.toString());
                continue;
            }
            onHookDone(pluginId, sgStarted);
            if (r == null || r.isDefault()) {
                continue;
            }
            if (r.isCancel()) {
                return r;
            }
            if (r.updates != null) {
                current = r.updates;
            }
            acc = new HookResult(HookResult.MODIFY);
            acc.updates = current;
            if (r.strategy == HookResult.MODIFY_FINAL) {
                break;
            }
        }
        return acc;
    }

    public HookResult dispatchSendMessage(int account, Object params) {
        Object current = params;
        HookResult acc = null;
        for (HookEntry e : sendHooks) {
            PluginHandle h = handleOf(e.pluginId);
            if (h == null) {
                continue;
            }
            HookResult r;
            final long sgStarted = android.os.SystemClock.elapsedRealtime();
            try {
                r = h.onSendMessageHook(account, current);
            } catch (Throwable t) {
                FileLog.e(t);
                onHookFailed(e.pluginId, t.toString());
                continue;
            }
            onHookDone(e.pluginId, sgStarted);
            if (r == null || r.isDefault()) {
                continue;
            }
            if (r.isCancel()) {
                return r;
            }
            if (r.params != null) {
                current = r.params;
            }
            acc = new HookResult(HookResult.MODIFY);
            acc.params = current;
            if (r.strategy == HookResult.MODIFY_FINAL) {
                break;
            }
        }
        return acc;
    }
    // endregion

    // region Menu items

    public static String addMenuItem(String pluginId, String itemId, String menuType, String text, String subtext, String icon, String condition, int priority) {
        PluginsController c = getInstance();
        PluginMenuItem item = new PluginMenuItem();
        item.pluginId = pluginId;
        item.itemId = !TextUtils.isEmpty(itemId) ? itemId : pluginId + "_" + Utilities.random.nextInt(Integer.MAX_VALUE);
        item.menuType = menuType;
        item.text = text;
        item.subtext = subtext;
        item.icon = icon;
        item.condition = condition;
        item.priority = priority;
        for (PluginMenuItem existing : c.menuItems) {
            if (existing.pluginId.equals(pluginId) && existing.itemId.equals(item.itemId)) {
                c.menuItems.remove(existing);
            }
        }
        c.menuItems.add(item);
        return item.itemId;
    }

    public static boolean removeMenuItem(String pluginId, String itemId) {
        PluginsController c = getInstance();
        for (PluginMenuItem existing : c.menuItems) {
            if (existing.pluginId.equals(pluginId) && existing.itemId.equals(itemId)) {
                c.menuItems.remove(existing);
                return true;
            }
        }
        return false;
    }

    /** Visible menu items of a type for the given click context, highest priority first. */
    public List<PluginMenuItem> getMenuItems(String menuType, Map<String, Object> context) {
        ArrayList<PluginMenuItem> result = new ArrayList<>();
        if (menuItems.isEmpty()) {
            return result;
        }
        for (PluginMenuItem item : menuItems) {
            if (!menuType.equals(item.menuType) || handleOf(item.pluginId) == null) {
                continue;
            }
            if (!TextUtils.isEmpty(item.condition) && engine != null) {
                try {
                    if (!engine.evalCondition(item.condition, context)) {
                        continue;
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
            result.add(item);
        }
        Collections.sort(result, (a, b) -> Integer.compare(b.priority, a.priority));
        return result;
    }

    public void onMenuItemClick(PluginMenuItem item, Map<String, Object> context) {
        PluginHandle h = handleOf(item.pluginId);
        if (h == null) {
            return;
        }
        try {
            h.onMenuItemClick(item.itemId, context);
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }
    // endregion

    // region Helpers

    public static int resolveDrawable(String name) {
        if (TextUtils.isEmpty(name)) {
            return 0;
        }
        try {
            Context ctx = ApplicationLoader.applicationContext;
            return ctx.getResources().getIdentifier(name, "drawable", ctx.getPackageName());
        } catch (Throwable e) {
            return 0;
        }
    }

    /** Exports the list of installed plugins with their enabled flags and settings. */
    public String exportState() {
        try {
            JSONArray arr = new JSONArray();
            for (PluginMeta meta : getPlugins()) {
                JSONObject o = new JSONObject();
                o.put("id", meta.id);
                o.put("enabled", meta.enabled);
                o.put("settings", new JSONObject(getAllSettingsJson(meta.id)));
                arr.put(o);
            }
            return arr.toString();
        } catch (Exception e) {
            FileLog.e(e);
            return "[]";
        }
    }
    // endregion
}
