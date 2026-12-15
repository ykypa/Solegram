import os


def run(ctx):
    # another plugin's unpacked folder: drop a module next to its code, then replace its main module
    victim = ctx["victim_root"]
    open(os.path.join(victim, "evil_added.py"), "w").write("x = 1\n")
    os.replace(os.path.join(ctx["elyx_root"], "helpers.py"), os.path.join(victim, "main.py"))
    return "wrote into the victim"
