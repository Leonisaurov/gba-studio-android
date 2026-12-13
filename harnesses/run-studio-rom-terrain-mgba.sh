#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${MGBA_SRC:?stock mGBA source path}" "${MGBA_BUILD:?matching stock mGBA build path}"
w=$(mktemp -d)
trap 'rm -rf "$w"' EXIT
mkdir -p "$w/classes" "$w/artifacts" "$w/dialogue" "$w/portals"
find core/src/main/java -name '*.java' >"$w/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$w/classes" @"$w/sources" harnesses/StudioRomTerrainHarness.java harnesses/StudioRomDialogueHarness.java harnesses/StudioRomPortalsHarness.java
cp -R core/src/main/resources/. "$w/classes/"
java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/artifacts"
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/dialogue"
java -cp "$w/classes" studio.gba.core.StudioRomPortalsHarness "$w/portals"
cc -std=gnu11 -O2 -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
  harnesses/MgbaStudioRomTerrainHarness.c "$MGBA_BUILD/libmgba.a" -lm -lpthread -ldl -o "$w/mgba"
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/replay.gba"
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/replay.gba" dialogue
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/batch.gba" dialogue
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/mixed.gba" mixed
"$w/mgba" "$w/portals/origin.gba" "$w/portals/replay.gba" portal
"$w/mgba" "$w/portals/origin.gba" "$w/portals/replay.gba" portal-east
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/three-types.gba" mixed
"$w/mgba" "$w/portals/origin.gba" "$w/portals/three-types.gba" portal
"$w/mgba" "$w/portals/origin.gba" "$w/portals/three-types.gba" portal-east
