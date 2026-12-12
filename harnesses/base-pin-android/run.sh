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
# Retry only a Maven Central throttle; compilation and test failures stay visible.
build_log=$(mktemp)
trap 'rm -f -- "$build_log"' EXIT
for attempt in 1 2 3; do
    if ./gradlew --init-script harnesses/base-pin-android/lab.init.gradle assembleDebug assembleDebugAndroidTest 2>&1 | tee "$build_log"; then
        break
    fi
    if [[ "$attempt" == 3 ]] || ! grep -F 'https://repo.maven.apache.org/maven2/' "$build_log" |
        grep -F 'Received status code 429 from server' >/dev/null; then
        exit 1
    fi
    echo "Maven Central rate limited the build; retrying in $((attempt * 20))s." >&2
    sleep "$((attempt * 20))"
done
rm -f -- "$build_log"
trap - EXIT
result=$(mktemp)
app=0
test=0
instrument=
cleanup() {
    if [[ -n "$instrument" ]]; then
        kill "$instrument" 2>/dev/null || true
        wait "$instrument" 2>/dev/null || true
    fi
    if [[ "$test" == 1 ]]; then "${adb[@]}" uninstall studio.gba.app.test >/dev/null || true; fi
    if [[ "$app" == 1 ]]; then "${adb[@]}" uninstall studio.gba.app >/dev/null || true; fi
    rm -f -- "$result"
}
trap cleanup EXIT
"${adb[@]}" install --no-streaming app/build/outputs/apk/debug/app-debug.apk
app=1
"${adb[@]}" install --no-streaming -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
test=1
nonce=$(od -An -tx1 -N16 /dev/urandom | tr -d ' \n')
[[ "$nonce" =~ ^[0-9a-f]{32}$ ]]
timeout 150 "${adb[@]}" shell am instrument -w -r -e studio_back_nonce "$nonce" studio.gba.app.test/studio.gba.qa.StudioBasePinRunner >"$result" &
instrument=$!
next=1
while kill -0 "$instrument" 2>/dev/null && ((next<=2)); do
    request=$("${adb[@]}" logcat -d -s -v raw 'StudioBasePinLab:I' '*:S' | tr -d '\r')
    if grep -Fqx "BACK_READY $nonce $next" <<<"$request"; then
        # This fresh nonce is emitted only after the test has inspected
        # the actual focused Create window and observed Studio awaiting it.
        # Run only on an isolated AVD verified at script entry.
        "${adb[@]}" shell input keyevent 4
        echo "Sent BACK $next after the active DocumentsUI Create receipt."
        next=$((next+1))
    fi
    sleep .4
done
wait "$instrument"
instrument=
sed -i 's/\r$//' "$result"
cat "$result"
[[ "$next" -ge 2 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_RESULT: studio_base_pin=STUDIO_BASE_PIN_DOCUMENTSUI_OK' "$result")" == 1 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$result")" == 1 ]]
[[ "$(grep -c '^INSTRUMENTATION_CODE:' "$result")" == 1 ]]
