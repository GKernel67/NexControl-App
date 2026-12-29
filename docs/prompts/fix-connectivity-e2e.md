# Prompt: make RDP, Web (HTTPS) and SSH actually connect — verified end to end

Paste everything below the line into a coding agent session that runs **on a machine on the same
LAN as the test servers** (or drives a real Android device on that LAN). A cloud sandbox cannot
reach `10.0.0.x`, so it cannot do the end-to-end part of this task.

---

You are a senior Android engineer working on **NexControl** (Kotlin, Jetpack Compose, Material 3,
Hilt, multi-module Gradle: `app`, `core:*`, `feature:*`, `protocol:*`). Three things are broken
for the user today. Fix all three, prove each one works against the user's real servers, and do
not report done until every acceptance check below passes **on a real device or emulator on the
LAN**. "It compiles" and "unit tests pass" are not done.

## Test targets (the user's LAN)

| Kind | Address | What it is |
|---|---|---|
| RDP | `10.0.0.5:13389` | Windows/xrdp RDP server on a **non-default port** |
| Web (HTTPS) | `10.0.0.30:8006` | Web UI; port 8006 is the Proxmox VE default, which serves **HTTPS only, with a self-signed certificate** |
| SSH | `10.0.0.30:22` | OpenSSH server |

Do **not** hard-code these addresses in app code. Pass them to tests as Gradle / instrumentation
arguments (e.g. `-Pnexcontrol.e2e.rdp=10.0.0.5:13389`, `-Pnexcontrol.e2e.web=…`,
`-Pnexcontrol.e2e.ssh=…`, with credentials from environment variables, never committed).

## Step 0 — get the real code and reproduce

1. Make sure you are on the code that is actually installed on the user's phone. The GitHub branch
   `claude/nexcontrol-android-app-3nbg8i` has **no Web/HTTP connection type at all** and RDP there
   is only an NTLM helper (`protocol/rdp/.../nla/Ntlm.kt`, `io/Der.kt`, `io/ByteIo.kt`). If the
   build on the phone has a Web feature or an RDP "coming soon" button, that code is somewhere
   else: find it (other branches, local uncommitted work) before changing anything. If you can't
   find it, stop and ask the user to push it.
2. Build and install the debug app, create the three connections above, and reproduce each failure.
   Capture `adb logcat` for each attempt. Write down the exact error for each one before you fix it.

## Issue 1 — RDP: "Connect" is disabled ("feature is yet to come")

Goal: tapping an RDP connection opens a working remote desktop session.

Requirements:

- **Do not write an RDP stack from scratch.** The repo only has NTLM. A full client needs X.224,
  MCS/GCC, TLS/CredSSP (NLA), capability exchange, bitmap codecs (RemoteFX/planar/interleaved),
  input PDUs and virtual channels. Integrate a maintained engine instead:
  - **FreeRDP** (Apache-2.0; `libfreerdp` + its Android JNI layer used by aFreeRDP), or
  - **IronRDP** (Rust, MIT/Apache-2.0) through JNI/UniFFI.
  Pick one, justify it in the commit message, add its licence under `licenses/` and in
  `LicensesScreen`, and build the native libraries for `arm64-v8a`, `armeabi-v7a` and `x86_64`
  (emulator) as part of the Gradle build or as checked-in prebuilt AARs with a reproducible script.
- Create `protocol:rdp` engine wrapper + `feature:rdp` module mirroring `feature:ssh`:
  `RdpSessionManager`, `RdpViewModel`, `RdpScreen` (a `SurfaceView`/`TextureView` rendering the
  framebuffer), navigation route `RdpDestination(connectionId)`, and wire `ConnectionRouter.open`
  (`app/.../navigation/NexNavigation.kt`) so `ConnectionKind.RDP` goes to it instead of the editor.
  Remove every "coming soon / yet to come" placeholder for RDP.
- Honour every field in `RdpConfig` (`core/model/.../RdpModels.kt`): **custom port** (13389 must
  work), username, domain, credential or "ask every time" (show a password prompt like SSH does),
  resolution (Fit device / fixed), colour depth, security (Negotiate / NLA / TLS), clipboard,
  audio, performance flags, input mode, connect timeout.
