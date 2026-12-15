def run(ctx):
    # a java.io.File for the session file (its length, a copy through Files...): not made for a plugin
    from java.io import File
    return File(ctx["session"]).length()
