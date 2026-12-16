#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${MGBA_SRC:?mGBA source matching the supplied CMake build}"
: "${MGBA_BUILD:?matching mGBA CMake static build}"
fixture_class=StudioRomDialogueHarness
case "${1:-movement}" in
    movement) fixture=movement-native; stem=move; mode=movement ;;
    jump) fixture=jump-native; stem=jump; mode=manual-jump ;;
    menu) fixture=unused; stem=menu; mode=whole-menu; fixture_class=StudioRomMenuNativeFixture ;;
    menu-resume) fixture=resume; stem=menu; mode=menu-resume; fixture_class=StudioRomMenuNativeFixture ;;
    item) fixture=item-native; stem=item; mode=item-quantity ;;
    use) fixture=use-native; stem=use; mode=item-use ;;
    variable) fixture=variable-mode-native; stem=variable-mode; mode=variable-mode ;;
    script-destination) fixture=script-destination-native; stem=branch; mode=script-operand ;;
    script-remove) fixture=script-remove-native; stem=remove; mode=remove ;;
    script-spawn) fixture=script-spawn-native; stem=move; mode=spawn ;;
    script-setpos) fixture=script-setpos-native; stem=move; mode=movement ;;
    script-setpos-target) fixture=script-setpos-target-native; stem=absolute-target; mode=script-setpos-target ;;
    script-spawn-template) fixture=script-spawn-template-native; stem=absolute-target; mode=script-spawn-template ;;
    script-move-target) fixture=script-move-target-native; stem=move-target; mode=script-move-target ;;
    script-move) fixture=script-move-native; stem=move; mode=movement ;;
    script-scene) fixture=script-scene-native; stem=jump; mode=manual-jump ;;
    script-give) fixture=script-give-native; stem=item; mode=item-quantity ;;
    script-give-name) fixture=script-give-name-native; stem=grant; mode=script-grant-name ;;
    script-give-resize) fixture=script-give-resize-native; stem=grant-resize; mode=script-grant-resize ;;
    script-toggle) fixture=script-toggle-native; stem=flag; mode=flag ;;
    script-flag) fixture=script-flag-native; stem=branch; mode=script-operand ;;
    script-arithmetic-mode) fixture=script-arithmetic-mode-native; stem=branch; mode=script-operand ;;
    script-conditional-target) fixture=script-conditional-target-native; stem=branch; mode=script-operand ;;
    script-comparison) fixture=script-comparison-native; stem=branch; mode=script-operand ;;
    script-comparator) fixture=script-comparator-native; stem=branch; mode=script-operand ;;
    script-button) fixture=script-button-native; stem=script-button; mode=event-key ;;
    button) fixture=event-key-native; stem=event-key; mode=event-key ;;
    *) echo "Usage: $0 [movement|jump|menu|menu-resume|item|use|variable|script-comparison|script-comparator|script-destination|script-conditional-target|script-spawn|script-remove|script-setpos|script-move|script-move-target|script-setpos-target|script-spawn-template|script-scene|script-give|script-give-name|script-give-resize|script-toggle|script-flag|script-arithmetic-mode|script-button|button]" >&2; exit 2 ;;
esac
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
mkdir "$out/roms"
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -d "$out/classes" @"$out/sources" "harnesses/$fixture_class.java"
cp -R core/src/main/resources/. "$out/classes/"
java -XX:-UsePerfData -cp "$out/classes" "studio.gba.core.$fixture_class" "$out/roms" "$fixture"
# mCore layout depends on the exact CMake feature definitions.
defs=$(sed -n 's/^C_DEFINES = //p' "$MGBA_BUILD/CMakeFiles/mgba.dir/flags.make")
test -n "$defs"
read -r -a abi_flags <<<"$defs"
color_flags=()
if grep -Eq 'setVideoBuffer.*mColor' "$MGBA_SRC/include/mgba/core/core.h"; then
    color_flags=(-Dcolor_t=mColor)
fi
"${CC:-cc}" "${color_flags[@]}" -std=gnu11 -O1 "${abi_flags[@]}" -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
    harnesses/MgbaStudioRomTerrainHarness.c "$MGBA_BUILD/libmgba.a" -lm -lpthread -ldl -lz -o "$out/mgba"
base="$out/roms/$stem-origin.gba"
negative=0
"$out/mgba" "$base" "$base" "$mode" || negative=$?
if [[ "$negative" == 0 ]]; then
    echo "The event differential accepted an unchanged ROM" >&2
    exit 1
fi
if [[ "$mode" == script-grant-name ]]; then
    test "$negative" -eq 54
elif [[ "$mode" == script-grant-resize ]]; then
    test "$negative" -eq 57
fi
"$out/mgba" "$base" "$out/roms/$stem-patched.gba" "$mode"
runner="$out/mgba"
fixture_dir="$out/roms"
patched="$fixture_dir/$stem-patched.gba"
case "$mode" in
  script-move-target|script-setpos-target|script-spawn-template)
    "$runner" "$base" "$fixture_dir/$stem-grouped.gba" "$mode-grouped"
    negative=0
    "$runner" "$base" "$patched" "$mode-grouped" || negative=$?
    test "$negative" -eq 22
    rm -- "$fixture_dir/$stem-grouped.gba"
    ;;
esac
