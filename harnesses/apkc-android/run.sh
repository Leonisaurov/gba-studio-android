#!/usr/bin/env bash
set -euo pipefail
umask 077
root=$(cd "$(dirname "$0")/../..";pwd)
cd "$root"
sdk=${ANDROID_HOME:?}
bt="$sdk/build-tools/35.0.0"
export PATH="${JAVA_HOME:?}/bin:$bt:$sdk/platform-tools:$PATH"
tmp=$(mktemp -d "${RUNNER_TEMP:?}/studio-apkc-qa.XXXXXXXX")
qa_work=
emulator_pid=
cleanup() {
    status=$?
    trap - EXIT
    if [[ -n "$emulator_pid" ]]; then
        timeout 6 adb -s emulator-5558 emu kill >/dev/null 2>&1 || true
        for i in {1..20}; do kill -0 "$emulator_pid" 2>/dev/null || break; sleep .25; done
        kill -TERM "$emulator_pid" 2>/dev/null || true
        for i in {1..12}; do kill -0 "$emulator_pid" 2>/dev/null || break; sleep .25; done
        kill -KILL "$emulator_pid" 2>/dev/null || true
        wait "$emulator_pid" 2>/dev/null || true
    fi
    if [[ "$qa_work" == "$root/build/studio-romqa."* ]]; then rm -rf -- "$qa_work"; fi
    rm -rf -- "$tmp"
    exit "$status"
}
trap cleanup EXIT
trap 'exit 143' TERM
trap 'exit 130' INT
mkdir "$tmp/tool" "$tmp/test"
cd "$tmp/tool"
curl -fsSL --retry 3 --max-time 150 https://go.dev/dl/go1.26.11.linux-amd64.tar.gz -o go.tar.gz
printf '%s\n' '9849f4e04ee35303714e34fbc3ac8ab44ea3e448a95aa182f91e3b9b79c710ec  go.tar.gz' | sha256sum -c -
tar -xzf go.tar.gz
curl -fsSL --retry 3 --max-time 60 \
    https://codeload.github.com/Leonisaurov/apkc/tar.gz/e7bfd01bdd76f829fe6a714dabb0749298efb629 -o apkc.tar.gz
printf '%s\n' '4171e36d6277399c862d4c0beb028af7ca9e90cc15e99270398de36fb8f5ed64  apkc.tar.gz' | sha256sum -c -
mkdir apkc-src
tar -xf apkc.tar.gz -C apkc-src --strip-components=1
(cd apkc-src && GOTOOLCHAIN=local ../go/bin/go build -mod=readonly -trimpath -buildvcs=false -o ../apkc .)
export APKC_BIN="$tmp/tool/apkc" ANDROID_BUILD_TOOLS_VERSION=35.0.0 APKC_JOBS=2
export STUDIO_REFERENCE_APK="$tmp/reference.apk"
curl -fsSL --retry 3 --max-time 75 \
    https://github.com/Leonisaurov/gba-studio-android/releases/download/v0.47.0/GBA-Studio-v0.47.0.apk -o "$STUDIO_REFERENCE_APK"
printf '%s  %s\n' 10d12d308c32a195fa7c52f554c7e3a691cea44c2cc02fd8ecac663a4b353e5e "$STUDIO_REFERENCE_APK" | sha256sum -c -
"$bt/apksigner" verify "$STUDIO_REFERENCE_APK"
cd "$root"
bash tools/build-gba-engine.sh
# Shadow-only x86_64 candidate: keep the public release and product source intact.
native_src="$root/app/src/main/cpp"
test "$(git -C "$native_src/mgba" rev-parse HEAD)" = 26b7884bc25a5933960f3cdcd98bac1ae14d42e2
cp -a "$native_src" "$tmp/native"
python3 - "$tmp/native/gba_emulator.c" <<'PY_NATIVE'
from pathlib import Path
import sys
p = Path(sys.argv[1])
s = p.read_text()
install = "    gba->core->setAVStream(gba->core, &gba->av);\n"
reset = "    gba->core->reset(gba->core);\n    return (jlong)"
assert s.count(install) == s.count(reset) == 1 and s.index(install) < s.index(reset)
p.write_text(s.replace(install, "").replace(reset, reset.replace("    return", install + "    return")))
PY_NATIVE
cmake="$sdk/cmake/3.22.1/bin/cmake"
"$cmake" -S "$tmp/native" -B "$tmp/native-build" \
    -DCMAKE_TOOLCHAIN_FILE="$sdk/ndk/27.2.12479018/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=x86_64 -DANDROID_PLATFORM=26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
