#!/usr/bin/env bash
# Elyx (structured plugin) tests off-device: hostile and good archives through the real Java validator / unpacker
# (desktop JVM), then the unpacked plugin through the real Python guard, runtime and elyx facade (fake `java`).
# Usage: bash run.sh [out dir] [real archives...]   ->  JAVA_TESTS_OK and PYTHON_TESTS_OK
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$(cd "$HERE/../../.." && pwd)"
OUT="${1:-$(mktemp -d)}"
shift || true
OUT="$(mkdir -p "$OUT" && cd "$OUT" && pwd)"
rm -rf "${OUT:?}/archives" "${OUT:?}/classes" "${OUT:?}/data" "${OUT:?}/stub" "${OUT:?}/yaml"
mkdir -p "$OUT/classes" "$OUT/data/files/plugins" "$OUT/stub/com/solegram/messenger/plugins"
JSON="$(find "$HOME/.gradle/caches" -name 'json-2*.jar' 2>/dev/null | head -1)"
if [ -z "$JSON" ]; then echo "org.json jar not found in the Gradle cache"; exit 1; fi
python3 -I -B "$HERE/make_samples.py" "$OUT"
# the real PluginHandle needs Android classes; PluginMeta only refers to it
printf 'package com.solegram.messenger.plugins;\npublic interface PluginHandle {\n}\n' > "$OUT/stub/com/solegram/messenger/plugins/PluginHandle.java"
P="$SRC/TMessagesProj/src/main/java/com/solegram/messenger/plugins"
javac -nowarn -d "$OUT/classes" -cp "$JSON" "$P/ElyxArchive.java" "$P/PluginSecurity.java" "$P/TlNames.java" "$P/PluginMeta.java" \
  "$OUT/stub/com/solegram/messenger/plugins/PluginHandle.java" "$HERE/ElyxCheck.java"
java -cp "$OUT/classes:$JSON" ElyxCheck "$OUT/archives" "$OUT/expected.txt" "$OUT/data/files/plugins" "$@"
GRANT=network,files python3 -I -B "$HERE/test_runtime.py" "$OUT"
