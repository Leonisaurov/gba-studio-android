#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
suite=${1:---all}
if [[ $# -gt 1 || "$suite" != --all && "$suite" != --assembly && "$suite" != --terrain-transforms && "$suite" != --atlas-fill && "$suite" != --atlas-transforms && "$suite" != --portal-resize && "$suite" != --outline && "$suite" != --repeat && "$suite" != --shift ]]; then
  echo "Usage: $0 [--all | --assembly | --terrain-transforms | --atlas-fill | --atlas-transforms | --portal-resize | --outline | --repeat | --shift]" >&2
  exit 2
fi
: "${MGBA_SRC:?stock mGBA source path}" "${MGBA_BUILD:?matching stock mGBA build path}"
MGBA_LIB=${MGBA_LIB:-"$MGBA_BUILD/libmgba.a"}
w=$(mktemp -d)
trap 'rm -rf "$w"' EXIT
mkdir -p "$w/classes" "$w/assembly" "$w/dialogue" "$w/portals" "$w/menus"
find core/src/main/java -name '*.java' >"$w/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$w/classes" @"$w/sources" harnesses/StudioRomTerrainHarness.java harnesses/StudioRomDialogueHarness.java harnesses/StudioRomPortalsHarness.java harnesses/StudioRomMenuNativeFixture.java harnesses/AssemblyWindowPatchHarness.java harnesses/AtlasTransformsNativeFixture.java
cp -R core/src/main/resources/. "$w/classes/"
cc -std=gnu11 -O2 -I"$MGBA_SRC/include" -I"$MGBA_BUILD/include" \
  harnesses/MgbaStudioRomTerrainHarness.c "$MGBA_LIB" -lm -lpthread -ldl -o "$w/mgba"
replay_portal_resize(){
  java -cp "$w/classes" studio.gba.core.StudioRomPortalsHarness "$w/portals"
  "$w/mgba" "$w/portals/origin.gba" "$w/portals/resized.gba" portal-resized
  local negative=0
  "$w/mgba" "$w/portals/origin.gba" "$w/portals/origin.gba" portal-resized || negative=$?
  test "$negative" -eq 61
}
if [[ "$suite" == --portal-resize ]]; then replay_portal_resize; exit 0; fi

replay_assembly() {
  # An imported ROM, not a Studio project: execute the changed instruction after replaying BPS.
  java -cp "$w/classes" AssemblyWindowPatchHarness "$w/assembly" --native
  "$w/mgba" "$w/assembly/asm-origin.gba" "$w/assembly/asm-patched.gba" imported-asm
  negative=0
  "$w/mgba" "$w/assembly/asm-origin.gba" "$w/assembly/asm-origin.gba" imported-asm || negative=$?
  test "$negative" -eq 59
  java -cp "$w/classes" AssemblyWindowPatchHarness "$w/assembly" --native-batch
  "$w/mgba" "$w/assembly/asm-batch-origin.gba" "$w/assembly/asm-batch-patched.gba" imported-asm-batch
  negative=0
  "$w/mgba" "$w/assembly/asm-batch-origin.gba" "$w/assembly/asm-batch-origin.gba" imported-asm-batch || negative=$?
  test "$negative" -eq 59
}

replay_shift(){
  mkdir "$w/shift"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/shift" shift
  for mode in shift-right shift-left shift-down shift-up; do
    "$w/mgba" "$w/shift/origin.gba" "$w/shift/$mode.gba" "$mode"
    local negative=0
    "$w/mgba" "$w/shift/origin.gba" "$w/shift/origin.gba" "$mode" || negative=$?
    test "$negative" -eq 68
  done
}
if [[ "$suite" == --shift ]]; then replay_shift; exit 0; fi

replay_repeat(){
  mkdir "$w/repeat"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/repeat" repeat
  for mode in repeat-row repeat-column repeat-bottom repeat-right; do
    "$w/mgba" "$w/repeat/origin.gba" "$w/repeat/$mode.gba" "$mode"
    local negative=0
    "$w/mgba" "$w/repeat/origin.gba" "$w/repeat/origin.gba" "$mode" || negative=$?
    test "$negative" -eq 67
  done
}
if [[ "$suite" == --repeat ]]; then replay_repeat; exit 0; fi

replay_terrain_transforms() {
  mkdir "$w/artifacts"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/artifacts" swap
  "$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/swap.gba" swap
  negative=0
  "$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" swap || negative=$?
  test "$negative" -eq 59
  rm -r "$w/artifacts"
  mkdir "$w/artifacts"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/artifacts" mirror
  "$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/mirror.gba" mirror
  negative=0
  "$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" mirror || negative=$?
  test "$negative" -eq 60
  rm -r "$w/artifacts"
  mkdir "$w/artifacts"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/artifacts" rotate
  "$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/rotate.gba" rotate
  negative=0
  "$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" rotate || negative=$?
  test "$negative" -eq 60
  rm -r "$w/artifacts"
}

replay_atlas_fill() {
  mkdir "$w/fill"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/fill" fill
  "$w/mgba" "$w/fill/origin.gba" "$w/fill/fill.gba" fill
  negative=0
  "$w/mgba" "$w/fill/origin.gba" "$w/fill/origin.gba" fill || negative=$?
  test "$negative" -eq 65
  "$w/mgba" "$w/fill/origin.gba" "$w/fill/atlas-index-swap.gba" atlas-index-swap
  negative=0
  "$w/mgba" "$w/fill/origin.gba" "$w/fill/origin.gba" atlas-index-swap || negative=$?
  test "$negative" -eq 74
  rm -r "$w/fill"
}

replay_outline(){
  mkdir "$w/outline"
  java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/outline" outline
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/outline.gba" outline
  local negative=0
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/origin.gba" outline || negative=$?
  test "$negative" -eq 66
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/interior.gba" interior
  negative=0
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/origin.gba" interior || negative=$?
  test "$negative" -eq 82
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/checker.gba" checker
  negative=0
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/origin.gba" checker || negative=$?
  test "$negative" -eq 83
  "$w/mgba" "$w/outline/origin.gba" "$w/outline/redo.gba" interior
}
if [[ "$suite" == --outline ]]; then replay_outline; exit 0; fi
if [[ "$suite" == --assembly ]]; then
  replay_assembly
  exit 0
elif [[ "$suite" == --terrain-transforms ]]; then
  replay_terrain_transforms
  exit 0
elif [[ "$suite" == --atlas-fill ]]; then
  replay_atlas_fill
  exit 0
fi
replay_atlas_transforms() {
  mkdir "$w/atlas-transforms"
  java -cp "$w/classes" studio.gba.core.AtlasTransformsNativeFixture "$w/atlas-transforms"
  local i reject
  for i in 0 1 2 3 4 5 6 7; do
    "$w/mgba" "$w/atlas-transforms/origin.gba" "$w/atlas-transforms/atlas-$i.gba" "atlas-transform-$i"
    reject=0
    "$w/mgba" "$w/atlas-transforms/origin.gba" "$w/atlas-transforms/origin.gba" "atlas-transform-$i" || reject=$?
    test "$reject" -eq 73
  done
  "$w/mgba" "$w/atlas-transforms/origin.gba" "$w/atlas-transforms/atlas-copy.gba" atlas-copy
  reject=0
  "$w/mgba" "$w/atlas-transforms/origin.gba" "$w/atlas-transforms/origin.gba" atlas-copy || reject=$?
  test "$reject" -eq 75
  for i in 0 1 2 3; do
    "$w/mgba" "$w/atlas-transforms/nudge-origin.gba" "$w/atlas-transforms/atlas-nudge-$i.gba" "atlas-nudge-$i"
    reject=0
    "$w/mgba" "$w/atlas-transforms/nudge-origin.gba" "$w/atlas-transforms/nudge-origin.gba" "atlas-nudge-$i" || reject=$?
    test "$reject" -eq 73
  done
  rm -r "$w/atlas-transforms"
}
if [[ "$suite" == --atlas-transforms ]]; then replay_atlas_transforms; exit 0; fi
replay_outline
replay_atlas_fill
replay_atlas_transforms
replay_assembly
rm -r "$w/assembly"
mkdir "$w/artifacts"
# Keep only the current fixture family: authored BPS cases contain full ROMs.
java -cp "$w/classes" studio.gba.core.StudioRomTerrainHarness "$w/artifacts"
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/replay.gba"
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/selective.gba" selective
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/background.gba" background
negative=0
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" background || negative=$?
test "$negative" -eq 14
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/atlas.gba" atlas
negative=0
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" atlas || negative=$?
test "$negative" -eq 18
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/art.gba" art
negative=0
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" art || negative=$?
test "$negative" -eq 20
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/turn.gba" turn
negative=0
"$w/mgba" "$w/artifacts/origin.gba" "$w/artifacts/origin.gba" turn || negative=$?
test "$negative" -eq 43
rm -r "$w/artifacts"
replay_terrain_transforms
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/dialogue"
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/replay.gba" dialogue
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/batch.gba" dialogue
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/mixed.gba" mixed
"$w/mgba" "$w/dialogue/origin.gba" "$w/dialogue/three-types.gba" mixed
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/dialogue" comparison-native
"$w/mgba" "$w/dialogue/comparison-origin.gba" "$w/dialogue/comparison-patched.gba" condition-operator
negative=0
"$w/mgba" "$w/dialogue/comparison-origin.gba" "$w/dialogue/comparison-origin.gba" condition-operator || negative=$?
test "$negative" -eq 46
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/dialogue" flag-native
"$w/mgba" "$w/dialogue/flag-origin.gba" "$w/dialogue/flag-patched.gba" flag
negative=0
"$w/mgba" "$w/dialogue/flag-origin.gba" "$w/dialogue/flag-origin.gba" flag || negative=$?
test "$negative" -eq 48
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/dialogue" target-native
"$w/mgba" "$w/dialogue/target-origin.gba" "$w/dialogue/target-patched.gba" move-target
negative=0
"$w/mgba" "$w/dialogue/target-origin.gba" "$w/dialogue/target-origin.gba" move-target || negative=$?
test "$negative" -eq 50
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/dialogue" classic-battle-native
"$w/mgba" "$w/dialogue/classic-battle-origin.gba" "$w/dialogue/classic-battle-patched.gba" classic-battle
negative=0
"$w/mgba" "$w/dialogue/classic-battle-origin.gba" "$w/dialogue/classic-battle-origin.gba" classic-battle || negative=$?
test "$negative" -eq 52
rm -r "$w/dialogue"
replay_portal_resize
"$w/mgba" "$w/portals/origin.gba" "$w/portals/replay.gba" portal
"$w/mgba" "$w/portals/origin.gba" "$w/portals/replay.gba" portal-east
"$w/mgba" "$w/portals/origin.gba" "$w/portals/three-types.gba" portal
"$w/mgba" "$w/portals/origin.gba" "$w/portals/three-types.gba" portal-east
"$w/mgba" "$w/portals/origin.gba" "$w/portals/moved.gba" portal-moved

# The fixture runs the chosen action both through SELECT and automatically after A.
for mode in whole-menu menu-resume; do
  profile=select
  if [[ "$mode" == menu-resume ]]; then profile=resume; fi
  java -cp "$w/classes" studio.gba.core.StudioRomMenuNativeFixture "$w/menus" "$profile"
  base="$w/menus/menu-origin.gba"
  "$w/mgba" "$base" "$w/menus/menu-patched.gba" "$mode"
  negative=0
  "$w/mgba" "$base" "$base" "$mode" || negative=$?
  test "$negative" -eq 25
done

# Reuse the same stock core for movement, jumps, operands, and event triggers.
mkdir "$w/action"
java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/action" script-give-group
for tuple in 'movement-native:move:movement:19' 'jump-native:jump:manual-jump:23' 'script-native:script:script-operand:33' 'script-comparison-native:branch:script-operand:33' \
  'script-conditional-target-native:branch:script-operand:33' \
  'script-toggle-native:flag:flag:48' 'script-flag-native:branch:script-operand:33' 'script-button-native:script-button:event-key:35' \
  'script-arithmetic-mode-native:branch:script-operand:33' \
  'script-move-target-native:move-target:script-move-target:22' 'script-setpos-target-native:absolute-target:script-setpos-target:22' 'script-spawn-template-native:absolute-target:script-spawn-template:22' 'script-comparator-native:branch:script-operand:33' \
  'script-destination-native:branch:script-operand:33' 'variable-mode-native:variable-mode:variable-mode:33' 'event-key-native:event-key:event-key:35' \
  'item-native:item:item-quantity:28' 'use-native:use:item-use:31' 'script-give-name-native:grant:script-grant-name:54' 'script-give-resize-native:grant-resize:script-grant-resize:57' 'script-give-form-native:grant-resize:script-grant-form:57'; do
  IFS=: read -r fixture stem mode mismatch <<<"$tuple"
  java -cp "$w/classes" studio.gba.core.StudioRomDialogueHarness "$w/action" "$fixture"
  base="$w/action/$stem-origin.gba"
  patched="$w/action/$stem-patched.gba"
  "$w/mgba" "$base" "$patched" "$mode"
  negative=0
  "$w/mgba" "$base" "$base" "$mode" || negative=$?
  test "$negative" -eq "$mismatch"
  runner="$w/mgba"
  fixture_dir="$w/action"
  case "$mode" in
    script-move-target|script-setpos-target|script-spawn-template)
      "$runner" "$base" "$fixture_dir/$stem-grouped.gba" "$mode-grouped"
      negative=0
      "$runner" "$base" "$patched" "$mode-grouped" || negative=$?
      test "$negative" -eq 22
      rm -- "$fixture_dir/$stem-grouped.gba"
      ;;
  esac
  rm -- "$base" "$patched"
done

replay_repeat
replay_shift
