#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CLANG="${CLANG:-$(ls -1 /nix/store/*-clang-18*/bin/clang | head -n 1)}"
CLANG_INC="${CLANG_INC:-$(ls -d /nix/store/*-clang-18*-lib/lib/clang/18/include | head -n 1)}"
LLD="${LLD:-$(ls -1 /nix/store/*-lld-18*/bin/ld.lld | head -n 1)}"
READELF="${READELF:-$(ls -1 /nix/store/*-llvm-*/bin/llvm-readelf | head -n 1)}"
PATCHELF="${PATCHELF:-$(ls -1 /nix/store/*-patchelf-0.15*/bin/patchelf /nix/store/*-patchelf-*/bin/patchelf 2>/dev/null | head -n 1)}"

mkdir -p "$ROOT/shim/out"

echo "=== 1. Build 32-bit ARM Camera ABI shim (libt508n_cam_shim.so) ==="
"$CLANG" \
  --target=armv7a-linux-androideabi33 \
  -isystem "$CLANG_INC" \
  -mthumb -O2 -fPIC -ffreestanding -fno-stack-protector \
  -Wall -Wextra -Werror \
  -c "$ROOT/shim/t508n_cam_shim.c" \
  -o "$ROOT/shim/out/t508n_cam_shim.o"

"$LLD" \
  -shared -z noexecstack -z relro -z now -z global \
  -soname libt508n_cam_shim.so \
  --hash-style=gnu \
  --version-script="$ROOT/shim/t508n_cam_shim.map" \
  -o "$ROOT/shim/out/libt508n_cam_shim.so" \
  "$ROOT/shim/out/t508n_cam_shim.o" \
  "$ROOT/reference/bionic32/libc.so" \
  "$ROOT/reference/bionic32/libdl.so"

echo "=== 2. Build 64-bit ARM64 GSP ABI shim (libt508n_gsp_shim.so) ==="
"$CLANG" \
  --target=aarch64-linux-android33 \
  -isystem "$CLANG_INC" \
  -O2 -fPIC -ffreestanding -fno-stack-protector \
  -Wall -Wextra -Werror \
  -c "$ROOT/shim/t508n_gsp_shim.c" \
  -o "$ROOT/shim/out/t508n_gsp_shim.o"

"$LLD" \
  -shared -z noexecstack -z relro -z now -z global \
  -soname libt508n_gsp_shim.so \
  --hash-style=gnu \
  --version-script="$ROOT/shim/t508n_cam_shim.map" \
  -o "$ROOT/shim/out/libt508n_gsp_shim.so" \
  "$ROOT/shim/out/t508n_gsp_shim.o" \
  "$ROOT/reference/bionic64/libc.so" \
  "$ROOT/reference/bionic64/libdl.so"

echo "=== 3. Patch DT_NEEDED on service binaries (non-destructive copies in shim/out) ==="
cp "$ROOT/reference/stock_cam_hal/android.hardware.camera.provider@2.4-service" \
   "$ROOT/shim/out/android.hardware.camera.provider@2.4-service"
"$PATCHELF" --add-needed libt508n_cam_shim.so \
   "$ROOT/shim/out/android.hardware.camera.provider@2.4-service"

cp "$ROOT/reference/stock_gsp/android.hardware.graphics.composer@2.4-service" \
   "$ROOT/shim/out/android.hardware.graphics.composer@2.4-service"
"$PATCHELF" --add-needed libt508n_gsp_shim.so \
   "$ROOT/shim/out/android.hardware.graphics.composer@2.4-service"

ls -la "$ROOT/shim/out/"*.so "$ROOT/shim/out/android.hardware."*
"$READELF" -h -d "$ROOT/shim/out/libt508n_gsp_shim.so" | grep -E 'Class:|Machine:|NEEDED|SONAME|FLAGS_1'
"$READELF" -d "$ROOT/shim/out/android.hardware.graphics.composer@2.4-service" | grep NEEDED | head -n 4
