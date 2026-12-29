# Toolchain image for building the FreeRDP Android native libraries (see build-android.sh).
# Everything that affects the output is pinned: base image, NDK release and the FreeRDP tag (in the script);
# FreeRDP itself pins OpenSSL, cJSON and uriparser by SHA-256 in cmake/DepVersions.cmake.
FROM ubuntu:24.04

ARG NDK_VERSION=r29
ARG NDK_SHA256="4abbbcdc842f3d4879206e9695d52709603e52dd68d3c1fff04b3b5e7a308ecf"

RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
       build-essential cmake ninja-build pkg-config perl make git curl unzip ca-certificates python3 file \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL -o /tmp/ndk.zip "https://dl.google.com/android/repository/android-ndk-${NDK_VERSION}-linux.zip" \
    && echo "NDK sha256: $(sha256sum /tmp/ndk.zip | cut -d' ' -f1)" \
    && if [ -n "${NDK_SHA256}" ]; then echo "${NDK_SHA256}  /tmp/ndk.zip" | sha256sum -c -; fi \
    && unzip -q /tmp/ndk.zip -d /opt \
    && mv /opt/android-ndk-${NDK_VERSION} /opt/android-ndk \
    && rm /tmp/ndk.zip

ENV ANDROID_NDK=/opt/android-ndk
WORKDIR /build
