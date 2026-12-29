# NexControl

An Android app to reach your servers and devices from one place: SSH terminal, remote desktop (RDP), databases
(PostgreSQL, MySQL, MariaDB, SQLite), Home Assistant and web admin pages. Passwords and keys are stored encrypted
on the device. MQTT is not supported yet.

## Build

JDK 21 and the Android SDK are required.

```
./gradlew assembleDebug
./gradlew test
```

To sign a release, put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `keystore.properties`. That
file and the key are ignored by git: never commit them.

## Licence

NexControl's own code is in the public domain ([Unlicense](LICENSE)). This does not cover the parts made by others,
which keep their own licences:

- bundled native libraries (FreeRDP, OpenSSL, cJSON, uriparser): [docs/licenses/NATIVE-LIBRARIES.md](docs/licenses/NATIVE-LIBRARIES.md)
- files in `protocol/iot` derived from Home Assistant Companion for Android (Apache-2.0): [docs/licenses/THIRD_PARTY_SOURCES.md](docs/licenses/THIRD_PARTY_SOURCES.md)
- the JetBrains Mono and Space Grotesk fonts (SIL Open Font License 1.1): `docs/licenses`

Private details in some screenshots under `docs` are covered, and addresses in the test reports are examples.
