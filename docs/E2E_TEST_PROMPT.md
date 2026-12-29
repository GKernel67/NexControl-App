# NexControl – End-to-End Test Prompt

Paste everything below the line into a Claude Code session (or give it to a QA engineer).

---

You are a QA engineer running an end-to-end test of **NexControl** (package `com.nexcontrol.android`, minSdk 26, versionName 0.1.0), an Android app for managing and controlling remote systems over SSH, RDP, SQL and IoT protocols.

## Setup
1. Build: `./gradlew :app:assembleDebug` (needs JDK 25 toolchain; Gradle auto-downloads it).
2. Install on an emulator (API 26, and API 34+) or a device: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
3. Start a local SSH test server (e.g. `docker run -p 2222:2222 -e USER_NAME=test -e USER_PASSWORD=test -e PASSWORD_ACCESS=true lscr.io/linuxserver/openssh-server`). From the emulator, the host is `10.0.2.2`.
4. Capture logs throughout: `adb logcat -s AndroidRuntime:E System.err:W` and screenshots (`adb exec-out screencap -p`) at every step.
5. Emulator pitfalls (seen on API 37 images):
   - *Hide content in app switcher* is on by default and makes every screenshot black (FLAG_SECURE). Turn it off
     in Settings after onboarding when you need screenshots; onboarding itself cannot be captured on a fresh install.
   - If `10.0.2.2` times out from the app while `nc 10.0.2.2 2222` works from `adb shell`, the image routes the
     app over its virtual Wi-Fi; use `adb reverse tcp:2222 tcp:2222` and connect to `127.0.0.1:2222` instead.
   - Gboard may open a "Try out your stylus" tutorial that swallows `adb shell input text`; cancel it and run
     `adb shell settings put secure stylus_handwriting_enabled 0`.
   - Horizontal `input swipe` gestures that start within ~150 px of the right edge are taken as system Back;
     swipe rows from the middle of the screen. Close the keyboard first, or Gboard reads the swipe as glide typing.
   - Without Docker, a throwaway SSH server: Apache MINA SSHD (already a test dependency) on `127.0.0.1:2222`
     with a test/test password. On Windows its shell is `cmd.exe` without a PTY: login, host key, latency and
     session UI can be verified, but typed commands are not executed (Enter sends `
`).
6. Run automated suites first and record results:
   - `./gradlew test` (unit tests, all modules)
   - `./gradlew :app:connectedDebugAndroidTest` (Android UI tests)
   - `./gradlew lint`

## Test scenarios
For each, report PASS / FAIL / BLOCKED with evidence (screenshot or log line). Do not stop at the first failure.

**1. Onboarding & first launch** – Fresh install shows onboarding; every page is reachable, skip and finish work, it never reappears after completion, and no crash on rotation mid-flow.

**2. Lock screen / security** – Enable app lock in Settings; background and reopen the app → lock screen appears; wrong credential rejected; correct credential unlocks; biometric prompt appears when available. Screenshots of the app in Recents should be blocked/obscured if that setting exists. Stored credentials must not appear in logcat.

**3. Connection manager (CRUD)** – Create SSH connection (host `10.0.2.2`, port 2222, user/password). Validate form: empty host, invalid port (0, 65536, text), duplicate name. Edit, duplicate, delete (with undo/confirm), favorite. Repeat creation for RDP, SQL and IoT types and confirm type-specific fields. Kill and relaunch the app → all data persists.

**4. Dashboard & search** – Dashboard lists connections/recents/status; tapping opens the right session. Search filters by name, host and tag; empty-result state is shown; clearing search restores the list.

**5. SSH session** – Connect with password auth; verify host-key trust prompt on first connect and a warning on key change. Run `ls`, `echo $TERM`, `top`, `vim`, `htop` and check rendering, colors, cursor and scrollback. Test special keys (Ctrl+C, Tab, Esc, arrows, Ctrl+D), paste, text selection/copy, font size, command suggestions. Test wrong password and unreachable host (error message, no hang beyond timeout). Open multiple sessions and switch between them; close one.

**6. Keep-alive / lifecycle** – With an SSH session open: press Home, wait 2+ minutes, return → session still alive and foreground-service notification visible. Rotate, toggle dark mode, change language/font scale, toggle airplane mode on/off (reconnect behavior or clear error). Swipe app away and confirm the service/notification is cleaned up.

**7. Other protocols** – RDP (NTLM auth against a test Windows host or xrdp), SQL (e.g. Postgres/MySQL container: connect, run SELECT, view results, handle bad SQL), IoT (e.g. MQTT/HTTP broker: connect, publish/subscribe or read state). If no backend is available, mark BLOCKED and verify error handling instead.

