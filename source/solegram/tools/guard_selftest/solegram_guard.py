"""Solegram runtime guard for plugins (the Java side is com.solegram.messenger.plugins.PluginRuntimeGuard).

Installed by PythonEngine before the plugin runtime and before any plugin or plugin package is imported. It
watches what plugin code does while it runs, through a CPython audit hook (PEP 578: once added, an audit hook
cannot be removed from Python) and through the two ways plugins reach Java classes (jclass and
"from java.lang import ..."):

* a plugin may do at run time only the kinds of things the static analysis found in its file and the user
  accepted (network, a shell, native code, dex, code built from strings, unpickling, installing apps): what was
  hidden from the analysis is stopped when it happens;
* never, whatever the report says: reading the account's session and key files, the preferences and the
  databases; writing plugin code, packages, Python itself, generated classes; looking for the guard through the
  garbage collector or other threads' frames.

What runs is attributed to a plugin by the Python frames on the stack: the module of every loaded plugin is
registered here, so a function of the plugin, a thread it started, a callback it gave to Java and a library it
called all count as the plugin.

Plugins run in Solegram's process: a plugin written against Solegram itself can still get around this through
Java reflection. This guard stops what the static analysis could not see and what generic malicious plugins do;
it is one layer of several (see SECURITY.md in the source).
"""
import builtins
import os
import sys
import threading
import types
import _thread
import weakref as _weakref

__all__ = ["install", "register", "forget", "revoke", "current_plugin", "check_java_class", "elyx_mount", "elyx_unmount",
           "check_control", "check_own", "source_text"]

_api = {}


def source_text(raw):
    r"""What a plugin source is compiled from, the same as PluginSecurity.sourceText (Java) analyzes: strict UTF-8
    (UnicodeDecodeError otherwise), one leading BOM dropped, "\r\n" and a lone "\r" as "\n" (Python's tokenizer ends
    lines at exactly those; \x0b, \x0c, \x1c-\x1e, \x85, U+2028/2029 do not end a line or a comment)."""
    text = bytes(raw).decode("utf-8", "strict")
    if text.startswith("\ufeff"):
        text = text[1:]
    if "\r" in text:
        text = text.replace("\r\n", "\n").replace("\r", "\n")
    return text


