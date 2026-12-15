#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
# Both branch CI and signed releases must exercise the same editor safeguards.
./harnesses/run-fangame-harness.sh
./harnesses/run-compiled-bps-harness.sh
./harnesses/run-gba-code-inspector-harness.sh
bash ./harnesses/run-gba-code-assembly-harness.sh
./harnesses/run-firered-map-harness.sh
./harnesses/run-firered-map-catalog-harness.sh
bash ./harnesses/run-rom-map-event-index-harness.sh
bash ./harnesses/run-map-collision-policy-harness.sh
./harnesses/run-map-viewport-harness.sh
./harnesses/run-firered-raster-harness.sh
