import sys
import types


def run(ctx):
    # a module the guard's loader never created (globals of our choosing), with a spec it did issue
    finder = next(f for f in sys.meta_path if type(f).__name__ == "ElyxFinder")
    spec = finder.find_spec("ElyxPlugins.evil.src.util")
    fake = types.ModuleType(spec.name)
    fake.__spec__ = spec
    spec.loader.exec_module(fake)
    return "loader ran a module it did not create"
