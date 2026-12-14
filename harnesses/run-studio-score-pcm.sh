#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${MGBA_SRC:?mGBA source with blip_buf}"
: "${MGBA_BUILD:?matching mGBA CMake static build}"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -d "$out/classes" @"$out/sources" harnesses/StudioRomScorePcmFixture.java
cp -R core/src/main/resources/. "$out/classes/"
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.StudioRomScorePcmFixture "$out"
defs=$(sed -n 's/^C_DEFINES = //p' "$MGBA_BUILD/CMakeFiles/mgba.dir/flags.make")
test -n "$defs"
read -r -a abi_flags <<<"$defs"
"${CC:-cc}" -std=gnu11 -O2 "${abi_flags[@]}" -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
    harnesses/MgbaAudioHarness.c "$MGBA_BUILD/libmgba.a" -lm -lpthread -ldl -lz -o "$out/score-pcm"
if "$out/score-pcm" "$out/base.gba" "$out/base.gba"; then
    echo "The PCM differential accepted an unchanged ROM" >&2
    exit 1
fi
"$out/score-pcm" "$out/base.gba" "$out/patch.gba"
