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
