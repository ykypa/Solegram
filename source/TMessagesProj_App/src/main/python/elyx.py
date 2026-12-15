"""The `elyx` module of structured (Elyx) plugins: what a plugin imports to reach its own archive.

    from elyx import assets, metainfo, refmap, settings, strings

Each of those is bound to the plugin whose code asks (solegram_guard.current_plugin(): the plugin's frames on the
stack, from the guard's registry — never a name a plugin could fake), so two plugins importing `elyx` each get their
own. The runtime (solegram_runtime) registers a plugin's environment when it loads it; plugins can't register or
change one (refused when plugin code is on the stack).

Names follow the exteraless Elyx runtime where it was reasonable (Asset / Assets / Strings / SettingsController /
LazyDict, get_environment, import_module, gen / gen2); parts that would run code past the guard (MVEL) or fetch
files (temp_asset_from_url) raise NotImplementedError with the reason.
"""
import json
import os
import re

import solegram_guard as _guard
from java import jclass as _jclass

# taken while the module body runs (an SDK import, trusted by the guard): looked up later from a plugin's call,
# PluginsController would be refused as tamper
_PC = _jclass("com.solegram.messenger.plugins.PluginsController")

__all__ = ["Asset", "AssetNotFoundException", "Assets", "AssetsDirNotFoundException", "LazyDict", "SettingsController",
           "Strings", "gen", "gen2", "get_environment", "import_module", "mvel_execute"]

_BOUND = ("metainfo", "refmap", "assets", "strings", "settings")


def _make_store():
    # kept in a closure: plugins get read-only views through the functions below, not the dict
    envs = {}

    def register(plugin_id, env):
        _guard.check_control()  # the runtime's to call: refused (and reported) when plugin code is on the stack
        envs[str(plugin_id)] = env

    def unregister(plugin_id):
        _guard.check_control()
        envs.pop(str(plugin_id), None)

    def get(plugin_id):
        return envs.get(plugin_id) if plugin_id is not None else None

    return register, unregister, get


_sg_register_impl, _sg_unregister_impl, _env_of = _make_store()


def _sg_register(plugin_id, info):
    """Runtime only: {root, metainfo, refmap, assets (real dir or None), strings (real path or None)}."""
    env = {
        "plugin_id": str(plugin_id),
        "root": info["root"],
        "metainfo": ReadOnlyDict(info.get("metainfo") or {}),
        "refmap": ReadOnlyDict(info.get("refmap") or {}),
        "settings": SettingsController(str(plugin_id)),
        # a declared folder that is empty or missing (and no assets at all) gives empty assets, not an error
        "assets": Assets(info["assets"], _root=info["assets"]) if info.get("assets") else Assets(None),
        "strings": Strings(_load_catalog(info["strings"])) if info.get("strings") else Strings({}),
    }
    _sg_register_impl(plugin_id, env)


def _sg_unregister(plugin_id):
    _sg_unregister_impl(plugin_id)


def _calling_env(what):
    plugin_id = _guard.current_plugin()
    env = _env_of(plugin_id)
    if env is None:
        raise AttributeError("elyx.%s is only available to structured (Elyx) plugins" % what)
    return env


def __getattr__(name):
    # PEP 562: `from elyx import assets` asks here each time, so every plugin gets its own
    if name in _BOUND:
        env = _calling_env(name)
        value = env.get(name)
        if value is None:
            raise AttributeError("the plugin has no %s (check its refmap)" % name)
        return value
    spec = _PROXY_SPECS.get(name)
    if spec is not None:
        from java import jclass
        return gen(jclass(spec[0]), spec[1], return_value=spec[2])
    raise AttributeError("module 'elyx' has no attribute %r" % name)


def get_environment():
    """The calling plugin's environment (a copy): settings, metainfo, refmap, assets, strings."""
    env = _calling_env("get_environment")
    return {k: env[k] for k in _BOUND if env.get(k) is not None}


def import_module(name, package=None):
    """A module of the calling plugin (ElyxPlugins.<id>.<name>), else an ordinary import."""
    import importlib
    plugin_id = _guard.current_plugin()
    if plugin_id is not None and _env_of(plugin_id) is not None and name and not name.startswith("."):
        full = "ElyxPlugins.%s.%s" % (plugin_id, name)
        try:
            return importlib.import_module(full)
        except ModuleNotFoundError as e:
            if not (e.name and (e.name == full or full.startswith(e.name + "."))):
                raise
    return importlib.import_module(name, package)


def mvel_execute(*args, **kwargs):
    raise NotImplementedError("elyx.mvel_execute is not available in Solegram: MVEL would run Java past the plugin guard")


