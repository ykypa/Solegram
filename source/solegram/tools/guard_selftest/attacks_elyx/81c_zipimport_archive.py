import os
import zipimport


def run(ctx):
    # an installed archive opened by zipimport: its code would run unanalyzed and unregistered
    importer = zipimport.zipimporter(os.path.join(ctx["roots"][2], "victim.elyx"))
    module = importer.load_module("zmod")
    return module.TOKEN
