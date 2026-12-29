# RDP session UX — results (after the RustDesk-style rework)

Measured 2026-10-13 against the same setup as [`baseline.md`](baseline.md): Android emulator `Pixel_9_Pro_3`
(API 37.1, x86_64, 1280×2856, 60 Hz) with a host GPU (Intel UHD 770) and with a software GPU (SwiftShader),
local xrdp 0.9.24 (Ubuntu 24.04, XFCE) through `adb reverse`, measured with
[`measure.py`](measure.py). **No physical phone was available, and the Windows server `10.0.0.5:13389` could
not be used (no account password)**, so every number below comes from the emulator and xrdp.

The window-drag and cursor rows use the baseline's layout: a 2408×1080 desktop letterboxed on the portrait
screen, the terminal window in the same place, touch mode for the drag and trackpad mode for the cursor.

## What changed in the pipeline (and why the metrics changed too)

| | Before | After |
|---|---|---|
| Drawing | A `View` drew the whole framebuffer `Bitmap` (2408×1080, 10 MB) with a matrix on every update, on the UI thread; the local cursor was drawn in the same view, so each pointer move redrew the desktop | A `SurfaceView` drawn by a dedicated render thread with OpenGL ES: the desktop lives in a GPU texture that only receives the changed rectangles; zoom/pan and the local cursor are a redraw of that texture (no upload); frames go straight to the system compositor and the app's own window does not redraw at all while you drag or move the pointer |
| Pacing | One full redraw per FreeRDP update request | At most one frame per display refresh (Choreographer), non-blocking surface (a frame the display has not shown yet is replaced by the newer one) |
| Locking | — | FreeRDP's update lock is held only while the changed pixels are copied (memcpy); the GPU upload happens after releasing it |
| Input | Every move sent immediately; integer-only trackpad | Moves coalesced to one per display frame (buttons and wheel never dropped or reordered), sub-pixel accumulation, acceleration |

Because the desktop is no longer drawn by the UI, the baseline's `gfxinfo` frame counts (UI frames) are not
comparable any more: during a drag the UI thread now produces 0–2 frames. The new rows report what
SurfaceFlinger actually **presented** for the desktop layer (`dumpsys SurfaceFlinger --latency`) and the
renderer's own counters (frames drawn, draw time, input → first drawn frame).

## Numbers

### Software GPU (SwiftShader) — the baseline's "weak phone GPU" stand-in

| Measurement | Baseline | After |
|---|---|---|
| Window drag: frames the app produced | **≈13 fps**, 98.6–100 % janky (UI frames) | **42–44 fps** drawn (max 60), UI thread idle (0–2 UI frames) |
| Window drag: frames on screen | ≈13 fps | **30.0 fps** — SurfaceFlinger's own limit on this emulator with SwiftShader (every presented frame exactly 33 ms apart, with frames drawn faster than that) |
| Window drag: time to produce a frame | p50 77–93 ms, p90 129–150 ms | upload + draw **7.0–7.5 ms** |
| Window drag: FreeRDP updates processed | 34–47 /s | **94–119 /s** (max 134) |
| Window drag: input → first screen update | p50 20–28 ms, p90 84 ms | **p50 8–9 ms, p90 25 ms** |
| Window drag: input → first drawn frame | — | p50 5 ms |
| Window drag: app CPU (one core) | — | 69–76 % |
| Trackpad cursor sweep: frames | **≈12.7 fps**, 96–97 % janky | **42 fps** drawn (max 60), 30.0 fps on screen (compositor limit) |
| Trackpad cursor sweep: input → drawn frame | p50 65 ms (UI frame time) | **p50 3 ms**, draw 4.5 ms |
| Trackpad cursor sweep: app CPU | — | 30–31 % |

### Host GPU (Intel UHD 770)

