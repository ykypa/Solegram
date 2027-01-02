class TLMethod_messages_getHistory: pass
class TLMethod_account_setPrivacy: pass
class TLGen_User: pass
class TLGen_Update_updateNewMessage: pass
class _Day:
    def equals(self, other): return other is self
class TLGen_BaseTheme:
    baseThemeDay = _Day()
