# Prompt: RDP session UX overhaul, modelled on RustDesk's mobile client

Paste everything below the line into a coding agent session opened on the NexControl repository,
on a machine that can reach the test RDP server (`10.0.0.5:13389`) and has an Android device or
emulator attached.

---

You are a senior Android engineer specialising in remote-desktop clients. NexControl (Kotlin,
Jetpack Compose, Material 3, Hilt, multi-module Gradle) has an RDP session screen that connects
but feels bad: **mouse movement is laggy and imprecise, rotating the phone breaks or resets the
session, and typing is slow, drops keys or repeats them.** Rebuild the RDP **session experience**
so it is as smooth as RustDesk's Android client, using RustDesk
(https://github.com/rustdesk/rustdesk) as the reference for interaction design.

## Read this first: what RustDesk can and cannot be used for

1. **RustDesk is not an RDP client.** It uses its own protocol, and the remote machine must run the
   RustDesk agent. It cannot talk to a Windows/xrdp RDP server such as `10.0.0.5:13389`. So
   RustDesk is the **UX reference** here. The RDP **protocol engine** stays an RDP library:
   IronRDP (Rust, MIT/Apache-2.0) or FreeRDP (Apache-2.0). Use whichever the project already
   uses. If there is none yet, prefer IronRDP, because it fits a Rust/JNI toolchain.
2. **RustDesk is licensed AGPL-3.0.** Copying its source (Dart, Rust or otherwise) into NexControl
   would put the whole app under AGPL-3.0. Unless the user explicitly confirms they accept that,
   **do not copy RustDesk code.** Read it to understand the behaviour, then write your own
   implementation. That is a clean-room reimplementation of the ideas: gesture mapping, cursor
   model, toolbar, keyboard handling. Note in each commit message which RustDesk behaviour it
   reproduces, without pasting its code.
3. Places in RustDesk worth studying (verify the paths in the current tree; they move):
   - the mobile remote page (`flutter/lib/mobile/pages/remote_page.dart`), for the session screen,
     toolbar and keyboard
   - gesture handling (`flutter/lib/common/widgets/gestures.dart` and the input model in
     `flutter/lib/models/input_model.dart`), for the touch and mouse modes
   - the canvas and cursor models (`flutter/lib/models/model.dart`), for zoom, pan and the local
     cursor

## Step 0: find the code and measure the problems

- Locate the current RDP feature (session screen, view model, engine bindings). If it is not in the
  checked-out branch, look at other branches and stop to ask the user if you can't find it. Don't
  rebuild something that already exists elsewhere.
- Before changing anything, measure on a real device against `10.0.0.5:13389`:
  - input-to-photon latency for a mouse move (screen-record at 60 fps and count frames from finger
    movement to remote cursor movement)
  - frames per second while dragging a window
  - whether rotation drops the connection
  - how many characters arrive correctly when typing a 200-character paragraph fast with Gboard
    Put the numbers in `docs/rdp-ux/baseline.md`. You will compare against them at the end.

## 1. Rendering pipeline (the root cause of most "not smooth" complaints)

- Render into a `SurfaceView` (or `TextureView` if you need Compose transforms), never by making
  a new `ImageBitmap` per frame in Compose. The framebuffer lives off the main thread. Apply
  dirty-rectangle updates only, and post to the surface timed by `Choreographer`.
- Negotiate the best codec the server offers. Prefer RDP GFX with H.264/AVC420 or AVC444, decoded by
  **hardware `MediaCodec`** straight to the surface. Fall back to RemoteFX, then planar or
  interleaved bitmaps. Log the codec you chose.
- Zoom and pan are transforms on the surface (a GPU matrix) and must not trigger re-decoding.
  Pinch-zoom should hold 60 fps.
- Do network I/O, decoding and input encoding on dedicated threads or coroutines. Nothing blocking
  may run on the main thread (enable StrictMode in debug builds and fix every violation).

## 2. Mouse and touch: two modes, like RustDesk

Offer **Touch mode** and **Mouse (trackpad) mode**. Switch between them from the floating toolbar,
remember the choice per connection (`RdpConfig.defaultInputMode`), and use the same gesture
vocabulary as RustDesk.

**Mouse/trackpad mode** (default on phones):
- A **local cursor** is drawn by the client and moves *relatively* when the finger drags anywhere
  on the screen. It needs acceleration that you tune, and sub-pixel accumulation so slow drags
  stay precise.
- Draw the cursor locally at once, at display refresh rate, then send the position to the server.
  Use the server's pointer shape (Pointer Update PDUs: colour, large or new pointer) so it looks
  right. This hides network latency and is the single biggest smoothness win.
- Gestures:
  - one-finger tap = left click
  - two-finger tap = right click
  - tap then hold and drag = left drag (selecting text, moving windows)
  - two-finger drag = scroll, with smooth fractional wheel deltas, not one notch per event
  - pinch = zoom
  - three-finger drag = pan the zoomed view
- When the cursor reaches the edge of a zoomed view, auto-pan the viewport.

**Touch mode**:
- The finger is the pointer (absolute position).
- tap = click, long-press = right-click (with a haptic tick), drag = left-drag, two-finger drag =
  scroll, pinch = zoom.

**Both modes**:
- Combine pointer-move events into at most one per display frame. Always send the final position,
  and never drop button down/up events.
- Support a physical mouse or trackpad over Bluetooth/USB: hover, right and middle buttons,
  horizontal and vertical wheel, and pointer capture (`requestPointerCapture`) for relative
  movement in games/CAD.
- Support stylus input (pressure ignored, hover moves the cursor).
- The gesture mapping must be unit-tested: feed recorded `MotionEvent` sequences in and check the
  RDP input PDUs that come out.

## 3. Keyboard: fast, lossless typing

- Do not route typing through a Compose `TextField`. Use a custom `InputConnection` on the session
  view, the same approach as `feature/ssh/.../terminal/TerminalInputConnection.kt`:
  - `commitText` → **Unicode keyboard events** (TS_UNICODE_KEYBOARD_EVENT), one per code point,
    with surrogate pairs and emoji handled
  - composing text (Gboard predictions, CJK IMEs) → send only the committed difference, never the
    whole composing buffer again (this causes the doubled/dropped characters)
  - `deleteSurroundingText` → the right number of Backspace scancodes
  - Enter, Tab and arrow keys → **scancodes**, not Unicode
- Send hardware keyboard keys (`KeyEvent`) as **scancodes** with the right extended flag. Track
  modifier state correctly so Ctrl or Alt never stays stuck after focus loss. Release all held
  keys when the app goes to the background.
- Add an **extra-keys bar** above the soft keyboard, like RustDesk's: Esc, Tab, Ctrl, Alt, Win,
  Shift (sticky on tap, locked on double-tap), arrows, Home/End, PgUp/PgDn, Del, F1–F12 on a
  second page, and a Ctrl+Alt+Del button. It reuses the look of the SSH `ExtraKeysBar`.
- Show and hide the keyboard from the toolbar. The remote view stays visible above the IME (resize
  the viewport or pan so the remote caret stays in view, and handle `WindowInsets.ime`).
- Measure it: typing 200 characters fast must arrive with **zero loss, duplication or reordering**,
  and each key must reach the server within one network round-trip.

## 4. Rotation, resize and lifecycle

- **Rotation must never reconnect.** The session belongs to a process-scoped `RdpSessionManager`,
  kept alive by a foreground service like SSH's keep-alive service, not to the Activity or the
  composable. The surface re-attaches after a configuration change.
- With **Resolution = Fit device**, use the Display Control virtual channel (MS-RDPEDISP) to tell
  the server the new size and orientation after rotation, debounced by about 300 ms, so the remote
  desktop reflows to portrait or landscape. If the server doesn't support it, keep the remote size
  and letterbox/scale it with the current zoom and pan preserved.
- With a fixed resolution, rotation only changes the scaling.
- Offer an orientation lock in the toolbar (Auto / Portrait / Landscape) and an immersive
  full-screen mode that hides the system bars, with an edge swipe to bring them back.
- Handle display cutouts, foldables (fold/unfold = resize, see above), split-screen and
  picture-in-picture (keep rendering, pause input).
- Going to the background keeps the connection alive for the configured time. Coming back
  restores the view instantly, without a reconnect. After a network change (Wi-Fi to mobile),
  reconnect automatically using RDP auto-reconnect cookies, with a "Reconnecting…" overlay.

## 5. Session chrome (RustDesk-style floating toolbar)

- A small draggable, collapsible floating toolbar instead of an app bar. It holds: keyboard, input
  mode (Touch/Mouse), extra keys, zoom (fit / 1:1 / fill), orientation, clipboard, Ctrl+Alt+Del,
  multi-monitor switch (if the server has several), stats overlay, and disconnect.
- The stats overlay (toggle) shows: round-trip time, fps, codec, bandwidth, resolution.
- A connection-quality indicator, and a "low bandwidth" mode that lowers colour depth and turns off
  wallpaper and animations on the fly.
- Two-way clipboard sync (text first), with a toggle and a toast when remote text is copied.
- Every control has a content description and a 48 dp touch target. Respect `LocalReducedMotion`.

## 6. Settings that map to RdpConfig

Make sure the editor and the session respect `RdpConfig` (`core/model/.../RdpModels.kt`):
resolution, colour depth, security (Negotiate/NLA/TLS), clipboard, audio, performance flags,
default input mode and connect timeout. Add any new settings (cursor speed, natural scrolling,
orientation lock, codec preference) to the model with defaults and a database migration.

## 7. Verification (required before you report done)

Automated:
- Unit tests:
  - gesture → RDP input PDU mapping, for both modes and every gesture above
  - IME → keyboard events: Gboard composing sequences, emoji, backspace, CJK
  - scancode table
  - coalescing of move events, without dropping button events
- Robolectric/Compose tests for the toolbar, the extra-keys bar and the mode switching.
- A config-change test: recreating the activity keeps the same session object and does not
  reconnect.
- `./gradlew assembleDebug testDebugUnitTest lintDebug` is green. Never skip or delete tests.

On a real phone against `10.0.0.5:13389` (record a screen video for each):

| # | Check | Pass criteria |
|---|---|---|
| 1 | Drag the mouse cursor across the screen | Local cursor follows at 60 fps; remote catches up with no jumps |
| 2 | Select text by tap-hold-drag; drag a window | Smooth, no lost button-up, no accidental clicks |
| 3 | Two-finger scroll a long web page | Smooth, proportional, in both directions |
| 4 | Pinch-zoom to 300% and pan | 60 fps, image stays sharp, cursor auto-pans at the edges |
| 5 | Rotate portrait ↔ landscape 5 times | No reconnect; desktop reflows (Fit device) or rescales; zoom kept |
| 6 | Type a 200-char paragraph quickly with Gboard, including emoji and backspaces | Exactly what you typed, no doubles or drops |
| 7 | Ctrl+C / Ctrl+V, Alt+Tab, Win key, Ctrl+Alt+Del from the extra-keys bar | All work; no stuck modifiers afterwards |
| 8 | Bluetooth mouse and keyboard | Hover, right-click, wheel and shortcuts work |
| 9 | Home → wait 1 min → return; switch Wi-Fi ↔ mobile | Session still there; auto-reconnect with overlay |
| 10 | Compare against baseline | Latency, fps and typing accuracy all better than `baseline.md` |

Write the results, numbers and video links in `docs/rdp-ux/results.md`. If any row fails, fix it
and re-run the whole table. Report honestly what does not pass.

## Deliverables

1. Small, focused commits (rendering pipeline, local cursor, gesture modes, keyboard/IME,
   rotation/lifecycle, toolbar, settings, tests). Each one builds and passes tests.
2. `docs/rdp-ux/baseline.md` and `docs/rdp-ux/results.md`.
3. A licence note in the summary confirming no RustDesk (AGPL) code was copied. Or, if the user
   approved AGPL, which files were taken and the licence changes made.
4. A summary of the root cause for each of the user's three complaints (mouse, rotation, typing)
   and how it was fixed.
