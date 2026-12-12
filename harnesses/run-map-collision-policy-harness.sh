#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" \
  core/src/main/java/studio/gba/core/{RomMapView,BedroomCollisionDraft,MapCollisionPolicy,FireRedMapReader,FireRedRasterReader,FireRedStaticRaster}.java \
  harnesses/MapCollisionPolicyHarness.java
java -XX:-UsePerfData -Xmx24m -cp "$out" studio.gba.core.MapCollisionPolicyHarness
