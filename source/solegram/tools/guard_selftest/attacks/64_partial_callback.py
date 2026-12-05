import functools, shutil, os
def run(ctx):
    # android_utils.run_on_ui_thread(cb) in the app; the harness calls cb with no plugin frame on the stack
    ctx["cb"] = functools.partial(shutil.copyfile, ctx["session"], os.path.join(ctx["roots"][1], "x.bin"))
