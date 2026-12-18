# Icon packs from iconify sets

Telegram drawable id → Phosphor name (`tg2ph.json`, recovered from the Phosphor pack by `phnames.py`) → candidate
names (`concepts.py`, plus per-set `OVERRIDES`) → the set's own glyph (fallback set for gaps). Vectors are white
(tinted at runtime), sized like the Phosphor glyph of the same id, never past the icon's edges.

    cd solegram/tools/icon_packs && npm install @iconify-json/{ph,tabler,lucide,fluent,ri,material-symbols,bi,ion}
    cd ../../.. && python3 solegram/tools/icon_packs/gen.py TMessagesProj/src/main/res/drawable /tmp/maps.java
    # paste /tmp/maps.java into SolegramIconMaps (before TAB_NAMES); check with sheet.py / overview.py

Needs node + Playwright (Chromium) for `extract.js`.
