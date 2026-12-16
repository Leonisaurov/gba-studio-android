#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?}"
: "${RUNNER_TEMP:?}"
[[ "${GITHUB_ACTIONS:-}" = true && "${GITHUB_REF:-}" = refs/heads/studio-dialogue-ui-aosp ]]
case "${1:---portal}" in
    dialogue) marker=STUDIO_DIALOGUE_DASHBOARD_BATCH_UNDO_REAL_PICKER_CANCEL_OK; mode=dialogue ;;
    --portal) marker=STUDIO_PORTAL_UI_ATOMIC_UNDO_REAL_SAF_OK; mode=portal ;;
    *) echo "Usage: $0 [--portal]" >&2; exit 2 ;;
esac
[[ $# -le 1 ]]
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
if [[ "$accel" = off ]]; then export ANDROID_I_WANT_MY_TCG=yes; fi
printf 'Isolated AVD acceleration: %s (SwiftShader GPU, attach %ss, boot %ss)\n' \
    "$accel" "$attach_budget" "$boot_budget"
test -s "$app"
test -s "$test_apk"
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --name dialogue-qa \
    --package 'system-images;android-35;default;x86_64' --device pixel_2
timeout 20 "${adb[@]}" start-server
if "${adb[@]}" devices | grep -Fq "$serial"; then
    echo 'Refusing to reuse a live emulator.' >&2
    exit 1
fi
"$emulator" -avd dialogue-qa -port 5558 -accel "$accel" -gpu swiftshader_indirect \
    -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -cores 2 -memory 2048 \
    >"$work/boot.log" 2>&1 &
pid=$!
timeout "$attach_budget" "${adb[@]}" wait-for-device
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
if [[ "$mode" = portal ]]; then
    mkdir "$work/fixture" "$work/classes"
    find core/src/main/java -name '*.java' > "$work/sources"
    javac -encoding UTF-8 -d "$work/classes" @"$work/sources" harnesses/StudioRomPortalsHarness.java
    cp -R core/src/main/resources/. "$work/classes/"
    java -cp "$work/classes" studio.gba.core.StudioRomPortalsHarness "$work/fixture"
    downloads=/storage/emulated/0/Download
    storage_deadline=$((SECONDS+75))
    storage_ready=false
    while (( SECONDS < storage_deadline )); do
        if [[ "$(timeout 8 "${adb[@]}" shell cmd user is-user-unlocked 0 | tr -d '\r' || :)" = true ]] &&
           timeout 8 "${adb[@]}" shell "test -d '$downloads' && test -w '$downloads'"; then
            storage_ready=true
            break
        fi
        sleep 3
    done
    if [[ "$storage_ready" != true ]]; then
        echo 'Unlocked guest Downloads is not writable for fixture staging.' >&2
        timeout 8 "${adb[@]}" shell 'am get-current-user; cmd user is-user-unlocked 0; ls -ld /sdcard /storage/emulated/0 /storage/emulated/0/Download' >&2 || :
        exit 22
    fi
    timeout 25 "${adb[@]}" push "$work/fixture/origin.gba" "$downloads/studio-portal-fixture.gba"
    timeout 25 "${adb[@]}" pull "$downloads/studio-portal-fixture.gba" "$work/staged.gba"
    cmp "$work/fixture/origin.gba" "$work/staged.gba"
    echo STUDIO_PORTAL_DEVICE_FIXTURE_STAGED_BYTES_OK
fi
timeout 300 "${adb[@]}" shell am instrument -w -r -e studio_case "$mode" "$target.test/studio.gba.qa.DialogueLabRunner" |
    tr -d '\r' | tee "$work/result"
[[ "$(grep -Fxc "INSTRUMENTATION_RESULT: studio_dialogue=$marker" "$work/result")" = 1 ]]
[[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$work/result")" = 1 ]]
[[ "$(grep -c '^INSTRUMENTATION_CODE:' "$work/result")" = 1 ]]
if [[ "$mode" = portal ]]; then
    timeout 25 "${adb[@]}" pull "$downloads/studio-portal-fixture.gba" "$work/after.gba"
    timeout 25 "${adb[@]}" pull "$downloads/portales-studio.bps" "$work/exported.bps"
    cmp "$work/fixture/origin.gba" "$work/after.gba"
    cmp "$work/fixture/moved.bps" "$work/exported.bps"
    echo STUDIO_PORTAL_DEVICE_BPS_BYTES_AND_BASE_UNCHANGED_OK
fi
