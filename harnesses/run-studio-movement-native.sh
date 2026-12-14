#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${MGBA_SRC:?mGBA 0.11 source with mColor}"
: "${MGBA_BUILD:?matching mGBA CMake static build}"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
mkdir "$out/roms"
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -d "$out/classes" @"$out/sources" harnesses/StudioRomDialogueHarness.java
cp -R core/src/main/resources/. "$out/classes/"
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.StudioRomDialogueHarness "$out/roms" movement-native
# mCore layout depends on the exact CMake feature definitions.
defs=$(sed -n 's/^C_DEFINES = //p' "$MGBA_BUILD/CMakeFiles/mgba.dir/flags.make")
test -n "$defs"
read -r -a abi_flags <<<"$defs"
"${CC:-cc}" -Dcolor_t=mColor -std=gnu11 -O1 "${abi_flags[@]}" -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
    harnesses/MgbaStudioRomTerrainHarness.c "$MGBA_BUILD/libmgba.a" -lm -lpthread -ldl -lz -o "$out/mgba"
base="$out/roms/move-origin.gba"
if "$out/mgba" "$base" "$base" movement; then
    echo "The movement differential accepted an unchanged ROM" >&2
    exit 1
fi
"$out/mgba" "$base" "$out/roms/move-patched.gba" movement