**8. Settings** – Every setting toggles and persists across restart: theme (light/dark/system), terminal font/size, security options, cleartext policy (plain HTTP should be blocked unless explicitly allowed by the app's policy). Any export/import or clear-data option works.

**9. App shortcuts & deep links** – Long-press launcher icon; shortcut action `com.nexcontrol.action.SHORTCUT` opens the intended connection (and respects the lock screen).

**10. Robustness** – Monkey test: `adb shell monkey -p com.nexcontrol.android --throttle 100 -v 2000`; no ANR/crash. Check back-navigation from every screen, small screen (320dp) and tablet layouts, TalkBack labels on main controls, and large font scale.

**11. UI overhaul (October 2026)** – Design system and the screens it changed:
- *Onboarding*: stepper dots announce "Page n of 4"; pages swipe; *Skip* in the top bar finishes from any page; the
  page survives rotation; the first-connection page offers SSH / RDP / Database cards.
- *Home*: greeting hero with network chip (Wi-Fi / mobile / VPN / offline); quick actions are a 3-column grid of
  equal tiles (also at 1.5× font scale); zero stats collapse to "Nothing running right now"; favourites are
  horizontal cards with a connect button; recents are grouped under Today / Yesterday / date.
- *Active sessions*: with a live session, Home shows "N active sessions" and every other tab shows the same bar
  above the navigation; it returns to the session, and Back from the terminal does not end the session.
- *Connections*: favourite connections listed twice must not crash; swipe right toggles favourite; swipe left (and
  menu → Delete) deletes with an Undo snackbar – Undo restores, timing out deletes for good (check after relaunch);
  Move to folder is a sheet with a check on the current folder; nested folders show indentation guides; a search
  with no match says what was searched and offers *Clear filters*; the FAB is announced as "New connection".
- *Editor*: typing `user@host:port` in Host keeps the text while typing and splits it into user / host / port when
  leaving the field; pasting it into an empty field splits at once; saving an empty form shows inline errors and
  focuses the first one; leaving with changes asks "Discard changes?".
- *SSH terminal*: latency chip (green / amber / red); session tabs visible above the terminal; long-press a tab for
  rename / duplicate / disconnect / close / close all; overflow has an A−/A+ size stepper and full screen; the
  connecting / ended / failed card is centred and its actions stay reachable with the keyboard open; in landscape
  with the keyboard open the app bar and tabs fold away.
- *Settings*: no Back arrow (it is a tab); theme as four preview cards, palette as colour discs, lock timeout as
  chips; *Clear command history* offers Undo.
- *Tablet / expanded*: list | editor panes; editing passes the connection's kind; the selected row is
  highlighted; the pane closes with ✕; the empty pane offers *New connection*.
- Light, dark and AMOLED with each palette; *Reduce motion* removes animations without breaking navigation.

**12. Home Assistant (IoT)** – Run Home Assistant with demo entities (never a production instance):
`docker run -d --name ha-e2e -p 8123:8123 -v "$PWD/ha-config:/config" ghcr.io/home-assistant/home-assistant:stable`
with `ha-config/configuration.yaml` containing `default_config:` and `demo:`. Onboard it and create a long-lived
token (UI, or the onboarding HTTP API + `auth/long_lived_access_token` over the websocket). From the emulator use
`adb reverse tcp:8123 tcp:8123` and host `127.0.0.1`. For TLS, put a self-signed TLS terminator in front (any
TLS-to-TCP forwarder on another port) and enable *Use TLS* on the hub. Cover:
- Devices (empty) → *Add Home Assistant hub*: Home Assistant / 8123 preselected; *Test connection* with a wrong
  token (auth error), the right one ("Home Assistant <version>"), a closed port (refused), a public host over HTTP
  (unencrypted connection blocked), a self-signed TLS endpoint (certificate not trusted).
- Hub screen: entities by area; assign an area to a device in Home Assistant while the screen is open – the
  section appears at the top without reconnecting; filters and search; latency chip.
- Tap a light (state changes in Home Assistant), change it in Home Assistant (the tile follows), brightness /
  colour / colour temperature in the sheet, climate mode and target temperature, cover open / position, lock
  (unlock from the tile asks first), media, scene.
- *Add to my devices*: room from the area, live state on Devices and Home, power switch, favourite on Home opens
  the hub with the device's sheet; "N active sessions" while the hub is connected.
- Stop the container: "reconnecting (attempt n)"; start it: the hub recovers by itself.
- Self-signed TLS: untrusted-certificate card shows the same SHA-256 as `openssl x509 -fingerprint -sha256`;
  *Trust and connect*; *Open Home Assistant dashboard* loads without a second prompt.
- The token never appears in `logcat` from the app (adbd logs `adb shell input text` – type it another way or
  ignore adbd lines).

## Deliverable
A report with: environment (device/API/build), table of scenarios with PASS/FAIL/BLOCKED, each defect with repro steps, expected vs actual, severity, and log/screenshot evidence, plus automated test/lint summary. End the report with the tested APK path:

`app\build\outputs\apk\debug\app-debug.apk`
