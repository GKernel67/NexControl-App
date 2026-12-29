#!/usr/bin/env bash
# Rebuilds the prebuilt FreeRDP libraries in protocol/freerdp/src/main/jniLibs using Docker.
#   third_party/freerdp/build.sh            # all ABIs
#   ABIS="x86_64" third_party/freerdp/build.sh
# Works from Linux/macOS shells and from Git Bash on Windows (Docker Desktop).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$ROOT/build/freerdp-out"
rm -rf "$OUT" && mkdir -p "$OUT"

# Docker Desktop on Windows needs native paths; MSYS would otherwise mangle the volume specs.
host_path() { if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi; }
export MSYS_NO_PATHCONV=1

docker build -t nexcontrol/freerdp-android-toolchain "$(host_path "$HERE")"
docker volume create nex-freerdp >/dev/null
docker run --rm \
    -e ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}" \
    -e FREERDP_TAG="${FREERDP_TAG:-3.32.2}" \
    -e SKIP_FREERDP="${SKIP_FREERDP:-0}" \
    -v nex-freerdp:/build \
    -v "$(host_path "$HERE/build-android.sh"):/build-android.sh:ro" \
    -v "$(host_path "$HERE/nexbridge"):/nexbridge:ro" \
    -v "$(host_path "$OUT"):/out" \
    nexcontrol/freerdp-android-toolchain bash /build-android.sh

DEST="$ROOT/protocol/freerdp/src/main/jniLibs"
mkdir -p "$DEST"
for abi in "$OUT"/jniLibs/*; do
    rm -rf "${DEST:?}/$(basename "$abi")"
    cp -r "$abi" "$DEST/"
done
cp "$OUT/BUILD-INFO.txt" "$HERE/BUILD-INFO.txt"
echo "Updated $DEST"
