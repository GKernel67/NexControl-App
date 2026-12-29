# Native libraries bundled for remote desktop (RDP)

`protocol/freerdp/src/main/jniLibs/<abi>/` contains prebuilt, unmodified builds of the following
components, produced by `third_party/freerdp/build.sh` (see `third_party/freerdp/BUILD-INFO.txt` for the
exact revisions, NDK version and SHA-256 of every file). FreeRDP is built with `WITH_MEDIACODEC=ON`, so H.264
(RDP graphics pipeline AVC420/AVC444) is decoded by the device's MediaCodec decoder; no H.264 software codec
(FFmpeg, OpenH264) is bundled.

| Library | Component | Licence | Source |
|---|---|---|---|
| libfreerdp3.so, libfreerdp-client3.so, libwinpr3.so | FreeRDP 3.32.2 | Apache License 2.0 (`FreeRDP-Apache-2.0.txt`) | https://github.com/FreeRDP/FreeRDP/tree/3.32.2 |
| libfreerdp-android.so | FreeRDP Android JNI layer (`client/Android/Studio/freeRDPCore/src/main/cpp`) | Mixed: `android_freerdp.c`, `android_jni_callback.c`, `android_jni_utils.c`, `android_event.c`, `android_rail.c` are Mozilla Public License 2.0; `android_cliprdr.c`, `android_disp.c` are Apache License 2.0 | same tag; the MPL-covered files are used unmodified and their source is available at the link above (https://mozilla.org/MPL/2.0/) |
| libssl.so, libcrypto.so | OpenSSL 4.0.1 | Apache License 2.0 | https://github.com/openssl/openssl/releases/tag/openssl-4.0.1 |
| libcjson.so | cJSON 1.7.19 | MIT License | https://github.com/DaveGamble/cJSON |
| liburiparser.so | uriparser 1.0.2 | BSD 3-Clause License | https://github.com/uriparser/uriparser |

The Java class `com.freerdp.freerdpcore.services.LibFreeRDP` in `protocol/freerdp` is NexControl's own
bridge to the JNI interface; it is not copied from FreeRDP's Android client (aFreeRDP).

`libnexrdp.so` is NexControl's own code (`third_party/freerdp/nexbridge/nex_bridge.c`, built by the same
script against the FreeRDP headers): it uploads changed framebuffer rectangles to OpenGL ES, installs the
auto-reconnect hook and reports network statistics and the codecs in use. It is licensed like the rest of
NexControl's sources.

The RDP session's interaction design (trackpad/touch gesture vocabulary, local cursor, floating toolbar, extra
keys) follows RustDesk's mobile client as a reference. No RustDesk code (AGPL-3.0) is included: the behaviour
was reimplemented from scratch in NexControl's own Kotlin/C sources.
