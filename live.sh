#!/bin/sh
# Live-coding shell: plays a .live script and reloads it every time you save it.
#   ./live.sh live/techno.live
#   ./live.sh live/acid.live --port "IAC Driver Bus 1"
#   ./live.sh live/trance.live --log        (no MIDI, prints the notes)
set -eu
cd "$(dirname "$0")"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JAVA_BIN="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
    JAVA_BIN=java
else
    echo "[ERROR] Java 25 was not found. Set JAVA_HOME to a JDK 25 or add its bin/ to the PATH." >&2
    exit 1
fi

./build.sh

exec "$JAVA_BIN" -cp bin com.algorithmic.music.live.LiveShell "$@"
