#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
javac -d "$out" \
  app/src/androidTest/java/studio/gba/qa/DisposableSystemUiWait.java \
  app/src/androidTest/java/studio/gba/qa/PickerNavigation.java \
  app/src/androidTest/java/studio/gba/qa/PickerReadiness.java \
  harnesses/dialogue-android/DisposableSystemUiWaitHarness.java \
  harnesses/dialogue-android/PickerNavigationHarness.java \
  harnesses/dialogue-android/PickerReadinessHarness.java \
  app/src/androidTest/java/studio/gba/qa/PortalButtonCaption.java \
  harnesses/dialogue-android/PortalButtonCaptionHarness.java
java -cp "$out" studio.gba.qa.DisposableSystemUiWaitHarness
java -cp "$out" studio.gba.qa.PickerNavigationHarness
java -cp "$out" studio.gba.qa.PickerReadinessHarness
java -cp "$out" studio.gba.qa.PortalButtonCaptionHarness
