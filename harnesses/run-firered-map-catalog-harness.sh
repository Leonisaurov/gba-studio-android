#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d); trap 'rm -rf -- "$out"' EXIT
find core/src/main/java -name '*.java' >"$out/sources"
java -XX:-UsePerfData -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$out/classes" \
    @"$out/sources" harnesses/FireRedMapCatalogHarness.java
java -XX:-UsePerfData -cp "$out/classes" studio.gba.core.FireRedMapCatalogHarness "$@"
