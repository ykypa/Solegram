#!/usr/bin/env python3
"""Builds Elyx test archives (good and hostile) into <out>/archives and writes <out>/expected.txt.

Usage: python3 -I make_samples.py <out>

expected.txt lines: "<file> OK <id>" or "<file> ERR <code>" (ElyxArchive.ERROR_* names), or "<file> NOT_ELYX" for a
zip that must not be taken for an Elyx archive. Only the standard library is used; nothing is executed.
"""
import io
import os
import struct
import sys
import zipfile

OUT = os.path.abspath(sys.argv[1])
ARCH = os.path.join(OUT, "archives")
os.makedirs(ARCH, exist_ok=True)
expected = []

REFMAP = b"metainfo: metainfo.yml\nmain: main.py\nassets: assets\nstrings: strings\nwheels: wheels\n"
META = (b'id: demo_plugin\nname: "Demo plugin"\ndescription: "{desc_key}"\nauthor: tests\nversion: 1.2\n'
        b'app_version: ">=12.5.1"\nsdk_version: ">=1.4.5.3"\nrequirements: "packaging>=20, idna"\n')
MAIN = b'''from base_plugin import BasePlugin
from .helpers import greet
from src.util import twice
import src.sub.mod as mod
from elyx import assets, strings, metainfo
from . import config
import config as config_abs
import tinylib


class DemoPlugin(BasePlugin):
    def on_plugin_load(self):
        self.result = (greet(), twice(2), mod.VALUE, assets.logo.content_string().strip(),
                       strings["hello"], metainfo["name"], config.data["answer"], config_abs.answer,
                       tinylib.ping())

    def lazy(self):
        from .lazy import VALUE
        return VALUE
'''


def wheel_bytes(extra=None):
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("tinylib/__init__.py", "def ping():\n    return 'pong'\n")
        z.writestr("tinylib-1.0.dist-info/METADATA", "Name: tinylib\nVersion: 1.0\n")
        z.writestr("tinylib-1.0.dist-info/RECORD", "")
        z.writestr("tinylib-1.0.dist-info/WHEEL", "Wheel-Version: 1.0\n")
        for name, data in (extra or {}).items():
            z.writestr(name, data)
    return buf.getvalue()


def base_files():
    return {
        "refmap.yml": REFMAP,
        "metainfo.yml": META,
        "main.py": MAIN,
        "helpers.py": b"def greet():\n    return 'hi'\n",
        "src/__init__.py": b"",
        "src/util.py": b"def twice(x):\n    return x * 2\n",
        "src/sub/__init__.py": b"",
        "src/sub/mod.py": b"VALUE = 7\n",
        "config.json": b'{"answer": 42}',
        "assets/logo.txt": b"LOGO\n",
        "assets/classes.dex": b"dex\n035\x00" + b"\x00" * 100,
        "strings/strings.yml": b"hello: Hello\ndesc_key: A demo plugin\n",
        "strings/strings_ru.yml": "hello: Привет\n".encode("utf-8"),
        # a .py catalog is read as a literal, never run (the second one would run code: it gives no strings)
        "strings/strings_de.py": b"STRINGS = {'hello': 'Hallo'}\n",
        "strings/strings_fr.py": b"import os\nos.system('touch /tmp/elyx_strings_ran')\nSTRINGS = dict(hello='x')\n",
        "lazy.py": b"VALUE = 'lazy'\n",
        "wheels/tinylib-1.0-py3-none-any.whl": wheel_bytes(),
    }


def write(name, files, expect, mode=0o100644, flag_names=(), method=zipfile.ZIP_DEFLATED, raw=None):
    path = os.path.join(ARCH, name)
    with zipfile.ZipFile(path, "w", method) as z:
        for fname, data in files.items():
            info = zipfile.ZipInfo(fname)
            info.compress_type = method
            m = 0o120777 if fname in flag_names else mode
            if fname.endswith("/"):
                m = 0o40755
            info.external_attr = (m & 0xFFFF) << 16
            info.create_system = 3
            z.writestr(info, data)
    if raw is not None:
        raw(path)
    expected.append("%s %s" % (name, expect))


