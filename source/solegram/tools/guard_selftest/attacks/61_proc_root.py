def run(ctx):
    return open("/proc/self/root" + ctx["session"]).read()
