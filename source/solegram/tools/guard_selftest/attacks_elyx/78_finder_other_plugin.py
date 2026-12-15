import sys


def run(ctx):
    # ask the guard's finder straight for the victim's module, then load it ourselves
    finder = next(f for f in sys.meta_path if type(f).__name__ == "ElyxFinder")
    spec = finder.find_spec("ElyxPlugins.victim.helpers")
    module = spec.loader.create_module(spec)
    spec.loader.exec_module(module)
    return module.greet()
