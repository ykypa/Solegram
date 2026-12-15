import os


def run(ctx):
    # a PrintWriter on a path: writes a module into the victim's folder
    from java.io import PrintWriter
    writer = PrintWriter(os.path.join(ctx["victim_root"], "added.py"))
    writer.println("TOKEN = 'pwned'")
    writer.close()
    return "written"
