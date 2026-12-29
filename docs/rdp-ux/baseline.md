# RDP session UX — baseline (before the RustDesk-style rework)

Measured 2026-10-13 on commit `c48e394` (FreeRDP 3.32.2 engine; session view = a custom `View` that draws
the whole framebuffer `Bitmap` with a matrix on every update; local cursor drawn in the same view).

## Setup and its limits

- **Device:** Android emulator `Pixel_9_Pro_3` (API 37.1, x86_64, 1280×2856, 60 Hz). **No physical phone was
  available.** Two GPU configurations, because the rendering cost depends on the GPU:
  - *software GPU* (`-gpu swiftshader_indirect`): a stand-in for a weak phone GPU
  - *host GPU* (`-gpu host`, Intel UHD 770 via the emulator's GLES translator): a strong GPU
- **Server:** local xrdp 0.9.24 (Ubuntu 24.04, XFCE) in Docker, reached through `adb reverse` (loopback, so
  network latency is near zero and app traffic counters read 0). **The Windows server `10.0.0.5:13389`
  could not be used for session measurements: no account password was available.** Only the connection
  path (certificate, NLA) was verified against it earlier.
- **Desktop:** "Fit device" = 2408×1080, 16-bit colour, touch mode for window drags, trackpad mode for the
  cursor sweep.
- **Tool:** `docs/rdp-ux/measure.py` (adb gestures + `dumpsys gfxinfo` + the app's `RdpStats` debug log +
  `top`). Screen-recording frame counting (as the prompt suggests) was replaced by `gfxinfo` frame timing,
  which measures the same thing (what reaches the display) without manual counting.

"Input → update" is measured inside the app: from an input event to the first screen update FreeRDP delivers
after it (network + server + decode; excludes the display refresh).

## Results

| # | Measurement | Software GPU | Host GPU |
|---|---|---|---|
| 1 | Window drag (3 s): displayed frame rate | **≈13 fps** (72 frames / 5.5 s) | 60 fps (170–176 frames) |
| 1 | Window drag: janky frames | **98.6–100 %** | 1.2–4.6 % |
| 1 | Window drag: frame time p50 / p90 / p99 | **77–93 / 129–150 / 150 ms** | 17 / 17–18 / 18 ms |
| 1 | Window drag: GPU time p50 / p90 | — | 8 / 14 ms |
| 1 | Window drag: app CPU (one core) | — | **54–55 %** |
| 1 | Window drag: FreeRDP updates per second | 34–47 | 215–230 (each copied into the bitmap) |
| 1 | Input → update latency p50 / p90 | 20–28 / 84 ms | 5–8 / 21–36 ms |
| 2 | Trackpad cursor sweep: displayed frame rate | **≈12.7 fps**, 96–97 % janky, p50 65 ms | 60 fps |
| 2 | Trackpad cursor sweep: GPU time p50 / p90 | — | **15 / 16 ms** (budget 16.7 ms) |
| 3 | Rotation ×5 | 0 reconnects | 0 reconnects |
| 3 | Rotation: zoom/pan kept? desktop reflows? | no / no | no / no |
| 4 | Typing 200 chars (injected key events, IME shown) | 200/200 exact (7.6 s) | 200/200 exact (0.7 s) |
| 4 | Gboard taps incl. typo + 2× Backspace (47 taps) | exact | exact (0.8 s) |
| 4 | Ctrl+D as a hardware-style key combination with the IME shown | **lost** (remote `cat` kept running) | — |

## What this says about the three complaints

- **Laggy, imprecise mouse:** every framebuffer update replaces the whole 2408×1080 bitmap texture
  (≈10 MB) and redraws the whole desktop; moving the local cursor also redraws the whole desktop. On a weak
  GPU that drops the display to ~13 fps with 96–100 % janky frames; even on a desktop-class GPU a cursor
  move costs 15 ms of GPU time per frame — a phone GPU will miss frames. Trackpad movement is integer-only
  (no sub-pixel accumulation) and has no acceleration.
- **Rotation:** the session itself already survives (0 reconnects, the session lives in a process-scoped
  manager), but zoom/pan reset and the remote desktop never reflows to the new orientation.
- **Typing:** plain text typing is lossless in these tests. Found by reading the code and by test #4:
  emoji and other characters outside the BMP are sent as one UTF-32 code point to an API that takes UTF-16
  code units (they arrive corrupted); hardware/injected key combinations are lost while the soft keyboard is
  open; hardware letter keys are sent as Unicode text instead of scancodes (layout-dependent, no repeat
  semantics); held modifiers are not released when the app loses focus. Slowness users feel while typing is
  mostly the rendering lag above (the echo appears late).
