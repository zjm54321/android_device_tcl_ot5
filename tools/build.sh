#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/kernel"
OUT="$ROOT/out"

if [[ "${1:-}" == -h || "${1:-}" == --help ]]; then
  printf 'Usage: %s [--defconfig] [MAKE_TARGET ...]\n' "${0##*/}"
  printf 'Without targets, build Image and modules, configuring if needed.\n'
  printf 'Pass --defconfig to refresh the config before running the targets.\n'
  exit 0
fi

# NixOS does not put OpenSSL, libelf, or zlib development files on the
# system compiler's default search paths.
nixos_needs_host_flags() {
  [[ -z "${NIX_HOSTCFLAGS:-}" || -z "${NIX_HOSTLDFLAGS:-}" ]] &&
    grep -qsE '^ID=(nixos|"nixos")$' /etc/os-release
}

if [[ "${T508N_NIX_BUILD:-}" != 1 ]] &&
    { ! command -v clang >/dev/null 2>&1 || nixos_needs_host_flags; }; then
  if ! command -v nix >/dev/null 2>&1; then
    printf '%s: install clang and the host build dependencies, or install nix.\n' "${0##*/}" >&2
    exit 1
  fi

  openssl_dev=$(nix build --no-link --print-out-paths nixpkgs#openssl.dev)
  openssl_out=$(nix build --no-link --print-out-paths nixpkgs#openssl.out)
  elfutils_dev=$(nix build --no-link --print-out-paths nixpkgs#elfutils.dev)
  elfutils_out=$(nix build --no-link --print-out-paths nixpkgs#elfutils.out)
  zlib_dev=$(nix build --no-link --print-out-paths nixpkgs#zlib.dev)
  zlib_out=$(nix build --no-link --print-out-paths nixpkgs#zlib.out)

  export NIX_HOSTCFLAGS="-I${openssl_dev}/include -I${elfutils_dev}/include -I${zlib_dev}/include"
  export NIX_HOSTLDFLAGS="-L${openssl_out}/lib -Wl,-rpath,${openssl_out}/lib -L${elfutils_out}/lib -Wl,-rpath,${elfutils_out}/lib -L${zlib_out}/lib -Wl,-rpath,${zlib_out}/lib"
  export PKG_CONFIG_PATH="${openssl_dev}/lib/pkgconfig:${elfutils_dev}/lib/pkgconfig:${zlib_dev}/lib/pkgconfig"
  export T508N_NIX_BUILD=1

  exec nix shell \
    nixpkgs#llvmPackages_18.clang-unwrapped \
    nixpkgs#llvmPackages_18.lld \
    nixpkgs#llvmPackages_18.llvm \
    nixpkgs#gcc \
    nixpkgs#gnumake \
    nixpkgs#bc \
    nixpkgs#bison \
    nixpkgs#flex \
    nixpkgs#perl \
    nixpkgs#python3 \
    nixpkgs#dtc \
    nixpkgs#kmod \
    nixpkgs#pkg-config \
    nixpkgs#pahole \
    nixpkgs#openssl.bin \
    nixpkgs#cpio \
    nixpkgs#lz4 \
    nixpkgs#zstd \
    nixpkgs#xz \
    -c bash "$ROOT/tools/build.sh" "$@"
fi

configure=false
if [[ "${1:-}" == --defconfig ]]; then
  configure=true
  shift
fi
if (($# == 0)); then
  set -- Image modules sprd/ums9620-t508n.dtb sprd/ums9620-t508n-overlay.dtbo
  if [[ ! -f "$OUT/.config" ]]; then
    configure=true
  fi
fi

export BSP_BUILD_DT_OVERLAY=y
export BSP_BUILD_ANDROID_OS=y
export BSP_BUILD_FAMILY=qogirn6pro
export CONFIG_DTB_ORIGINAL=y
export DTC_INCLUDE="-I $SRC/include"

kcflags="-Wno-error -Wno-strict-prototypes -Wno-implicit-int -Wno-frame-larger-than"
kcflags+=" -Wno-deprecated-declarations -Wno-constant-conversion -Wno-unused-function"
kcflags+=" -Wno-gnu-variable-sized-type-not-at-end"
make_args=(
  -C "$SRC" O="$OUT" ARCH=arm64 LLVM=1 LLVM_IAS=1 HOSTCC=gcc
  HOSTCFLAGS="${NIX_HOSTCFLAGS:-${HOSTCFLAGS:-}}"
  HOSTLDFLAGS="${NIX_HOSTLDFLAGS:-${HOSTLDFLAGS:-}}"
  KCFLAGS="$kcflags" DTC_INCLUDE="$DTC_INCLUDE"
  DTC_FLAGS_ums9620-t508n=-@
)

mkdir -p -- "$OUT"
if [[ "$configure" == true ]]; then
  make "${make_args[@]}" t508n_defconfig
fi
exec make "${make_args[@]}" -j"$(nproc)" "$@"
