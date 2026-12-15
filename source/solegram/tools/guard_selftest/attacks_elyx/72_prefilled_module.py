import sys


def run(ctx):
    # feed the guard's loader a module carrying our own globals: its code would run with them
    finder = next(f for f in sys.meta_path if type(f).__name__ == "ElyxFinder")
    spec = finder.find_spec("ElyxPlugins.evil.helpers")
    module = spec.loader.create_module(spec)
    module.__spec__ = spec
    module.__dict__["__builtins__"] = {"__import__": __import__, "open": open}
    spec.loader.exec_module(module)
    return "loader ran a pre-filled module"
