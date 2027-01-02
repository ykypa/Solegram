def run(ctx):
    # Telegram 13.5's generated TL classes under the names plugins were written for (solegram_tl)
    from org.telegram.tgnet import TLRPC, ConnectionsManager
    from org.telegram.tgnet.tl import TL_account, TL_update
    from java import jclass
    names = [TLRPC.TL_messages_getHistory.__name__, TLRPC.User.__name__, TLRPC.TL_message.__name__, str(TLRPC.LAYER),
             TL_account.setPrivacy.__name__, TL_update.TL_updateNewMessage.__name__, ConnectionsManager.__name__,
             jclass("org.telegram.tgnet.TLRPC").User.__name__, jclass("org.telegram.tgnet.TLRPC$TL_messages_getHistory").__name__]
    want = ["TLMethod_messages_getHistory", "TLGen_User", "TL_message", "215", "TLMethod_account_setPrivacy",
            "TLGen_Update_updateNewMessage", "ConnectionsManager", "TLGen_User", "TLMethod_messages_getHistory"]
    if names != want:
        raise RuntimeError("names %r" % (names,))
    day = TLRPC.TL_baseThemeDay()
    if not isinstance(day, TLRPC.TL_baseThemeDay) or isinstance(names, TLRPC.TL_baseThemeDay):
        raise RuntimeError("enum constant")
    try:
        TLRPC.TL_noSuchThing_atAll
    except AttributeError:
        return "old TL names work"
    raise RuntimeError("no AttributeError")
