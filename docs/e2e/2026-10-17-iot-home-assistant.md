# E2E run – Home Assistant IoT (2026-10-17)

**Build:** debug, commits `2aecbb2` (protocol), `71177e7` (feature), `71ef120` (fixes). **Device:** emulator
`NexE2E` (Pixel 9 Pro profile, API 37.1, x86_64). **Server:** Home Assistant **2026.10.2** in Docker
(`ghcr.io/home-assistant/home-assistant:stable`, `default_config` + `demo`, 122 entities, 40 domains), onboarded
by script with a throwaway `e2e` user and a 30-day long-lived token; reached as `127.0.0.1:8123` through
`adb reverse`. **TLS:** a Node TLS-to-TCP forwarder on `127.0.0.1:8443` with a self-signed certificate
(`CN=NexControl E2E HA`, SAN `IP:127.0.0.1`), because the container ignored the YAML `http: ssl_*` keys.
Screenshots: `docs/screenshots/iot/`.

## Automated checks

| Check | Result |
|---|---|
| `./gradlew assembleDebug testDebugUnitTest :protocol:iot:test lintDebug` after each commit | PASS |
| `protocol:iot` tests (fake HA on MockWebServer websockets): auth, bad token, coalesced arrays, servers < 2022.4, typed HA errors, reconnect + resubscribe; entity helpers, compressed diffs, mapper | PASS (12) |
| `feature:iot` session manager: connect, `SessionRegistry`, import + live device state, command, cleartext block, missing / wrong token, live area change + first ping | PASS (4) |
| `NavigationTest`: hub tap = connect, MQTT → details, sessions bar → hub, device → hub with entity, Devices quick action and shortcut | PASS |
| Monkey, 2 000 events, seed 2017 | PASS – no crash, no ANR |

## Scenarios

| # | Scenario | Result | Evidence |
|---|---|---|---|
| 1 | Devices with nothing imported: empty state + *Add Home Assistant hub* | PASS | `devices-empty.png` |
| 2 | Add hub form: Home Assistant / 8123 / token field preselected | FAIL (I1, I2) → PASS | `i1-editor-mqtt-default-before-fix.png` |
| 3 | *Test connection*: wrong token → "Authentication failed"; right token → "Reachable in 100 ms (Home Assistant 2026.10.2)"; port 8124 → "The server refused the connection"; `ha.example.com` over HTTP → "Unencrypted connection blocked"; self-signed TLS → "Certificate not trusted" | PASS | `hub-editor-test-ok.png`, `hub-editor-cleartext.png` |
| 4 | Save → Devices lists the hub; tap → hub screen connected, 122 entities, latency chip | PASS (after I3) | `hub-connected.png` |
| 5 | Areas: assign device areas in HA while the hub screen is open → sections appear at the top, no reconnect | FAIL (I6, I7) → PASS | `hub-areas.png` |
| 6 | Tap Bed Light → HA `on`, brightness 180; turn off from HA → tile shows Off | PASS | REST `/api/states` before/after |
| 7 | Light sheet: brightness slider at ~25 % → HA brightness 65; red preset → HA `rgb_color [255, 59, 48]`; colour temperature in hs mode | PASS; FAIL (I8) → PASS | `entity-sheet-light.png` |
| 8 | Climate: HVAC mode chips (Ecobee → `cool`); Hvac target + → 21 → 21.5; unit shown | PASS (unit fixed) | `entity-sheet-climate.png` |
| 9 | Lock: tile tap on a locked door | FAIL (I9: unlocked without asking) → PASS: asks; Cancel keeps it locked; Unlock → `unlocked` | `lock-unlock-confirm.png` |
| 10 | Cover tile tap: Kitchen Window `closed` → `open` | PASS | REST |
| 11 | *Add to my devices* → Devices: Kitchen room, Online, power switch turns HA light off; favourite → Home → hub with the sheet open | PASS | `devices.png`, `home-favourite-device.png` |
| 12 | Home "1 active session" while the hub is connected | PASS | UI dump |
| 13 | `docker stop` → "Connection lost – reconnecting (attempt 3)…" + Reconnecting state; `docker start` → recovers | PASS | `hub-reconnecting.png` |
| 14 | Self-signed TLS hub: untrusted-certificate card; fingerprint `SHA256:qYKeQdVxwPv3hQ+1gczZiIQYXiYF9wuQb+zXHAwsEWo` equals `openssl x509 -fingerprint -sha256`; *Trust and connect* → connected | PASS | `hub-untrusted-certificate.png`, `hub-tls-connected.png` |
| 15 | *Open Home Assistant dashboard* over the pinned TLS: login page, no second prompt | PASS | `hub-dashboard-web.png` |
| 16 | Dark theme | PASS | `hub-dark.png` |
| 17 | Token never logged by the app | PASS – 0 app lines; 2 `adbd` lines are the harness's own `adb shell input text` | `logcat` grep |
| 18 | StrictMode on the main thread | FAIL (I10) → PASS (0) | `logcat` |
| 19 | OAuth login, Device Controls, widgets | NOT DONE (optional phases) | — |
| 20 | TalkBack spoken order, 1.5× font, tablet layout of the new screens | NOT RUN in this pass; labels checked in the accessibility tree (tiles, "Power, <device>", unlock dialog) | UI dumps |

## Defect log

| ID | Expected | Actual | Cause | Fix | Retest |
|---|---|---|---|---|---|
| I1 | "Add Home Assistant hub" opens a Home Assistant form | MQTT broker, port 1883, "No password" ticked | new IoT hubs defaulted to MQTT, no credential | default Home Assistant, token field shown | PASS |
| I2 | Choosing a hub type sets its port | port stayed 1883 | port lives on the form, type change only touched config | segmented type control moves the default port | PASS |
| I3 | Latency visible on connect | only after the 30 s heartbeat | no first ping | ping right after connecting | PASS + test |
| I6 | Area changes show while connected | only after reconnect | registries loaded once | subscribe to `*_registry_updated`, reload (and after reconnects) | PASS + test |
| I7 | New sections visible | inserted above the first visible item, off-screen | lazy-grid scroll anchoring | stay at the top when the user was there | PASS |
| I8 | No colour temperature while in colour mode | "2000 K" | colour-mode check dropped in the port | `inUse`; "—"; mapper reports it only in that mode | PASS + test |
| I9 | Unlocking asks first everywhere | tile tap unlocked at once | ported tap action | confirmation for tile unlock | PASS |
| I10 | No main-thread disk reads | StrictMode in `HaWebSocketClient.<init>` | trust store loaded on the main dispatcher | sessions opened on IO | PASS |
| – | Climate unit | "now 23" | HA keeps the unit in the server config | "°" fallback | PASS |

Also: the emulator process crashed once (exit 139) mid-run – infrastructure, not the app; data survived and the
run continued after a restart.
