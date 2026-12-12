#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d); trap 'rm -rf -- "$out"' EXIT
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$out/classes" \
    core/src/main/java/studio/gba/core/FireRedDialogueStructure.java \
    core/src/main/java/studio/gba/core/FireRedDialogueEditWitness.java \
    core/src/main/java/app/gbafangame/editor/CompiledBpsExport.java \
    core/src/main/java/studio/gba/core/RomBaseIdentity.java \
    core/src/main/java/app/gbafangame/editor/BpsPatch.java \
    core/src/main/java/studio/gba/core/DialoguePreviewSample.java \
    core/src/main/java/studio/gba/core/DialogueDraft.java \
    core/src/main/java/studio/gba/core/DialogueDraftPanelAdapter.java \
    harnesses/FireRedDialogueStructureHarness.java harnesses/FireRedDialogueEditHarness.java \
    harnesses/DialoguePreviewSampleHarness.java harnesses/DialogueBatchBpsHarness.java \
    harnesses/DialogueDraftPanelAdapterHarness.java
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.FireRedDialogueStructureHarness
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.FireRedDialogueEditHarness
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.DialoguePreviewSampleHarness
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.DialogueBatchBpsHarness
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.DialogueDraftPanelAdapterHarness