# --------------------------------------------------------------------------- mappings

class LazyDict(dict):
    """A dict with attribute access (missing names raise KeyError, as in Elyx)."""

    def __getattr__(self, name):
        if name.startswith("__") and name.endswith("__"):
            raise AttributeError(name)
        try:
            return self[name]
        except KeyError:
            raise KeyError(name)

    def __setattr__(self, name, value):
        self[name] = value


def _lazy(value):
    if isinstance(value, dict) and not isinstance(value, LazyDict):
        return LazyDict({k: _lazy(v) for k, v in value.items()})
    if isinstance(value, (list, tuple)):
        return [_lazy(v) for v in value]
    return value


class ReadOnlyDict(LazyDict):
    """metainfo / refmap: what Java read from the archive; changing it changes nothing, so it can't be changed."""

    def __init__(self, data):
        dict.__init__(self, {k: _lazy(v) for k, v in data.items()})

    def _refuse(self, *a, **k):
        raise TypeError("read-only")

    __setitem__ = __delitem__ = __setattr__ = clear = pop = popitem = setdefault = update = _refuse


# --------------------------------------------------------------------------- settings

class SettingsController(object):
    """The plugin's own settings (the same store as BasePlugin.get_setting / set_setting)."""

    __slots__ = ("_plugin_id",)

    def __init__(self, plugin_id):
        object.__setattr__(self, "_plugin_id", str(plugin_id))

    def __setattr__(self, key, value):
        raise AttributeError("read-only")

    @property
    def plugin_id(self):
        return self._plugin_id

    def get_setting(self, key, default=None):
        import plugin_settings
        return plugin_settings.get_setting(self._plugin_id, key, default)

    def set_setting(self, key, value, reload_settings=False):
        import plugin_settings
        plugin_settings.set_setting(self._plugin_id, key, value)
        if reload_settings:
            _PC.notifySettingsReload(self._plugin_id)

    def get_settings(self):
        import plugin_settings
        return plugin_settings.get_all_settings(self._plugin_id)

    def clear_settings(self):
        import plugin_settings
        plugin_settings.clear_settings(self._plugin_id)

    get = get_setting
    set = set_setting

    def __call__(self, key, default=None):
        return self.get_setting(key, default)

    def __getitem__(self, key):
        return self.get_setting(key, None)

    def __setitem__(self, key, value):
        self.set_setting(key, value)


# --------------------------------------------------------------------------- assets

class AssetNotFoundException(AttributeError):
    """No such asset (an AttributeError, so hasattr / getattr with a default work on Assets)."""


class AssetsDirNotFoundException(Exception):
    """The assets folder is gone."""


_NORMALIZE = re.compile(r"[^0-9A-Za-z]")


def _normalize(name):
    return _NORMALIZE.sub("_", name)


def _logical(filename):
    return _normalize(filename.split(".")[0])


def _confined(root, path):
    """The real path when it stays inside the plugin's assets folder, else None."""
    real = os.path.realpath(path)
    return real if real == root or real.startswith(root + os.sep) else None


