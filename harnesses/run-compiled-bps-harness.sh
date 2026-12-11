#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-XX:-UsePerfData -Djava.io.tmpdir=$work"
find core/src/main/java -name '*.java' -print > "$work/sources"
"${JAVAC_BIN:-javac}" -source 17 -target 17 -encoding UTF-8 -d "$work" @"$work/sources" harnesses/CompiledBpsExportHarness.java
"${JAVA_BIN:-java}" -Xmx32m -cp "$work:core/src/main/resources" studio.gba.harness.CompiledBpsExportHarness
