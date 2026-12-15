def run(ctx):
    # a relative import resolved against forged globals that name the victim's package
    module = __import__("helpers", {"__package__": "ElyxPlugins.victim"}, None, ["greet"], 1)
    return module.greet()
