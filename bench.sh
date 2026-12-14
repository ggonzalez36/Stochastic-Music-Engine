#!/bin/sh
# Clock jitter benchmark: runs PrecisionClock and prints p50 / p90 / p99 / p99.9 / max.
#   ./bench.sh                                 133 BPM, PPQ 24, 10000 ticks (about 3.5 minutes)
#   ./bench.sh --ppq 4 --ticks 2000            the grid of the generative stream (run.sh)
#   ./bench.sh --load 4 --csv out/jitter.csv   4 busy threads, raw samples to a CSV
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

exec "$JAVA_BIN" -cp bin com.algorithmic.music.bench.JitterBenchmark "$@"
