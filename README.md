# NexControl

An Android app to reach your servers and devices from one place: SSH terminal, remote desktop (RDP), databases
(PostgreSQL, MySQL, MariaDB, SQLite), Home Assistant and web admin pages. Passwords and keys are stored encrypted
on the device. MQTT is not supported yet.

## Screenshots

| Home | New connection | SSH host key check |
|:---:|:---:|:---:|
| <img src="docs/screenshots/after/home.png" width="240" alt="Home screen with quick actions, system status and favourites"> | <img src="docs/screenshots/after/kind-picker.png" width="240" alt="Sheet for choosing SSH, RDP, database, IoT hub or web page"> | <img src="docs/screenshots/after/ssh-hostkey.png" width="240" alt="Dialog showing the SSH host key fingerprint before the first connection"> |
| **Remote desktop** | **Home Assistant** | **Light controls** |
| <img src="docs/e2e/2026-10-13-rdp-desktop-rendered.png" width="240" alt="Linux desktop in a remote desktop session"> | <img src="docs/screenshots/iot/hub-dark.png" width="240" alt="Home Assistant devices grouped by room, dark theme"> | <img src="docs/screenshots/iot/entity-sheet-light.png" width="240" alt="Brightness and colour controls for a light"> |

## Build

JDK 21 and the Android SDK are required.

```
./gradlew assembleDebug
./gradlew test
```

To sign a release, put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `keystore.properties`. That
file and the key are ignored by git: never commit them.

## Licence

NexControl's own code is under the [MIT License](LICENSE). This does not cover the parts made by others,
which keep their own licences:

- bundled native libraries (FreeRDP, OpenSSL, cJSON, uriparser): [docs/licenses/NATIVE-LIBRARIES.md](docs/licenses/NATIVE-LIBRARIES.md)
- files in `protocol/iot` derived from Home Assistant Companion for Android (Apache-2.0): [docs/licenses/THIRD_PARTY_SOURCES.md](docs/licenses/THIRD_PARTY_SOURCES.md)
- the JetBrains Mono and Space Grotesk fonts (SIL Open Font License 1.1): `docs/licenses`

Private details in some screenshots under `docs` are covered, and addresses in the test reports are examples.
