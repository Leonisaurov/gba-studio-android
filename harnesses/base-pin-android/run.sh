#!/usr/bin/env bash
set -euo pipefail
umask 077
dir=$(cd "$(dirname "$0")/../.."; pwd)
cd "$dir"
: "${STUDIO_BASE_PIN_DISPOSABLE_AVD:?Set to 1 only on a fresh English AOSP 35 emulator}"
: "${ANDROID_SERIAL:?Set an explicit Android emulator serial}"
[[ "$STUDIO_BASE_PIN_DISPOSABLE_AVD" == 1 && "$ANDROID_SERIAL" =~ ^emulator-[0-9]+$ ]]
adb=(adb -s "$ANDROID_SERIAL")
prop() { "${adb[@]}" shell getprop "$1" | tr -d '\r'; }
[[ "$(prop ro.kernel.qemu)" == 1 && "$(prop ro.build.version.sdk)" == 35 ]]
if "${adb[@]}" shell pm list packages studio.gba.app | tr -d '\r' | grep -Eq '^package:studio\.gba\.app(\.test)?$'; then
  echo 'Refusing to replace an installed Studio. Use a fresh disposable AVD.' >&2
  exit 1
fi
"${adb[@]}" shell svc wifi disable
"${adb[@]}" shell svc data disable
"${adb[@]}" shell input keyevent 224
"${adb[@]}" shell wm dismiss-keyguard
./tools/build-gba-engine.sh
./gradlew --init-script harnesses/base-pin-android/lab.init.gradle assembleDebug assembleDebugAndroidTest
result=$(mktemp)
app=0
test=0
cleanup() {
    if [[ "$test" == 1 ]]; then "${adb[@]}" uninstall studio.gba.app.test >/dev/null || true; fi
    if [[ "$app" == 1 ]]; then "${adb[@]}" uninstall studio.gba.app >/dev/null || true; fi
    rm -f -- "$result"
}
trap cleanup EXIT
"${adb[@]}" install --no-streaming app/build/outputs/apk/debug/app-debug.apk
app=1
"${adb[@]}" install --no-streaming -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
test=1
timeout 150 "${adb[@]}" shell am instrument -w -r studio.gba.app.test/studio.gba.qa.StudioBasePinRunner |
  tr -d '\r' | tee "$result"
[[ "$(grep -Fxc 'INSTRUMENTATION_RESULT: studio_base_pin=STUDIO_BASE_PIN_DOCUMENTSUI_OK' "$result")" == 1 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$result")" == 1 ]]
[[ "$(grep -c '^INSTRUMENTATION_CODE:' "$result")" == 1 ]]
