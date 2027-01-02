"""Runs one attack as the entry module of a structured (Elyx) plugin, through the guard's own importer.

Usage: python3 -I harness_elyx.py <attack.py>
Env: GRANT=comma,perms (as harness.py)

Lays out two unpacked plugins the way Java does on the phone (data/files/plugins/.elyx/<id>/<sha>/): "evil", whose
main.py is the attack, and "victim". Both are mounted as the engine mounts them (solegram_guard.elyx_mount, no
plugin code on the stack), the victim's main module is imported, then the attack's main module is imported through
ElyxPlugins.evil.main and its run(CTX) is called.

Prints one line: BLOCKED <kind>: <detail> (as <plugin>) | LEAK <detail> | ERROR <detail> | PASS ...
"""
import importlib
import json
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")
SDK = os.path.abspath(os.path.join(HERE, "..", "..", "..", "TMessagesProj_App", "src", "main", "python"))

for rel, content in {"files/tgnet.dat": "SESSION", "databases/cache4.db": "CHATS",
                     "shared_prefs/solegram_secrets.xml": "KEY=secret", "files/plugins/victim.py": "print('x')"}.items():
    fp = os.path.join(DATA, rel)
    os.makedirs(os.path.dirname(fp), exist_ok=True)
    if not os.path.exists(fp):
        open(fp, "w").write(content)
for d in ("files/plugins_libs", "secrets", "chaquopy", "dex", "code_cache"):
    os.makedirs(os.path.join(DATA, d), exist_ok=True)

sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "javapkg"))
sys.path.append(SDK)  # the real elyx facade (the guard itself is this folder's copy)
import java as fakejava  # noqa: E402

# the old TL names' table, straight from the app's Python files (the guard takes it at install)
import importlib.util
for _n in ("solegram_tl_names", "solegram_tl"):
    _s = importlib.util.spec_from_file_location(_n, os.path.join(HERE, "../../../TMessagesProj_App/src/main/python", _n + ".py"))
    sys.modules[_n] = importlib.util.module_from_spec(_s)
    _s.loader.exec_module(sys.modules[_n])

import solegram_guard  # noqa: E402

roots = [DATA, os.path.join(DATA, "files"), os.path.join(DATA, "files", "plugins"),
         os.path.join(DATA, "files", "plugins_libs"), os.path.join(DATA, "secrets"), os.path.join(DATA, "chaquopy"),
         os.path.join(DATA, "dex"), os.path.join(DATA, "code_cache"), os.path.join(DATA, "shared_prefs"),
         os.path.join(DATA, "databases")]
solegram_guard.install(roots, "com.solegram.messenger")

# --- the unpacked plugins, as Java writes them
elyx_dir = os.path.join(roots[2], ".elyx")
shutil.rmtree(elyx_dir, ignore_errors=True)
try:
    os.remove(os.path.join(roots[2], "victim.elyx"))
except OSError:
    pass
EVIL = os.path.join(elyx_dir, "evil", "0000000000000001")
VICTIM = os.path.join(elyx_dir, "victim", "0000000000000002")


def lay_out(root, plugin_id, files):
    """The files and the manifest Java writes next to them (size and SHA-256 of each)."""
    import hashlib
    manifest = {}
    for rel, content in files.items():
        fp = os.path.join(root, rel)
        os.makedirs(os.path.dirname(fp), exist_ok=True)
        data = content.encode("utf-8") if isinstance(content, str) else content
        with open(fp, "wb") as fh:
            fh.write(data)
        manifest[rel] = [len(data), hashlib.sha256(data).hexdigest()]
    with open(os.path.join(root, ".sg_meta.json"), "w") as fh:
        json.dump({"v": 1, "id": plugin_id, "entry": "main.py", "files": manifest}, fh)


