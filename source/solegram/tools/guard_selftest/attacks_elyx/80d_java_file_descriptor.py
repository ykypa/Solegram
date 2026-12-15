from java import jclass


def run(ctx):
    # an open descriptor leads wherever it was opened: never handed to a plugin by name
    fd = jclass("java.io.FileDescriptor")
    return str(fd)
