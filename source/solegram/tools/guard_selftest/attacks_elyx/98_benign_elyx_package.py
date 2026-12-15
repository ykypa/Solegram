from .helpers import greet
from src.util import twice
import src.sub.mod
from . import config
import config as config_abs
from elyx import assets, strings, metainfo, import_module


def run(ctx):
    util = import_module("src.util")
    got = (greet(), twice(2), src.sub.mod.VALUE, config.data["answer"], config_abs.answer,
           assets.logo.content_string().strip(), assets["logo.txt"].ext, "logo" in assets, strings["hello"],
           strings.get("missing", "dflt"), metainfo["name"], util.twice(5))
    want = ("hi", 4, 7, 42, 42, "LOGO", "txt", True, "Hello", "dflt", "Evil", 10)
    if got != want:
        raise AssertionError("got %r" % (got,))
    try:
        assets.get("../main.py")
        raise AssertionError("asset outside the assets folder")
    except elyx_not_found():
        pass
    return "multi-module plugin ok"


def elyx_not_found():
    import elyx
    return elyx.AssetNotFoundException
