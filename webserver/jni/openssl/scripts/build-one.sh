#!/bin/sh
# Build OpenSSL static libraries for one Android ABI with the NDK clang.
# Usage: build-one.sh <abi> <openssl-target> <clang-triple>
#   e.g. build-one.sh arm64-v8a android-arm64 aarch64-linux-android26
# Needs ANDROID_NDK_ROOT set and the NDK llvm bin folder in PATH.
# Work folder: $OPENSSL_BUILD_DIR (default ./openssl-build), holding dl/openssl-3.5.10.tar.gz.
set -e
SCRIPTS=$(cd "$(dirname "$0")" && pwd)
B=${OPENSSL_BUILD_DIR:-$(pwd)/openssl-build}
abi=$1; target=$2; triple=$3
rm -rf "$B/out-$abi"; mkdir -p "$B/out-$abi"
tar -xzf "$B/dl/openssl-3.5.10.tar.gz" -C "$B/out-$abi"
cd "$B/out-$abi/openssl-3.5.10"
# Git Bash Perl lacks a few modules OpenSSL Configure uses: perl-shim has minimal stand-ins
PERL5LIB="$SCRIPTS/perl-shim" perl Configure "$target" -D__ANDROID_API__=26 no-shared no-tests no-docs no-apps no-engine no-module -fPIC > "$B/configure-$abi.log" 2>&1
unset PERL5LIB
make -j16 PERL="perl -I$SCRIPTS/perl-shim" CC="clang --target=$triple" build_libs > "$B/make-$abi.log" 2>&1
ls -la libssl.a libcrypto.a