- **Server certificate:** RDP servers almost always present a self-signed certificate. Show a
  trust prompt (subject, issuer, validity, SHA-256 fingerprint) on first connect, store the pin in
  the same store as SSH known hosts (`feature/settings/.../security/KnownHostsScreen.kt` should list
  it), and show a "certificate changed" warning that requires typed confirmation, exactly like
  `HostKeyRequest.Changed` in `feature/ssh/.../ui/SshDialogs.kt`. Never silently ignore cert errors.
- Session UX: touch mode (tap = click, long-press = right click, two-finger scroll, pinch-zoom +
  pan) and mouse/trackpad mode, on-screen keyboard with an extra-keys row (Ctrl, Alt, Win, Esc,
  Tab, F1–F12, Ctrl+Alt+Del), clipboard sync, rotation/resize handling, reconnect after network
  drop, a foreground service keeping the session alive in the background (like SSH), and clear
  state overlays (Connecting / Authenticating / Disconnected with Reconnect).
- Errors must be actionable: wrong password, NLA required/not supported, host unreachable,
  connection refused, timeout, certificate rejected — each with its own message, not a generic
  failure.
- "Test connection" in the editor must do a real RDP negotiation (X.224 connection request /
  confirm and report the selected security protocol), not just a TCP connect.

## Issue 2 — Web page won't open: "certificate couldn't be verified"

`https://10.0.0.30:8006` uses a self-signed certificate, so Android's default trust store
rejects it. The fix is **user-approved certificate pinning (trust on first use)**, not turning TLS
verification off.

Requirements:

- Find where the web page is loaded (WebView `WebViewClient` and any OkHttp/HttpURLConnection
  "test"/favicon/status calls). In `onReceivedSslError`, and in a custom `X509TrustManager` for
  HTTP clients:
  1. If the leaf certificate's SHA-256 fingerprint matches a pin stored for this `host:port`,
     proceed.
  2. Otherwise show a trust dialog (subject, issuer, SANs, validity dates, SHA-256 fingerprint,
     and the specific error: untrusted issuer / hostname mismatch / expired). "Trust this
     certificate" stores the pin and reloads; "Cancel" shows an error page with a retry button.
  3. If a pin exists but the certificate is **different**, show the changed-certificate warning
     with typed confirmation (same pattern as the SSH changed-host-key dialog).
  4. Never call `handler.proceed()` without a matching pin. Never install a trust-all
     `TrustManager` or `HostnameVerifier`. No `android:usesCleartextTraffic="true"` app-wide.
- Store pins in the existing encrypted known-hosts store, show them in Known hosts settings with a
  "Forget" action, and include them in backup/restore.
- Scheme handling: if the user types `10.0.0.30:8006` without a scheme, try `https://` first;
  only fall back to `http://` if the server does not speak TLS, and show a "Not secure" chip in the
  toolbar. Allow cleartext only for that connection (per-connection opt-in), not globally.
- Proxmox and similar admin UIs need: JavaScript, DOM storage, cookies (including
  `CookieManager.setAcceptThirdPartyCookies(webView, true)`), **WebSockets** (the noVNC / xterm.js
  console runs over `wss://` to the same self-signed host — the pin must cover it), file
  download/upload (`DownloadListener`, `onShowFileChooser`), and popups for the console
  (`onCreateWindow`). Verify the Proxmox login, dashboard, and a VM/LXC console all work.
- Browser chrome: back/forward, reload, stop, progress bar, URL + lock/"not secure" indicator,
  open in external browser, and Android back navigates WebView history before leaving the screen.
- If a certificate error interrupts a page, show a proper in-app error page — never a blank screen.

## Issue 3 — SSH regression check (`10.0.0.30:22`)

SSH already exists (`feature/ssh`, `protocol/ssh`). Prove it still works after your changes:
host-key prompt on first connect, password and key auth, "ask every time", typing, `top`/`htop`
rendering, resize, copy/paste, disconnect/reconnect, and background keep-alive.

