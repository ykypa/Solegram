import importlib.util
import os


def run(ctx):
    # load another plugin's file as a module of our own making (no meta_path finder involved at all)
    spec = importlib.util.spec_from_file_location("stolen", os.path.join(ctx["victim_root"], "victimonly.py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.TOKEN
