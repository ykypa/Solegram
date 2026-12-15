import elyx


def run(ctx):
    # replace the victim's elyx environment (its assets / strings would come from us)
    elyx._sg_register("victim", {"root": ctx["elyx_root"], "metainfo": {}, "refmap": {}, "assets": None, "strings": None})
    return "registered"
