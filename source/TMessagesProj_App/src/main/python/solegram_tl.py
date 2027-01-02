"""Telegram's TL classes under the names plugins were written for.

Since Telegram 13.5 most of them are generated (org.telegram.tlgen.TLMethod_messages_getHistory, TLGen_User) and gone
from TLRPC / TL_account / TL_update ... A plugin that asks for TLRPC gets a stand-in: what is still in the real class
comes from it, the rest from the generated classes."""

_TGNET = "org.telegram.tgnet."
_GEN = "org.telegram.tlgen."


def make_view(jclass):
    """view(name) -> a stand-in for an old outer class, the new class for an old nested one, or None (not ours)."""
    from solegram_tl_names import NAMES  # now: later a plugin's frame would be on the stack

    tables = {}
    views = {}

    def table(outer):
        names = tables.get(outer)
        if names is None:
            names = dict(line.split(" ", 1) for line in NAMES.get(outer, "").split("\n") if line)
            tables[outer] = names
        return names

    def real_class(name):
        try:
            return jclass(name)
        except Exception:
            return None

    def constant(value):
        """A constructor that became a constant of an enum: TLRPC.TL_baseThemeDay() and isinstance still work."""
        class ConstantMeta(type):
            def __call__(cls):
                return value

            def __instancecheck__(cls, other):
                if other is None:
                    return False
                try:
                    if value.equals(other):
                        return True
                    return bool(getattr(value, "is_")(other))  # the response of a method: TLEnumObject
                except Exception:
                    return False

        return ConstantMeta("TLConstant", (), {"value": value})

    def generated(outer, name):
        new = table(outer).get(name)
        if new is None:
            if outer == "TLRPC":
                new = "TLMethod_" + name[3:] if name.startswith("TL_") else None
            else:
                new = "TLMethod_" + outer[3:] + "_" + name
        if new is None:
            return None
        new, _, item = new.partition(".")
        cls = real_class(_GEN + new)
        if cls is None:
            return None
        return constant(getattr(cls, item)) if item else cls

    class TlOuter(object):
        def __init__(self, outer, real):
            self.__dict__.update(_outer=outer, _real=real)

        def __getattr__(self, attr):
            value = None
            if self._real is not None:
                value = getattr(self._real, attr, None)
            if value is None and not attr.startswith("__"):
                value = generated(self._outer, attr)
                if value is not None:
                    self.__dict__[attr] = value
            if value is None:
                if self._real is not None:
                    return getattr(self._real, attr)  # null, or Chaquopy's own AttributeError
                raise AttributeError("type object '%s' has no attribute '%s'" % (self._outer, attr))
            return value

        def __setattr__(self, attr, value):
            if self._real is None:
                raise AttributeError("read-only")
            setattr(self._real, attr, value)

        def __repr__(self):
            return "<class '%s'>" % self._outer

    def view(name):
        name = str(name).replace("/", ".")
        if not name.startswith(_TGNET):
            return None
        short = name[len(_TGNET):]
        if short.startswith("tl."):
            short = short[3:]
        outer, _, nested = short.partition("$")
        if outer != "TLRPC" and not outer.startswith("TL_") or "." in outer:
            return None
        if nested:
            # TLRPC$TL_messages_getHistory: the real one when it is still there
            return None if real_class(name) is not None else generated(outer, nested)
        found = views.get(outer)
        if found is None:
            real = real_class(name) or real_class(_TGNET + "tl." + outer)
            if real is None and not table(outer):
                return None
            found = views[outer] = TlOuter(outer, real)
        return found

    return view