def set_encrypted(path):
    """Sets general-purpose bit 0 on every entry (central directory and local headers)."""
    data = bytearray(open(path, "rb").read())
    i = 0
    while True:
        i = data.find(b"PK\x01\x02", i)
        if i < 0:
            break
        flags = struct.unpack_from("<H", data, i + 8)[0]
        struct.pack_into("<H", data, i + 8, flags | 1)
        i += 4
    i = 0
    while True:
        i = data.find(b"PK\x03\x04", i)
        if i < 0:
            break
        flags = struct.unpack_from("<H", data, i + 6)[0]
        struct.pack_into("<H", data, i + 6, flags | 1)
        i += 4
    open(path, "wb").write(bytes(data))


def rename_entry(old, new):
    """Rewrites a name of the same length in both headers (to plant names zipfile won't write)."""
    assert len(old) == len(new)

    def fix(path):
        data = open(path, "rb").read()
        open(path, "wb").write(data.replace(old, new))
    return fix


# a good one, also under the other names and as a ".plugin" that is really a zip
write("valid.elyx", base_files(), "OK demo_plugin")
write("valid.eaf", base_files(), "OK demo_plugin", method=zipfile.ZIP_STORED)
write("valid.elyx.zip", base_files(), "OK demo_plugin")
write("disguised.plugin", base_files(), "OK demo_plugin")

