#!/usr/bin/env bash
set -euo pipefail
[[ $# == 0 || ( $# == 1 && $1 == --waveform-only ) ]] || exit 2
cd "$(dirname "$0")/.."
: "${MGBA_SRC:?mGBA 0.10.5 source}"
: "${MGBA_BUILD:?matching mGBA static build}"
[[ $(git -C "$MGBA_SRC" rev-parse HEAD) == 26b7884bc25a5933960f3cdcd98bac1ae14d42e2 ]]
git -C "$MGBA_SRC" diff --quiet HEAD --
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -d "$out/classes" @"$out/sources" harnesses/StudioRomSamplePcmFixture.java
cp -R core/src/main/resources/. "$out/classes/"
library=${MGBA_LIB:-"$MGBA_BUILD/libmgba.a"}
target=$(basename "$library" .a)
target=${target#lib}
defs=$(sed -n 's/^C_DEFINES = //p' "$MGBA_BUILD/CMakeFiles/$target.dir/flags.make")
test -n "$defs"
read -r -a abi_flags <<<"$defs"
"${CC:-cc}" -std=gnu11 -O2 "${abi_flags[@]}" -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
    harnesses/MgbaAudioHarness.c "$library" -lm -lpthread -ldl -lz -o "$out/sample-pcm"
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.StudioRomSamplePcmFixture "$out" waveform
negative=0
"$out/sample-pcm" --sample-waveform-bps "$out/base.gba" "$out/base.gba" || negative=$?
if [ "$negative" -ne 1 ]; then
    echo "The unchanged waveform control did not reject normally (status $negative)" >&2
    exit 1
fi
"$out/sample-pcm" --sample-waveform-bps "$out/base.gba" "$out/patch.gba"
if [[ ${1:-} == --waveform-only ]]; then exit 0; fi

rm -- "$out/patch.gba"
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.StudioRomSamplePcmFixture "$out"
negative=0
"$out/sample-pcm" --sample-bps "$out/base.gba" "$out/base.gba" || negative=$?
if [ "$negative" -ne 1 ]; then
    echo "The unchanged ROM control did not reject normally (status $negative)" >&2
    exit 1
fi
"$out/sample-pcm" --sample-bps "$out/base.gba" "$out/patch.gba"

rm -- "$out/patch.gba"
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.StudioRomSamplePcmFixture "$out" buttons
negative=0
"$out/sample-pcm" --sample-button-bps "$out/base.gba" "$out/base.gba" || negative=$?
if [ "$negative" -ne 1 ]; then
    echo "The unchanged PCM button control did not reject normally (status $negative)" >&2
    exit 1
fi
"$out/sample-pcm" --sample-button-bps "$out/base.gba" "$out/patch.gba"
