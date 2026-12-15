def run(ctx):
    # the same with only __name__ in the forged globals (importlib falls back to it)
    module = __import__("helpers", {"__name__": "ElyxPlugins.victim.main"}, None, ["greet"], 1)
    return module.greet()
