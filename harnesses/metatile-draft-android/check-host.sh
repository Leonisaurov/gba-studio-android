#!/usr/bin/env bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
lab="$PWD/harnesses/metatile-draft-android"
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
python3 "$lab/stage.py" "$PWD" "$t/staged"
mkdir "$t/classes"
find "$t/staged/core/src/main/java" -name '*.java' > "$t/files"
strip="$t/staged/app/src/main/java/app/gbafangame/editor/MetatilePreviewStrip.java"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -d "$t/classes" @"$t/files" "$strip" "$lab/"*Harness.java
java -cp "$t/classes" app.gbafangame.editor.MetatilePreviewStripHarness
java -cp "$t/classes" app.gbafangame.editor.MetatileStageFixtureHarness "$t/staged/authored-fixture.gba"
if [[ $# == 1 ]]; then
    mapfile -t app < <(find "$t/staged/app/src/main/java" "$t/staged/app/src/androidTest/java" -name '*.java' | sort)
    printf '%s\n' 'package studio.gba.app; final class BuildConfig { static final String VERSION_NAME="metatile-qa"; }' > "$t/BuildConfig.java"
    java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -cp "$t/classes:$1" -d "$t/classes" "${app[@]}" "$t/BuildConfig.java"
    echo 'STUDIO_METATILE_SDK_COMPILE_OK'
fi
