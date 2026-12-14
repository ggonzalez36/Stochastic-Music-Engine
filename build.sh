#!/bin/sh
# Compiles src/main/java into bin/ with javac --release 25. No Maven needed.
# Uses $JAVA_HOME/bin/javac when JAVA_HOME is set, otherwise javac from the PATH.
set -eu
cd "$(dirname "$0")"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
    JAVAC_BIN="$JAVA_HOME/bin/javac"
elif command -v javac >/dev/null 2>&1; then
    JAVAC_BIN=javac
else
    echo "[ERROR] javac was not found. Set JAVA_HOME to a JDK 25 or add its bin/ to the PATH." >&2
    exit 1
fi

mkdir -p bin
echo "[COMPILING] Compiling Java classes with Java 25 LTS..."
find src/main/java -name '*.java' > bin/.sources
if "$JAVAC_BIN" --release 25 -d bin @bin/.sources; then
    echo "[SUCCESS] Compilation finished with zero errors in 'bin/'."
else
    echo "[ERROR] Compilation failed." >&2
    exit 1
fi
