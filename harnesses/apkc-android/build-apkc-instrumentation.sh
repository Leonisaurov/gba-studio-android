#!/usr/bin/env bash
set -euo pipefail
umask 077
here=$(cd "$(dirname "$0")"; pwd)
out=$(realpath "$1")
sdk=${ANDROID_HOME:?}
bt="$sdk/build-tools/35.0.0"
jar="$sdk/platforms/android-35/android.jar"
mkdir "$out/classes" "$out/dex"
javac -encoding UTF-8 -source 8 -target 8 -cp "$jar" -d "$out/classes" "$here/StudioApkcRunner.java"
mapfile -t class_files < <(find "$out/classes" -type f -name '*.class' | sort)
"$bt/d8" --min-api 26 --lib "$jar" --output "$out/dex" "${class_files[@]}"
"$bt/aapt2" link -I "$jar" --manifest "$here/AndroidManifest.xml" -o "$out/unsigned.apk"
(cd "$out/dex"; zip -q "$out/unsigned.apk" classes.dex)
"$bt/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
set +x
"$bt/apksigner" sign --ks "${STUDIO_QA_KEYSTORE:?}" --ks-key-alias "${STUDIO_QA_KEY_ALIAS:?}" \
    --ks-pass env:STUDIO_QA_KEY_PASS --key-pass env:STUDIO_QA_KEY_PASS --out "$out/test.apk" "$out/aligned.apk"
"$bt/apksigner" verify "$out/test.apk"