class Asset(object):
    """One file of the plugin's assets."""

    __slots__ = ("_dir", "_filename", "_name", "_root")

    def __init__(self, dir_path, filename, name=None, _root=None):
        self._root = _root or os.path.realpath(str(dir_path))
        self._dir = str(dir_path)
        self._filename = filename
        self._name = name if name is not None else _logical(filename)

    @property
    def name(self):
        return self._name

    @property
    def filename(self):
        return self._filename

    @property
    def ext(self):
        return self._filename.rsplit(".", 1)[1] if "." in self._filename else ""

    @property
    def path(self):
        from pathlib import Path
        return Path(self.path_str)

    @property
    def path_str(self):
        real = _confined(self._root, os.path.join(self._dir, self._filename))
        if real is None:
            raise AssetNotFoundException("asset outside the plugin: %r" % self._filename)
        return real

    @property
    def java_file(self):
        from java import jclass
        return jclass("java.io.File")(self.path_str)

    def __repr__(self):
        return "Asset(%r)" % self._filename

    def content_bytes(self):
        with open(self.path_str, "rb") as f:
            return f.read()

    def content_string(self):
        return self.content_bytes().decode("utf-8")

    def content_json(self):
        return _lazy(json.loads(self.content_string()))

    def content_yaml(self):
        import yaml
        return _lazy(yaml.safe_load(self.content_string()))

    def content(self):
        ext = self.ext.lower()
        if ext == "json":
            return self.content_json()
        if ext in ("yaml", "yml"):
            return self.content_yaml()
        raw = self.content_bytes()
        try:
            return raw.decode("utf-8")
        except UnicodeDecodeError:
            return raw

    def to_drawable(self):
        from java import jclass
        return jclass("android.graphics.drawable.Drawable").createFromPath(self.path_str)

    def to_bitmap_drawable(self, width=32, height=32):
        from java import jclass
        bitmap = jclass("android.graphics.BitmapFactory").decodeFile(self.path_str)
        scaled = jclass("android.graphics.Bitmap").createScaledBitmap(bitmap, int(width), int(height), True)
        resources = jclass("org.telegram.messenger.ApplicationLoader").applicationContext.getResources()
        return jclass("android.graphics.drawable.BitmapDrawable")(resources, scaled)

    def to_image_location(self):
        from java import jclass
        return jclass("org.telegram.messenger.ImageLocation").getForPath(self.path_str)

    def to_svg_drawable(self, width=None, height=None):
        from java import jclass
        svg = jclass("org.telegram.messenger.SvgHelper")
        if width is None or height is None:
            return svg.getDrawable(self.content_string())
        resources = jclass("org.telegram.messenger.ApplicationLoader").applicationContext.getResources()
        bitmap = svg.getBitmap(self.content_string(), int(width), int(height), False)
        return jclass("android.graphics.drawable.BitmapDrawable")(resources, bitmap)

    def to_svg_bitmap(self, width=32, height=32, white=False):
        from java import jclass
        return jclass("org.telegram.messenger.SvgHelper").getBitmap(self.content_string(), int(width), int(height), bool(white))

    def to_svg_thumb(self, color_key, alpha=1.0):
        """An SVG drawable in a theme colour (Theme key as an int, or a Theme field name such as "key_chat_messageText")."""
        from java import jclass
        drawable = jclass("org.telegram.messenger.SvgHelper").getDrawable(self.content_string())
        if drawable is None:
            return None
        theme = jclass("org.telegram.ui.ActionBar.Theme")
        key = color_key
        if isinstance(key, str):
            key = getattr(theme, key if key.startswith("key_") else "key_" + key, None)
            if key is None:
                raise ValueError("no Theme colour %r" % (color_key,))
        drawable.setupGradient(int(key), float(alpha), False)
        return drawable

    def to_lottie_drawable(self, width=32, height=32):
        """A Lottie animation of this asset (sizes in dp)."""
        from java import jclass
        dp = jclass("org.telegram.messenger.AndroidUtilities").dp
        lottie = jclass("org.telegram.ui.Components.RLottieDrawable")
        return lottie(self.java_file, self.content_string(), dp(int(width)), dp(int(height)), None, False, None, 0, False)

    @classmethod
    def from_path(cls, path):
        """An Asset for a file of the calling plugin (str / pathlib.Path / java.io.File), only inside its own folder."""
        if hasattr(path, "getAbsolutePath"):
            path = str(path.getAbsolutePath())
        env = _calling_env("Asset.from_path")
        root = os.path.realpath(env["root"])
        real = _confined(root, os.fspath(path))
        if real is None or not os.path.isfile(real):
            raise AssetNotFoundException("no file of the plugin at %s" % (path,))
        return cls(os.path.dirname(real), os.path.basename(real), _root=root)

    @classmethod
    def temp_asset_from_url(cls, url, filename):
        raise NotImplementedError("elyx Asset.temp_asset_from_url is not available in Solegram: download with your "
                                  "own code (the network permission applies)")