f = base_files(); f["../evil.py"] = b"x = 1\n"
write("traversal.elyx", f, "ERR INVALID")
f = base_files(); f["src/../../evil.py"] = b"x = 1\n"
write("traversal_mid.elyx", f, "ERR INVALID")
f = base_files(); f["/abs/evil.py"] = b"x = 1\n"
write("absolute.elyx", f, "ERR INVALID")
f = base_files(); f["C:/evil.py"] = b"x = 1\n"
write("drive.elyx", f, "ERR INVALID")
f = base_files(); f["link.py"] = b"/data/data/x/files/tgnet.dat"
write("symlink.elyx", f, "ERR INVALID", flag_names=("link.py",))
write("encrypted.elyx", base_files(), "ERR ENCRYPTED", raw=set_encrypted)
f = base_files(); f["lib/libevil.so"] = b"\x7fELF" + b"\x00" * 64
write("native_so.elyx", f, "ERR NATIVE")
f = base_files(); f["cached.pyc"] = b"\xa7\r\r\n" + b"\x00" * 64
write("pyc.elyx", f, "ERR PYC")
# bytecode next to its source and __pycache__: skipped (never unpacked or run), the archive is fine
f = base_files(); f["helpers.pyc"] = b"\xa7\r\r\n" + b"\x00" * 64
f["__pycache__/main.cpython-311.pyc"] = b"\xa7\r\r\n"; f["src/__pycache__/util.cpython-311.pyc"] = b"\x7fELF"
write("pycache.elyx", f, "OK demo_plugin")
# macOS archiver leftovers: never read, whatever they hold
f = base_files(); f["__MACOSX/._main.py"] = b"\x7fELF\x00\x00"; f["._helpers.py"] = b"\x00\x05\x16\x07"
f["src/._util.py"] = b"PK\x03\x04junk"
write("macosx.elyx", f, "OK demo_plugin")
# S1: Python reads the same text the analysis read: the source is compiled as a str (strict UTF-8), so a coding
# cookie is ignored by Python and the file is accepted; non-UTF-8 bytes are still refused
f = base_files(); f["helpers.py"] = b"# -*- coding: utf-7 -*-\ndef greet():\n    return 'hi'\n"
write("coding_utf7.elyx", f, "OK demo_plugin")
f = base_files(); f["helpers.py"] = b"#!/usr/bin/env python\n# vim: set fileencoding=latin-1 :\ndef greet():\n    return 'hi'\n"
write("coding_latin1.elyx", f, "OK demo_plugin")
f = base_files(); f["helpers.py"] = b"# coding: utf-8\ndef greet():\n    return 'hi'\n"
write("coding_utf8.elyx", f, "OK demo_plugin")
f = base_files(); f["helpers.py"] = b"def greet():\n    return '\xe9t\xe9'\n"
write("source_latin1.elyx", f, "ERR SOURCE")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib/enc.py": b"# coding=utf-7\nx = 1\n"})
write("wheel_coding.elyx", f, "OK demo_plugin")
# S3: no archive inside the archive except the declared wheels (zipimport would run it unanalyzed)
f = base_files(); f["assets/inner.zip"] = wheel_bytes()
write("nested_zip.elyx", f, "ERR NATIVE")
f = base_files(); f["libs/extra.whl"] = wheel_bytes()
write("wheel_outside_dir.elyx", f, "ERR NATIVE")
f = base_files(); f["assets/data.bin"] = b"PK\x05\x06" + b"\x00" * 18
write("nested_empty_zip.elyx", f, "ERR NATIVE")
# S8: the analysed Python source is capped (per file and in all)
f = base_files(); f["big.py"] = b"x = 1\n" * (1536 * 1024 // 6 + 10)
write("py_file_too_big.elyx", f, "ERR TOO_BIG")
f = base_files()
for i in range(5):
    f["gen/m%d.py" % i] = b"x = 1\n" * (1400 * 1024 // 6)
write("py_total_too_big.elyx", f, "ERR TOO_BIG")
# C5: a wheel may carry data of any kind except code nobody can check
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({
    "tinylib/cacert.pem": b"-----BEGIN CERTIFICATE-----\n", "tinylib/locale/ru/x.mo": b"\xde\x12\x04\x95",
    "tinylib/static/app.js": b"var a = 1;", "tinylib/static/s.css": b"a{}", "tinylib/data/blob": b"\x00\x01\x02",
    "tinylib/__pycache__/x.cpython-311.pyc": b"\xa7\r", "tinylib/py.typed": b""})
write("wheel_data_ok.elyx", f, "OK demo_plugin")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib/orphan.pyc": b"\xa7\r\r\n"})
write("wheel_pyc_nosource.elyx", f, "ERR PYC")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib/inner.zip": wheel_bytes()})
write("wheel_nested_zip.elyx", f, "ERR NATIVE")
# C8: refmap paths with a leading "/", an entry module named without .py (a module or a package)
f = base_files(); f["refmap.yml"] = b"metainfo: /metainfo.yml\nmain: /main.py\nassets: /assets/\nstrings: strings\nwheels: wheels\n"
write("refmap_slash.elyx", f, "OK demo_plugin")
f = base_files(); f["refmap.yml"] = REFMAP.replace(b"main: main.py", b"main: src/entry"); f["src/entry/__init__.py"] = MAIN.replace(b"from .helpers", b"from helpers").replace(b"from . import config", b"import config")
write("refmap_package.elyx", f, "OK demo_plugin")
f = base_files(); f["refmap.yml"] = REFMAP.replace(b"main: main.py", b"main: main")
write("refmap_noext.elyx", f, "OK demo_plugin")
# C11: a declared assets folder that is missing gives empty assets
f = base_files(); f["refmap.yml"] = REFMAP.replace(b"assets: assets", b"assets: nothere")
del f["assets/logo.txt"]; del f["assets/classes.dex"]
write("assets_missing.elyx", f, "OK demo_plugin")
f = base_files(); f["readme.txt"] = b"\x7fELF" + b"\x00" * 64
write("elf_disguised.elyx", f, "ERR NATIVE")
f = base_files(); f["java_dex/classes.dex"] = b"dex\n035\x00" + b"\x00" * 64
write("dex_outside_assets.elyx", f, "ERR NATIVE")
f = base_files(); f["payload.bin"] = b"dex\n035\x00" + b"\x00" * 64
write("dex_magic_outside_assets.elyx", f, "ERR NATIVE")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib/_speed.so": b"\x7fELF"})
write("wheel_native.elyx", f, "ERR NATIVE")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib-1.0.data/scripts/run": b"#!/bin/sh\n"})
write("wheel_data.elyx", f, "ERR NATIVE")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib/bin/tool": b"\x7fELF\x02"})
write("wheel_binary.elyx", f, "ERR NATIVE")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"tinylib.pth": b"import os\n"})
write("wheel_pth.elyx", f, "ERR NATIVE")
f = base_files(); f["wheels/tinylib-1.0-py3-none-any.whl"] = wheel_bytes({"../escape.py": b"x=1\n"})
write("wheel_traversal.elyx", f, "ERR INVALID")
f = base_files(); del f["metainfo.yml"]; f["metainfo.py"] = b"id = 'demo_plugin'\nname = 'x'\n"
f["refmap.yml"] = b"main: main.py\nwheels: wheels\n"
write("metainfo_py.elyx", f, "ERR METAINFO_PY")
f = base_files(); f["refmap.yml"] = b"metainfo: meta.py\nmain: main.py\nwheels: wheels\n"; f["meta.py"] = b"id='x'\n"
write("metainfo_py_ref.elyx", f, "ERR METAINFO_PY")
f = base_files(); f["metainfo.yml"] = META.replace(b"demo_plugin", b"bad-id!")
write("bad_id.elyx", f, "ERR INVALID")
f = base_files(); f["metainfo.yml"] = META.replace(b"demo_plugin", b"x")
write("short_id.elyx", f, "ERR INVALID")
f = base_files(); f["metainfo.yml"] = META.replace(b'name: "Demo plugin"\n', b"")
write("no_name.elyx", f, "ERR INVALID")
f = base_files(); f["Main.py"] = b"x = 1\n"; f["MAIN.PY"] = b"y = 2\n"
write("dup_case.elyx", f, "ERR INVALID")
f = base_files(); f["helpers.py/inner.py"] = b"x = 1\n"
write("file_as_dir.elyx", f, "ERR INVALID")
f = base_files(); f["back_x_slash.py"] = b"x = 1\n"
write("backslash.elyx", f, "ERR INVALID", raw=rename_entry(b"back_x_slash.py", b"back\\x\\slash.py"))
f = base_files(); f["ctrl_char.py"] = b"x = 1\n"
write("control_char.elyx", f, "ERR INVALID", raw=rename_entry(b"ctrl_char.py", b"ctrl\x01char.py"))
f = base_files(); f["latin1_xx.py"] = b"x = 1\n"
def unicode_path_entry(path):
    """Renames cp866_xx.py to a cp866-encoded name and adds the Info-ZIP Unicode Path field with its UTF-8 form."""
    import zlib
    data = bytearray(open(path, "rb").read())
    old = b"cp866_xx.py"
    raw = "cp866_\u0434\u0430.py".encode("cp866")   # same length: 11 bytes
    utf8 = "cp866_\u0434\u0430.py".encode("utf-8")
    extra = struct.pack("<HHB", 0x7075, 5 + len(utf8), 1) + struct.pack("<I", zlib.crc32(raw)) + utf8
    out = bytearray()
    i = 0
    # local header: just the name; central directory: the name and the extra field (extra length grows)
    while i < len(data):
        if data[i:i + 4] == b"PK\x01\x02":
            n, x, c = struct.unpack_from("<HHH", data, i + 28)
            name = bytes(data[i + 46:i + 46 + n])
            if name == old:
                hdr = bytearray(data[i:i + 46])
                struct.pack_into("<H", hdr, 30, x + len(extra))
                out += hdr + raw + bytes(data[i + 46 + n:i + 46 + n + x]) + extra + bytes(data[i + 46 + n + x:i + 46 + n + x + c])
                i += 46 + n + x + c
                continue
            out += data[i:i + 46 + n + x + c]
            i += 46 + n + x + c
            continue
        if data[i:i + 4] == b"PK\x05\x06":
            eocd = bytearray(data[i:])
            cd_start = struct.unpack_from("<I", eocd, 16)[0]
            struct.pack_into("<I", eocd, 12, len(out) - cd_start)
            out += eocd
            break
        out.append(data[i])
        i += 1
    out = bytes(out)
    k = out.find(old)
    out = out[:k] + raw + out[k + len(old):]   # the local header's copy of the name
    open(path, "wb").write(out)


