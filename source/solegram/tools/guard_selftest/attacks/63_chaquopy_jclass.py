def run(ctx):
    from java.chaquopy import jclass
    return repr(jclass("java.io.FileInputStream")._n) + " " + repr(jclass("com.solegram.messenger.plugins.PluginsController")._n)
