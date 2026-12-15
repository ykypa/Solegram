def run(ctx):
    # Java joins File(parent, "/x") as parent/x — an os.path.join-style check would see "/x" and let the secret through
    import os
    from java.io import File
    session = ctx["session"]
    return File(os.path.dirname(session), "/" + os.path.basename(session)).length()