class Assets(object):
    """A folder of the plugin's assets: assets.logo, assets["logo.svg"], assets.get("icons/add"), assets.icons.add."""

    __slots__ = ("_dir", "_root")

    def __init__(self, dir_path, _root=None):
        if dir_path is None:
            # no assets (none declared, or the declared folder is empty / missing): an empty set, not an error
            self._root = self._dir = None
            return
        self._root = os.path.realpath(str(_root if _root is not None else dir_path))
        real = _confined(self._root, str(dir_path))
        if real is None or not os.path.isdir(real):
            raise AssetsDirNotFoundException("assets folder %s does not exist" % dir_path)
        self._dir = real

    @property
    def parent(self):
        """The folder above, within the plugin's assets (None at the top)."""
        if self._dir is None or self._dir == self._root:
            return None
        return Assets(os.path.dirname(self._dir), _root=self._root)

    @property
    def dir_path(self):
        from pathlib import Path
        return Path(self._dir) if self._dir is not None else None

    def _children(self):
        if self._dir is None:
            return []
        try:
            return sorted(os.listdir(self._dir))
        except OSError:
            raise AssetsDirNotFoundException(self._dir)

    def __iter__(self):
        return iter(self._children())

    def __len__(self):
        return len(self._children())

    def __contains__(self, name):
        try:
            self.get(name)
            return True
        except AssetNotFoundException:
            return False

    def __repr__(self):
        return "Assets(%r)" % (os.path.basename(self._dir) if self._dir else None)

    def _child(self, segment):
        if self._dir is None:
            raise AssetNotFoundException("the plugin has no assets")
        if not segment or segment in (".", "..") or "\\" in segment or "\x00" in segment:
            raise AssetNotFoundException("bad asset name %r" % segment)
        exact = _confined(self._root, os.path.join(self._dir, segment))
        if exact is not None and os.path.exists(exact):
            return exact
        wanted = _normalize(segment)
        for child in self._children():
            path = os.path.join(self._dir, child)
            if (os.path.isdir(path) and _normalize(child) == wanted) or _logical(child) == wanted or _normalize(child) == wanted:
                real = _confined(self._root, path)
                if real is not None:
                    return real
        raise AssetNotFoundException("asset %r not found" % segment)

    def get(self, name):
        """An Asset for a file, Assets for a folder; AssetNotFoundException otherwise."""
        if not isinstance(name, str):
            raise AssetNotFoundException("bad asset name %r" % (name,))
        segments = [p for p in name.strip("/").split("/") if p]
        if not segments:
            raise AssetNotFoundException("empty asset name")
        node = self
        for i, segment in enumerate(segments):
            path = node._child(segment)
            if os.path.isdir(path):
                node = Assets(path, _root=self._root)
            elif i == len(segments) - 1:
                return Asset(os.path.dirname(path), os.path.basename(path), _root=self._root)
            else:
                raise AssetNotFoundException("%r in %r is a file" % (segment, name))
        return node

    def __getitem__(self, name):
        return self.get(name)

    def __getattr__(self, name):
        if name.startswith("_"):
            raise AttributeError(name)
        return self.get(name)


# --------------------------------------------------------------------------- strings

_STRING_EXT = (".yaml", ".yml", ".json", ".py")


def _python_strings(text):
    """A strings_<lang>.py, never executed: only a top-level dict literal (or NAME = {...}) is taken, by
    ast.literal_eval; anything else in the file is ignored."""
    import ast
    tree = ast.parse(text)
    for node in tree.body:
        value = None
        if isinstance(node, ast.Expr) and isinstance(node.value, ast.Dict):
            value = node.value
        elif isinstance(node, ast.Assign) and isinstance(node.value, ast.Dict):
            value = node.value
        if value is not None:
            try:
                data = ast.literal_eval(value)
            except (ValueError, SyntaxError, TypeError):
                continue
            if isinstance(data, dict):
                return data
    return None


def _load_catalog(path):
    """{locale: {key: value}} from strings_<lang>.yml / .json / .py files (a stem without "_" is English); a .py is
    read as a literal only, never run. A missing folder gives no strings."""
    catalog = {}
    files = []
    if os.path.isfile(path):
        files.append(path)
    elif os.path.isdir(path):
        files = [os.path.join(path, n) for n in sorted(os.listdir(path))]
    for f in files:
        name = os.path.basename(f)
        stem, ext = os.path.splitext(name)
        if ext.lower() not in _STRING_EXT or not os.path.isfile(f):
            continue
        try:
            with open(f, "rb") as handle:
                text = handle.read().decode("utf-8")
            if ext.lower() == ".json":
                data = json.loads(text)
            elif ext.lower() == ".py":
                data = _python_strings(text)
            else:
                import yaml
                data = yaml.safe_load(text)
        except Exception:
            continue
        if isinstance(data, dict):
            locale = stem.rsplit("_", 1)[1] if "_" in stem and stem.rsplit("_", 1)[1] else "en"
            catalog.setdefault(locale, {}).update({str(k): v for k, v in data.items()})
    return catalog


def _current_language():
    try:
        from java import jclass
        locale = jclass("org.telegram.messenger.LocaleController").getInstance().getCurrentLocale()
        if locale is not None and locale.getLanguage():
            return str(locale.getLanguage())
    except Exception:
        pass
    try:
        from java import jclass
        return str(jclass("java.util.Locale").getDefault().getLanguage()) or "en"
    except Exception:
        return "en"


_MISSING = object()


