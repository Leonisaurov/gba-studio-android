#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$out" \
  @"$out/sources" harnesses/RomMapEventIndexHarness.java harnesses/RomMapTileUsageIndexHarness.java
java -XX:-UsePerfData -cp "$out" studio.gba.core.RomMapEventIndexHarness
java -ea -cp "$out" studio.gba.core.RomMapTileUsageIndexHarness
