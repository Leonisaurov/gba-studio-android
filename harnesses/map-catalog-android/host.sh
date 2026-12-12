#!/usr/bin/env bash
set -euo pipefail
umask 077
root=$(cd "$(dirname "$0")/../.."; pwd)
lab="$root/harnesses/map-catalog-android"
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
stage="$temp/project"
python3 "$lab/stage.py" "$root" "$stage"
rom="$stage/app/src/androidTest/assets/authored.gba"
for mode in production staged; do
    source="$root"
    [[ "$mode" != staged ]] || source="$stage"
    mkdir "$temp/$mode"
    mapfile -t core < <(find "$source/core/src/main/java" -name '*.java' | sort)
    java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$temp/$mode" "${core[@]}" "$lab/CatalogFixtureHarness.java"
    java -cp "$temp/$mode" CatalogFixtureHarness "$rom" "$mode"
done
if [[ $# == 1 ]]; then
    mapfile -t app < <(find "$stage/app/src/main/java" "$stage/app/src/androidTest/java" -name '*.java' | sort)
    printf '%s\n' 'package studio.gba.app; final class BuildConfig { static final String VERSION_NAME="catalog-qa"; }' > "$temp/BuildConfig.java"
    java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -cp "$temp/staged:$1" -d "$temp/staged" "${app[@]}" "$temp/BuildConfig.java"
    echo 'STUDIO_MAP_CATALOG_SDK_COMPILE_OK'
fi
