#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
javac -d "$out" \
  app/src/androidTest/java/studio/gba/qa/DisposableSystemUiWait.java \
  harnesses/dialogue-android/DisposableSystemUiWaitHarness.java
java -cp "$out" studio.gba.qa.DisposableSystemUiWaitHarness
