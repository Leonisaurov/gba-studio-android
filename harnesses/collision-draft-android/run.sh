#!/usr/bin/env bash
set -euo pipefail
umask 077
root=$(cd "$(dirname "$0")/../.."; pwd)
lab="$root/harnesses/collision-draft-android"
: "${STUDIO_COLLISION_DISPOSABLE_AVD:?Set to 1 only for a fresh English AOSP 35 emulator}"
: "${ANDROID_SERIAL:?Set an explicit emulator serial}"
[[ "$STUDIO_COLLISION_DISPOSABLE_AVD" == 1 && "$ANDROID_SERIAL" =~ ^emulator-[0-9]+$ ]]
adb=(adb -s "$ANDROID_SERIAL")
prop() { "${adb[@]}" shell getprop "$1" | tr -d '\r'; }
[[ "$(prop ro.kernel.qemu)" == 1 && "$(prop ro.build.version.sdk)" == 35 ]]
for package in studio.gba.app studio.gba.app.collisionqa studio.gba.app.collisionqa.test; do
    if "${adb[@]}" shell pm path "$package" | grep -q '^package:'; then
        echo "Refusing emulator with an installed Studio package: $package" >&2
        exit 1
    fi
done
temp=$(mktemp -d)
stage="$temp/project"
trap 'rm -rf -- "$temp"' EXIT
python3 "$lab/stage.py" "$root" "$stage"
cd "$stage"
./tools/build-gba-engine.sh
for attempt in 1 2 3; do
    if ./gradlew --init-script "$lab/lab.init.gradle" assembleDebug assembleDebugAndroidTest 2>&1 | tee "$temp/build.log"; then break; fi
    if [[ "$attempt" == 3 ]] || ! grep -F 'https://repo.maven.apache.org/maven2/' "$temp/build.log" |
        grep -F 'Received status code 429 from server' >/dev/null; then
        exit 1
    fi
    sleep "$((attempt * 20))"
done
"${adb[@]}" shell svc wifi disable
"${adb[@]}" shell svc data disable
"${adb[@]}" shell input keyevent 224
"${adb[@]}" shell wm dismiss-keyguard
"${adb[@]}" install --no-streaming app/build/outputs/apk/debug/app-debug.apk
"${adb[@]}" install --no-streaming -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
timeout 180 "${adb[@]}" shell am instrument -w -r studio.gba.app.collisionqa.test/studio.gba.qa.CollisionDraftRunner |
    tr -d '\r' | tee "$temp/result"
[[ "$(grep -Fxc 'INSTRUMENTATION_RESULT: studio_collision_draft=STUDIO_MULTI_COLLISION_DOCUMENTSUI_OK' "$temp/result")" == 1 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$temp/result")" == 1 ]]
[[ "$(grep -c '^INSTRUMENTATION_CODE:' "$temp/result")" == 1 ]]