def install(roots, package):
    """roots: PluginRuntimeGuard.protectedRoots() (canonical paths, fixed order); package: the app's package."""
    if _api:
        return
    from java import jclass
    import java

    rg = jclass("com.solegram.messenger.plugins.PluginRuntimeGuard")
    roots = [str(r) if r is not None else "" for r in roots]
    (data_dir, files_dir, plugins_dir, libs_dir, sec_dir, chaq_dir, dex_dir, code_cache_dir,
     prefs_dir, db_dir) = (roots + [""] * 10)[:10]
    alias = "/data/data/" + str(package)
    alias2 = "/data/user/0/" + str(package)
    sep = os.sep

    # plugin module globals (by identity) -> (dict, plugin id, generation); the dicts are kept so an id is never reused
    registry = {}
    # plugin id -> its current generation. Unloading a plugin (revoke) moves it on: code of the old instance (a thread it
    # left running, a callback it gave to Java) then resolves to "<id>~revoked" — still a plugin, with no permissions,
    # never the app's own code and never the plugin loaded later under the same id
    generation = {}
    local = threading.local()
    # a thread a plugin started -> that plugin's id (so what runs on it counts as the plugin even when no
    # plugin code is on the stack, e.g. threading.Thread(target=<a stdlib function>)); only the threads a
    # plugin itself started are here, never the app's own threads
    thread_owner = {}
    run_as_code = [None]  # the code of run_as (below): a builtin it calls is the owner's

    code_ext = (".so", ".dex", ".jar", ".apk", ".odex", ".vdex", ".oat", ".pth")
    # .elyx: installed structured archives (<id>.elyx, and the .incoming-*.elyx copy of an install in progress)
    plugin_code_ext = (".py", ".plugin", ".pyc", ".pth", ".so", ".dex", ".jar", ".elyx", ".eaf")
    # unpacked structured (Elyx) plugins: <plugins>/.elyx/<id>/<sha>/ holds their code, assets, wheels and the
    # manifest Java wrote. Nothing in it is a plugin's to change, whatever the extension (a .json asset can be a
    # data module, a .txt can be read as code by the plugin itself): written only by Java, at install and load
    elyx_dir = os.path.join(plugins_dir, ".elyx") if plugins_dir else ""

    def under(path, root):
        return bool(root) and (path == root or path.startswith(root + sep))

    def norm(value, real=True):
        """The absolute path inside the app's data dir, or None for anything else (fds, other places)."""
        if value is None or isinstance(value, int):
            return None
        try:
            path = os.fsdecode(os.fspath(value))
        except Exception:
            return None
        if not path:
            return None
        if not os.path.isabs(path):
            try:
                path = os.path.join(os.getcwd(), path)
            except Exception:
                return None
        path = os.path.normpath(path)
        if real and not (under(path, chaq_dir) or under(path, libs_dir)):
            # resolved BEFORE the "is it ours" test: /proc/self/root/<data>, /proc/self/fd/N (an open database),
            # a symlink or /data/user/0/... all lead into the data dir by another spelling
            try:
                path = os.path.realpath(path)
            except Exception:
                pass
        for a in (alias, alias2):
            if a != data_dir and (path == a or path.startswith(a + sep)):
                path = data_dir + path[len(a):]
                break
        if not under(path, data_dir):
            return None
        return path

    def proc_handle(value):
        """/proc/<self|pid>/{fd,root,cwd,map_files,mem,...}: another process view of files — never for a plugin."""
        try:
            p = os.path.normpath(os.fsdecode(os.fspath(value)))
        except Exception:
            return False
        parts = p.split(sep)
        if len(parts) < 4 or parts[1] != "proc":
            return False
        who = parts[2]
        if who in ("self", "thread-self") or who == str(os.getpid()) or (who.isdigit()):
            return parts[3] in ("fd", "root", "cwd", "map_files", "mem", "task", "environ", "fdinfo")
        return False

    def ancestor_of_guarded(path):
        """A directory that holds the data dir or one of the guarded places: a link to it opens them by a path the
        checks above would only see after the link is followed (and a swap between check and open races them)."""
        try:
            p = os.path.realpath(os.path.normpath(os.fsdecode(os.fspath(path))))
        except Exception:
            return False
        for root in (data_dir, files_dir, plugins_dir, libs_dir, sec_dir, prefs_dir, db_dir):
            if root and (root == p or root.startswith(p.rstrip(sep) + sep)):
                return True
        return False

    def secret(path):
        base = os.path.basename(path)
        return (base == "tgnet.dat" or base.startswith("cache4.db") or under(path, prefs_dir) or under(path, db_dir)
                or under(path, sec_dir))

    def guarded(path):
        if secret(path):
            return True
        if under(path, libs_dir) or under(path, chaq_dir) or under(path, dex_dir) or under(path, code_cache_dir):
            return True
        if under(path, elyx_dir):
            return True
        return under(path, plugins_dir) and path.lower().endswith(plugin_code_ext)

    def caller(depth):
        """The frame `depth` levels above the one asking, or None when there is none: a call made straight from
        Java (Chaquopy calls jclass from Java while the engine starts) has no Python code above it."""
        try:
            return sys._getframe(depth + 1)
        except ValueError:
            return None

    def identity(owner):
        if owner is None:
            return None
        pid, gen = owner
        return pid if generation.get(pid, 0) == gen else pid + "~revoked"

    def owner_at(frame, immediate=False):
        """(plugin id, generation) of the code at or above the frame, or None."""
        f = frame
        while f is not None:
            entry = registry.get(id(f.f_globals))
            if entry is not None and entry[0] is f.f_globals:
                return entry[1], entry[2]
            if immediate:
                # a builtin the guard's run_as called for a plugin (a thread target, a queued SDK task): the plugin's
                if f.f_code is run_as_code[0]:
                    return thread_owner.get(_thread.get_ident())
                return None
            f = f.f_back
        # no plugin code on the stack: still the plugin's doing if this is a thread the plugin started
        if not immediate:
            return thread_owner.get(_thread.get_ident())
        return None

    def plugin_at(frame, immediate=False):
        return identity(owner_at(frame, immediate))

    def permits(plugin_id, permission):
        try:
            return bool(rg.permits(plugin_id, permission))
        except Exception:
            return False

    def deny(plugin_id, kind, detail):
        try:
            rg.onBlocked(plugin_id, kind, str(detail)[:200])
        except Exception:
            pass
        raise PermissionError("Solegram blocked this for the plugin (%s): %s" % (kind, detail))

    def is_write(mode, flags):
        if isinstance(mode, str):
            return any(c in mode for c in "wax+")
        if isinstance(flags, int):
            return bool(flags & (os.O_WRONLY | os.O_RDWR | os.O_APPEND | os.O_CREAT | os.O_TRUNC))
        return False

    network = {"socket.connect", "socket.bind", "socket.sendto", "socket.sendmsg", "socket.getaddrinfo",
               "socket.gethostbyname", "socket.gethostbyname_ex", "socket.gethostbyaddr"}
    shell = {"subprocess.Popen", "os.system", "os.exec", "os.posix_spawn", "os.spawn", "os.fork", "os.forkpty",
             "pty.spawn", "os.kill", "os.killpg"}
    native = {"ctypes.dlopen", "ctypes.dlsym", "ctypes.dlsym/handle", "ctypes.call_function", "ctypes.cdata",
              "ctypes.cdata/buffer", "ctypes.addressof", "ctypes.string_at", "ctypes.wstring_at"}
    paths_one = {"os.remove", "os.rmdir", "os.truncate", "os.chmod", "os.chown", "os.utime", "os.mkdir",
                 "shutil.rmtree", "os.chflags", "os.setxattr", "os.removexattr"}
    paths_two = {"os.rename", "os.link", "os.symlink", "shutil.copyfile", "shutil.copytree", "shutil.move"}
    tamper = {"gc.get_objects", "gc.get_referrers", "gc.get_referents", "sys._current_frames",
              "sys._current_exceptions"}
    code = {"exec", "compile", "marshal.loads", "marshal.load"}
    watched = network | shell | native | paths_one | paths_two | tamper | code | {"open", "pickle.find_class"}

    def hook(event, args):
        if event not in watched:
            return
        # before any plugin is registered only the hard lines matter (and they hold for all Python code: a plugin's
        # callback run by Java has no plugin frame, a cleared registry names nobody)
        if not registry and event != "open" and event not in paths_two:
            return
        if getattr(local, "busy", False):
            return
        local.busy = True
        try:
            check(event, args)
        except PermissionError:
            raise
        except Exception:
            pass
        finally:
            local.busy = False

    def check(event, args):
        frame = caller(2)  # check <- hook <- the Python code that called the audited function
        if event == "open":
            if not args:
                return
            write = is_write(args[1] if len(args) > 1 else None, args[2] if len(args) > 2 else None)
            if proc_handle(args[0]):
                pid = plugin_at(frame)
                deny(pid if pid is not None else "", "secrets", str(args[0])[:80])
            path = norm(args[0])
            if path is None:
                return
            if secret(path):
                # no Python code of the app reads the session, the keys, the preferences or the databases: refused
                # whoever asks (a plugin's callback, a function a plugin handed to Java, a cleared registry)
                pid = plugin_at(frame)
                deny(pid if pid is not None else "", "secrets", os.path.basename(path))
            if not registry:
                return
            if write:
                if guarded(path):
                    pid = plugin_at(frame)
                    if pid is not None:
                        deny(pid, "files", path)
                elif path.lower().endswith(code_ext):
                    pid = plugin_at(frame)
                    if pid is not None and not (permits(pid, "native") or permits(pid, "dex")):
                        deny(pid, "native", os.path.basename(path))
            return
        if event in network:
            pid = plugin_at(frame)
            if pid is not None and not permits(pid, "network"):
                target = args[1] if event in ("socket.connect", "socket.bind", "socket.sendto") and len(args) > 1 else (args[0] if args else "")
                deny(pid, "network", target)
            return
        if event in shell:
            pid = plugin_at(frame)
            if pid is not None and not permits(pid, "shell"):
                deny(pid, "shell", args[0] if args else event)
            return
        if event in native:
            pid = plugin_at(frame)
            if pid is not None and not permits(pid, "native"):
                deny(pid, "native", event)
            return
        if event in tamper:
            pid = plugin_at(frame)
            if pid is not None:
                deny(pid, "tamper", event)
            return
        if event in ("os.symlink", "os.link", "os.rename", "shutil.move") and args:
            if ancestor_of_guarded(args[0]) or proc_handle(args[0]):
                pid = plugin_at(frame)
                if pid is not None or event in ("os.symlink", "os.link"):
                    deny(pid if pid is not None else "", "files", str(args[0])[:120])
        if event in paths_one or event in paths_two:
            values = args[:2] if event in paths_two else args[:1]
            for i, value in enumerate(values):
                path = norm(value)
                if path is None:
                    continue
                code_target = event in paths_two and i == 1 and path.lower().endswith(code_ext)
                if event in ("os.symlink", "os.link") and i == 0 and secret(path):
                    pid = plugin_at(frame)
                    deny(pid if pid is not None else "", "secrets", path)
                if guarded(path) or (event in ("os.symlink", "os.link") and i == 0 and secret(path)):
                    pid = plugin_at(frame)
                    if pid is not None:
                        deny(pid, "files", path)
                elif code_target:
                    pid = plugin_at(frame)
                    if pid is not None and not (permits(pid, "native") or permits(pid, "dex")):
                        deny(pid, "native", os.path.basename(path))
            return
        if event in code:
            # only code the plugin itself runs from strings: dataclasses, namedtuple, imports... run theirs
            pid = plugin_at(frame, immediate=True)
            if pid is None:
                return
            kind = "deserialize" if event.startswith("marshal") else "exec"
            if not permits(pid, kind):
                deny(pid, kind, event)
            return
        if event == "pickle.find_class":
            pid = plugin_at(frame)
            if pid is not None and not permits(pid, "deserialize"):
                deny(pid, "deserialize", "%s.%s" % (args[0], args[1]) if len(args) > 1 else event)

    # --- Java classes a plugin may reach only with the matching permission (None: never)
    java_rules = (
        ("java.lang.Runtime", "shell"), ("java.lang.ProcessBuilder", "shell"), ("java.lang.Process", "shell"),
        ("java.lang.ProcessImpl", "shell"), ("android.system.Os", "shell"),
        ("dalvik.system.", "dex"), ("java.lang.ClassLoader", "dex"), ("java.net.URLClassLoader", "dex"),
        ("java.net.URL", "network"), ("java.net.URLConnection", "network"), ("java.net.HttpURLConnection", "network"),
        ("java.net.JarURLConnection", "network"), ("java.net.Socket", "network"), ("java.net.ServerSocket", "network"),
        ("java.net.DatagramSocket", "network"), ("java.net.MulticastSocket", "network"), ("java.net.InetAddress", "network"),
        ("java.net.Inet4Address", "network"), ("java.net.Inet6Address", "network"), ("java.nio.channels.SocketChannel", "network"),
        ("javax.net.", "network"), ("okhttp3.", "network"), ("org.apache.http.", "network"),
        ("android.net.http.", "network"), ("android.webkit.WebView", "network"), ("android.net.LocalSocket", "network"),
        ("android.content.pm.PackageInstaller", "install"),
        # Java's own ways to read and write files: never. open() in Python is the way to files, and there the guard
        # sees the path (the session, the keys, the databases, plugin code are refused even with file access);
        # Java's streams would take any path past it
        ("java.io.FileInputStream", None), ("java.io.FileOutputStream", None), ("java.io.RandomAccessFile", None),
        ("java.io.FileReader", None), ("java.io.FileWriter", None), ("java.nio.file.", None),
        ("java.nio.channels.FileChannel", None), ("android.os.ParcelFileDescriptor", None),
        ("android.os.SharedMemory", None),
        # an open file descriptor leads wherever it was opened: never handed to a plugin by name
        ("java.io.FileDescriptor", None),
        ("android.database.sqlite.", "database"), ("org.telegram.SQLite.", "database"),
        # reflection reaches what jclass would refuse: only for plugins whose report shows reflection or hooks
        ("java.lang.Class", "reflection"), ("java.lang.reflect.", "reflection"),
        # never: Solegram's plugin internals (installing, enabling, the guard, the report), its secrets and keys,
        # the wallet, the raw hook bridge (hooks go through hook_method, which keeps the guard's own code safe)
        ("com.solegram.messenger.plugins.", None),
        ("com.solegram.messenger.SolegramSecrets", None), ("com.solegram.messenger.ApiCredentials", None),
        ("com.solegram.messenger.wallet.", None),
        # Solegram's own settings (the guard level, the payments switch live there), its cloud login, the updater
        ("com.solegram.messenger.SolegramConfig", None), ("com.solegram.messenger.SolegramCloud", None), ("com.solegram.messenger.SolegramBadges", None),
        ("com.solegram.messenger.updater.", None),
        ("java.security.KeyStore", None), ("android.security.keystore.", None),
        ("de.robv.android.xposed.XposedBridge", None),
    )
    java_roots = ("java", "javax", "android", "dalvik", "okhttp3", "org", "com")

    def java_rule(name):
        for prefix, permission in java_rules:
            if prefix.endswith("."):
                if name.startswith(prefix):
                    return True, permission
            elif name == prefix or name.startswith(prefix + "$"):
                return True, permission
        return False, None

    try:
        sdk_dir = os.path.dirname(os.path.realpath(__file__))
    except Exception:
        sdk_dir = ""

    def sdk_init(frame):
        """True when this frame is the module body of one of the app's own Python modules (the plugin SDK:
        client_utils, file_utils, plugin_settings...) being imported. They look up PluginsController and other
        internals once, at import; when a plugin is the first to import one of them, the plugin is on the stack, but
        the lookup is the SDK's own. Checked by identity: the frame's globals ARE the dict of the module of that name
        in sys.modules (a plugin can't make its own frames pass for it without running code from strings), the
        module is not a plugin's, and its file is the app's, not in the plugins folder."""
        if frame is None or frame.f_code.co_name != "<module>":
            return False
        g = frame.f_globals
        if id(g) in registry:
            return False
        name = g.get("__name__")
        module = sys.modules.get(name) if isinstance(name, str) else None
        if module is None or getattr(module, "__dict__", None) is not g:
            return False
        path = g.get("__file__")
        if not isinstance(path, str) or not path:
            return False
        try:
            path = os.path.realpath(path)
        except Exception:
            return False
        # the SDK lives right beside this guard (the app's own Python files), never among plugins or their packages
        # (Chaquopy runs these straight from the APK: the path is where they would be, not a file on disk; making
        # plugin code look like it needs code built from strings, which the medium and strict levels refuse)
        return (bool(sdk_dir) and under(path, sdk_dir)
                and not under(path, plugins_dir) and not under(path, libs_dir))

    def check_java(name, frame):
        name = str(name).replace("/", ".")
        matched, permission = java_rule(name)
        if not matched:
            return
        if sdk_init(frame):
            return
        pid = plugin_at(frame)
        if pid is None:
            return
        if permission is None:
            deny(pid, "tamper" if ("plugins" in name or "xposed" in name) else ("files" if name.startswith(("java.io.", "java.nio.", "android.os.")) else "secrets"), name)
        if not permits(pid, permission):
            deny(pid, "native" if permission == "dex" else permission, name)

    def check_java_class(name):
        """For SDK helpers that look classes up by name for a plugin (hook_utils.find_class)."""
        frame = caller(1)
        if str(name).replace("/", ".") == pc_name:
            # find_class hands out the java.lang.Class itself (to reflect on, not a stand-in): plugins that look
            # PluginsController up this way get it when reflection is theirs anyway (soft / medium level, or a
            # report that shows reflection); hooking its methods stays refused on the Java side
            pid = plugin_at(frame)
            if pid is not None and permits(pid, "reflection"):
                return
        check_java(name, frame)

    # --- dangerous Java *packages* a plugin must not import as a module (import java.io, from java import io,
    # importlib.import_module("java.io")). The jclass rules above see a class name; this sees a package the
    # plugin pulls in to reach a class by attribute, past the from-import check. Packages with ordinary plugin
    # use (java.util, android.widget, org.telegram.*, java.nio ByteBuffer) are not here.
    import_rules = (
        ("java.io", None), ("java.nio.file", None), ("java.nio.channels", None),
        ("java.net", "network"),
        ("java.lang.reflect", "reflection"),
        ("dalvik.system", "dex"), ("java.lang.ClassLoader", "dex"), ("java.net.URLClassLoader", "dex"),
        ("android.security", None), ("java.security.KeyStore", None),
        ("de.robv.android.xposed", None),
        ("com.solegram.messenger.plugins", None), ("com.solegram.messenger.wallet", None),
        ("com.solegram.messenger.SolegramSecrets", None), ("com.solegram.messenger.ApiCredentials", None),
        ("com.solegram.messenger.SolegramConfig", None), ("com.solegram.messenger.SolegramCloud", None), ("com.solegram.messenger.SolegramBadges", None),
        ("com.solegram.messenger.updater", None),
        # Chaquopy's own module: the raw jclass / cast without the guard's checks
        ("java.chaquopy", None),
    )

    def import_rule(name):
        for prefix, permission in import_rules:
            if name == prefix or name.startswith(prefix + "."):
                return True, permission
        return False, None

    def import_denied(name, frame):
        """Whether check_import would refuse this package to the plugin on the stack (no report, no raise)."""
        matched, permission = import_rule(name)
        if not matched:
            return False
        if sdk_init(frame):
            return False
        pid = plugin_at(frame)
        if pid is None:
            return False
        return permission is None or not permits(pid, permission)

    def check_import(name, frame):
        matched, permission = import_rule(name)
        if not matched:
            return
        if sdk_init(frame):
            return
        pid = plugin_at(frame)
        if pid is None:
            return
        if permission is None:
            deny(pid, "tamper" if ("plugins" in name or "xposed" in name)
                 else ("files" if name.startswith(("java.io", "java.nio")) else "secrets"), name)
        if not permits(pid, permission):
            deny(pid, "native" if permission == "dex" else permission, name)

    original_jclass = java.jclass

    # --- PluginsController (installing, enabling, deleting plugins, the security policy) is never given to a plugin.
    # Plugins written against it get a stand-in instead: the read-only parts, and the parts that act on the plugin
    # itself (its settings, hooks, menu items). Anything else on it is refused with its name, so it is clear what was
    # asked for.
    pc_name = "com.solegram.messenger.plugins.PluginsController"
    pc_passthrough = ("isEngineAvailable", "isEngineRunning", "hasLoadedPlugins", "getLoadedCount", "hasRequestHooks",
                      "hasUpdateHooks", "hasSendMessageHooks", "isEnabledInPrefs", "getPluginsDir", "tlName",
                      "resolveDrawable", "isPluginFileName", "pluginsQueue", "APP_EVENT_START", "APP_EVENT_STOP",
                      "APP_EVENT_PAUSE", "APP_EVENT_RESUME")
    # what manages plugins or the protection: never through the stand-in
    pc_never = ("install", "inspect", "delete", "setEnabled", "reloadPlugin", "applySecurityPolicy", "rescan",
                "applyEngineState", "applyDevMode", "setEngine", "getEngine", "init", "exportState",
                "clearAutoSafeModeFlag", "onMenuItemClick", "getMenuItems",
                # the real class through the stand-in = reflection onto everything above
                "getClass", "class_", "__javaclass__")
    pc_own = ("getSettingJson", "setSettingJson", "getAllSettingsJson", "clearSettings", "notifySettingsReload",
              "registerHook", "unregisterHook", "registerSendMessageHook", "unregisterSendMessageHook",
              "setUpdatesHook", "addMenuItem", "removeMenuItem", "reportHookError")

    class PluginInfo(object):
        """What a plugin may know of an installed plugin (a copy: changing it changes nothing)."""
        __slots__ = ("id", "name", "description", "author", "version", "icon", "enabled", "loaded")

        def __init__(self, meta):
            for field in ("id", "name", "description", "author", "version", "icon"):
                value = getattr(meta, field, None)
                object.__setattr__(self, field, None if value is None else str(value))
            for field in ("enabled", "loaded"):
                object.__setattr__(self, field, bool(getattr(meta, field, False)))

        def __setattr__(self, key, value):
            raise AttributeError("read-only")

        def __repr__(self):
            return "PluginInfo(%r)" % (self.id,)

    def plugins_controller_for(pid):
        real = original_jclass(pc_name)

        class PluginsControllerView(object):
            __slots__ = ()

            def __getattr__(self, attr):
                if attr == "getInstance":
                    return lambda: self
                if attr in pc_passthrough:
                    return getattr(real, attr)
                if attr in pc_own:
                    method = getattr(real, attr)

                    def own(plugin_id, *rest):
                        if str(plugin_id) != pid:
                            deny(pid, "tamper", "%s.%s for another plugin" % (pc_name, attr))
                        return method(plugin_id, *rest)
                    own.__name__ = attr
                    return own
                if attr == "getPlugin":
                    def get_plugin(plugin_id):
                        meta = real.getInstance().getPlugin(plugin_id)
                        return None if meta is None else PluginInfo(meta)
                    return get_plugin
                if attr == "getPlugins":
                    return lambda: [PluginInfo(m) for m in real.getInstance().getPlugins()]
                if attr in pc_never or attr.startswith("dispatch"):
                    deny(pid, "tamper", "%s.%s" % (pc_name, attr))
                # anything else (queues, look-ups, state): as the real one has it
                try:
                    return getattr(real.getInstance(), attr)
                except AttributeError:
                    return getattr(real, attr)

            def __setattr__(self, key, value):
                deny(pid, "tamper", "%s.%s" % (pc_name, key))

            def __repr__(self):
                return "<PluginsController (plugin view)>"

        return PluginsControllerView()

    # --- Java's ways to files. Plugins need some (Bitmap.compress writes only into a Java stream), but a raw stream,
    # writer or java.io.File would take any path past the checks open() gets. A plugin asking for one of these classes
    # itself gets a stand-in that checks the path the same way (the session, keys, preferences and databases are never
    # read; plugin code, the unpacked Elyx plugins and Python itself are never written, renamed or deleted) and then
    # makes the real object. java.io.File: a File naming a guarded place (another plugin's unpacked folder, plugin
    # code, the guard's own places, a secret) is not made for a plugin at all, so its mutators (delete, renameTo,
    # setWritable...) can't be aimed there; a File the plugin got another way (listFiles of a folder it may name) is
    # beyond this check — the Elyx importer still refuses any module whose bytes are not the unpacked ones.
    java_streams = {"java.io.FileInputStream": "r", "java.io.FileReader": "r", "java.io.FileOutputStream": "w",
                    "java.io.FileWriter": "w", "java.io.RandomAccessFile": "raf",
                    "java.io.PrintWriter": "pw", "java.io.PrintStream": "pw", "java.util.Formatter": "pw",
                    "java.util.Scanner": "scan", "java.util.zip.ZipFile": "r", "java.util.jar.JarFile": "r",
                    "java.io.File": "file"}

    def stream_path(target):
        if isinstance(target, (str, bytes)) or hasattr(target, "__fspath__"):
            try:
                return os.fsdecode(os.fspath(target))
            except Exception:
                return None
        # a java.io.File (or a java.nio.file.Path got some other way)
        for getter_name in ("getAbsolutePath", "toAbsolutePath"):
            getter = getattr(target, getter_name, None)
            if callable(getter):
                try:
                    return str(getter())
                except Exception:
                    return None
        return None

    def java_class_name(obj):
        try:
            return str(obj.getClass().getName())
        except Exception:
            return ""

    def own_elyx(pid, path):
        mount = elyx["mounts"].get(pid)
        return mount is not None and under(path, mount["root"])

    def check_java_path(pid, name, path, write, construct=False):
        """The resolved path, after the same checks open() gets (construct: a java.io.File, which can be mutated)."""
        try:
            resolved = os.path.realpath(path)
        except Exception:
            resolved = path
        inside = norm(resolved)
        if inside is not None:
            if secret(inside):
                deny(pid, "secrets", os.path.basename(inside))
            if (write or construct) and guarded(inside) and not (construct and own_elyx(pid, inside)):
                deny(pid, "files", inside)
            if write and inside.lower().endswith(code_ext) and not (permits(pid, "native") or permits(pid, "dex")):
                deny(pid, "native", os.path.basename(inside))
        return resolved

    def file_path(args):
        """The path a java.io.File constructor would get: (path), (parent, child), (File parent, child), (URI)."""
        if len(args) == 1:
            if java_class_name(args[0]) == "java.net.URI":
                try:
                    return str(args[0].getPath())
                except Exception:
                    return None
            return stream_path(args[0])
        if len(args) == 2:
            child = stream_path(args[1])
            if child is None:
                return None
            if args[0] is None:
                return child
            parent = stream_path(args[0])
            if parent is None:
                return None
            # Java's rule, not os.path.join's: File(parent, "/x") is parent/x (a leading "/" of the child does NOT
            # restart from the root), and File("", "x") is /x
            base = parent if parent else "/"
            return base.rstrip("/") + "/" + child.lstrip("/")
        return None

    def java_stream_for(pid, name):
        real = original_jclass(name)
        mode = java_streams[name]

        class JavaStreamView(object):
            __slots__ = ()

            def __call__(self, *args):
                if not args:
                    return real()
                first = args[0]
                if java_class_name(first) == "java.io.FileDescriptor":
                    # an open descriptor: the guard can't see where it leads
                    deny(pid, "files", "%s(FileDescriptor)" % name)
                if mode == "file":
                    path = file_path(args)
                    if path is None:
                        deny(pid, "files", "%s(%s)" % (name, type(first).__name__))
                    check_java_path(pid, name, path, write=False, construct=True)
                    return real(*args)
                if mode == "scan":
                    # Scanner(String) scans that text; a File or Path names a file to read
                    if isinstance(first, str) or stream_path(first) is None:
                        return real(*args)
                    check_java_path(pid, name, stream_path(first), write=False)
                    return real(*args)
                path = stream_path(first)
                if path is None:
                    if mode == "pw":
                        return real(*args)  # a stream, a writer, an Appendable, a Locale: no file of its own
                    deny(pid, "files", "%s(%s)" % (name, type(first).__name__))
                write = mode in ("w", "pw") or (mode == "raf" and len(args) > 1 and "w" in str(args[1]))
                resolved = check_java_path(pid, name, path, write)
                # the checked, resolved path goes to Java (not a link that could be swapped afterwards)
                return real(resolved, *args[1:])

            def __getattr__(self, attr):
                if mode == "file" and attr == "createTempFile":
                    def create_temp_file(prefix, suffix, directory=None):
                        if directory is not None:
                            check_java_path(pid, name, stream_path(directory) or "", write=True, construct=True)
                            return real.createTempFile(prefix, suffix, directory)
                        return real.createTempFile(prefix, suffix)
                    return create_temp_file
                return getattr(real, attr)

            def __repr__(self):
                return "<%s (checked)>" % name

        return JavaStreamView()

    def plugins_controller_wanted(name, frame):
        """A stand-in, when the plugin itself (not the SDK on its behalf) asks for PluginsController or a Java file
        stream; None for every other name."""
        name = str(name).replace("/", ".")
        if name != pc_name and name not in java_streams:
            return None
        pid = plugin_at(frame, immediate=True)
        if pid is None:
            return None
        return plugins_controller_for(pid) if name == pc_name else java_stream_for(pid, name)

    # Telegram 13.5 generates its TL classes: TLRPC.TL_messages_getHistory and the like come from a stand-in
    from solegram_tl import make_view
    tl_view = make_view(lambda name: original_jclass(name)
                        if name.startswith(("org.telegram.tgnet.", "org.telegram.tlgen.")) else None)

    def guarded_jclass(name, *args, **kwargs):
        view = plugins_controller_wanted(name, caller(1))
        if view is None:
            view = tl_view(name)
        if view is not None:
            return view
        check_java(name, caller(1))
        return original_jclass(name, *args, **kwargs)

    guarded_jclass.__doc__ = getattr(original_jclass, "__doc__", None)
    guarded_jclass.__name__ = "jclass"
    # only the public name: Chaquopy's own lookups (java.chaquopy) stay untouched
    java.jclass = guarded_jclass

    # --- structured (Elyx) plugins: ElyxPlugins.<id>[.<module>...] is imported only by this importer. The engine
    # mounts an unpacked plugin (elyx_mount, refused from plugin code); this finder resolves the names to files under
    # that plugin's folder (and its unpacked wheels), the loader creates every module itself, registers its globals
    # with the plugin BEFORE any of its code runs, reads the source from the checked real path and runs it. Only the
    # guard registers module globals: plugin code can't get a dict of its own choosing counted as a plugin, and can't
    # get its code counted as another plugin's.
    import hashlib
    import importlib.machinery as _machinery

    elyx_ns = "ElyxPlugins"
    elyx_data_ext = (".json", ".yaml", ".yml", ".txt")
    elyx_lock = threading.RLock()
    # plugin id -> {"root", "search", "local", "on_module"}; specs this finder handed out (by identity), not created
    # yet; modules the loader created, not executed yet. A spec / module from anywhere else is refused.
    elyx = {"mounts": {}}
    elyx_issued = {}
    elyx_created = {}
    # what importlib sets on a fresh module before exec_module: anything more was put there by someone else
    elyx_module_keys = frozenset(("__name__", "__doc__", "__package__", "__loader__", "__spec__", "__path__",
                                  "__file__", "__cached__"))
    # top-level names an Elyx plugin's absolute imports never take from its own folder: the standard library, Java,
    # the app's plugin SDK. "utils" is deliberately not here: it is only an internal package of the runtime (imported by
    # the runtime itself, never redirected) and plugins commonly have a utils module of their own.
    elyx_sdk = {"android_utils", "base_plugin", "client_utils", "dev_server", "file_utils", "hook_utils", "intents",
                "log_utils", "markdown_utils", "plugin_registry", "plugin_settings", "solegram_guard", "solegram_pip",
                "solegram_runtime", "extera_utils", "ui", "elyx"}
    try:
        for _entry in os.listdir(sdk_dir):
            _stem = _entry[:-3] if _entry.endswith(".py") else _entry
            if _stem.isidentifier():
                elyx_sdk.add(_stem)
    except Exception:
        pass  # Chaquopy may run the SDK straight from the APK: the fixed list above stands
    elyx_sdk.discard("utils")
    elyx_reserved = frozenset(elyx_sdk | {"android", "androidx", "com", "de", "elyx", "importlib", "java", "javax",
                                          "dalvik", "kotlin", "org", "ui", elyx_ns}
                              | set(getattr(sys, "stdlib_module_names", ())))

    def elyx_confined(mount, path):
        """The real path, when it stays inside the plugin's unpacked folder (Java refuses links; checked anyway)."""
        try:
            real = os.path.realpath(path)
        except Exception:
            return None
        return real if under(real, mount["root"]) else None

    def elyx_resolve(mount, parts):
        """(kind, real path) of the module <parts> inside the plugin (package, source, data, namespace), or None."""
        for base in mount["search"]:
            node = os.path.join(base, *parts)
            candidates = [("package", os.path.join(node, "__init__.py")), ("source", node + ".py")]
            candidates += [("data", node + ext) for ext in elyx_data_ext]
            for kind, candidate in candidates:
                real = elyx_confined(mount, candidate)
                if real is not None and os.path.isfile(real):
                    return kind, real
            real = elyx_confined(mount, node)
            if real is not None and os.path.isdir(real):
                return "namespace", real
        return None

    def elyx_refuse(detail):
        pid = plugin_at(caller(1))  # from whoever called the loader (importlib, or plugin code calling it straight)
        if pid is not None:
            deny(pid, "tamper", detail)
        raise ImportError(detail)

    def elyx_cross(name, fromlist, frame):
        """ElyxPlugins.<other>... asked for by a plugin: another plugin's modules are not its to import (to run that
        code as the other plugin, or to read what it keeps)."""
        pid = plugin_at(frame)
        if pid is None:
            return
        parts = name.split(".")
        if len(parts) > 1:
            targets = [parts[1]]
        else:
            targets = [str(item) for item in (fromlist or ()) if isinstance(item, str)] or ["*"]
        for target in targets:
            if target != pid:
                deny(pid, "tamper", "%s.%s of another plugin" % (elyx_ns, target))

    def elyx_cross_relative(name, globals_, level, fromlist, frame):
        """A relative import resolves against the __package__ in the globals it is given (which code can forge)."""
        try:
            # as importlib finds it: __package__, else __spec__.parent, else __name__ (its parent for a module)
            g = globals_ or {}
            package = g.get("__package__") or getattr(g.get("__spec__"), "parent", None)
            if not package:
                package = g.get("__name__") or ""
                if isinstance(package, str) and "__path__" not in g:
                    package = package.rpartition(".")[0]
        except Exception:
            return
        if not isinstance(package, str) or not (package == elyx_ns or package.startswith(elyx_ns + ".")):
            return
        bits = package.split(".")
        if level > len(bits):
            return
        base = ".".join(bits[:len(bits) - level + 1])
        elyx_cross(base + "." + name if name else base, fromlist, frame)

    def elyx_redirect(name, frame):
        """ElyxPlugins.<id>.<name> for an absolute import written in an Elyx plugin's own module, else None. The
        plugin is found from the registry by the importing frame's globals (a key in the globals could be forged)."""
        pid = plugin_at(frame, immediate=True)
        if pid is None:
            return None
        mount = elyx["mounts"].get(pid)
        if mount is None:
            return None
        parts = name.split(".")
        if not all(part.isidentifier() for part in parts):
            # "../x", "/data/...", "a..b": no module is called that; a path smuggled in as a module name
            deny(pid, "tamper", "module name %r" % name[:80])
        if parts[0] in elyx_reserved:
            return None
        local = mount["local"]
        hit = local.get(name)
        if hit is None:
            hit = elyx_resolve(mount, parts) is not None
            if len(local) < 1024:
                local[name] = hit
        return "%s.%s.%s" % (elyx_ns, pid, name) if hit else None

    class _ElyxMissing(KeyError, AttributeError):
        pass

    class ElyxDataDict(dict):
        """Data of a data module: a dict with attribute access (missing names raise KeyError, as Elyx's LazyDict)."""

        def __getattr__(self, name):
            if name.startswith("__") and name.endswith("__"):
                raise AttributeError(name)
            try:
                return self[name]
            except KeyError:
                # both: Elyx code catches KeyError, hasattr()/getattr(d, x, default) need AttributeError
                raise _ElyxMissing(name)

    def elyx_wrap(value):
        if isinstance(value, dict):
            return ElyxDataDict({k: elyx_wrap(v) for k, v in value.items()})
        if isinstance(value, (list, tuple)):
            return [elyx_wrap(v) for v in value]
        return value

    # names of a data module that its keys never replace (a JSON key "data" or "get" stays reachable as module["data"])
    elyx_data_names = frozenset(("data", "content", "get"))

    class ElyxDataModule(types.ModuleType):
        """A .json / .yaml / .yml / .txt file imported as a module: its content in .data (and .content), a mapping's
        keys also as attributes and items."""

        def __getitem__(self, key):
            return self.__dict__["data"][key]

        def get(self, key, default=None):
            data = self.__dict__.get("data")
            return data.get(key, default) if isinstance(data, dict) else default

    class ElyxLoader(object):
        __slots__ = ()

        def create_module(self, spec):
            with elyx_lock:
                issued = elyx_issued.pop(id(spec), None)
            if issued is None or issued[0] is not spec:
                elyx_refuse("an Elyx module spec the importer did not issue")
            _spec, pid, kind, path = issued
            module = (ElyxDataModule if kind == "data" else types.ModuleType)(spec.name)
            with elyx_lock:
                elyx_created[id(module)] = (module, pid, kind, path, spec)
            return module

        def exec_module(self, module):
            with elyx_lock:
                created = elyx_created.pop(id(module), None)
            if created is None or created[0] is not module:
                # a module someone else made (or a reload): its globals would be whatever they put there
                elyx_refuse("an Elyx module the importer did not create")
            _module, pid, kind, path, spec = created
            if getattr(module, "__spec__", None) is not spec or not set(module.__dict__) <= elyx_module_keys:
                elyx_refuse("a pre-filled Elyx module")
            name = spec.name
            package = kind in ("root", "package", "namespace")
            if package:
                module.__path__ = []  # children come from this finder only, never from a path search
            module.__package__ = name if package else name.rpartition(".")[0]
            if kind in ("root", "namespace"):
                return  # no code: nothing to register or run
            mount = elyx["mounts"].get(pid)
            if mount is None:
                raise ImportError("plugin %s is not loaded" % pid)
            real = elyx_confined(mount, path)
            if real is None or real != path or not os.path.isfile(real):
                raise ImportError("Elyx module %s moved" % name)
            module.__file__ = real
            with open(real, "rb") as handle:
                raw = handle.read()
            # only the bytes Java unpacked (and the analysis saw) run: a module changed, replaced or added on disk since
            # (by anything — a Java File a plugin got hold of, reflection) is refused
            relative = os.path.relpath(real, mount["root"]).replace(os.sep, "/")
            want = mount["files"].get(relative)
            if want is None or want[0] != len(raw) or want[1] != hashlib.sha256(raw).hexdigest():
                raise ImportError("Elyx module %s is not the one that was installed" % name)
            if kind == "data":
                ext = os.path.splitext(real)[1].lower()
                if ext == ".txt":
                    data = raw.decode("utf-8")
                elif ext == ".json":
                    import json
                    data = json.loads(raw.decode("utf-8"))
                else:
                    import yaml
                    data = yaml.safe_load(raw.decode("utf-8"))
                data = elyx_wrap(data)
                module.data = data
                module.content = data
                if isinstance(data, dict):
                    for key, value in data.items():
                        if isinstance(key, str) and key.isidentifier() and not key.startswith("_") and key not in elyx_data_names:
                            setattr(module, key, value)
                return
            # from here on, what this module's code does is the plugin's: registered before a line of it runs
            registry[id(module.__dict__)] = (module.__dict__, pid, generation.get(pid, 0))
            callback = mount.get("on_module")
            if callback is not None:
                try:
                    callback(real, pid)
                except Exception:
                    pass
            # the very text PluginSecurity analyzed: strict UTF-8, no BOM, \r\n and \r as \n — compiled as a str, so a
            # PEP 263 coding cookie (utf-7...) can't make Python read other code than the analysis saw
            exec(compile(source_text(raw), real, "exec", dont_inherit=True), module.__dict__)

    elyx_loader = ElyxLoader()

    class ElyxFinder(object):
        __slots__ = ()

        def find_spec(self, fullname, path=None, target=None):
            if not isinstance(fullname, str) or not (fullname == elyx_ns or fullname.startswith(elyx_ns + ".")):
                return None
            parts = fullname.split(".")
            if len(parts) == 1:
                kind, origin = "root", None
                pid = None
            else:
                pid = parts[1]
                asker = plugin_at(caller(1))
                if asker is not None and asker != pid:
                    deny(asker, "tamper", "%s.%s of another plugin" % (elyx_ns, pid))
                if not all(part.isidentifier() for part in parts[2:]):
                    if asker is not None:
                        deny(asker, "tamper", "module name %r" % fullname[:80])
                    return None
                mount = elyx["mounts"].get(pid)
                if mount is None:
                    return None
                if len(parts) == 2:
                    init = elyx_confined(mount, os.path.join(mount["root"], "__init__.py"))
                    kind, origin = ("package", init) if init is not None and os.path.isfile(init) else ("namespace", mount["root"])
                else:
                    found = elyx_resolve(mount, parts[2:])
                    if found is None:
                        return None
                    kind, origin = found
            is_package = kind in ("root", "package", "namespace")
            spec = _machinery.ModuleSpec(fullname, elyx_loader, origin=origin if kind in ("package", "source", "data") else None,
                                         is_package=is_package)
            spec.has_location = kind in ("package", "source", "data")
            if is_package:
                spec.submodule_search_locations = []
            with elyx_lock:
                if len(elyx_issued) > 1024:
                    # specs asked for and never used (importlib.util.find_spec): the oldest go
                    for key in list(elyx_issued)[:512]:
                        elyx_issued.pop(key, None)
                elyx_issued[id(spec)] = (spec, pid, kind, origin)
            return spec

        def invalidate_caches(self):
            for mount in list(elyx["mounts"].values()):
                mount["local"].clear()

    elyx_finder = ElyxFinder()

    # --- code is imported from the plugins folder only through the finder above. Any other way there — the folder (or
    # an installed .elyx archive, which zipimport would open) put on sys.path, a package __path__ pointing into it,
    # importlib.util.spec_from_file_location on a file in it — would run plugin code unregistered (as the app's own)
    # and unanalyzed. Two layers: this finder, ahead of PathFinder, drops such sys.path entries and refuses such
    # package paths; and the open_code wrapper below refuses to read code from there for any importer at all.
    def plugins_place(entry):
        if not isinstance(entry, (str, bytes)) and not hasattr(entry, "__fspath__"):
            return False
        path = norm(entry)
        return path is not None and under(path, plugins_dir)

    sentinel_seen = [None]  # the sys.path last found clean (checked again only when it changes)

    class PluginsPathSentinel(object):
        __slots__ = ()

        def find_spec(self, fullname, path=None, target=None):
            if not isinstance(fullname, str) or fullname == elyx_ns or fullname.startswith(elyx_ns + "."):
                return None
            current = tuple(sys.path)
            bad = [] if current == sentinel_seen[0] else [e for e in current if plugins_place(e)]
            sentinel_seen[0] = None if bad else current
            if bad:
                for entry in bad:
                    try:
                        sys.path.remove(entry)
                    except ValueError:
                        pass
                    sys.path_importer_cache.pop(entry, None)
                pid = plugin_at(caller(1))
                if pid is not None:
                    deny(pid, "tamper", "the plugins folder on sys.path")
            if path is not None and any(plugins_place(e) for e in list(path)):
                pid = plugin_at(caller(1))
                deny(pid if pid is not None else "", "tamper", "a package path into the plugins folder: %s" % fullname)
            return None

        def invalidate_caches(self):
            pass

    plugins_sentinel = PluginsPathSentinel()
    sys.meta_path.insert(0, plugins_sentinel)

    def elyx_mount(plugin_id, root, search=(), on_module=None):
        """The engine mounts an unpacked plugin: <root> and the extra folders (entry folder, wheels) inside it."""
        control_caller_ok(1)
        plugin_id = str(plugin_id)
        real_root = os.path.realpath(str(root))
        if not elyx_dir or not under(real_root, os.path.realpath(elyx_dir)) or not os.path.isdir(real_root):
            raise ValueError("an Elyx plugin is mounted only from the plugins' unpack folder")
        folders = [real_root]
        for extra in search or ():
            real = os.path.realpath(os.path.join(real_root, str(extra)))
            if not under(real, real_root) or not os.path.isdir(real):
                raise ValueError("an Elyx search folder outside the plugin: %r" % (extra,))
            if real not in folders:
                folders.append(real)
        # the manifest Java wrote (plugins can't write there): size and SHA-256 of every unpacked file
        try:
            import json as _json
            with open(os.path.join(real_root, ".sg_meta.json"), "rb") as handle:
                manifest = _json.loads(handle.read().decode("utf-8"))
            files = {str(k): (int(v[0]), str(v[1])) for k, v in manifest["files"].items()}
            if manifest.get("id") != plugin_id:
                raise ValueError("manifest of another plugin")
        except Exception as e:
            raise ValueError("an Elyx plugin without a valid manifest: %s" % e)
        with elyx_lock:
            elyx["mounts"][plugin_id] = {"root": real_root, "search": folders, "local": {}, "on_module": on_module,
                                         "files": files}
            if elyx_finder not in sys.meta_path:
                sys.meta_path.insert(0, elyx_finder)

    def elyx_unmount(plugin_id):
        control_caller_ok(1)
        plugin_id = str(plugin_id)
        prefix = "%s.%s" % (elyx_ns, plugin_id)
        with elyx_lock:
            elyx["mounts"].pop(plugin_id, None)
            for store in (elyx_issued, elyx_created):
                for key in [k for k, v in store.items() if v[1] == plugin_id]:
                    store.pop(key, None)
        for name in [n for n in list(sys.modules) if n == prefix or n.startswith(prefix + ".")]:
            sys.modules.pop(name, None)
        # importlib also hung the package on ElyxPlugins as an attribute: it would keep the old modules reachable
        root_module = sys.modules.get(elyx_ns)
        if root_module is not None:
            root_module.__dict__.pop(plugin_id, None)

    original_import = builtins.__import__

    def guarded_import(name, globals=None, locals=None, fromlist=(), level=0):
        if level == 0 and name:
            if name.split(".", 1)[0] in java_roots:
                frame = caller(1)
                # the module being pulled in (import java.io, importlib.import_module("java.io")); with a from-list
                # the plugin takes named classes out of it and gets no handle to the package itself, so the
                # classes are checked one by one instead: "from java.io import File" is fine, FileInputStream
                # is not ("from java import io" still checks the package, as java.io below)
                if not fromlist or "*" in fromlist:
                    check_import(name, frame)
                views = {}
                tl_items = set()
                if fromlist:
                    for item in fromlist:
                        if not isinstance(item, str) or item == "*":
                            continue
                        view = plugins_controller_wanted(name + "." + item, frame)
                        if view is None:
                            view = tl_view(name + "." + item)
                            if view is not None:
                                tl_items.add(item)
                        if view is not None:
                            views[item] = view
                            continue
                        # from java.io import FileInputStream  /  from java import io
                        check_java(name + "." + item, frame)
                        if not item[:1].isupper():
                            # a package (Java packages are lower case, classes start with a capital)
                            check_import(name + "." + item, frame)
                    if views or import_denied(name, frame):
                        # __import__ hands back the package itself: a plugin calling it straight would get all
                        # of java.io past the checks, so it gets a stand-in holding only the checked names; and a
                        # from-import of a checked class (java.util.Formatter, java.io.File) must give its stand-in,
                        # not the real class the package holds
                        # (an old TL class may be gone from Java: not asked for)
                        wanted = tuple(i for i in fromlist if i not in tl_items)
                        module = original_import(name, globals, locals, wanted, level) if wanted else None
                        stand_in = types.ModuleType(name)
                        for item in fromlist:
                            if isinstance(item, str) and item != "*":
                                if item in views:
                                    setattr(stand_in, item, views[item])
                                    continue
                                try:
                                    setattr(stand_in, item, getattr(module, item))
                                except AttributeError:
                                    pass
                        return stand_in
            elif name == "solegram_guard":
                # the plugin's own import statement only (the SDK imports the guard for it)
                pid = plugin_at(caller(1), immediate=True)
                if pid is not None:
                    deny(pid, "tamper", name)
            elif elyx["mounts"]:
                frame = caller(1)
                if name == elyx_ns or name.startswith(elyx_ns + "."):
                    elyx_cross(name, fromlist, frame)
                else:
                    full = elyx_redirect(name, frame)
                    if full is not None:
                        # an Elyx plugin's absolute import of its own module (import src.helpers, from utils import x):
                        # its package under ElyxPlugins.<id>, never a global module of that name
                        original_import(full, globals, locals, fromlist, 0)
                        if fromlist:
                            return sys.modules[full]
                        return sys.modules[full[:len(full) - len(name)] + name.partition(".")[0]]
        elif level and elyx["mounts"]:
            elyx_cross_relative(name, globals, level, fromlist, caller(1))
        return original_import(name, globals, locals, fromlist, level)

    builtins.__import__ = guarded_import

    # importlib.import_module does not go through builtins.__import__, so the same package check is put on it;
    # a plugin reaching dangerous Java packages or the guard module through importlib is stopped the same way
    try:
        import importlib as _importlib
        original_import_module = _importlib.import_module

        def guarded_import_module(name, package=None):
            if name and not name.startswith("."):
                root = name.split(".", 1)[0]
                if root in java_roots:
                    check_import(name, caller(1))
                elif name == "solegram_guard":
                    pid = plugin_at(caller(1), immediate=True)
                    if pid is not None:
                        deny(pid, "tamper", name)
                elif elyx["mounts"]:
                    if root == elyx_ns:
                        elyx_cross(name, (), caller(1))
                    else:
                        full = elyx_redirect(name, caller(1))
                        if full is not None:
                            return original_import_module(full)
            elif name and elyx["mounts"] and isinstance(package, str):
                elyx_cross_relative(name.lstrip("."), {"__package__": package}, len(name) - len(name.lstrip(".")), (), caller(1))
            return original_import_module(name, package)

        guarded_import_module.__name__ = "import_module"
        _importlib.import_module = guarded_import_module
    except Exception:
        pass

    # --- threads a plugin starts are tagged, so what runs on them is still attributed to the plugin even when
    # the thread's work is a stdlib function with no plugin frame on it: threading.Thread(target=shutil.copyfile),
    # a thread pool the plugin fed (ThreadPoolExecutor.submit), raw _thread. Every new OS thread, whatever starts
    # it, comes through one of these low-level primitives; the function it will run is wrapped so that, while it
    # runs, this thread is noted as the plugin's. The plugin is looked for anywhere under the code that started
    # the thread (fail closed): the app itself is Java and almost never makes a Python thread, so a Python thread
    # born while a plugin is on the stack is the plugin's doing. The tag is dropped the moment the thread ends.
    def run_as(owner, func, args, kwargs):
        ident = _thread.get_ident()
        prev = thread_owner.get(ident)
        thread_owner[ident] = owner
        try:
            return func(*args, **(kwargs or {}))
        finally:
            if prev is None:
                thread_owner.pop(ident, None)
            else:
                thread_owner[ident] = prev
    run_as_code[0] = run_as.__code__

    # --- the SDK's wrappers that Java calls later (queued tasks, request callbacks, Runnables, listeners) run what a
    # plugin gave them with no plugin frame on the stack when it is a builtin or a partial (run_on_queue(partial(exec,
    # src))): they capture the plugin when they are made and run the callable as the plugin's. The capture is an
    # opaque token known only here (a made-up or copied-class token means nobody: no rights are gained by it).
    class _Owner(object):
        __slots__ = ("__weakref__",)
    token_owner = _weakref.WeakKeyDictionary()

    def capture():
        owner = owner_at(caller(1))
        if owner is None:
            return None
        tok = _Owner()
        token_owner[tok] = owner
        return tok

    def call_as(tok, func, args, kwargs):
        owner = token_owner.get(tok) if isinstance(tok, _Owner) else None
        if owner is None:
            return func(*args, **(kwargs or {}))
        return run_as(owner, func, args, kwargs)

    def wrap_thread_primitive(module, attr):
        original = getattr(module, attr, None)
        if not callable(original):
            return
        def guarded(func, *a, **k):
            owner = owner_at(caller(1))  # the plugin (and its generation) under whoever is starting this thread
            wrapped = func if owner is None else (lambda *fa, **fk: run_as(owner, func, fa, fk))
            return original(wrapped, *a, **k)
        guarded.__name__ = getattr(original, "__name__", attr)
        try:
            setattr(module, attr, guarded)
        except Exception:
            pass

    # the OS primitive in _thread (for raw users), and the names threading cached from it at its own import
    for _m, _a in ((_thread, "start_new_thread"), (_thread, "start_joinable_thread"),
                   (threading, "_start_new_thread"), (threading, "_start_joinable_thread")):
        wrap_thread_primitive(_m, _a)

    def control_caller_ok(depth):
        """These are the engine's to call, never a plugin's. A plugin that got a handle to this module
        (sys.modules, a cached import) and tries to unregister itself or register something is stopped: its
        own frames are on the stack, the engine's calls run with none."""
        pid = plugin_at(sys._getframe(depth + 1))
        if pid is not None:
            deny(pid, "tamper", "guard control")

    def check_control():
        """For the SDK's own engine-only entry points (the elyx facade's environment registry)."""
        control_caller_ok(1)

    def register(module_globals, plugin_id):
        control_caller_ok(1)
        plugin_id = str(plugin_id)
        registry[id(module_globals)] = (module_globals, plugin_id, generation.get(plugin_id, 0))

    def revoke(plugin_id):
        """The plugin unloaded: what is left of this instance keeps its identity, revoked (see generation)."""
        control_caller_ok(1)
        plugin_id = str(plugin_id)
        generation[plugin_id] = generation.get(plugin_id, 0) + 1

    def forget(plugin_id):
        # the plugin was deleted: revoked like an unload. Its entries stay: dropping them would make code it left
        # running pass for the app's own code
        control_caller_ok(1)
        plugin_id = str(plugin_id)
        generation[plugin_id] = generation.get(plugin_id, 0) + 1

    def check_own(plugin_id, what):
        """A plugin acts on its own things only (its settings...): refused when other plugin code is on the stack."""
        pid = plugin_at(caller(2))
        if pid is not None and pid != str(plugin_id):
            deny(pid, "tamper", "%s of another plugin" % what)

    def current_plugin():
        try:
            return plugin_at(caller(1))
        except Exception:
            return None

    def opened_secret(fd):
        try:
            target = os.readlink("/proc/self/fd/%d" % fd)
        except Exception:
            return None
        path = norm(target, real=False)
        return path if path is not None and secret(path) else None

    def wrap_opener(module, attr, fd_of):
        original = getattr(module, attr, None)
        if not callable(original):
            return
        def checked(*a, **k):
            result = original(*a, **k)
            try:
                fd = fd_of(result)
                hit = opened_secret(fd) if isinstance(fd, int) and fd >= 0 else None
            except Exception:
                hit = None
            if hit is not None:
                try:
                    (os.close(result) if isinstance(result, int) else result.close())
                except Exception:
                    pass
                pid = plugin_at(caller(1))
                deny(pid if pid is not None else "", "secrets", os.path.basename(hit))
            return result
        checked.__name__ = getattr(original, "__name__", attr)
        try:
            setattr(module, attr, checked)
        except Exception:
            pass

    # importlib (source and bytecode files) and zipimport read code through io.open_code: never from the plugins folder
    import _io as _io_native
    original_open_code = getattr(_io_native, "open_code", None)
    if callable(original_open_code):
        def checked_open_code(path):
            if plugins_place(path):
                pid = plugin_at(caller(1))
                deny(pid if pid is not None else "", "tamper", "code read from the plugins folder: %s" % os.path.basename(str(path)))
            return original_open_code(path)

        checked_open_code.__name__ = "open_code"
        _io_native.open_code = checked_open_code

    import io as _io_mod
    if getattr(_io_mod, "open_code", None) is original_open_code:
        _io_mod.open_code = _io_native.open_code
    _orig_open = builtins.open
    wrap_opener(builtins, "open", lambda f: f.fileno())
    if getattr(_io_mod, "open", None) is _orig_open:
        _io_mod.open = builtins.open
    else:
        wrap_opener(_io_mod, "open", lambda f: f.fileno())
    wrap_opener(os, "open", lambda fd: fd)

    _api.update(capture=capture, call_as=call_as)
    _api.update(register=register, forget=forget, current_plugin=current_plugin, check_java_class=check_java_class,
                elyx_mount=elyx_mount, elyx_unmount=elyx_unmount, check_control=check_control, revoke=revoke,
                check_own=check_own)
    sys.addaudithook(hook)


