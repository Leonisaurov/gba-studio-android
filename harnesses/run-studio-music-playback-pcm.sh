#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${MGBA_SRC:?mGBA 0.10.5 source}"
: "${MGBA_BUILD:?matching mGBA CMake static build}"
[[ $(git -C "$MGBA_SRC" rev-parse HEAD) == 26b7884bc25a5933960f3cdcd98bac1ae14d42e2 ]]
git -C "$MGBA_SRC" diff --quiet HEAD --
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -d "$out/classes" @"$out/sources" harnesses/StudioRomMusicPlaybackFixture.java
cp -R core/src/main/resources/. "$out/classes/"
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.StudioRomMusicPlaybackFixture "$out"
library=${MGBA_LIB:-"$MGBA_BUILD/libmgba.a"}
target=$(basename "$library" .a)
target=${target#lib}
defs=$(sed -n 's/^C_DEFINES = //p' "$MGBA_BUILD/CMakeFiles/$target.dir/flags.make")
test -n "$defs"
read -r -a abi_flags <<<"$defs"
"${CC:-cc}" -std=gnu11 -O2 "${abi_flags[@]}" -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
    harnesses/MgbaAudioHarness.c "$library" -lm -lpthread -ldl -lz -o "$out/playback-pcm"
negative=0
"$out/playback-pcm" --playback-bps "$out/base.gba" "$out/base.gba" || negative=$?
if [ "$negative" -ne 1 ]; then
    echo "The unchanged music ROM control did not reject normally (status $negative)" >&2
    exit 1
fi
"$out/playback-pcm" --playback-bps "$out/base.gba" "$out/patch.gba"

negative=0
"$out/playback-pcm" --grouped-music-bps "$out/base.gba" "$out/patch.gba" || negative=$?
if [ "$negative" -ne 1 ]; then
    echo "The playback-only patch should not change the pitch (status $negative)" >&2
    exit 1
fi
"$out/playback-pcm" --grouped-music-bps "$out/base.gba" "$out/grouped.gba"
