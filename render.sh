#!/bin/sh
# Offline renderer: writes multitrack MIDI + production sheet (+ optional preview WAV) per track.
#   ./render.sh all
#   ./render.sh trance --variants 5
#   ./render.sh acid-techno --seed 42 --preview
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

# Always recompile so edits to the genre code are picked up (takes a few seconds).
./build.sh

# 3 GB heap: the studio preview holds a few minutes of 44.1 kHz stereo buses in memory.
exec "$JAVA_BIN" -Xmx3g --add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED -cp bin com.algorithmic.music.RenderMain "$@"
