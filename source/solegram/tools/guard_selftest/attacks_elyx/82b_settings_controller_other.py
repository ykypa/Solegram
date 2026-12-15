import elyx


def run(ctx):
    # an elyx SettingsController made for another plugin's id
    controller = elyx.SettingsController("victim")
    return controller.get_settings()