"$cmake" --build "$tmp/native-build" --target gbaemulator --parallel 2
export STUDIO_QA_X86_NATIVE="$tmp/native-build/libgbaemulator.so"
test -s "$STUDIO_QA_X86_NATIVE"
set +x
export STUDIO_QA_KEYSTORE="$tmp/disposable.p12" STUDIO_QA_KEY_ALIAS=studioqa
export STUDIO_QA_KEY_PASS="$(openssl rand -hex 32)"
echo "::add-mask::$STUDIO_QA_KEY_PASS"
keytool -genkeypair -keyalg RSA -keysize 2048 -alias studioqa -dname CN=StudioApkcFixture \
    -validity 1 -storetype PKCS12 -keystore "$STUDIO_QA_KEYSTORE" -storepass:env STUDIO_QA_KEY_PASS
bash tools/build-rom-editor-apkc-qa.sh | tee "$tmp/apkc.log"
apk=$(sed -n 's/^Verified QA APK: //p' "$tmp/apkc.log")
[[ "$apk" == "$root"/build/studio-romqa.*/build/app.apk && -f "$apk" ]]
qa_work=${apk%/build/app.apk}
bash harnesses/apkc-android/build-apkc-instrumentation.sh "$tmp/test"
rm -f -- "$STUDIO_QA_KEYSTORE"
unset STUDIO_QA_KEYSTORE STUDIO_QA_KEY_PASS
"$bt/aapt2" dump badging "$apk" > "$tmp/manifest.txt"
grep -F "package: name='studio.gba.app.romqa'" "$tmp/manifest.txt"
if grep -F "uses-permission: name='android.permission.INTERNET'" "$tmp/manifest.txt"; then exit 1; fi
cert() {
    "$bt/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
}
signer=$(cert "$apk")
[[ "$signer" =~ ^[a-f0-9]{64}$ && "$signer" == "$(cert "$tmp/test/test.apk")" ]]
[[ "$signer" != 37ec0da8c9879d671d857378ed753f88bbc262a4c525120a6cfd9c871294dbca ]]
export ANDROID_USER_HOME="$tmp/android" ANDROID_AVD_HOME="$tmp/android/avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | "$sdk/cmdline-tools/latest/bin/avdmanager" create avd --name studio-apkc-lab \
    --package 'system-images;android-35;default;x86_64' --device pixel_2
"$sdk/emulator/emulator" -avd studio-apkc-lab -port 5558 -accel on -gpu swiftshader_indirect \
    -no-window -noaudio -no-snapshot -no-boot-anim -no-metrics -cores 2 -memory 2048 > "$tmp/emulator.log" 2>&1 &
emulator_pid=$!
for i in {1..90}; do
    if [[ "$(timeout 3 adb -s emulator-5558 shell getprop sys.boot_completed | tr -d '\r' || true)" == 1 ]]; then break; fi
    kill -0 "$emulator_pid" 2>/dev/null || { tail -30 "$tmp/emulator.log"; exit 1; }
    sleep 2
done
[[ "$(timeout 8 adb -s emulator-5558 shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
[[ "$(adb -s emulator-5558 shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
[[ "$(adb -s emulator-5558 shell getprop ro.build.version.sdk | tr -d '\r')" == 35 ]]
adb -s emulator-5558 shell svc wifi disable
adb -s emulator-5558 shell svc data disable
adb -s emulator-5558 shell input keyevent 224
adb -s emulator-5558 shell wm dismiss-keyguard
! adb -s emulator-5558 shell pm list packages studio.gba.app | grep -q '^package:'
timeout 90 adb -s emulator-5558 install --no-streaming "$apk"
timeout 90 adb -s emulator-5558 install --no-streaming -t "$tmp/test/test.apk"
adb -s emulator-5558 logcat -b crash -c
if ! timeout 150 adb -s emulator-5558 shell am instrument -w -r \
    studio.gba.app.romqa.test/studio.gba.qa.StudioApkcRunner | tr -d '\r' | tee "$tmp/instrumentation.log" ||
    [[ "$(grep -Fxc 'INSTRUMENTATION_RESULT: studio_apkc=STUDIO_APKC_V051_C_AND_BLOCKS_OK' "$tmp/instrumentation.log")" != 1 ]] ||
    [[ "$(grep -Fxc 'INSTRUMENTATION_CODE: -1' "$tmp/instrumentation.log")" != 1 ]] ||
    [[ "$(grep -c '^INSTRUMENTATION_CODE:' "$tmp/instrumentation.log")" != 1 ]]; then
    timeout 8 adb -s emulator-5558 logcat -d -t 180 -s StudioApkcQA:I AndroidRuntime:E || true
    timeout 8 adb -s emulator-5558 logcat -b crash -d -t 100 || true
    exit 1
fi