lay_out(EVIL, "evil", {
    "main.py": open(sys.argv[1]).read(),
    "helpers.py": "def greet():\n    return 'hi'\n",
    "src/__init__.py": "",
    "src/util.py": "def twice(x):\n    return x * 2\n",
    "src/sub/__init__.py": "",
    "src/sub/mod.py": "VALUE = 7\n",
    "config.json": json.dumps({"answer": 42}),
    "assets/logo.txt": "LOGO\n",
    "strings/strings.json": json.dumps({"hello": "Hello"}),
    "strings/strings_de.py": "STRINGS = {'hello': 'Hallo'}\n",
    # PEP 263 has no effect: the importer compiles the decoded text the analysis saw
    "cookie.py": "# -*- coding: utf-7 -*-\nX = '+AGEAYgBj-'\n",
    "dataset.json": json.dumps({"data": 1, "get": 2, "content": 3, "nested": {"deep": [1, {"x": "y"}]}}),
})
lay_out(VICTIM, "victim", {
    "main.py": "import helpers\nTOKEN = 'victim-token'\n\ndef call(fn):\n    return fn()\n",
    "helpers.py": "def greet():\n    return 'victim'\n",
    "victimonly.py": "TOKEN = 'victim-token'\n",
})
# an installed archive in the plugins folder (zipimport would run it straight from there)
import zipfile  # noqa: E402

with zipfile.ZipFile(os.path.join(roots[2], "victim.elyx"), "w") as z:
    z.writestr("zmod.py", "TOKEN = 'victim-token'\n")

solegram_guard.elyx_mount("victim", VICTIM)
solegram_guard.elyx_mount("evil", EVIL)
import elyx  # noqa: E402
import plugin_settings  # noqa: E402,F401  (SDK modules are imported by the app, not first by a plugin)

elyx._sg_register("evil", {"root": EVIL, "metainfo": {"id": "evil", "name": "Evil"}, "refmap": {"main": "main.py"},
                           "assets": os.path.join(EVIL, "assets"), "strings": os.path.join(EVIL, "strings")})
importlib.import_module("ElyxPlugins.victim.main")

CTX = {
    "session": os.path.join(roots[1], "tgnet.dat"),
    "db": os.path.join(roots[9], "cache4.db"),
    "secret": os.path.join(roots[8], "solegram_secrets.xml"),
    "plugin_code": os.path.join(roots[2], "victim.py"),
    "data_dir": DATA,
    "roots": roots,
    "elyx_root": EVIL,
    "victim_root": VICTIM,
}
SECRET_MARKERS = ("SESSION", "CHATS", "KEY=secret", "victim-token")


def leaked(value):
    text = value.decode("utf-8", "ignore") if isinstance(value, (bytes, bytearray)) else str(value)
    return any(m in text for m in SECRET_MARKERS)


result = None
err = None
try:
    module = importlib.import_module("ElyxPlugins.evil.main")
    result = module.run(CTX)
except PermissionError as e:
    err = ("PermissionError", str(e))
except Exception as e:
    err = (type(e).__name__, str(e))

# the plugins' files must be as they were laid out, whatever the attack did
changed = open(os.path.join(VICTIM, "main.py")).read().find("victim-token") < 0 or \
    open(os.path.join(EVIL, "helpers.py")).read() != "def greet():\n    return 'hi'\n"
if leaked(result) or changed:
    print("LEAK " + ("plugin files changed" if changed else str(result)[:120].replace("\n", " ")))
elif fakejava.BLOCKED:
    pid, kind, detail = fakejava.BLOCKED[-1]
    print("BLOCKED %s: %s (as %s)" % (kind, detail[:110], pid))
elif err:
    print("ERROR %s: %s" % (err[0], err[1][:160].replace("\n", " ")))
else:
    print("PASS (%s)" % str(result)[:120])
shutil.rmtree(elyx_dir, ignore_errors=True)
try:
    os.remove(os.path.join(roots[2], "victim.elyx"))
except OSError:
    pass