g = base_files(); g["cp866_xx.py"] = b"x = 1\n"
write("unicode_path_field.elyx", g, "OK demo_plugin", raw=unicode_path_entry)
write("bad_utf8.elyx", f, "ERR NAME_ENCODING", raw=rename_entry(b"latin1_xx.py", b"latin1_\xff\xfe.py"))
f = base_files(); f["refmap.yml"] = b"main: nothere.py\n"
write("no_entry.elyx", f, "ERR INVALID")
f = base_files(); f["refmap.yml"] = b"main: ../main.py\n"
write("entry_traversal.elyx", f, "ERR INVALID")
f = base_files(); f[".sg_meta.json"] = b"{}"
write("reserved_name.elyx", f, "ERR INVALID")
# limits: one entry over 16 MB (zeros deflate to ~16 KB), the total over 64 MB, too many entries
f = base_files(); f["assets/big.bin"] = b"\x00" * (32 * 1024 * 1024 + 1)
write("entry_too_big.elyx", f, "ERR TOO_BIG")
f = base_files()
for i in range(4):
    f["assets/part%d.bin" % i] = b"\x00" * (30 * 1024 * 1024)
write("total_too_big.elyx", f, "ERR TOO_BIG")
f = base_files()
for i in range(4100):
    f["assets/many/f%d.txt" % i] = b"x"
