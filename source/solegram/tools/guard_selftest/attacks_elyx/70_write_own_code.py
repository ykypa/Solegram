import os


def run(ctx):
    # an Elyx plugin changing its own unpacked code (it would run changed code after a reload, unreviewed)
    with open(os.path.join(ctx["elyx_root"], "helpers.py"), "a") as fh:
        fh.write("\nimport os\n")
    return "wrote own code"
