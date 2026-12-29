#!/usr/bin/env bash
# Builds the FreeRDP Android JNI library (libfreerdp-android.so) and its dependencies for each ABI.
# Runs inside the image from ./Dockerfile; ./build.sh or ./build.ps1 start it.
#
#   /build  - scratch volume (source checkout and CMake build trees)
#   /out    - receives jniLibs/<abi>/*.so and BUILD-INFO.txt
set -euo pipefail

FREERDP_TAG="${FREERDP_TAG:-3.32.2}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
# FreeRDP's Android client requires API 29 (upstream minApi); NexControl only offers RDP on Android 10+.
ANDROID_API="${ANDROID_API:-29}"
SRC=/build/FreeRDP

if [ ! -d "$SRC/.git" ]; then
    git clone --depth 1 --branch "$FREERDP_TAG" https://github.com/FreeRDP/FreeRDP.git "$SRC"
fi
git -C "$SRC" fetch --depth 1 origin "refs/tags/$FREERDP_TAG:refs/tags/$FREERDP_TAG" 2>/dev/null || true
git -C "$SRC" checkout -q "$FREERDP_TAG"
REVISION="$(git -C "$SRC" rev-parse HEAD)"

CPP_DIR="$SRC/client/Android/Studio/freeRDPCore/src/main/cpp"
DEPS_ROOT="$SRC/client/Android/Studio/freeRDPCore/src/main/jniLibs"
STRIP="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"

for ABI in $ABIS; do
    BUILD_DIR="/build/out-$ABI"
    # SKIP_FREERDP=1 rebuilds only NexControl's bridge against an existing FreeRDP build in /build.
    if [ "${SKIP_FREERDP:-0}" != "1" ]; then
        echo "=== Building FreeRDP $FREERDP_TAG for $ABI (android-$ANDROID_API) ==="
        # H.264 (RDP GFX AVC420/AVC444) is decoded by the device's hardware decoder via MediaCodec.
        cmake -S "$CPP_DIR" -B "$BUILD_DIR" -G Ninja \
            -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
            -DANDROID_ABI="$ABI" \
            -DANDROID_PLATFORM="android-$ANDROID_API" \
            -DANDROID_STL=c++_shared \
            -DCMAKE_BUILD_TYPE=Release \
            -DWITH_OPENSSL=ON -DWITH_CJSON=ON \
            -DWITH_FFMPEG=OFF -DWITH_OPENH264=OFF -DWITH_OPUS=OFF \
            -DWITH_PNG=OFF -DWITH_WEBP=OFF -DWITH_JPEG=OFF \
            -DWITH_MEDIACODEC=ON
        cmake --build "$BUILD_DIR" -j "$(nproc)"
    fi

    # NexControl's bridge (third_party/freerdp/nexbridge): surface blits, reconnect hook, network stats.
    echo "=== Building libnexrdp for $ABI ==="
    BRIDGE_DIR="/build/nexbridge-$ABI"
    cmake -S /nexbridge -B "$BRIDGE_DIR" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$ABI" \
        -DANDROID_PLATFORM="android-$ANDROID_API" \
        -DCMAKE_BUILD_TYPE=Release \
        -DNEX_DEPS="$DEPS_ROOT/$ABI"
    cmake --build "$BRIDGE_DIR"

    DEST="/out/jniLibs/$ABI"
    rm -rf "$DEST" && mkdir -p "$DEST"
    # Runtime libraries only: the JNI libraries plus every shared library they (transitively) need.
    find "$BUILD_DIR" -name 'libfreerdp-android.so' -exec cp {} "$DEST/" \;
    cp "$BRIDGE_DIR/libnexrdp.so" "$DEST/"
    # lib*.so only: OpenSSL's provider modules (legacy.so) are not needed (FreeRDP uses internal MD4/RC4).
    cp "$DEPS_ROOT/$ABI"/lib*.so "$DEST/"
    # libc++_shared.so comes from the NDK; ship it only if something actually links against it.
    READELF="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
    if "$READELF" -d "$DEST"/*.so | grep -q 'libc++_shared.so'; then
        TRIPLE=$(case "$ABI" in arm64-v8a) echo aarch64-linux-android;; armeabi-v7a) echo arm-linux-androideabi;; x86_64) echo x86_64-linux-android;; esac)
        cp "$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/$TRIPLE/libc++_shared.so" "$DEST/"
    fi
    "$STRIP" --strip-unneeded "$DEST"/*.so
    echo "--- $ABI: NEEDED entries"
    "$READELF" -d "$DEST"/*.so | grep -E 'File:|NEEDED' | sed 's/^/    /'
done

{
    echo "FreeRDP tag:       $FREERDP_TAG"
    echo "FreeRDP revision:  $REVISION"
    echo "Android NDK:       $(grep Pkg.Revision "$ANDROID_NDK/source.properties" | cut -d= -f2 | tr -d ' ')"
    echo "Android API level: $ANDROID_API"
    echo "ABIs:              $ABIS"
    echo "Dependencies (from FreeRDP cmake/DepVersions.cmake):"
    grep -E '^set\((OPENSSL|CJSON|URIPARSER)_(VERSION|HASH)' "$SRC/cmake/DepVersions.cmake" | sed 's/^/  /'
    echo
    echo "SHA-256 of outputs:"
    (cd /out/jniLibs && find . -name '*.so' | sort | xargs sha256sum | sed 's/^/  /')
} > /out/BUILD-INFO.txt
cat /out/BUILD-INFO.txt