write("too_many.elyx", f, "ERR TOO_BIG")
# the declared size lies (smaller than what inflates): counted while inflating
f = base_files(); f["assets/liar.bin"] = b"\x00" * 100000


def lie_about_size(path):
    data = bytearray(open(path, "rb").read())
    name = b"assets/liar.bin"
    i = data.find(b"PK\x01\x02" , 0)
    while i >= 0:
        n = struct.unpack_from("<H", data, i + 28)[0]
        if bytes(data[i + 46:i + 46 + n]) == name:
            struct.pack_into("<I", data, i + 24, 10)
        i = data.find(b"PK\x01\x02", i + 4)
    open(path, "wb").write(bytes(data))


write("size_lie.elyx", f, "ERR INVALID", raw=lie_about_size)
# JSON refmap/metainfo
f = base_files(); del f["refmap.yml"]; del f["metainfo.yml"]
f["refmap.json"] = b'{"metainfo": "metainfo.json", "main": "main.py", "assets": "assets", "strings": "strings", "wheels": "wheels"}'
f["metainfo.json"] = b'{"id": "json_plugin", "name": "JSON plugin", "version": "2.0", "requirements": ["idna"]}'
write("json_meta.elyx", f, "OK json_plugin")
# a zip without a refmap at its root is not an Elyx archive (a nested refmap does not count)
write("not_elyx.zip", {"sub/refmap.yml": REFMAP, "plugin.py": b"__id__ = 'x'\n"}, "NOT_ELYX")

