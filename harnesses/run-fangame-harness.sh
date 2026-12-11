#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
javac --release 8 -d "$out" core/src/main/java/app/gbafangame/editor/*.java harnesses/FangameEditorTest.java
java -Xmx8m -XX:-UsePerfData -cp "$out" app.gbafangame.editor.FangameEditorTest
