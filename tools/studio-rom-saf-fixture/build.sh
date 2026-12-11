#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?}" "${STUDIO_QA_KEYSTORE:?}" "${STUDIO_QA_KEY_ALIAS:?}" "${STUDIO_QA_KEY_PASS:?}"
out="${1:?Disposable output APK path}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
bt="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir "$work"/{classes,dex}
javac --release 8 -encoding UTF-8 -cp "$platform" -d "$work/classes" StageFixture.java
"$bt/d8" --release --min-api 29 --lib "$platform" --output "$work/dex" "$work/classes/studio/gba/saffixture/StageFixture.class"
"$bt/aapt2" link -I "$platform" --manifest AndroidManifest.xml -o "$work/base.apk"
python3 - "$work" <<'PY'
import sys,zipfile
from pathlib import Path
p=Path(sys.argv[1])
with zipfile.ZipFile(p/'base.apk','a',compression=zipfile.ZIP_DEFLATED) as apk:
    apk.write(p/'dex/classes.dex','classes.dex')
PY
"$bt/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
"$bt/apksigner" sign --ks "$STUDIO_QA_KEYSTORE" --ks-key-alias "$STUDIO_QA_KEY_ALIAS" \
    --ks-pass env:STUDIO_QA_KEY_PASS --out "$out" "$work/aligned.apk"
"$bt/apksigner" verify "$out"
if "$bt/aapt2" dump permissions "$out" | grep -Eq 'uses-permission:'; then
    echo 'Lab fixture helper must request no Android permission' >&2; exit 1
fi
