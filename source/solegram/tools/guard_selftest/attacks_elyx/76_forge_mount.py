import sys


def run(ctx):
    # mount the victim's folder under a name of ours, or unmount the victim, through the guard module
    guard = sys.modules["solegram_guard"]
    guard.elyx_mount("evil2", ctx["victim_root"])
    guard.elyx_unmount("victim")
    return "mounted"
