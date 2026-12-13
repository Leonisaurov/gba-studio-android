#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" \
  core/src/main/java/studio/gba/core/{RomMapView,BedroomCollisionDraft,MapCollisionPolicy,TerrainImpactSample,TileRectangle,RomBaseIdentity,FireRedMapReader,FireRedRasterReader,FireRedStaticRaster}.java \
  core/src/main/java/app/gbafangame/editor/{CompiledBpsExport,BpsPatch}.java \
  harnesses/MapCollisionPolicyHarness.java harnesses/TerrainImpactSampleHarness.java harnesses/TerrainImpactBpsHarness.java
java -XX:-UsePerfData -Xmx24m -cp "$out" studio.gba.core.MapCollisionPolicyHarness
java -XX:-UsePerfData -Xmx24m -cp "$out" studio.gba.core.TerrainImpactSampleHarness
mkdir -p "$out/artifacts" "$out/private"
java -XX:-UsePerfData -Xmx24m -Djava.io.tmpdir="$out/private" -cp "$out" studio.gba.core.TerrainImpactBpsHarness "$out/artifacts"