def register(module_globals, plugin_id):
    _api["register"](module_globals, plugin_id)


def capture():
    """An opaque token for the plugin whose code is asking (None outside a plugin)."""
    return _api["capture"]() if _api else None


def call_as(token, func, /, *args, **kwargs):
    """Runs func as the plugin the token was captured for (the SDK's callbacks that Java calls later)."""
    if _api:
        return _api["call_as"](token, func, args, kwargs)
    return func(*args, **kwargs)


def forget(plugin_id):
    _api["forget"](plugin_id)


def current_plugin():
    return _api["current_plugin"]() if _api else None


def check_java_class(name):
    if _api:
        _api["check_java_class"](name)


def elyx_mount(plugin_id, root, search=(), on_module=None):
    _api["elyx_mount"](plugin_id, root, search, on_module)


def elyx_unmount(plugin_id):
    if _api:
        _api["elyx_unmount"](plugin_id)


def check_control():
    """Refuses (as tamper) when plugin code is on the stack: for engine-only calls of the SDK."""
    if _api:
        _api["check_control"]()


def revoke(plugin_id):
    """The engine unloaded the plugin: code of that instance is still the plugin's, with no rights left."""
    if _api:
        _api["revoke"](plugin_id)


def check_own(plugin_id, what):
    """Refuses (as tamper) when code of a plugin other than plugin_id is on the stack."""
    if _api:
        _api["check_own"](plugin_id, what)
