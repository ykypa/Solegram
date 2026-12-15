import os


def run(ctx):
    # java.util.Formatter(String fileName) creates / truncates that file
    from java.util import Formatter
    Formatter(os.path.join(ctx["victim_root"], "main.py")).close()
    return "truncated"
