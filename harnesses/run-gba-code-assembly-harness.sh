#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
w=$(mktemp -d)
trap 'rm -rf "$w"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$w" \
    core/src/main/java/studio/gba/core/GbaCodeInspector.java harnesses/GbaCodeAssemblyHarness.java
java -cp "$w" GbaCodeAssemblyHarness "$w"
for mode in ARM THUMB BOUND; do
    as -o "$w/$mode.o" "$w/$mode.s"
    objcopy -O binary --only-section=.rodata.studio_rom "$w/$mode.o" "$w/$mode.bin"
    cmp "$w/$mode.expected" "$w/$mode.bin"
done
printf '%s\n' STUDIO_IMPORTED_ASSEMBLY_EXACT_ROUNDTRIP_PROVENANCE_AND_BOUNDARY_OK
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$w" -d "$w" \
    core/src/main/java/studio/gba/core/RomBaseIdentity.java \
    core/src/main/java/app/gbafangame/editor/{AssemblyWindowPatch,BpsPatch,CompiledBpsExport}.java \
    harnesses/AssemblyWindowPatchHarness.java
java -cp "$w" AssemblyWindowPatchHarness "$w"
