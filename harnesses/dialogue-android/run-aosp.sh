#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?}"
: "${RUNNER_TEMP:?}"
[[ "${GITHUB_ACTIONS:-}" = true && "${GITHUB_REF:-}" = refs/heads/studio-dialogue-ui-aosp ]]
if [[ ! -c /dev/kvm || ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    echo 'KVM unavailable; this probe will not fall back to the unrelated slow guest configuration.' >&2
    exit 1
fi
sdkmanager emulator 'system-images;android-35;default;x86_64'
work=$(mktemp -d "$RUNNER_TEMP/studio-dialogue-aosp.XXXXXXXX")
export ANDROID_AVD_HOME="$work/avd" ANDROID_USER_HOME="$work/user"
mkdir -p "$ANDROID_AVD_HOME" "$ANDROID_USER_HOME"
serial=emulator-5558
adb=("$ANDROID_HOME/platform-tools/adb" -s "$serial")
emulator="$ANDROID_HOME/emulator/emulator"
app=app/build/outputs/apk/debug/app-debug.apk
test_apk=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
target=studio.gba.app.dialogueqa
pid=
cleanup(){
    if [[ -n "$pid" ]]; then
        timeout 5 "${adb[@]}" emu kill >/dev/null 2>&1 || kill -TERM "$pid" 2>/dev/null || true
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT
diagnose(){
    echo '--- Emulator boot tail ---'
    [[ ! -f "$work/boot.log" ]] || tail -30 "$work/boot.log" || :
    timeout 12 "${adb[@]}" shell dumpsys window |
        grep -E 'mCurrentFocus|mFocusedApp|mShowingLockscreen' | tail -15 || :
}
trap diagnose ERR
test -s "$app"
test -s "$test_apk"
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --name dialogue-qa \
    --package 'system-images;android-35;default;x86_64' --device pixel_2
timeout 20 "${adb[@]}" start-server
if "${adb[@]}" devices | grep -Fq "$serial"; then
    echo 'Refusing to reuse a live emulator.' >&2
    exit 1
fi
"$emulator" -avd dialogue-qa -port 5558 -accel on -gpu swiftshader_indirect \
    -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -cores 2 -memory 2048 \
    >"$work/boot.log" 2>&1 &
pid=$!
timeout 120 "${adb[@]}" wait-for-device
prop(){ timeout 10 "${adb[@]}" shell getprop "$1" | tr -d '\r'; }
ready=false
deadline=$((SECONDS+300))
while (( SECONDS < deadline )); do
    if [[ "$(prop sys.boot_completed || :)" = 1 ]] &&
       timeout 12 "${adb[@]}" shell cmd package resolve-activity --brief \
            -a android.intent.action.MAIN -c android.intent.category.HOME |
            grep -q '/'; then
        ready=true
        break
    fi
    sleep 3
done
[[ "$ready" = true && "$(prop ro.kernel.qemu)" = 1 && "$(prop ro.build.version.sdk)" = 35 ]]
timeout 15 "${adb[@]}" shell input keyevent KEYCODE_WAKEUP
timeout 15 "${adb[@]}" shell wm dismiss-keyguard
timeout 15 "${adb[@]}" shell svc wifi disable
timeout 15 "${adb[@]}" shell svc data disable
for package in studio.gba.app "$target" "$target.test"; do
    if "${adb[@]}" shell pm path "$package" | grep -q '^package:'; then
        echo "Refusing to reuse installed Studio package: $package" >&2
        exit 1
    fi
done
timeout 100 "${adb[@]}" install --no-streaming "$app"
timeout 100 "${adb[@]}" install --no-streaming -t "$test_apk"
timeout 300 "${adb[@]}" shell am instrument -w -r "$target.test/studio.gba.qa.DialogueLabRunner" |
    tr -d '\r' | tee "$work/result"
[[ "$(grep -Fxc 'INSTRUMENTATION_RESULT: studio_dialogue=STUDIO_DIALOGUE_DASHBOARD_BATCH_UNDO_REAL_PICKER_CANCEL_OK' "$work/result")" = 1 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$work/result")" = 1 ]]
[[ "$(grep -c '^INSTRUMENTATION_CODE:' "$work/result")" = 1 ]]
