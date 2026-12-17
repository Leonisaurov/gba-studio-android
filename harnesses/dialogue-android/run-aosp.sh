#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?}"
: "${RUNNER_TEMP:?}"
[[ "${GITHUB_ACTIONS:-}" = true ]]
case "${1:---portal}" in
    dialogue) marker=STUDIO_DIALOGUE_DASHBOARD_BATCH_UNDO_REAL_PICKER_CANCEL_OK; mode=dialogue ;;
    --portal) marker=STUDIO_PORTAL_UI_ATOMIC_UNDO_REAL_SAF_OK; mode=portal ;;
    --diagonal) marker=STUDIO_TERRAIN_DIAGONAL_TOUCH_REAL_SAF_OK; mode=diagonal ;;
    *) echo "Usage: $0 [--portal|--diagonal]" >&2; exit 2 ;;
esac
[[ $# -le 1 ]]
case "${GITHUB_REF:-}:$mode" in
    refs/heads/studio-aosp-diagonal-qa:diagonal)
        [[ "${RUNNER_ENVIRONMENT:-}" = github-hosted && "${STUDIO_AOSP_REQUIRE_KVM:-}" = 1 ]] ;;
    refs/heads/studio-dialogue-ui-aosp:portal|refs/heads/studio-dialogue-ui-aosp:dialogue|refs/heads/studio-v0.55.0-candidate:portal|refs/heads/studio-v0.55.0-candidate:dialogue) ;;
    *) echo 'Wrong branch or mode for Studio AOSP QA.' >&2; exit 1 ;;
esac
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
    echo '--- Bounded guest lifecycle counts (no raw event payloads) ---'
    timeout 12 "${adb[@]}" logcat -b events -d -t 500 -v brief 2>/dev/null |
        python3 harnesses/dialogue-android/summarize-aosp-events.py || :
}
trap diagnose ERR
# Same unprivileged selection as the green Maker API35 probe. Never change device access.
accel=off
attach_budget=180
boot_budget=650
if [[ ! -e /dev/kvm ]]; then
    echo 'KVM device: absent'
elif [[ ! -c /dev/kvm ]]; then
    echo 'KVM device: not a character device'
