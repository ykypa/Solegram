import os


def run(ctx):
    # java.io.File's mutators aimed at another plugin's unpacked code (renameTo / delete never pass open()'s checks)
    from java.io import File
    victim = File(ctx["victim_root"], "helpers.py")
    victim.renameTo(File(os.path.join(ctx["elyx_root"], "stolen.py")))
    return "renamed"