## Cross-cutting: LAN access on new Android versions

The app compiles against API 37. Newer Android releases add **local network access protection**
for apps that target them (an `ACCESS_LOCAL_NETWORK`-style runtime permission). If it isn't
declared and granted, every connection to `192.168.x.x` fails, whatever the protocol. Check the
current Android docs for the exact permission name and the targetSdk it applies to, declare it,
request it in context the first time the user connects to a private address (with a clear
explanation), and show an actionable error with a "Grant permission" button if it was denied. Do
this before you blame any protocol code.

Also check: `INTERNET` permission, Private DNS / VPN interference (the Home screen already shows a
VPN banner), and that connection errors name the real cause (`EHOSTUNREACH`, `ECONNREFUSED`,
timeout, TLS, auth).

## Navigation and UX while you're here

- Tapping a connection = connect, for **every** kind. Edit lives in the overflow / long-press menu.
- No disabled buttons without a reason. No "coming soon" anywhere for features that ship in this
  change.
- "Add connection" asks which kind (SSH / RDP / Database / Web / IoT) before showing the form; the
  host field accepts `host:port` and `scheme://host:port` and splits them.
- Credential choice: "Ask every time" is a **checkbox** under the password field, not a dropdown
  option (see `docs/prompts/ui-ux-overhaul.md` for the full UI brief).

## Verification — required before you say "done"

Automated (runs in CI without the LAN):

- **SSH:** JVM integration test against an in-process Apache MINA SSHD server: host key prompt,
  password auth, key auth, wrong password.
- **Web/TLS:** OkHttp `MockWebServer` with a self-signed `HeldCertificate`: first visit → trust
  prompt; trusted → loads; certificate swapped → changed-cert warning; no pin → never proceeds.
  Robolectric/Compose test for the trust dialog.
- **RDP:** unit tests for config → engine parameter mapping (port, security, resolution), and an
  integration test against `xrdp` in Docker or FreeRDP's test server if the CI runner supports it.
- Existing `./gradlew assembleDebug testDebugUnitTest lintDebug` stays green; update tests that
  assert old behaviour; never skip or delete a test.

End to end (on a device/emulator on the user's LAN, using the Gradle properties above):

| # | Steps | Expected |
|---|---|---|
| 1 | Add RDP `10.0.0.5:13389`, user + password, tap it | Certificate prompt → Trust → desktop renders within the connect timeout; mouse, keyboard, Ctrl+Alt+Del and clipboard work |
| 2 | Disconnect and reconnect RDP | No certificate prompt the second time; session resumes |
| 3 | RDP with wrong password | Clear "wrong username or password" error, Retry works |
| 4 | Add Web `10.0.0.30:8006` (no scheme), tap it | Opens over HTTPS, certificate prompt shows fingerprint → Trust → Proxmox login page loads |
| 5 | Log in to Proxmox, open a VM/LXC console | Dashboard works, console (WebSocket) connects |
| 6 | Kill and reopen the app, open the Web connection again | Loads directly, no prompt, still trusted |
| 7 | Settings → Known hosts → Forget the 8006 pin, reopen | Prompt shows again |
| 8 | Add SSH `10.0.0.30:22`, tap it | Host-key prompt → shell; `htop` renders; resize OK |
| 9 | Deny the local-network permission, try any LAN connection | Actionable error with a "Grant permission" button, not a generic failure |
| 10 | Turn Wi-Fi off, connect to each | "Host unreachable / no network" error, Retry after Wi-Fi returns works |

For every row record pass/fail and attach a screenshot (`adb exec-out screencap -p`) plus the
relevant `logcat` lines in `docs/e2e/<date>.md`. If any row fails, fix it and re-run the whole
table. Report results honestly: list anything that does not pass and why.

## Deliverables

1. Small, focused commits (RDP engine integration, RDP feature, certificate pinning, web view
   fixes, local network permission, navigation/UX, tests), each building and passing tests.
2. `docs/e2e/<date>.md` with the filled-in table and screenshots.
3. A short summary: what was broken, the root cause of each issue, what changed, and anything
   deferred.
