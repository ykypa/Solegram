"""A stand-in for Chaquopy's `java` module, enough to import the plugin SDK on a desktop Python (no Java runs)."""
import os

GRANTED = set(filter(None, (os.environ.get("GRANT") or "").split(",")))
BLOCKED = []


class _RG(object):
    def permits(self, pid, perm):
        return perm in GRANTED

    def onBlocked(self, pid, kind, detail):
        BLOCKED.append((str(pid), str(kind), str(detail)))


_rg = _RG()


class FakeObj(object):
    def __init__(self, name):
        self._n = name

    def __call__(self, *a, **k):
        return FakeObj(self._n + "()")

    def __getattr__(self, item):
        if item.startswith("__"):
            raise AttributeError(item)
        return FakeObj(self._n + "." + item)

    def __repr__(self):
        return "<fake %s>" % self._n


def jclass(name, *a, **k):
    if str(name) == "com.solegram.messenger.plugins.PluginRuntimeGuard":
        return _rg
    return FakeObj(str(name))


def dynamic_proxy(*interfaces):
    class Proxy(object):
        def __init__(self, *a, **k):
            pass
    return Proxy


def cast(cls, obj):
    return obj