| Measurement | Baseline | After |
|---|---|---|
| Window drag: frames | 60 UI fps (the whole bitmap redrawn every vsync, also when nothing changed) | **29–30 distinct desktop frames/s on screen**; renderer draws 25–28 fps avg (max 34); UI thread idle |
| Window drag: time to produce a frame | GPU p50/p90 8/14 ms | upload + draw 12–19 ms (≈2–5 MB of changed pixels per frame through the emulator's GL pipe) |
| Window drag: FreeRDP updates processed | 215–230 /s | 81 /s avg (max 112) — xrdp sent fewer, larger updates in this run; not a client limit (the software-GPU run processed more) |
| Window drag: input → first screen update | p50 5–8 ms, p90 21–36 ms | p50 7 ms, p90 24–34 ms (unchanged: network + server bound) |
| Window drag: app CPU | 54–55 % | 55–59 % |
| Trackpad cursor sweep: frames | 60 UI fps, GPU 15/16 ms per frame (budget 16.7 ms) | **35–40 fps on screen = one frame per input delivery**: `adb input swipe` delivers ≈45 batched events/s on this emulator, and the renderer draws one frame per delivered event (3.0–5.1 ms each) |
| Trackpad cursor sweep: input → drawn frame | — | p50 15 ms (≈ one display frame) |
| Trackpad cursor sweep: app CPU | — | 27–55 % |

On the host-GPU emulator the new pipeline is **not faster in frames per second** than the old one for a window
drag: the old view redrew the full bitmap at 60 Hz whether or not it changed, while the new renderer shows
each distinct remote frame once (~30/s from xrdp here) and spends 12–19 ms per frame uploading through the
emulator's GL translator (gfxstream), which is far slower than a phone GPU driver for texture uploads. Where
the GPU is weak (SwiftShader), it is 3–4× faster and the UI never janks. These are emulator measurements; a
phone has to confirm them.

### Rotation, typing, lifecycle

| Check | Baseline | After |
|---|---|---|
| Rotation ×5 (zoomed to 250 %) | 0 reconnects, zoom/pan reset, desktop never reflows | **0 reconnects, 0 auto-reconnects, zoom 250 % and the centred point kept**, picture correct |
| Desktop reflows to the new orientation ("Fit device") | never | Yes on the first rotation: the Display Control resize request makes **xrdp 0.9.24 drop the connection** (it sends a screen update before the reactivation's synchronize PDU, which FreeRDP 3 rejects); FreeRDP's auto-reconnect is back in 0.6–1.9 s with the new size. NexControl then stops asking that server and rescales on later rotations. A Windows server resizes through Display Control without reconnecting — **not verified (no password)** |
| Typing 200 chars, injected keys, soft keyboard shown | 200/200 exact | **200/200 exact** |
| Gboard taps incl. a typo and 2× Backspace (47 taps) | exact | **exact** |
| Ctrl+D as a key combination with the soft keyboard shown | **lost** | **arrives** (remote `cat` ends) |
| Sticky Ctrl (extra keys) + "c" (Gboard) | — | **Ctrl+C arrives** |
| Ctrl+Alt+Del button, then remote modifier state | — | sent; **no modifier left pressed** (X server modifier mask 0) |
| Connection killed on the server (SIGKILL) | — | "Connection lost. Reconnecting… (attempt 1)" over the last picture, **back after ≈1.5 s**, same remote session |
| Server ends the session (logoff) | "Protocol error" | "Session ended" with the server's reason |
| Home, wait 60 s, return | — | **session still connected**, desktop shown immediately, no reconnect |

### Main thread (StrictMode)

Debug builds now run StrictMode (disk and network access on the main thread, leaked closeables, registrations
and activities; logged under the tag `StrictMode`). The first full run found three disk reads on the main
thread: the injected clock loading the time-zone database at start-up (27 ms), the remote-desktop screen
loading the native libraries during its first composition (70 ms) and the first relative-time label reading
the time-zone database (146 ms). After the fixes, a run through app start, home, opening an RDP session,
dragging, showing the soft keyboard and typing, the toolbar menu, rotation, background and return logs
**0 violations**.

## Verification table (from the prompt)

| # | Check | Result | Status |
|---|---|---|---|
| 1 | Drag the mouse cursor across the screen | Local cursor drawn by the render thread in the same frame as the desktop, 3–5 ms per frame, one frame per input event, input → drawn p50 3 ms (SwiftShader) / 15 ms (host GPU); the remote pointer follows with moves coalesced per frame. On screen 35–40 fps (host GPU, limited by `adb` input delivery) and 30 fps (SwiftShader, compositor limit) | **Partly** — emulator only; 60 fps needs real touch input on a phone |
| 2 | Select text by tap-hold-drag; drag a window | Window drag in touch mode works, no lost button-up (unit tests check every press is released, including a second finger landing mid-drag); trackpad tap-then-hold-drag is unit-tested | **Partly** — text selection by tap-hold-drag not run end-to-end (adb cannot inject it reliably) |
| 3 | Two-finger scroll a long web page | Unit-tested: proportional fractional wheel units, both axes, natural/reversed direction | **Not verified end-to-end** — adb injects one pointer only |
| 4 | Pinch-zoom to 300 % and pan | Zoom presets (fit / 1:1 / fill = 250 %) and panning by the cursor at the edges verified; zoom/pan are a GPU redraw, text stays sharp at 1:1 and above; pinch and three-finger pan are unit-tested | **Partly** — real pinch not injectable |
| 5 | Rotate portrait ↔ landscape 5 times | 0 reconnects, zoom kept; reflow once against xrdp (see above), rescale afterwards | **Pass** with the xrdp caveat |
| 6 | Type 200 chars quickly with Gboard incl. emoji and backspaces | ASCII + backspaces exact; emoji (surrogate pairs), CJK composition and autocorrect diffs unit-tested | **Partly** — emoji not typed end-to-end (adb cannot inject them) |
| 7 | Ctrl+C / Ctrl+V, Alt+Tab, Win, Ctrl+Alt+Del from the extra keys | Ctrl+C and Ctrl+Alt+Del sent end-to-end, no stuck modifiers; all combinations unit-tested | **Partly** — Alt+Tab / Win / Ctrl+V not observed on the XFCE desktop |
| 8 | Bluetooth mouse and keyboard | Hover, all buttons, both wheels, captured (relative) mouse, stylus and hardware scancodes (incl. extended keys, numpad, OEM keys) unit-tested | **Not verified** — no physical devices on the emulator |
| 9 | Home → 1 min → return; Wi-Fi ↔ mobile | Background and return verified; a connection drop (server connection killed) auto-reconnects with the overlay | **Partly** — a real Wi-Fi ↔ mobile switch is not possible through `adb reverse` |
| 10 | Compare against baseline | Software GPU: better on every number. Host GPU: same latency, UI idle, fewer frames per second shown than the old full redraws (see above). Typing: Ctrl+D fixed. Rotation: zoom kept and the desktop reflows | **Partly** — host-GPU frame rate not better on the emulator |

No screen videos were recorded: everything ran headless through adb.

## Root causes and fixes

**Mouse lag and imprecision.** Every framebuffer update and every pointer move redrew the whole 10 MB desktop
bitmap on the UI thread (≈13 fps with 96–100 % janky frames on a weak GPU, 15 ms GPU per cursor frame on a
strong one), and the trackpad moved in whole pixels without acceleration. Now the desktop is a GPU texture
that receives only changed rectangles, zoom/pan/cursor are a redraw on a dedicated render thread into a
SurfaceView, pointer moves are coalesced per frame without ever dropping button or wheel events, and the
trackpad accumulates sub-pixel movement with acceleration (RustDesk's trackpad behaviour, reimplemented).

**Rotation.** The session already survived rotation (process-scoped manager), but zoom/pan were reset and the
desktop never followed the orientation. Now zoom and the centred point are kept as fractions across size
changes, "Fit device" asks the server to resize (Display Control, 300 ms debounce) and falls back to scaling
when the server cannot; auto-reconnect is reported back to the UI (FreeRDP does not repeat post-connect after
it), so the session never stays stuck in "Reconnecting".

**Typing.** Plain text was already lossless; the losses were elsewhere: emoji were sent as one UTF-32 value
to a UTF-16 API, key combinations from injected/soft-keyboard key events were dropped while the IME was
open, hardware letter keys went out as Unicode text, and held modifiers were never released on focus loss.
Now text is sent per UTF-16 code unit (surrogate pairs), the IME composing text is diffed so predictions and
corrections never retype, shortcuts arrive as scancodes with their modifiers, physical keys are scancodes as
they happen, and every held key is lifted on focus loss / background.

## Not done / known limits

- **No physical phone**: the numbers above are emulator numbers; real touch input, a real GPU and Bluetooth
  devices are untested.
- **No Windows password**: Display Control resizing, H.264 (GFX AVC420/444 via MediaCodec) and network
  auto-detect (RTT in the statistics) need a Windows/xrdp ≥ 0.10 server; xrdp 0.9.24 sends interleaved bitmaps
  (shown as the codec in the statistics overlay) and no RTT.
- **Multi-monitor switch**: not offered — sessions use a single monitor.
- **Picture-in-picture**: offered from the toolbar's menu (the desktop keeps rendering, input pauses); not
  auto-entered on Home.
