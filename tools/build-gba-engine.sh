#!/usr/bin/env sh
set -eu

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
NDK_DIR=${ANDROID_NDK_HOME:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/ndk/27.2.12479018}
TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin"
OUT_DIR="$ROOT_DIR/core/build/gba-engine"
mkdir -p "$OUT_DIR" "$ROOT_DIR/core/src/main/resources/studio/gba/core"

"$TOOLCHAIN/clang" --target=arm-none-eabi -mcpu=arm7tdmi -marm -O2 \
    -ffreestanding -fno-builtin -fno-stack-protector \
    -fno-unwind-tables -fno-asynchronous-unwind-tables \
    -c "$ROOT_DIR/core/src/main/gba/engine.c" -o "$OUT_DIR/engine.o"
"$TOOLCHAIN/ld.lld" -T "$ROOT_DIR/core/src/main/gba/gba.ld" -nostdlib \
    -static --no-undefined "$OUT_DIR/engine.o" -o "$OUT_DIR/engine.elf"
"$TOOLCHAIN/llvm-objcopy" -O binary "$OUT_DIR/engine.elf" \
    "$ROOT_DIR/core/src/main/resources/studio/gba/core/gba-engine.bin"
SIZE=$(wc -c < "$ROOT_DIR/core/src/main/resources/studio/gba/core/gba-engine.bin")
if [ "$SIZE" -gt 32768 ]; then
    echo "El runtime GBA mide $SIZE bytes; supera el espacio reservado de 32 KiB." >&2
    exit 1
fi
echo "Runtime GBA compilado: $SIZE bytes"
