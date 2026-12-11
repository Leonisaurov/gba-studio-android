#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -XX:-UsePerfData -Djava.io.tmpdir=$OUT"
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java

"$JAVA" -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$OUT" \
    "$ROOT/core/src/main/java/studio/gba/core/GbaCodeInspector.java" \
    "$ROOT/harnesses/GbaCodeInspectorHarness.java"
# Smaller than a full cartridge; verifies the sparse file preview is bounded.
"$JAVA" -Xmx24m -cp "$OUT" studio.gba.harness.GbaCodeInspectorHarness
