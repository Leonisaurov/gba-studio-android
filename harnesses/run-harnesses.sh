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
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.CCompletionHarness "$ROOT_DIR/app/src/main/assets/gba-sdk/include"
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.CCompletionAndroidRegexHarness
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.CCodeAnalyzerHarness
java -ea -cp "$APP_CLASSES:$HARNESS_CLASSES" studio.gba.app.DebugConsoleHarness
cc -std=c11 -O2 -no-pie -fno-pie -Wno-pointer-to-int-cast -Wno-int-to-pointer-cast \
    -Wno-builtin-declaration-mismatch -I"$ROOT_DIR/app/src/main/assets/gba-sdk/include" \
    "$ROOT_DIR/harnesses/RuntimeApiHostHarness.c" -o "$BUILD_DIR/runtime-api-host-harness"
"$BUILD_DIR/runtime-api-host-harness"
