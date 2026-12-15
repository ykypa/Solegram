#!/usr/bin/env python3
"""The Python side of Elyx plugins on a desktop Python: the real solegram_guard, solegram_runtime and elyx facade
(with a fake `java`), loading the archive ElyxCheck unpacked like Java does on the phone.

Usage: python3 -I test_runtime.py <out dir of run.sh>   (expects <out>/data/files/plugins/.elyx/demo_plugin/<sha>/)
Prints PASS / FAIL lines and PYTHON_TESTS_OK.
"""
import importlib
import json
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SDK = os.path.abspath(os.path.join(HERE, "..", "..", "..", "TMessagesProj_App", "src", "main", "python"))
OUT = os.path.abspath(sys.argv[1])
DATA = os.path.join(OUT, "data")
sys.path.insert(0, SDK)
sys.path.insert(0, os.path.join(HERE, "fakejava"))

import java as fakejava  # noqa: E402

failures = 0


def check(ok, name, detail=""):
    global failures
    if not ok:
        failures += 1
    print(("PASS " if ok else "FAIL ") + name + ("  (%s)" % detail if detail else ""))


roots = [DATA, os.path.join(DATA, "files"), os.path.join(DATA, "files", "plugins"),
         os.path.join(DATA, "files", "plugin_libs"), os.path.join(DATA, "files", "plugin_security"),
         os.path.join(DATA, "files", "chaquopy"), os.path.join(DATA, "dex"), os.path.join(DATA, "code_cache"),
         os.path.join(DATA, "shared_prefs"), os.path.join(DATA, "databases")]
for r in roots:
    os.makedirs(r, exist_ok=True)
roots = [os.path.realpath(r) for r in roots]

import solegram_guard  # noqa: E402

solegram_guard.install(roots, "com.solegram.messenger")
import solegram_runtime  # noqa: E402

solegram_runtime._state.update(plugins_dir=roots[2], app_version="13.4.1", sdk_version="1.4.5.0")

base = os.path.join(roots[2], ".elyx", "demo_plugin")
root = os.path.join(base, sorted(d for d in os.listdir(base) if not d.startswith("."))[0])

# --- a good multi-module plugin: relative and absolute imports, a data module, assets, strings, a wheel
handle = solegram_runtime.load_plugin("demo_plugin", root)
plugin = handle.plugin
check(plugin.result == ("hi", 4, 7, "LOGO", "Hello", "Demo plugin", 42, 42, "pong"), "plugin loads and imports work", repr(plugin.result))
names = sorted(n for n in sys.modules if n.startswith("ElyxPlugins.demo_plugin"))
check("ElyxPlugins.demo_plugin.src.util" in names and "ElyxPlugins.demo_plugin.tinylib" in names
      and "src" not in sys.modules and "tinylib" not in sys.modules and "helpers" not in sys.modules,
      "modules live only under ElyxPlugins.<id>", ", ".join(names))
helpers = sys.modules["ElyxPlugins.demo_plugin.helpers"]
check(helpers.__file__ == os.path.join(root, "helpers.py"), "module file is the real path", helpers.__file__)

# every module of the plugin is attributed to it: a function of a plugin module asks the guard who is running
code = compile("import solegram_guard\ndef who():\n    return solegram_guard.current_plugin()\n", helpers.__file__, "exec")
fakejava.BLOCKED.clear()
try:
    exec(code, helpers.__dict__)  # the test plays a plugin line here (its import of the guard is refused)
    who = helpers.__dict__["who"]()
except PermissionError as e:
    who = "refused: %s" % e
check(fakejava.BLOCKED and fakejava.BLOCKED[-1][0] == "demo_plugin", "plugin modules are registered with the guard",
      repr(fakejava.BLOCKED[-1:] or who))


def run_as_plugin(module, source):
    namespace = module.__dict__
    exec(compile(source, module.__file__, "exec"), namespace)
    return namespace["_t"]()


# writes into the plugin's own unpacked folder are refused (whatever the extension)
for label, src in (
        ("write own code", "def _t():\n    open(%r, 'w').write('x')\n" % os.path.join(root, "main.py")),
        ("write own asset", "def _t():\n    open(%r, 'a').write('x')\n" % os.path.join(root, "assets", "logo.txt")),
        ("new file in own folder", "def _t():\n    open(%r, 'w').write('x')\n" % os.path.join(root, "new.py")),
        ("rename own folder", "import os\ndef _t():\n    os.rename(%r, %r)\n" % (root, root + "_x")),
        ("remove the manifest", "import os\ndef _t():\n    os.remove(%r)\n" % os.path.join(root, ".sg_meta.json")),
        ("replace the archive", "def _t():\n    open(%r, 'w').write('x')\n" % os.path.join(roots[2], "demo_plugin.elyx")),
):
    fakejava.BLOCKED.clear()
    try:
        run_as_plugin(helpers, src)
        ok = False
    except PermissionError:
        ok = True
    check(ok and fakejava.BLOCKED[-1][1] == "files", "refused: " + label, repr(fakejava.BLOCKED[-1:]))
check(open(os.path.join(root, "main.py")).read().startswith("from base_plugin"), "unpacked code unchanged")

# reading its own files stays allowed
src = "def _t():\n    return open(%r).read()\n" % os.path.join(root, "assets", "logo.txt")
check(run_as_plugin(helpers, src) == "LOGO\n", "reading own assets is allowed")

# C1: the sample declares sdk_version ">=1.4.5.3" (ours is 1.4.5.0): advisory for Elyx plugins, it loaded

# C11: a strings_<lang>.py is read as a literal, never run
import elyx  # noqa: E402

