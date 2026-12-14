#!/bin/sh
# Generative stream (the original acid-techno generator) over MIDI.
#   ./run.sh              plays until Ctrl + C
#   ./run.sh 30           plays 30 seconds
#   ./run.sh 30 --verbose prints every NOTE_ON / NOTE_OFF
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

if [ ! -f bin/com/algorithmic/music/Main.class ]; then
    echo "[INFO] Binaries not found. Compiling project first..."
    ./build.sh
fi

echo "====================================================================="
echo " STARTING STOCHASTIC TECHNO ENGINE (JAVA 25 LTS)"
echo " Press Ctrl + C to stop playback at any time."
echo "====================================================================="
echo

exec "$JAVA_BIN" -cp bin com.algorithmic.music.Main "$@"
