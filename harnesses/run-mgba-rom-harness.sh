#!/usr/bin/env sh
set -eu

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
BUILD_DIR="$ROOT_DIR/build/mgba-rom-harness"
SOURCE_DIR="$ROOT_DIR/app/src/main/cpp/mgba"
HOST_BUILD="$BUILD_DIR/mgba-core"
ROM_FILE="$BUILD_DIR/two-scenes.gba"
PHYSICS_ROM_FILE="$BUILD_DIR/platformer-physics.gba"
SAVE_ROM_FILE="$BUILD_DIR/sram-save.gba"
AUDIO_ROM_FILE="$BUILD_DIR/tone-audio.gba"
SYSTEMS_ROM_FILE="$BUILD_DIR/runtime-systems.gba"
BOUNCE_ROM_FILE="$BUILD_DIR/material-bounce.gba"
BOUNDARY_ROM_FILE="$BUILD_DIR/screen-boundaries.gba"
COLLISION_ROM_FILE="$BUILD_DIR/platform-collisions.gba"
LARGE_MAP_ROM_FILE="$BUILD_DIR/large-map-camera.gba"
TABLE_BATTLE_ROM_FILE="$BUILD_DIR/table-battle.gba"
CMAKE_BIN=${CMAKE_BIN:-cmake}

if ! command -v "$CMAKE_BIN" >/dev/null 2>&1; then
    for candidate in "${ANDROID_HOME:-}/cmake/3.22.1/bin/cmake" "${ANDROID_SDK_ROOT:-}/cmake/3.22.1/bin/cmake"; do
        if [ -x "$candidate" ]; then CMAKE_BIN=$candidate; break; fi
    done
fi
if ! command -v "$CMAKE_BIN" >/dev/null 2>&1; then
    echo "Instala CMake o establece CMAKE_BIN para ejecutar mGBA en escritorio." >&2
    exit 1
fi

mkdir -p "$BUILD_DIR"
"$ROOT_DIR/harnesses/run-harnesses.sh" >/dev/null
java -ea -cp "$ROOT_DIR/build/harnesses/core:$ROOT_DIR/build/harnesses/harness" \
    studio.gba.harness.RomHarness "$ROM_FILE" "$PHYSICS_ROM_FILE" "$SAVE_ROM_FILE" "$AUDIO_ROM_FILE" "$SYSTEMS_ROM_FILE" "$BOUNCE_ROM_FILE" "$BOUNDARY_ROM_FILE" "$COLLISION_ROM_FILE" "$LARGE_MAP_ROM_FILE" "$TABLE_BATTLE_ROM_FILE"

"$CMAKE_BIN" -S "$SOURCE_DIR" -B "$HOST_BUILD" \
    -DLIBMGBA_ONLY=ON -DDISABLE_DEPS=ON -DM_CORE_GBA=ON -DM_CORE_GB=OFF \
    -DBUILD_STATIC=ON -DBUILD_SHARED=OFF -DMINIMAL_CORE=OFF -DENABLE_EXTRA=ON \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DBINARY_NAME=mgba_core -DCMAKE_BUILD_TYPE=Release
"$CMAKE_BIN" --build "$HOST_BUILD" --target mgba_core -j2
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaRomHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-rom-harness"
"$BUILD_DIR/mgba-rom-harness" "$ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaPhysicsHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-physics-harness"
"$BUILD_DIR/mgba-physics-harness" "$PHYSICS_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaSaveHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-save-harness"
"$BUILD_DIR/mgba-save-harness" "$SAVE_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaAudioHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-audio-harness"
"$BUILD_DIR/mgba-audio-harness" "$AUDIO_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaSystemsHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-systems-harness"
"$BUILD_DIR/mgba-systems-harness" "$SYSTEMS_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaBounceHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-bounce-harness"
"$BUILD_DIR/mgba-bounce-harness" "$BOUNCE_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaBoundaryHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-boundary-harness"
"$BUILD_DIR/mgba-boundary-harness" "$BOUNDARY_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaCollisionHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-collision-harness"
"$BUILD_DIR/mgba-collision-harness" "$COLLISION_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaLargeMapHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-large-map-harness"
"$BUILD_DIR/mgba-large-map-harness" "$LARGE_MAP_ROM_FILE"
cc -O2 -I"$SOURCE_DIR/include" -I"$HOST_BUILD/include" \
    "$ROOT_DIR/harnesses/MgbaTableBattleHarness.c" "$HOST_BUILD/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-table-battle-harness"
"$BUILD_DIR/mgba-table-battle-harness" "$TABLE_BATTLE_ROM_FILE"
