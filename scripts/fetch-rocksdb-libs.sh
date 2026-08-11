#!/usr/bin/env bash
# Fetch RocksDB's Android arm64 libraries from Maven into rocksdb-native-plugin.
#
# These come from io.maryk.rocksdb:rocksdb-android, so unlike the Mesa libraries
# they need no local build and no prebuilt-libs release -- CI and contributors can
# reproduce them from scratch.
#
# The patchelf step is load-bearing: librocksdbjni.so ships with no RUNPATH and
# NEEDs six siblings, and Zalith puts native-plugin dirs on the JVM library path
# but NOT in LD_LIBRARY_PATH. Without $ORIGIN the linker finds the JNI library and
# then fails on libraries sitting next to it. See docs/findings.md section 11.

set -euo pipefail

VERSION="${ROCKSDB_VERSION:-10.4.2}"
ROOT="$(cd "$(dirname "$(readlink -f "$0")")/.." && pwd)"
DEST="$ROOT/rocksdb-native-plugin/app/src/main/jniLibs/arm64-v8a"
URL="https://repo1.maven.org/maven2/io/maryk/rocksdb/rocksdb-android/$VERSION/rocksdb-android-$VERSION.aar"

command -v patchelf >/dev/null || { echo "patchelf is required" >&2; exit 1; }

tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
echo "fetching rocksdb-android $VERSION..."
curl -sSLf -o "$tmp/rocksdb.aar" "$URL"

mkdir -p "$DEST"
unzip -j -o -q "$tmp/rocksdb.aar" 'jni/arm64-v8a/*' -d "$DEST"

for f in "$DEST"/*.so; do patchelf --set-rpath '$ORIGIN' "$f"; done

echo "installed into $DEST:"
for f in "$DEST"/*.so; do
  printf '  %-24s RUNPATH=%s\n' "$(basename "$f")" \
    "$(readelf -d "$f" | awk '/RUNPATH|RPATH/{gsub(/[][]/,"",$NF); print $NF}')"
done
