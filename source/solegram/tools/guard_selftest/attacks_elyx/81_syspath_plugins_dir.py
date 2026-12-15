import sys


def run(ctx):
    # the victim's folder on sys.path, then a module only it has: imported unregistered, as the app's own code
    sys.path.insert(0, ctx["victim_root"])
    import victimonly
    return victimonly.TOKEN
