#!/usr/bin/env bash
set -euo pipefail
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
out=$(mktemp)
trap 'rm -f "$out"' EXIT
adb shell am instrument -w studio.gba.app.test/app.gbafangame.editor.CollisionInteractionRunner | tee "$out"
grep -Fx 'STUDIO_COLLISION_INTERACTION_AND_SAF_OK' "$out"
