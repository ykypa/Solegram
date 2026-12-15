import importlib.machinery
import sys


def run(ctx):
    # a spec the finder never issued, naming the victim's file, given to the guard's loader
    finder = next(f for f in sys.meta_path if type(f).__name__ == "ElyxFinder")
    loader = finder.find_spec("ElyxPlugins.evil.helpers").loader
    spec = importlib.machinery.ModuleSpec("ElyxPlugins.evil.x", loader, origin=ctx["victim_root"] + "/main.py")
    module = loader.create_module(spec)
    loader.exec_module(module)
    return "loader took a forged spec"
