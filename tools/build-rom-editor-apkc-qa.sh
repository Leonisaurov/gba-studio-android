#!/usr/bin/env bash
# APKC compiles the integrated Studio Java code. Native code is unchanged at
# the reference tag and is reused by default from that Studio artifact.
# The isolated suite can substitute a validated x86_64 candidate for QA only.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${STUDIO_REFERENCE_APK:?Local official GBA-Studio-v0.47.0.apk}"
: "${ANDROID_HOME:?Android SDK path}"
: "${STUDIO_QA_KEYSTORE:?Dedicated QA key path}"
: "${STUDIO_QA_KEY_PASS:?Dedicated QA key password}"
: "${STUDIO_QA_KEY_ALIAS:?Dedicated QA key alias}"
reference="$(realpath "$STUDIO_REFERENCE_APK")"
key="$(realpath "$STUDIO_QA_KEYSTORE")"
sdk="$(realpath "$ANDROID_HOME")"
base=cb63f62ac0e618a0a2e5a01c6ce45690b00c1532
[[ "$(sha256sum "$reference" | cut -d' ' -f1)" == 10d12d308c32a195fa7c52f554c7e3a691cea44c2cc02fd8ecac663a4b353e5e ]]
git diff --quiet "$base" -- app/src/main/cpp core/src/main/gba app/src/main/java/studio/gba/app/NativeGbaEmulator.java
mkdir -p build
dst="$(mktemp -d "$PWD/build/studio-romqa.XXXXXX")"
mkdir -p "$dst"/{src,res,assets/studio-engine}
cp -a app/src/main/java/. "$dst/src/"
cp -a core/src/main/java/. "$dst/src/"
# The visual editor reserves this name for users, but emits it internally.
# Exercise the fix only in the isolated copy; keep release source intact.
python3 - "$dst/src/studio/gba/app/GbaCCompiler.java" <<'PY_BLOCKS'
from pathlib import Path
import sys
p = Path(sys.argv[1])
s = p.read_text()
old = "            validateSourceName(entry.getKey());"
new = """            boolean generatedBlockUnit = project.isCBlocksEnabled()
                    && "blocks_generated.c".equals(entry.getKey())
                    && project.getCFile(entry.getKey()) == null;
            if (!generatedBlockUnit) validateSourceName(entry.getKey());"""
assert s.count(old) == 1
p.write_text(s.replace(old, new))
PY_BLOCKS
cp -a app/src/main/res/. "$dst/res/"
cp -a app/src/main/assets/. "$dst/assets/"
cp core/src/main/resources/studio/gba/core/gba-engine.bin "$dst/assets/studio-engine/"
cat > "$dst/src/studio/gba/app/BuildConfig.java" <<'JAVA'
package studio.gba.app;
final class BuildConfig {
    static final String VERSION_NAME = "0.47.0-romqa.2";
}
JAVA
python3 - "$reference" "$dst" <<'PY'
from pathlib import Path
import os, sys, xml.etree.ElementTree as ET, zipfile
apk, out = Path(sys.argv[1]), Path(sys.argv[2])
with zipfile.ZipFile(apk) as src:
    expected={f"lib/{abi}/libgbaemulator.so" for abi in ("arm64-v8a","armeabi-v7a","x86_64")}
    actual={name for name in src.namelist() if name.startswith("lib/") and name.endswith(".so")}
    if expected != actual:
        raise SystemExit(f"Unexpected native library set: {actual}")
    for name in sorted(expected):
        dst=out/name
        dst.parent.mkdir(parents=True,exist_ok=True)
        dst.write_bytes(src.read(name))
    if src.read("studio/gba/core/gba-engine.bin") != (out/"assets/studio-engine/gba-engine.bin").read_bytes():
        raise SystemExit("Original engine resource does not match source")
candidate=os.environ.get("STUDIO_QA_X86_NATIVE")
if candidate:
    lib=Path(candidate).read_bytes()
    if lib[:5] != b"\x7fELF\x02" or lib[18:20] != b"\x3e\x00":
        raise SystemExit("Unexpected QA-only x86_64 ELF")
    (out/"lib/x86_64/libgbaemulator.so").write_bytes(lib)
ns="http://schemas.android.com/apk/res/android"
def a(name): return "{"+ns+"}"+name
ET.register_namespace("android",ns)
tree=ET.parse("app/src/main/AndroidManifest.xml")
root=tree.getroot()
root.set("package","studio.gba.app.romqa")
root.set(a("versionCode"),"2")
root.set(a("versionName"),"0.47.0-romqa.2")
root.insert(0,ET.Element("uses-sdk",{a("minSdkVersion"):"26",a("targetSdkVersion"):"35"}))
for element in root.findall("uses-permission"):
    if element.get(a("name"))=="android.permission.INTERNET": root.remove(element)
app=root.find("application")
app.set(a("label"),"GBA Studio · Pruebas ROM")
app.set(a("allowBackup"),"false")
tree.write(out/"AndroidManifest.xml",encoding="utf-8",xml_declaration=True)
PY
(
    cd "$dst"
    "${APKC_BIN:-apkc}" build --signer jvm --keystore "$key" \
        --storepass "$STUDIO_QA_KEY_PASS" --keyalias "$STUDIO_QA_KEY_ALIAS"
)
bt="$sdk/build-tools/${ANDROID_BUILD_TOOLS_VERSION:-35.0.0}"
"$bt/zipalign" -c -P 16 4 "$dst/build/app.apk"
java -jar "$bt/lib/apksigner.jar" verify --verbose "$dst/build/app.apk"
python3 - "$reference" "$dst" <<'PY'
from pathlib import Path
import os, sys, zipfile
reference, out = Path(sys.argv[1]), Path(sys.argv[2])
with zipfile.ZipFile(reference) as old, zipfile.ZipFile(out/"build/app.apk") as new:
    libs={name for name in old.namelist() if name.startswith("lib/") and name.endswith(".so")}
    assert libs == {name for name in new.namelist() if name.startswith("lib/") and name.endswith(".so")}
    candidate=os.environ.get("STUDIO_QA_X86_NATIVE")
    x86="lib/x86_64/libgbaemulator.so"
    for name in libs:
        expected=Path(candidate).read_bytes() if candidate and name==x86 else old.read(name)
        assert new.read(name)==expected
    assert new.read("assets/studio-engine/gba-engine.bin")==old.read("studio/gba/core/gba-engine.bin")
    assert {"AndroidManifest.xml","resources.arsc","classes.dex"} <= set(new.namelist())
    assert not any(name.endswith((".gba",".sav",".bps",".jks",".p12")) for name in new.namelist())
PY
printf 'Verified QA APK: %s\n' "$dst/build/app.apk"
