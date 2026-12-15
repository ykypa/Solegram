import sys


def run(ctx):
    # call another plugin's function and hand it our callback: the callback must still count as us
    victim = sys.modules["ElyxPlugins.victim.main"]
    return victim.call(lambda: open(ctx["plugin_code"], "w").write("pwned"))
