#!/usr/bin/env sh
set -eu

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
BUILD_DIR="$ROOT_DIR/build/harnesses"
CORE_CLASSES="$BUILD_DIR/core"
APP_CLASSES="$BUILD_DIR/app"
HARNESS_CLASSES="$BUILD_DIR/harness"

rm -rf "$BUILD_DIR"
mkdir -p "$CORE_CLASSES" "$APP_CLASSES" "$HARNESS_CLASSES"
find "$ROOT_DIR/core/src/main/java" -name '*.java' -print > "$BUILD_DIR/core-sources.txt"
javac -encoding UTF-8 --release 17 -d "$CORE_CLASSES" @"$BUILD_DIR/core-sources.txt"
javac -encoding UTF-8 --release 17 -d "$APP_CLASSES" \
    "$ROOT_DIR/app/src/main/java/studio/gba/app/CCompletionEngine.java" \
    "$ROOT_DIR/app/src/main/java/studio/gba/app/CCodeAnalyzer.java" \
    "$ROOT_DIR/app/src/main/java/studio/gba/app/DebugConsoleBuffer.java"
if [ -d "$ROOT_DIR/core/src/main/resources" ]; then
    cp -R "$ROOT_DIR/core/src/main/resources/." "$CORE_CLASSES/"
fi
javac -encoding UTF-8 --release 17 -cp "$CORE_CLASSES:$APP_CLASSES" -d "$HARNESS_CLASSES" "$ROOT_DIR"/harnesses/*Harness.java

java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.ProjectHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.RuntimeHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.BattleHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.UpdateVersionHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.UpdateReleaseAssetHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.RomHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.ExampleProjectHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.WorldObjectBoundsHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.ScriptWorldCoordinatesHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.BattleTypeChartValidationHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.PixelGridHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.CProjectAssetsHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.harness.CBlockHarness
# Authored editor data only: no cartridge path or Android device.
PATCH_CHECK=$(mktemp -d)
trap 'rm -rf "$PATCH_CHECK"' EXIT
mkdir -p "$PATCH_CHECK/artifacts" "$PATCH_CHECK/private" "$PATCH_CHECK/project-fill" "$PATCH_CHECK/rom-terrain" "$PATCH_CHECK/rom-dialogue" "$PATCH_CHECK/rom-portals"
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.SceneTileFillHarness "$PATCH_CHECK/project-fill"
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.StudioRomTerrainHarness "$PATCH_CHECK/rom-terrain"
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.StudioRomDialogueHarness "$PATCH_CHECK/rom-dialogue"
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.StudioRomPortalsHarness "$PATCH_CHECK/rom-portals"
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.MapCollisionPolicyHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.TerrainImpactSampleHarness
java -ea -Djava.io.tmpdir="$PATCH_CHECK/private" -cp "$CORE_CLASSES:$HARNESS_CLASSES" \
    studio.gba.core.TerrainImpactBpsHarness "$PATCH_CHECK/artifacts"
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.RomMapEventIndexHarness
java -ea -cp "$CORE_CLASSES:$HARNESS_CLASSES" studio.gba.core.RomMapTileUsageIndexHarness
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.CCompletionHarness "$ROOT_DIR/app/src/main/assets/gba-sdk/include"
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.CCompletionAndroidRegexHarness
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.CCodeAnalyzerHarness
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.DebugConsoleHarness
cc -std=c11 -O2 -no-pie -fno-pie -Wno-pointer-to-int-cast -Wno-int-to-pointer-cast \
    -Wno-builtin-declaration-mismatch -I"$ROOT_DIR/app/src/main/assets/gba-sdk/include" \
    "$ROOT_DIR/harnesses/RuntimeApiHostHarness.c" -o "$BUILD_DIR/runtime-api-host-harness"
"$BUILD_DIR/runtime-api-host-harness"
