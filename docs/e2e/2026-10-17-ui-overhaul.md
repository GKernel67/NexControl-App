# E2E run – UI/UX overhaul (2026-10-17)

**Build:** debug, commits `22a85f2`…`120728d` on `main` (screens and fixes below). **Device:** emulator `NexE2E`
(Pixel 9 Pro profile, Android API 37.1 `google_apis_playstore` x86_64, 1280×2856, 480 dpi), created clean for this
run; the earlier `Pixel_9_Pro_3` AVD was left untouched because its device PIN from the 2026-10-13 run is unknown.
**SSH test server:** Apache MINA SSHD 2.20.0 on the host, `127.0.0.1:2222`, user `test` / `test`, reached through
`adb reverse tcp:2222 tcp:2222` (see *Infrastructure*). Screenshots: `docs/screenshots/before/` (baseline build,
`fd0329c`) and `docs/screenshots/after/`.

## Automated checks

| Check | Result |
|---|---|
| `./gradlew assembleDebug testDebugUnitTest lintDebug` (baseline, before any change) | PASS |
| Same, after every commit of this work, and after the last fix | PASS |
| New / changed tests | `ConnectionsScreenTest` (Undo via menu and swipe, commit on dismiss, no-results text, FAB label), `ConnectionsViewModelTest` (duplicate keys, deferred delete), `ConnectionEditorScreenTest` (host typing / paste split), `HomeScreenTest` (zero stats, active-sessions card, tiles at 1.5× font), `SecurityUiTest` (onboarding Skip and dots), `NavigationTest` (return to a live session) |
| `connectedDebugAndroidTest` | not run (emulator used for the manual pass) |
| Monkey, 2 000 events, seed 1017 | PASS – no crash, no ANR |

## Scenarios

