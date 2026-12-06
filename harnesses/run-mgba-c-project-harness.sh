#!/usr/bin/env sh
set -eu

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
BUILD_DIR="$ROOT_DIR/build/mgba-c-project-harness"
SOURCE_DIR="$ROOT_DIR/app/src/main/cpp/mgba"
TCC_DIR="$ROOT_DIR/app/src/main/cpp/tcc"
CMAKE_BIN=${CMAKE_BIN:-cmake}
CC_BIN=${CC:-cc}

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
"$ROOT_DIR/harnesses/run-harnesses.sh"
"$CMAKE_BIN" -S "$SOURCE_DIR" -B "$BUILD_DIR/mgba-core" \
    -DLIBMGBA_ONLY=ON -DDISABLE_DEPS=ON -DM_CORE_GBA=ON -DM_CORE_GB=OFF \
    -DBUILD_STATIC=ON -DBUILD_SHARED=OFF -DMINIMAL_CORE=OFF -DENABLE_EXTRA=ON \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DBINARY_NAME=mgba_core -DCMAKE_BUILD_TYPE=Release
"$CMAKE_BIN" --build "$BUILD_DIR/mgba-core" --target mgba_core -j2

PROJECT_DIR="$BUILD_DIR/project"
rm -rf "$PROJECT_DIR"
mkdir -p "$PROJECT_DIR"
cp "$ROOT_DIR/harnesses/fixtures/c_project_helpers.c" "$ROOT_DIR/harnesses/fixtures/c_project_helpers.h" \
    "$ROOT_DIR/harnesses/fixtures/c_project_smoke.c" "$PROJECT_DIR/"
java -ea -cp "$ROOT_DIR/build/harnesses/core:$ROOT_DIR/build/harnesses/harness" \
    studio.gba.harness.CProjectAssetsHarness "$PROJECT_DIR"

"$CC_BIN" -O2 -fno-strict-aliasing -w -DONE_SOURCE=1 -DTCC_TARGET_ARM -DTCC_ARM_EABI -DTCC_ARM_VFP \
    -DCONFIG_TCC_STATIC -DCONFIG_TCCBOOT -I"$TCC_DIR" \
    "$TCC_DIR/libtcc.c" "$ROOT_DIR/tools/gba_c_host_compiler.c" -lm -o "$BUILD_DIR/gba-c-host-compiler"
"$BUILD_DIR/gba-c-host-compiler" \
    "$ROOT_DIR/app/src/main/assets/gba-sdk/runtime.c" \
    "$ROOT_DIR/app/src/main/assets/gba-sdk/include" \
    "$ROOT_DIR/app/src/main/assets/gba-sdk/lib/arm-libtcc1.a" \
    "$PROJECT_DIR" "$BUILD_DIR/c-project.elf" \
    "$PROJECT_DIR/c_project_smoke.c" \
    "$PROJECT_DIR/c_project_helpers.c" \
    "$PROJECT_DIR/gba_project_assets.c"

"$CC_BIN" -O2 "$ROOT_DIR/tools/gba-elf-to-rom.c" "$ROOT_DIR/app/src/main/cpp/gba_c_rom.c" \
    -o "$BUILD_DIR/gba-elf-to-rom"
EXAMPLE_DIR="$BUILD_DIR/example-c-projects"
rm -rf "$EXAMPLE_DIR"
java -ea -cp "$ROOT_DIR/build/harnesses/core:$ROOT_DIR/build/harnesses/harness" \
    studio.gba.harness.ExampleProjectHarness "$EXAMPLE_DIR"
for SAMPLE_DIR in "$EXAMPLE_DIR"/*; do
    [ -d "$SAMPLE_DIR" ] || continue
    SAMPLE_NAME=${SAMPLE_DIR##*/}
    set --
    for SOURCE_FILE in "$SAMPLE_DIR"/*.c; do
        [ -f "$SOURCE_FILE" ] && set -- "$@" "$SOURCE_FILE"
    done
    "$BUILD_DIR/gba-c-host-compiler" \
        "$ROOT_DIR/app/src/main/assets/gba-sdk/runtime.c" \
        "$ROOT_DIR/app/src/main/assets/gba-sdk/include" \
        "$ROOT_DIR/app/src/main/assets/gba-sdk/lib/arm-libtcc1.a" \
        "$SAMPLE_DIR" "$BUILD_DIR/$SAMPLE_NAME.elf" "$@"
    "$BUILD_DIR/gba-elf-to-rom" "$BUILD_DIR/$SAMPLE_NAME.elf" "$BUILD_DIR/$SAMPLE_NAME.gba"
done
"$BUILD_DIR/gba-elf-to-rom" "$BUILD_DIR/c-project.elf" "$BUILD_DIR/c-project.gba"
"$CC_BIN" -O2 -I"$SOURCE_DIR/include" -I"$BUILD_DIR/mgba-core/include" \
    "$ROOT_DIR/harnesses/MgbaCSourceHarness.c" "$BUILD_DIR/mgba-core/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-c-source-harness"
"$BUILD_DIR/mgba-c-source-harness" "$BUILD_DIR/c-project.gba"

BLOCK_PROJECT="$BUILD_DIR/blocks-project"
rm -rf "$BLOCK_PROJECT"
mkdir -p "$BLOCK_PROJECT"
java -ea -cp "$ROOT_DIR/build/harnesses/core:$ROOT_DIR/build/harnesses/harness" \
    studio.gba.harness.CBlockHarness "$BLOCK_PROJECT"
"$BUILD_DIR/gba-c-host-compiler" \
    "$ROOT_DIR/app/src/main/assets/gba-sdk/runtime.c" \
    "$ROOT_DIR/app/src/main/assets/gba-sdk/include" \
    "$ROOT_DIR/app/src/main/assets/gba-sdk/lib/arm-libtcc1.a" \
    "$BLOCK_PROJECT" "$BUILD_DIR/c-blocks.elf" \
    "$BLOCK_PROJECT/blocks_generated.c" \
    "$BLOCK_PROJECT/steps.c" \
    "$BLOCK_PROJECT/gba_project_assets.c"
"$BUILD_DIR/gba-elf-to-rom" "$BUILD_DIR/c-blocks.elf" "$BUILD_DIR/c-blocks.gba"
"$CC_BIN" -O2 -I"$SOURCE_DIR/include" -I"$BUILD_DIR/mgba-core/include" \
    "$ROOT_DIR/harnesses/MgbaCBlocksHarness.c" "$BUILD_DIR/mgba-core/libmgba_core.a" \
    -lm -lpthread -ldl -o "$BUILD_DIR/mgba-c-blocks-harness"
"$BUILD_DIR/mgba-c-blocks-harness" "$BUILD_DIR/c-blocks.gba"