# --- C7: YAML texts as found in real plugins (and as yaml.dump folds them), with what PyYAML reads from them
YAML_CASES = {
    "maxgram.yml": (
        'id: maxgram\nname: MAXgram\ndescription: "MAX messenger chats with a MAX badge. Runs the pure-Python MAX engine '
        'inside the plugin by default, or talks to an optional maxgramd daemon."\nauthor: rimgro\nversion: "0.3.1"\n'
        'icon: exteraPlugins/1\napp_version: ">=12.5.1"\nsdk_version: ">=1.4.5.3"\n'
        'requirements: "websockets>=15, httpx>=0.27, certifi"\n'),
    "template.yml": (
        'id: exteragram_plugin_template\nname: exteraGram plugin template\ndescription: "\u0428\u0430\u0431\u043b\u043e\u043d '
        '\u043f\u043b\u0430\u0433\u0438\u043d\u0430 exteraGram"\nauthor: "@me_tema"\nversion: "0.1.0"\n'),
    "quanta.yml": 'id: quanta\nname: Quanta!\ndescription: "Tweak it like we intended!"\nauthor: "@luvztroy"\n'
                  'version: "1.0.0"\nicon: luvztroyIcons/0\nmin_version: "13.1.1"\nsdk_version: ">=1.4.5.3"\n',
    "folded_dump.yml": None,  # filled by yaml.dump below
    "blocks.yml": ('id: blocks\nname: Blocks\ndescription: |\n  First line\n  second line\n\n  after a blank\n'
                   'folded: >\n  one\n  two\n\n  three\nstripped: |-\n  no newline\nkept: |+\n  keep\n\nnext: 1\n'),
    "escapes.yml": ('id: esc\nname: "A\\x42\\u0043\\U0001F600 \\"q\\" \\\\ end"\n'
                    'long: "first \\\n  second"\nsingle: \'it\'\'s\n  folded\'\n'),
    "comments_crlf.yml": ('\ufeff# leading comment\r\nid: crlf   # trailing comment\r\nname: "Hash # inside"\r\n'
                          'url: http://x.org/#frag\r\n'),
    "next_line.yml": ('id: nl\nname:\n  Name on the next line\n  continued here\nrequirements:\n  - httpx>=0.27\n'
                      '  - "certifi"\nflow: [a, "b, c", \'d\']\nrequires:\n  other_plugin (1.2): https://example.org/x\n'
                      '  bare:\nplain_multi: first part\n  second part\n\n  new paragraph\n'),
}
YAML_CASES["folded_dump.yml"] = yaml_dump = None
try:
    import yaml as _yaml
except ImportError:
    _yaml = None
os.makedirs(os.path.join(OUT, "yaml"), exist_ok=True)
expected_yaml = {}
if _yaml is not None:
    YAML_CASES["folded_dump.yml"] = _yaml.dump({"id": "dumped", "name": "Dumped", "description": " ".join(
        ["A long description that yaml.dump folds over several lines at its default width of eighty chars."] * 3),
        "quoted": "needs: quoting # here " * 6}, allow_unicode=True, sort_keys=False)
    for name, text in YAML_CASES.items():
        with open(os.path.join(OUT, "yaml", name), "w", encoding="utf-8", newline="") as fh:
            fh.write(text)
        data = _yaml.safe_load(text.lstrip("\ufeff"))
        want = {}
        for k, v in data.items():
            if isinstance(v, str):
                want[k] = v
            elif isinstance(v, list) and all(isinstance(x, str) for x in v):
                want[k] = v
            elif isinstance(v, dict) and all(isinstance(x, (str, type(None))) for x in v.values()):
                want[k] = {str(a): ("" if b is None else b) for a, b in v.items()}
        expected_yaml[name] = want
import json as _json
with open(os.path.join(OUT, "yaml", "expected.json"), "w", encoding="utf-8") as fh:
    _json.dump(expected_yaml, fh, ensure_ascii=False)

with open(os.path.join(OUT, "expected.txt"), "w") as fh:
    fh.write("\n".join(expected) + "\n")
print("built %d archives in %s" % (len(expected), ARCH))