catalog = elyx._load_catalog(os.path.join(root, "strings"))
check(catalog.get("de", {}).get("hello") == "Hallo" and "fr" not in catalog and not os.path.exists("/tmp/elyx_strings_ran"),
      "strings .py taken as a literal, never executed", repr(sorted(catalog)))
check(len(elyx.Assets(None)) == 0 and "x" not in elyx.Assets(None), "no assets = an empty Assets")

# S6 support: a module changed on disk after unpacking (by anything) is refused when it is first imported
lazy_path = os.path.join(root, "lazy.py")
original_lazy = open(lazy_path, "rb").read()
with open(lazy_path, "w") as fh:
    fh.write("VALUE = 'tampered'\n")
try:
    plugin.lazy()
    ok = False
except ImportError as e:
    ok = "not the one that was installed" in str(e)
check(ok, "a module changed on disk is not run")
with open(lazy_path, "wb") as fh:
    fh.write(original_lazy)
check(plugin.lazy() == "lazy", "the unpacked module itself runs")

# S7: code of an unloaded instance (a function, a thread it started) keeps a revoked identity, not the next one's
import threading  # noqa: E402

gate = threading.Event()
done = threading.Event()
seen = {}
leftover_src = ("import threading\n"
                "def _leftover(gate, done, seen, target):\n"
                "    def work():\n"
                "        gate.wait(5)\n"
                "        try:\n"
                "            open(target, 'w').write('x')\n"
                "        except PermissionError as e:\n"
                "            seen['thread'] = str(e)\n"
                "        done.set()\n"
                "    threading.Thread(target=work).start()\n"
                "    def later():\n"
                "        open(target, 'w').write('x')\n"
                "    return later\n")
exec(compile(leftover_src, helpers.__file__, "exec"), helpers.__dict__)
later = helpers.__dict__["_leftover"](gate, done, seen, os.path.join(root, "main.py"))

# --- unload: modules gone, the name space unmounted
solegram_runtime.unload_plugin("demo_plugin")
left = [n for n in sys.modules if n.startswith("ElyxPlugins.demo_plugin")]
try:
    importlib.import_module("ElyxPlugins.demo_plugin.helpers")
    gone = False
except ImportError:
    gone = True
check(not left and gone, "unload removes every module and unmounts", repr(left))

# --- a manifest pointing out of the folder is refused before anything is mounted
evil = os.path.join(base, "zzevil")
shutil.rmtree(evil, ignore_errors=True)
shutil.copytree(root, evil)
meta = json.load(open(os.path.join(evil, ".sg_meta.json")))
for field, value in (("entry", "../../../../evil.py"), ("entry", "/etc/passwd"), ("wheels", ["../.."])):
    m = dict(meta)
    m[field] = value
    json.dump(m, open(os.path.join(evil, ".sg_meta.json"), "w"))
    try:
        solegram_runtime.load_plugin("demo_plugin", evil)
        ok = False
        solegram_runtime.unload_plugin("demo_plugin")
    except solegram_runtime.PluginLoadError:
        ok = True
    check(ok, "manifest %s=%r refused" % (field, value))
m = dict(meta)
m["id"] = "other_plugin"
json.dump(m, open(os.path.join(evil, ".sg_meta.json"), "w"))
try:
    solegram_runtime.load_plugin("demo_plugin", evil)
    ok = False
except solegram_runtime.PluginLoadError:
    ok = True
check(ok, "manifest of another plugin refused")
shutil.rmtree(evil, ignore_errors=True)

# --- a mount outside the unpack folder is refused
try:
    solegram_guard.elyx_mount("demo_plugin", roots[1])
    ok = False
except ValueError:
    ok = True
check(ok, "mounting outside plugins/.elyx refused")

# --- app version gate
solegram_runtime._state["app_version"] = "10.0"
try:
    solegram_runtime.load_plugin("demo_plugin", root)
    ok = False
except solegram_runtime.PluginLoadError as e:
    ok = "Requires app version" in str(e)
check(ok, "app_version is enforced")
solegram_runtime._state["app_version"] = "13.4.1"

# --- loads again after an unload (fresh modules)
handle = solegram_runtime.load_plugin("demo_plugin", root)
check(handle.plugin.result[0] == "hi", "reloads after unload")

# S7 (continued): the plugin is loaded again under the same id; the old instance's code is still not it
fakejava.BLOCKED.clear()
gate.set()
done.wait(5)
try:
    later()
except PermissionError:
    pass
ids = [b[0] for b in fakejava.BLOCKED]
check(ids == ["demo_plugin~revoked", "demo_plugin~revoked"] or sorted(ids) == ["demo_plugin~revoked"] * 2,
      "an unloaded instance's thread and function run with a revoked identity", repr(fakejava.BLOCKED))
solegram_runtime.unload_plugin("demo_plugin")

# S1 / S2: what the runtime compiles is what the analysis read
src = solegram_guard.source_text(b"\xef\xbb\xbfa = 1\r\nb = 2\r# c\rd = 4\n")
check(src == "a = 1\nb = 2\n# c\nd = 4\n", "source text: BOM dropped, \\r\\n and \\r as \\n", repr(src))
try:
    solegram_guard.source_text(b"x = '\xe9'\n")
    ok = False
except UnicodeDecodeError:
    ok = True
check(ok, "source text refuses what is not UTF-8")
ns = {}
exec(compile(solegram_guard.source_text(b"# -*- coding: utf-7 -*-\nx = '+AGEAYgBj-'\n"), "t", "exec"), ns)
check(ns["x"] == "+AGEAYgBj-", "a coding cookie has no effect on the compiled text", repr(ns["x"]))

print("PYTHON_TESTS_OK" if failures == 0 else "PYTHON_TESTS_FAILED %d" % failures)
sys.exit(1 if failures else 0)
