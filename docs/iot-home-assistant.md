# Home Assistant in NexControl

NexControl controls Home Assistant through its websocket API, with code ported from
[Home Assistant Companion for Android](https://github.com/home-assistant/android) (Apache-2.0, commit
`21168025248b0efc51e6bb4e285208a53f03ed46`). Licence text: `licenses/HomeAssistant-Android-Apache-2.0.txt`;
the file-by-file list of what was copied or derived: `licenses/THIRD_PARTY_SOURCES.md`.

## Layers

| Layer | What | Origin |
|---|---|---|
| `protocol/iot` (JVM) | `HaWebSocketClient`: auth with a long-lived token, `subscribe_entities` (compressed diffs; `get_states` + `state_changed` below 2022.4), coalesced messages, `supported_features`, registry update subscriptions, `call_service`, ping / heartbeat, reconnect with capped backoff and resubscription, typed `NexException` errors | behaviour derived from upstream `WebSocketCoreImpl`, rewritten for one hub |
| | `HaEntity` + helpers (supported-feature bitmasks, brightness, colour temperature in kelvin or mireds, fan steps, climate / cover / media / number controls, `isActive`, tap action) | ported from upstream `Entity.kt` |
| | `HaCompressedState` (subscription diffs), `HaRegistry` (areas, devices, entity registry, config), `HaVersion` | ported |
| | `HaAction` / `HaActions` (`call_service` payloads per control) | ported from upstream `controls/*Control.kt` |
| | `HaTls` (system trust or the exact pinned leaf), `HomeAssistantMapper` (HA entity ↔ NexControl `Capability` / `DeviceState` / `DeviceCommand`) | NexControl |
| `feature/iot` | `HomeAssistantSessionManager` (sessions per hub, cleartext policy, vault token, certificate pins, `SessionRegistry`, device import + live state), hub screen, entity sheet, Devices screen | NexControl |

Not taken from upstream: sensors, location, notifications, widgets, Wear OS, Android Auto, Assist, Matter /
Thread, onboarding, the upstream web frontend, `TLSHelper` / `CompositeX509ExtendedTrustManager`. The Home
Assistant dashboard opens in NexControl's own web view.

## Behaviour

- **Adding a hub:** Connections → New → IoT hub (Home Assistant is the default; 8123), or Devices →
  *Add Home Assistant hub*. The access token (Home Assistant profile → Security → Long-lived access tokens) is
  stored encrypted in the vault. *Test connection* authenticates for real.
- **Security:** the token is read from the vault only when connecting and is never logged. Plain HTTP is
  allowed on local-network addresses only, unless the hub opts in. A certificate the phone does not trust is
  shown (subject + SHA-256 fingerprint) and pinned only after *Trust and connect*. The pin is a `WEB_TLS`
  known host shared with the web view (Settings → Known hosts lists it).
- **Hub screen:** tap = connect. Entities by area (hidden, disabled, config and diagnostic entities left out,
  as in Home Assistant), domain filters, search, live state, latency. A tap toggles / runs / presses (unlocking
  asks first), long-press opens the details sheet. Changes show at once and roll back with a message if Home
  Assistant refuses them.
- **Devices:** entities added with *Add to my devices* become NexControl devices in the room named after
  their Home Assistant area. They appear on Home (favourites, "Devices online"), in global search and on the
  Devices screen, where a switch acts through the hub.

## Limits / follow-ups

- Climate in temperature-range mode (`target_temp_low` / `high`) shows its mode and current temperature; the
  range itself is not editable yet.
- Cameras, alarm panels, valves, humidifier targets and media browsing are listed but have only power or no
  controls.
- OAuth login, Android Device Controls (power menu) and Home screen widgets (optional phases of the brief)
  are not done.
- MQTT brokers, Tasmota, Shelly and generic HTTP devices need their own adapters; they are not part of the
  Home Assistant app.
