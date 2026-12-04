#!/bin/sh
# Copy the static libraries and headers built by build-one.sh into webserver/jni/openssl/<abi>.
# Usage: vendor.sh <abi>
set -e
SCRIPTS=$(cd "$(dirname "$0")" && pwd)
B=${OPENSSL_BUILD_DIR:-$(pwd)/openssl-build}
D=$SCRIPTS/../$1
S=$B/out-$1/openssl-3.5.10
rm -rf "$D"; mkdir -p "$D/lib" "$D/include"
cp "$S/libssl.a" "$S/libcrypto.a" "$D/lib/"
cp -r "$S/include/openssl" "$D/include/"
echo "$1: $(du -sh "$D" | cut -f1)"