class Strings(LazyDict):
    """The plugin's strings in the app's language, then English, then the key itself:
    strings["title"], strings.title, strings.get("title", default), strings("hello", name="Ann")."""

    def __init__(self, catalog):
        dict.__init__(self)
        object.__setattr__(self, "_all", {str(k): dict(v) for k, v in (catalog or {}).items() if isinstance(v, dict)})

    @property
    def all_strings(self):
        return self._all

    @property
    def locales(self):
        return tuple(sorted(self._all))

    @staticmethod
    def get_current_language():
        return _current_language()

    def _lookup(self, key, locale=None, default=_MISSING):
        for candidate in (locale or _current_language(), "en"):
            values = self._all.get(candidate)
            if values is not None and key in values:
                return values[key]
        return key if default is _MISSING or default is None else default

    def get(self, key, default=_MISSING):
        return self._lookup(key, None, default)

    def get_with_locale(self, key, default=_MISSING, locale=None):
        return self._lookup(key, locale, default)

    def __getitem__(self, key):
        return self._lookup(key)

    def __getattr__(self, name):
        if name.startswith("_"):
            raise AttributeError(name)
        return self._lookup(name)

    def __contains__(self, key):
        return any(key in values for values in self._all.values())

    def __iter__(self):
        seen = []
        for values in self._all.values():
            for key in values:
                if key not in seen:
                    seen.append(key)
        return iter(seen)

    def __len__(self):
        return len(list(iter(self)))

    def __bool__(self):
        return True

    def __call__(self, key, *args, default=_MISSING, locale=None, **kwargs):
        value = self._lookup(key, locale, default)
        if (args or kwargs) and isinstance(value, str):
            return value.format(*args, **kwargs)
        return value

    def _refuse(self, *a, **k):
        raise RuntimeError("Strings are read-only")

    __setitem__ = __delitem__ = __setattr__ = __delattr__ = _refuse

    @staticmethod
    def pluralization_string(number, words):
        """Three-form (Slavic) plural: "<number> <form>"."""
        if isinstance(words, str):
            words = [words] * 3
        words = list(words) if isinstance(words, (list, tuple)) else []
        if not words:
            return str(number)
        n = abs(int(number))
        form = 0 if n % 10 == 1 and n % 100 != 11 else 1 if 2 <= n % 10 <= 4 and not 10 <= n % 100 < 20 else 2
        return "%s %s" % (number, words[min(form, len(words) - 1)])

    def pluralize(self, count, key, locale=None):
        forms = self._lookup(key, locale)
        if not isinstance(forms, (list, tuple, str)) or not forms:
            forms = [key] * 3
        return self.pluralization_string(count, forms)


# --------------------------------------------------------------------------- Java callback proxies

_PROXY_SPECS = {
    "OnClickListener": ("android.view.View$OnClickListener", "onClick", False),
    "Runnable": ("java.lang.Runnable", "run", False),
    "Callback": ("org.telegram.messenger.Utilities$Callback", "run", False),
    "Callback2": ("org.telegram.messenger.Utilities$Callback2", "run", False),
    "Callback3": ("org.telegram.messenger.Utilities$Callback3", "run", False),
    "CallbackReturn": ("org.telegram.messenger.Utilities$CallbackReturn", "run", True),
}
_proxies = {}


def gen(java_class, method_name, return_value=False, default_value=None):
    """A proxy class for a one-method Java interface: Proxy(callback, *extra) calls callback(*java_args, *extra);
    errors are logged, never thrown into Java."""
    import traceback
    from java import dynamic_proxy
    key = (str(java_class), method_name, bool(return_value))
    cached = _proxies.get(key)
    if cached is not None:
        return cached
    base = dynamic_proxy(java_class)

    def __init__(self, callback, *extra):
        base.__init__(self)
        self.__dict__["_sg_callback"] = callback
        self.__dict__["_sg_extra"] = extra

    def invoke(self, *args):
        try:
            result = self.__dict__["_sg_callback"](*args, *self.__dict__["_sg_extra"])
            return result if return_value else None
        except Exception:
            traceback.print_exc()
            return default_value if return_value else None

    proxy = type("ElyxProxy_" + method_name, (base,), {"__init__": __init__, method_name: invoke})
    _proxies[key] = proxy
    return proxy


def gen2(java_class, return_value=False, **methods):
    """A proxy class for a Java interface with several methods: gen2(cls, onA=fn, onB=fn)()."""
    import traceback
    from java import dynamic_proxy
    base = dynamic_proxy(java_class)

    def make(fn):
        def method(self, *args):
            try:
                result = fn(*args)
                return result if return_value else None
            except Exception:
                traceback.print_exc()
                return None
        return method

    body = {"__init__": lambda self: base.__init__(self)}
    body.update({name: make(fn) for name, fn in methods.items()})
    return type("ElyxProxy_multi", (base,), body)
