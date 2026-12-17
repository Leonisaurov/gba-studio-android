#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$out" \
  core/src/main/java/studio/gba/core/{RomMapView,RomBaseIdentity,BedroomCollisionDraft,MapCollisionPolicy,TileRectangle,FireRedMapReader,FireRedRasterReader,FireRedStaticRaster,GbaCodeInspector}.java \
  core/src/main/java/app/gbafangame/editor/*.java harnesses/FangameEditorTest.java harnesses/FireRedCollisionLocalHarness.java
java -Xmx8m -XX:-UsePerfData -cp "$out" app.gbafangame.editor.FangameEditorTest
if [[ $# == 1 ]]; then
  ( umask 077; java -Xmx96m -XX:-UsePerfData -cp "$out" app.gbafangame.editor.FireRedCollisionLocalHarness "$1" )
elif [[ $# != 0 ]]; then
  exit 64
fi