| # | Scenario | Result | Evidence |
|---|---|---|---|
| 1 | Fresh install → onboarding: dots announce "Page 1 of 4", swipe to page 2, rotation keeps page 2, *Skip* → Home, relaunch skips onboarding | PASS | UI dumps; no crash in `logcat -b crash`. Screenshots impossible (FLAG_SECURE default) |
| 2 | Create SSH connection: typing `test@10.0.2.2:2222` in Host, leaving the field splits user / host / port, name follows host | PASS after D2 fix | `after/editor-new-ssh.png` |
| 3 | Save an empty form: inline errors on name, host, username; focus + keyboard on the first | PASS | `after/editor-validation.png` |
| 4 | Edit with changes → ✕ asks "Discard changes?" | PASS | `after/editor-discard-dialog.png` |
| 5 | Favourite a connection, open Connections / "Add connection" | FAIL on baseline (D1 crash) → PASS | `before/d1-add-connection-crash.png`, `after/connections.png` |
| 6 | Duplicate, new folder, Move to folder (sheet with check), indentation guide | PASS | `after/move-to-folder-sheet.png`, `after/connections-folder.png` |
| 7 | Swipe left → deleted + Undo snackbar; Undo restores; relaunch keeps it | FAIL (D5) → PASS | `after/delete-undo-snackbar.png` |
| 8 | Delete without Undo → gone after the snackbar, and after relaunch | PASS | UI dump, Home count |
| 9 | Search "zzz" → "Nothing matches “zzz” in all connections." + *Clear filters* restores the list | PASS | `after/connections-no-results.png` |
| 10 | Kind picker sheet from the FAB; FAB announced as "New connection" | FAIL (D6) → PASS | `after/kind-picker.png` |
| 11 | Launcher shortcut `add` → Connections with the picker; Back closes it, Back → Home | PASS | UI dumps |
| 12 | SSH unreachable host (10.0.2.2 over the emulator's Wi-Fi) → "Connection timed out" card with checklist, Retry, Close | PASS | `after/ssh-unreachable-timeout.png` |
| 13 | Failed card with the keyboard open: actions reachable | FAIL (D4) → PASS | `after/d4-failed-card-clipped-before-fix.png`, `after/ssh-failed-keyboard.png` |
| 14 | Host key prompt on first connect (fingerprint, *Trust and connect*) | PASS | `after/ssh-hostkey.png` |
| 15 | Wrong password → "Authentication failed" with checklist | PASS | `after/ssh-auth-failed.png` |
| 16 | Correct password → connected, latency chip green | PASS | `after/ssh-connected.png` |
| 17 | Session tabs visible above the terminal | FAIL (D3) → PASS | `after/ssh-connected.png` |
| 18 | Long-press session tab → rename / save / disconnect / close / close all | PASS | `after/ssh-tab-menu.png` |
| 19 | New-session sheet (Quick connect first) | PASS | `after/ssh-new-session-sheet.png` |
| 20 | Back from the terminal keeps the session; Home shows "1 active session" and "SSH sessions: 1" | PASS | `after/home-active-session.png` |
| 21 | "1 active session" bar on Connections → terminal → Back → Connections, session alive | PASS | `after/connections-active-bar.png` |
| 22 | Session ended card (Reconnect / Close) | PASS | `after/ssh-session-ended.png` |
| 23 | Home → launcher → app: session and screen restored | PASS | UI dump |
| 24 | Landscape with the keyboard open | FAIL (D8) → PASS (improved, see note) | `after/ssh-landscape-keyboard.png` |
| 25 | Typed commands reach the shell and output renders | BLOCKED | test server's Windows `cmd.exe` has no PTY and ignores a bare `\r` |
| 26 | Themes: light, dark/AMOLED with amber, palette discs | PASS | `after/settings.png`, `after/settings-amoled-amber.png`, `after/ssh-connecting-dark-amber.png` |
| 27 | Reduce motion on: tab switches, sheets, swipe | PASS | no crash; transitions instant |
| 28 | Font scale 1.5: Home tiles equal, labels readable, nav labels one line | FAIL (D7) → PASS | `after/home-font-1.5x.png` |
| 29 | Expanded layout (2560×1600 @ 320 dpi): list \| pane, ✕, real kind, selected row, empty-pane action | PASS | `after/tablet-connections-empty-pane.png`, `after/tablet-connections-edit-pane.png` |
| 30 | Settings is a tab without Back; Clear history Undo | PASS (Back) / not exercised on device (Undo – covered by code review only) | `after/settings.png` |
| 31 | System Back gesture from the screen edge | PASS | observed while swiping (edge swipe on Connections returned to Home) |
| 32 | Predictive back animation | BLOCKED | `adb` cannot inject a held back gesture; covered on 2026-10-13 |
| 33 | TalkBack | PARTIAL | labels checked in the accessibility tree: kind tiles, "1 active session" + "Return to sessions", "Connect to …", "Page n of 4", latency "… milliseconds, good", FAB (after D6). Spoken focus order not run (TalkBack cannot be driven over adb) |
| 34 | RDP / database / IoT sessions | BLOCKED | no backend in this run; unchanged by this work |

## Defect log

| ID | Expected | Actual | Cause | Fix | Retest |
|---|---|---|---|---|---|
| D1 (baseline, critical) | Favourites listed in their own section | Opening Connections or "Add connection" crashed whenever a favourite existed: `Key "c:<id>" was already used` | the favourite row in the Favourites section and in the tree had the same LazyColumn key | pinned rows keyed `fav:<id>` (`2f4b672`) | PASS + unit test |
| D2 (baseline, high) | Typing `user@host:port` keeps every character | Host became `1.0.2.2` | Gboard commits composed chunks; the "jump > 1 char = paste" heuristic split and rewrote the text under the IME | split only on paste into an empty field or on leaving the field (`4d3b4b9`) | PASS + tests |
| D3 (baseline, high) | Session tabs and search bar visible | Hidden behind the terminal's black background | `TerminalView.onDraw` used `drawColor` unclipped; Compose hosts interop views unclipped | `clipRect` to the view bounds | PASS |
| D4 (new UI, medium) | Failed-session actions reachable | Retry / Close cut off with the keyboard open; card in a card | overlay not scrollable, error panel wrapped in a second surface | scrollable overlay, error panel on its own | PASS |
| D5 (new UI, high) | Undo after a swipe restores the connection | Connection deleted anyway | the row's saveable swipe state came back "dismissed" and deleted again | snap the swipe state to Settled after handling the delete | PASS |
| D6 (library, medium) | FAB announced by TalkBack | "New connection" / "Generate key" FABs had no label in the accessibility tree | Material `ExtendedFloatingActionButton` in this release leaves its text out of the merged node | `NexExtendedFab` (`120728d`) | PASS + test |
| D7 (new UI + baseline, low) | Layout holds at large font | Tiles of different heights, "Add connecti…", nav label "Connection / s" | free-height tiles, two-line ellipsis, unbounded nav label | equal-height rows, auto-sized tile labels, one-line nav labels | PASS + test |
| D8 (baseline, medium) | Terminal usable in landscape with the keyboard | 0 rows visible | app bar + tabs + keyboard filled the short window | chrome folds away in short windows while the IME is up | PASS – about 2 rows remain with Gboard docked |

## Infrastructure notes (not app defects)

- *Hide content in app switcher* defaults to on, so screenshots are black until it is switched off; onboarding
  cannot be screenshotted on a fresh install.
- From this API 37 image the app reaches `10.0.2.2` over `wlan0`, which timed out, while `nc` from `adb shell`
  succeeded; switching to `adb reverse` worked.
- Gboard's stylus tutorial swallowed `adb input text`; disabled with `stylus_handwriting_enabled 0`.
- Docker Desktop was not running, so the linuxserver/openssh-server container was replaced by Apache MINA SSHD.

## Deferred / follow-ups

- Terminal colour-scheme swatches in the editor (palette lives in `feature:ssh`).
- `ListDetailPaneScaffold` for the tablet pane (the Row layout now has the required behaviour).
- RDP / database / IoT session E2E needs backends; "tap = connect" for IoT hubs needs a session screen.
- Landscape terminal with a docked keyboard: offer a floating / one-handed keyboard hint or rely on hardware
  keyboards.
- Re-run TalkBack focus order and predictive-back animation on a physical device.
