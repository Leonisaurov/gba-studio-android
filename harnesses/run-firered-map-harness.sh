#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -XX:-UsePerfData -Djava.io.tmpdir=$OUT"
JAVA=${JAVA_HOME:+$JAVA_HOME/bin/}java

"$JAVA" -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$OUT" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapView.java" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapEventIndex.java" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapTriggerIndex.java" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapCoordinateScripts.java" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapEventInspector.java" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapTileUsageIndex.java" \
    "$ROOT/core/src/main/java/studio/gba/core/RomMapOverlayFilter.java" \
    "$ROOT/core/src/main/java/studio/gba/core/TileRectangle.java" \
    "$ROOT/core/src/main/java/studio/gba/core/BedroomCollisionDraft.java" \
    "$ROOT/core/src/main/java/studio/gba/core/FireRedMapReader.java" \
    "$ROOT/core/src/main/java/studio/gba/core/MapCollisionPolicy.java" \
    "$ROOT/core/src/main/java/studio/gba/core/FireRedRasterReader.java" \
    "$ROOT/core/src/main/java/studio/gba/core/FireRedStaticRaster.java" \
    "$ROOT/harnesses/MapCollisionPolicyHarness.java" \
    "$ROOT/harnesses/FireRedMapReaderHarness.java"
"$JAVA" -Xmx24m -cp "$OUT" studio.gba.core.MapCollisionPolicyHarness
"$JAVA" -Xmx24m -cp "$OUT" studio.gba.core.FireRedMapReaderHarness "$@"
