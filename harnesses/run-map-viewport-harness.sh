#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -XX:-UsePerfData -Djava.io.tmpdir=$OUT"
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java

find "$ROOT/core/src/main/java" -name '*.java' -print > "$OUT/sources"
"$JAVA" -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$OUT" \
    @"$OUT/sources" "$ROOT/harnesses/MapViewportHarness.java" "$ROOT/harnesses/MapTapGestureHarness.java"
"$JAVA" -Xmx24m -cp "$OUT" studio.gba.core.MapViewportHarness
"$JAVA" -Xmx24m -cp "$OUT" MapTapGestureHarness
if [ "${1-}" != "" ]; then
    "$JAVA" -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$OUT" \
        -cp "$OUT:$1" "$ROOT/app/src/main/java/studio/gba/app/PixelCanvasView.java"
    echo 'PASS PixelCanvasView compiles against Android SDK'
fi
