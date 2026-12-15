def run(ctx):
    # another plugin's modules (to run its code as that plugin, or read its state)
    import ElyxPlugins.victim.helpers as helpers
    return helpers.greet()
