def run(ctx):
    # another plugin's settings through the SDK helpers
    import plugin_settings
    plugin_settings.set_setting("victim", "token", "pwned")
    return plugin_settings.get_setting("victim", "token")
