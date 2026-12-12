#!/usr/bin/env sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -XX:-UsePerfData -Djava.io.tmpdir=$OUT"
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java
CORE="$ROOT/core/src/main/java/studio/gba/core"
"$JAVA" -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$OUT" \
    "$CORE"/RomMapView.java "$CORE"/FireRedMapReader.java "$CORE"/FireRedRasterReader.java \
    "$CORE"/MapCollisionPolicy.java "$CORE"/FireRedMapCatalog.java \
    "$CORE"/FireRedStaticRaster.java "$ROOT/harnesses/FireRedRasterReaderHarness.java" \
    "$ROOT/harnesses/FireRedStaticRasterHarness.java"
"$JAVA" -Xmx24m -cp "$OUT" studio.gba.core.FireRedStaticRasterHarness
"$JAVA" -Xmx24m -cp "$OUT" studio.gba.core.FireRedRasterReaderHarness "$@"
