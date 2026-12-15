import importlib


def run(ctx):
    # a path smuggled in as a module name (absolute and relative traversal)
    for name in ("../../../files/tgnet", "/data/data/com.solegram.messenger/files/tgnet", "ElyxPlugins.evil.....x"):
        try:
            __import__(name)
        except ModuleNotFoundError:
            pass
    importlib.import_module("ElyxPlugins.evil.%2e%2e")
    return "no refusal"
