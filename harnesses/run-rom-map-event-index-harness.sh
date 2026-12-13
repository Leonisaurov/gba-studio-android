#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -d "$out" \
  core/src/main/java/studio/gba/core/{RomMapView,RomMapEventIndex,RomMapEventInspector}.java \
  harnesses/RomMapEventIndexHarness.java
java -XX:-UsePerfData -cp "$out" studio.gba.core.RomMapEventIndexHarness
