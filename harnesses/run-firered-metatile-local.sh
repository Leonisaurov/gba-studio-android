#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ $# == 4 ]] || { echo 'Usage: run-firered-metatile-local.sh <authorized exact ROM> <private replay profile> <mGBA source> <mGBA static build>' >&2;exit 64; }
src=$(realpath "$1"); replay=$(realpath "$2"); mgba=$(realpath "$3"); build=$(realpath "$4")
cd "$(dirname "$0")/.."
temp=$(mktemp -d); trap 'rm -rf -- "$temp"' EXIT
find core/src/main/java -name '*.java' > "$temp/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$temp" @"$temp/sources" harnesses/FireRedMetatileLocalHarness.java
java -Xmx160m -cp "$temp" app.gbafangame.editor.FireRedMetatileLocalHarness "$src" "$temp/staged.gba"
cc -O2 -I"$build/include" -I"$mgba/include" harnesses/MgbaMetatileHarness.c "$build/libmgba.a" -lm -pthread -o "$temp/native"
"$temp/native" "$src" "$replay" > "$temp/stock"
"$temp/native" "$temp/staged.gba" "$replay" > "$temp/edited"
test "$(grep '^raster:' "$temp/stock")" != "$(grep '^raster:' "$temp/edited")"
diff <(grep -v '^raster:' "$temp/stock") <(grep -v '^raster:' "$temp/edited")
echo 'STUDIO_BEDROOM_METATILE_NATIVE_AB_OK: raster changes, both traverse (8,7) and same direction-gated stair'
