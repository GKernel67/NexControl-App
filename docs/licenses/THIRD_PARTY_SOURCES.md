# Third-party source code

Source files in this repository that are copied from, or derived from, other projects. Each file also carries a
header naming its origin and what NexControl changed (Apache License 2.0 §4(b)).

## Home Assistant Companion for Android

- Project: https://github.com/home-assistant/android
- Licence: Apache License 2.0 – full text in `HomeAssistant-Android-Apache-2.0.txt` (upstream has no NOTICE file)
- Upstream commit: `21168025248b0efc51e6bb4e285208a53f03ed46` (main, 2026-10-17)
- Trademarks: "Home Assistant" is used only to describe compatibility. No Home Assistant logo, icon or colours
  are used, and NexControl is not affiliated with or endorsed by the Home Assistant project.

Upstream paths below are relative to `common/src/main/kotlin/io/homeassistant/companion/android/common/` unless
they start with `app/`.

| NexControl file (`protocol/iot/src/main/kotlin/com/nexcontrol/protocol/iot/homeassistant/`) | Upstream file(s) | How |
|---|---|---|
| `HaVersion.kt` | `data/HomeAssistantVersion.kt` | ported |
| `HaRegistry.kt` | `data/websocket/impl/entities/AreaRegistryResponse.kt`, `DeviceRegistryResponse.kt`, `EntityRegistryResponse.kt`, `GetConfigResponse.kt` | ported, fields trimmed |
| `HaEntity.kt` | `data/integration/Entity.kt`, `data/integration/IntegrationDomains.kt` | entity model and helper logic ported; Android, icon and display-manager code removed |
| `HaCompressedState.kt` | `data/websocket/impl/entities/CompressedEntity.kt`, `Entity.applyCompressedStateDiff` in `data/integration/Entity.kt` | ported |
| `HaAction.kt` | `performAction()` of `app/src/main/kotlin/io/homeassistant/companion/android/controls/` `LightControl.kt`, `ClimateControl.kt`, `CoverControl.kt`, `FanControl.kt`, `LockControl.kt`, `MediaPlayerControl.kt`, `VacuumControl.kt`, `DefaultSwitchControl.kt`, `DefaultButtonControl.kt` | service mappings ported; Android `ControlAction` plumbing replaced |
| `HaWebSocketClient.kt` | `data/websocket/WebSocketCore.kt`, `WebSocketState.kt`, `impl/WebSocketCoreImpl.kt`, `impl/WebSocketConstants.kt`, `impl/entities/SocketResponse.kt` | rewritten for one hub; protocol behaviour derived (see file header) |

Written for NexControl without copying (Home Assistant code was not used): `HaTls.kt` (certificate pinning –
upstream `TLSHelper` / `CompositeX509ExtendedTrustManager` deliberately not used), `HomeAssistantMapper.kt`, and
everything in `feature/iot`.
