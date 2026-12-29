# Prompt: IoT section rebuilt on Home Assistant Android code

Paste everything below the line into a coding agent session opened on this repository.

---

You are a senior Android engineer. NexControl (SSH / RDP / database / IoT remote control; Kotlin, Jetpack
Compose, Material 3, Hilt, Room, multi-module Gradle) has a weak IoT section. Rebuild it on top of code from the
official **Home Assistant Companion for Android** app (https://github.com/home-assistant/android), adapted to
NexControl's architecture and design system. Ship it as small, reviewable commits, and verify it end to end.

## Where NexControl stands today (verify before you start)

- **Models and persistence exist:** `core/model/.../IotModels.kt` defines `IotHubConfig` (MQTT broker or Home
  Assistant, token stored as a credential), `Device`, `DeviceEndpoint.HomeAssistant(entityId)`, `Capability`,
  `CapabilityValue`, `DeviceState`, `Room` and `Routine`. `DeviceRepository` / `RoomRepository` are implemented in
  `core/data`. The connection editor can create an "IoT hub" connection (Home Assistant: host, port, TLS, token).
- **There is no protocol implementation:** `protocol/iot` has a `build.gradle.kts` (OkHttp, kotlinx.serialization,
  JVM-only) and **no source files**.
- **There is no devices UI:** tapping an IoT hub opens a connection detail sheet, the Home quick action "Devices"
  only filters the Connections tab, and favourite devices on Home route to that same filter.
- Read `docs/navigation.md`, `docs/ui-audit.md`, the design system in `core/ui` (`ConnectionKindTile`,
  `ActionTile`, `ChoiceChips`, `ChoiceSegmented`, `SliderField`, `NexBottomSheet`, `SheetOption`, `LoadingState`,
  `EmptyState`, `ErrorPanel`, `LatencyChip`, `Haptics`) and `docs/E2E_TEST_PROMPT.md` before writing code.

## Licensing rules (non-negotiable)

Home Assistant Android is licensed under **Apache License 2.0** (`LICENSE.md`, no NOTICE file). Copying is allowed
on these conditions, all of which you must meet:

1. **Pin the source.** Copy from one upstream commit and record it. At the time this prompt was written `main`
   was `21168025248b0efc51e6bb4e285208a53f03ed46`; use that commit or a newer one and record the SHA you used.
2. **Keep attribution in every copied or derived file.** Keep any existing copyright header. Add a header naming
   the upstream file path, the commit, "Licensed under the Apache License, Version 2.0" and
   "Modified by NexControl: <one-line summary>" (Apache-2.0 §4(b) requires stating changes).
3. **Ship the licence.** Add `docs/licenses/HomeAssistant-Android-Apache-2.0.txt` (the full upstream
   `LICENSE.md`), add "Home Assistant Companion for Android (portions)" → "Apache License 2.0" to `LICENSES` in
   `feature/settings/.../LicensesScreen.kt`, and list every copied or derived file, with its upstream path, in
   `docs/licenses/THIRD_PARTY_SOURCES.md`.
4. **No trademarks.** "Home Assistant" may be used descriptively ("Connect to Home Assistant"). Do not use the
   Home Assistant logo, app icon, colours or anything that suggests NexControl is an official or endorsed app.
   Use Material icons, or MDI icons only if their licence entry is added as well.
5. **Copy selectively.** Copy only what NexControl needs (list below). Do not vendor whole modules. If adapting a
   piece costs more than writing it cleanly, write it cleanly and cite the upstream file as a reference in a
   comment instead of copying it.

## What to take, and what to leave

Upstream paths are relative to `common/src/main/kotlin/io/homeassistant/companion/android/common/` (or `app/...`
where stated).

| Take (port and adapt) | Why |
|---|---|
| `data/websocket/WebSocketCore.kt`, `WebSocketRepository.kt`, `WebSocketRequest.kt`, `WebSocketState.kt`, `impl/WebSocketCoreImpl.kt`, `impl/WebSocketRepositoryImpl.kt`, `impl/WebSocketConstants.kt`, `impl/entities/*` (only the message types you use) | Proven auth handshake, request/response correlation, `subscribe_events` / `subscribe_entities`, reconnect and backoff |
| `data/integration/Entity.kt`, `IntegrationDomains.kt`, `FriendlyState.kt`, `display/*` | Entity model, domain constants, state and attribute helpers (brightness, colour modes, HVAC modes, supported-features bitmasks) |
| `data/integration/Action.kt`, `ActionData.kt`, `ActionFields.kt` | `call_service` / action payloads |
| `data/HomeAssistantVersion.kt` | Feature checks against the server version |
| `app/.../controls/*Control.kt` (Light, Climate, Cover, Fan, Lock, MediaPlayer, Vacuum, Default*) | Reference for which controls each domain needs and how to map them to actions. NexControl renders them with Compose and its design system, not with Android `ControlTemplate`s |
| `data/authentication/*` (optional, phase 4) | OAuth / IndieAuth login as an alternative to a long-lived token |

| Leave out | Why |
|---|---|
| Sensors, location, geofencing, beacons, notifications / FCM, NFC, Quick Settings, widgets, Wear OS, Automotive, Assist / wake word, Matter / Thread, onboarding, settings, themes, webview frontend, media3 / Cronet | Out of scope; would pull in heavy dependencies and permissions. The HA dashboard can already open through NexControl's existing web feature (`feature/web`) |
| Retrofit, Room entities and WorkManager from upstream | NexControl has its own persistence; use OkHttp directly for the few REST calls (or add Retrofit only if you justify it in the commit message) |

## Adaptation rules

- **Packages:** protocol code goes to `com.nexcontrol.protocol.iot.homeassistant` in `protocol/iot`, which must
  stay **JVM-only**. Strip every Android dependency from ported code (`Context`, `Log`, `SharedPreferences`,
  `R.string`) and replace logging with `core:logging`, which redacts secrets.
- **Stack:** kotlinx.serialization, OkHttp WebSocket, coroutines and `Flow`, Hilt in the Android layer. Both
  projects already use kotlinx.serialization and OkHttp; keep wire formats exactly as upstream.
- **Server model:** upstream supports several servers through `ServerManager`. NexControl's unit is an
  `IotHubConfig` connection, so key everything by `ConnectionId` and drop `ServerManager`.
- **Security:** keep the existing behaviour, as documented in `core/security` and the web feature.
  - The access token lives only in `SecretVault` through `CredentialService`.
  - Never log tokens or request bodies.
  - Respect `IotHubConfig.useTls` / `allowInsecureRemote` and the cleartext policy, and pin a self-signed server
    certificate on first use, the way `feature/web` does.
  - If an upstream helper weakens any of this (for example `TLSHelper` or `CompositeX509ExtendedTrustManager`),
    do not copy it.
- **Domain mapping:** add a `HomeAssistantMapper` that turns an HA `Entity` into NexControl `Capability` lists and
  state (`CapabilityValue`), and NexControl commands back into HA actions. Store `entity_id` in
  `DeviceEndpoint.HomeAssistant`. Do not change existing persisted models; if a new capability type is unavoidable
  (cover position, HVAC mode, lock, media), add it compatibly and say so in the commit message.

## Deliverables

1. **`protocol/iot` Home Assistant client** (JVM, unit-tested with OkHttp `MockWebServer` WebSocket support):
   connect, auth (long-lived token), `get_config`, `get_states`, `subscribe_entities` (or `subscribe_events`
   `state_changed` on older servers), `call_service`, areas / devices / entity registry, ping and latency,
   reconnect with backoff, clear typed errors mapped to `NexException` categories (auth, TLS, unreachable,
   timeout, version too old).
2. **Hub session in the domain layer:** a `HomeAssistantSessionManager` that publishes to `SessionRegistry` (so
   the "N active sessions" bar and the Home stats work) and exposes `StateFlow`s of entities and connection state
   per hub.
3. **`feature/iot` module** (new; Compose, Hilt, type-safe routes), following `docs/prompts/ui-ux-overhaul.md` and
   the design system:
   - **Tap = connect:** tapping a Home Assistant hub opens its **dashboard** (replacing the detail sheet for this
     kind), with live connection state, a latency chip and an error panel with Retry.
   - **Entity browser:** areas as sections, domain filter chips, search, entity tiles per domain (light,
     switch / input_boolean, fan, cover, climate, lock, media_player, sensor / binary_sensor, scene / script),
     with state as icon plus text, never colour alone.
   - **Entity detail sheet** with full controls: brightness and colour-temperature sliders, colour presets, HVAC
     mode segmented control with a target-temperature stepper, cover position, fan speed chips, lock and unlock
     with confirmation, media transport, and attributes and last-changed time.
   - **Optimistic updates** with rollback and a snackbar on failure; haptics on toggles; everything gated on
     `LocalReducedMotion`; 48 dp targets and TalkBack labels.
   - **"Add to my devices":** imports entities as NexControl `Device`s (favourites appear on Home and in global
     search; state stays live while the hub session runs).
   - **Devices destination:** the Home quick action "Devices", the launcher shortcut `devices`, Home favourite
     devices and device search results route to a real devices screen (by room), not the Connections filter.
     Update `ConnectionRouter`, `ShortcutRouter`, `NavigationTest` and `docs/navigation.md`.
   - **Open the HA web dashboard** from the hub screen through `feature/web`, with the same certificate rules.
4. **Optional, later phases, one commit each:**
   - an Android Device Controls provider (`ControlsProviderService`, power menu) using the ported `controls/*`
     logic;
   - OAuth login;
   - Home screen widgets for favourite entities.
5. **Docs and licences:**
   - `docs/licenses/*` and the licences screen entry as above;
   - an IoT section in `docs/E2E_TEST_PROMPT.md`;
   - `docs/ui-audit.md` rows for the new screens;
   - a short `docs/iot-home-assistant.md` describing what was ported, from which commit, and what was rewritten.

## Ground rules

- All user-facing text in `strings.xml`; status shown with icon and text; previews in light, dark and AMOLED.
- Do not change SSH, RDP, database or security behaviour.
- After each step run `./gradlew assembleDebug testDebugUnitTest lintDebug` and keep it green. Never delete or
  skip a test to get there.
- Every commit that adds copied code says so in its message, with the upstream paths and commit SHA.

## End-to-end verification

Run a real Home Assistant server with demo entities, never a production instance or real credentials:

```
mkdir ha-config && printf 'default_config:\ndemo:\n' > ha-config/configuration.yaml
docker run -d --name ha-e2e -p 8123:8123 -v "$PWD/ha-config:/config" ghcr.io/home-assistant/home-assistant:stable
```

Finish onboarding in a desktop browser, create a long-lived access token (Profile → Security), and connect from
the emulator (`10.0.2.2:8123`, or `adb reverse tcp:8123 tcp:8123` and `127.0.0.1:8123`; see the emulator
pitfalls in `docs/E2E_TEST_PROMPT.md`). If Docker is unavailable, mark the live scenarios **BLOCKED** and verify
the error states instead. Do not report them as passed.

Cover at least:
- add a Home Assistant hub; wrong token → auth error; wrong host → timeout; plain HTTP to a public address
  blocked;
- browse areas and domains, search, filters;
- toggle a light, change brightness and colour temperature, set climate mode and temperature, open and close a
  cover, lock and unlock with confirmation, run a scene; state changes made in the HA web UI appear in the app
  without refresh;
- server restart while connected → reconnects, stale state is marked as such;
- import entities as devices; favourites on Home; global search; the "Devices" quick action and the `devices`
  shortcut; Back from every new screen;
- the active-sessions bar while the hub is connected;
- light, dark and AMOLED; 1.5× font; tablet layout; reduced motion; TalkBack labels on controls;
- no token in `logcat`; no crash or ANR in a 2 000-event monkey run.

Record PASS / FAIL / BLOCKED with evidence (screenshots in `docs/screenshots/iot/`, log lines) in
`docs/e2e/<date>-iot-home-assistant.md`. Keep a defect log (expected, actual, cause, fix, retest), fix every
reproducible failure, and rerun it with its regression checks.

Finish with a summary covering:
- what was ported, and from which upstream files and commit;
- what was rewritten instead, and why;
- licence and attribution changes;
- E2E results and fixed defects;
- what is deferred (MQTT, Tasmota and Shelly adapters are not part of the Home Assistant app and need their own
  work; Matter).