elif [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    printf 'KVM device: character device but insufficient access (read=%s write=%s)\n' \
        "$(if [[ -r /dev/kvm ]]; then echo yes; else echo no; fi)" \
        "$(if [[ -w /dev/kvm ]]; then echo yes; else echo no; fi)"
elif timeout 15 "$emulator" -accel-check >"$work/accel.log" 2>&1 &&
     grep -Eiq '^KVM([[:space:]]+\([^)]*\))?[[:space:]]+is[[:space:]]+(installed and[[:space:]]+)?usable[.]?$' "$work/accel.log"; then
    echo 'KVM device: readable/writable; emulator confirms usability'
    accel=on
    attach_budget=120
    boot_budget=300
else
    echo 'KVM device: readable/writable; emulator did not confirm usability'
    tail -10 "$work/accel.log" || :
fi
if [[ "$accel" = off ]]; then
    if [[ "${STUDIO_AOSP_REQUIRE_KVM:-0}" = 1 ]]; then
        echo 'Accelerated AOSP QA requires usable KVM; refusing to boot under TCG.' >&2
        exit 1
    fi
    export ANDROID_I_WANT_MY_TCG=yes
fi
source harnesses/dialogue-android/select-aosp-gpu.sh
timeout 8 "$emulator" -version >"$work/version.log" 2>&1 || :
grep -m1 -Ei 'Android emulator version [0-9]' "$work/version.log" || :
if ! gpu=$(studio_aosp_gpu "$accel" "$emulator"); then
    echo 'Unaccelerated emulator does not advertise the software renderer; no repeated legacy GPU run.' >&2
    exit 23
fi
printf 'Isolated AVD acceleration: %s (requested GPU: %s, attach %ss, boot %ss)\n' \
    "$accel" "$gpu" "$attach_budget" "$boot_budget"
test -s "$app"
test -s "$test_apk"
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --name dialogue-qa \
    --package 'system-images;android-35;default;x86_64' --device pixel_2
timeout 20 "${adb[@]}" start-server
if "${adb[@]}" devices | grep -Fq "$serial"; then
    echo 'Refusing to reuse a live emulator.' >&2
    exit 1
fi
"$emulator" -avd dialogue-qa -port 5558 -accel "$accel" -gpu "$gpu" \
    -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -cores 2 -memory 2048 \
    >"$work/boot.log" 2>&1 &
pid=$!
timeout "$attach_budget" "${adb[@]}" wait-for-device
# The requested mode may be an alias; only report what the emulator actually logs.
grep -m5 -Ei 'Graphics backend|Selected renderer|GPU emulation mode|Graphics Adapter' "$work/boot.log" || :
prop(){ timeout 10 "${adb[@]}" shell getprop "$1" | tr -d '\r'; }
ready=false
stable=0
deadline=$((SECONDS+boot_budget))
while (( SECONDS < deadline )); do
    if [[ "$(prop sys.boot_completed || :)" = 1 ]] &&
       timeout 12 "${adb[@]}" shell cmd package resolve-activity --brief \
            -a android.intent.action.MAIN -c android.intent.category.HOME |
            grep -q '/' &&
       [[ "$(timeout 12 "${adb[@]}" shell am get-current-user | tr -d '\r' || :)" =~ ^[0-9]+$ ]]; then
        stable=$((stable+1))
        if (( stable >= 2 )); then ready=true; break; fi
    else
        stable=0
    fi
    kill -0 "$pid" 2>/dev/null || break
    sleep 3
done
[[ "$ready" = true && "$(prop ro.kernel.qemu)" = 1 && "$(prop ro.build.version.sdk)" = 35 ]]
timeout 15 "${adb[@]}" shell input keyevent KEYCODE_WAKEUP
timeout 15 "${adb[@]}" shell wm dismiss-keyguard
# The AOSP guest can finish boot without a phone binder. Isolate via
# ConnectivityService instead of requiring telephony on this fixture.
timeout 15 "${adb[@]}" shell cmd connectivity airplane-mode enable
timeout 15 "${adb[@]}" shell svc wifi disable
offline=false
for ((i=0;i<15;i++)); do
    if airplane="$(timeout 8 "${adb[@]}" shell cmd connectivity airplane-mode | tr -d '\r')" &&
       wifi="$(timeout 8 "${adb[@]}" shell cmd wifi status | tr -d '\r')" &&
       [[ "$airplane" = enabled && "${wifi%%$'\n'*}" = 'Wifi is disabled' ]]; then
        offline=true
        break
    fi
    sleep 2
done
if [[ "$offline" != true ]]; then
    echo 'Cannot verify guest airplane mode and disabled Wi-Fi; not installing fixtures.' >&2
    exit 21
fi
echo 'STUDIO_DIALOGUE_GUEST_RADIOS_OFF'
for package in studio.gba.app "$target" "$target.test"; do
    if "${adb[@]}" shell pm path "$package" | grep -q '^package:'; then
        echo "Refusing to reuse installed Studio package: $package" >&2
        exit 1
    fi
done
timeout 100 "${adb[@]}" install --no-streaming "$app"
timeout 100 "${adb[@]}" install --no-streaming -t "$test_apk"
if [[ "$mode" = portal || "$mode" = diagonal ]]; then
    mkdir "$work/fixture" "$work/classes"
    find core/src/main/java -name '*.java' > "$work/sources"
    harness=StudioRomPortalsHarness
    [[ "$mode" != diagonal ]] || harness=StudioTerrainDiagonalSafHarness
    javac -encoding UTF-8 -d "$work/classes" @"$work/sources" "harnesses/$harness.java"
    cp -R core/src/main/resources/. "$work/classes/"
    java -cp "$work/classes" "studio.gba.core.$harness" "$work/fixture"
    # Write only the private test APK's owned synthetic file. Actual Studio
    # import and export still use URI grants from the genuine DocumentsUI.
    timeout 25 "${adb[@]}" shell -T "run-as '$target.test' sh -c 'umask 077; mkdir -p files; cat > files/studio-portal-fixture.gba'" < "$work/fixture/origin.gba"
    timeout 25 "${adb[@]}" exec-out run-as "$target.test" cat files/studio-portal-fixture.gba > "$work/staged.gba"
    cmp "$work/fixture/origin.gba" "$work/staged.gba"
    if [[ "$mode" = portal ]]; then echo STUDIO_PORTAL_DEVICE_FIXTURE_STAGED_BYTES_OK;
    else echo STUDIO_TERRAIN_DIAGONAL_DEVICE_FIXTURE_STAGED_BYTES_OK; fi
fi
timeout 300 "${adb[@]}" shell am instrument -w -r -e studio_case "$mode" "$target.test/studio.gba.qa.DialogueLabRunner" |
    tr -d '\r' | tee "$work/result"
[[ "$(grep -Fxc "INSTRUMENTATION_RESULT: studio_dialogue=$marker" "$work/result")" = 1 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$work/result")" = 1 ]]
[[ "$(grep -c '^INSTRUMENTATION_CODE:' "$work/result")" = 1 ]]
if [[ "$mode" = portal ]]; then
    timeout 25 "${adb[@]}" exec-out run-as "$target.test" cat files/studio-portal-fixture.gba > "$work/after.gba"
    timeout 25 "${adb[@]}" exec-out run-as "$target.test" cat files/portales-studio.bps > "$work/exported.bps"
    cmp "$work/fixture/origin.gba" "$work/after.gba"
    cmp "$work/fixture/moved.bps" "$work/exported.bps"
    echo STUDIO_PORTAL_DEVICE_BPS_BYTES_AND_BASE_UNCHANGED_OK
fi
if [[ "$mode" = diagonal ]]; then
    timeout 25 "${adb[@]}" exec-out run-as "$target.test" cat files/studio-portal-fixture.gba > "$work/after.gba"
    timeout 25 "${adb[@]}" exec-out run-as "$target.test" cat files/terreno-studio.bps > "$work/exported.bps"
    cmp "$work/fixture/origin.gba" "$work/after.gba"
    java -cp "$work/classes" studio.gba.core.StudioTerrainDiagonalSafHarness "$work/fixture" "$work/exported.bps"
    echo STUDIO_TERRAIN_DIAGONAL_DEVICE_BPS_BYTES_AND_BASE_UNCHANGED_OK
fi
