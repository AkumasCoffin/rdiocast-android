# Rdiocast for Android

Native Android app that connects to an Rdio Scanner compatible server over
WebSocket and plays live calls.

- 100% Kotlin + Jetpack Compose (Material 3)
- Media3 ExoPlayer + `MediaSessionService` for background-capable playback
- OkHttp WebSocket with auto-reconnect and PIN auth
- DataStore-backed settings (server URL, access code, talkgroup selection)
- Min SDK 26, target / compile SDK 36
- Gradle Kotlin DSL + version catalog

## One-time setup

### 1. JDK 17 or newer

Confirm you have a modern JDK on `PATH`:

```bash
java -version
```

AGP 8.9 needs JDK 17+. JDK 21 (Temurin) is fine.

### 2. Android SDK

The Gradle build needs `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) pointing at
an SDK with `platform-tools`, `platforms;android-36`, and
`build-tools;35.0.0` installed.

Fastest path on Windows with Scoop:

```bash
scoop bucket add extras
scoop install android-clt
# sdkmanager is now on PATH
sdkmanager "platform-tools" "platforms;android-36" "build-tools;35.0.0"
```

Then set `ANDROID_HOME`:

```bash
# one-liner for your current shell; add to profile for persistence
export ANDROID_HOME="$HOME/scoop/apps/android-clt/current"
```

The Gradle wrapper jar is committed, so there is nothing else to fetch. If it
ever goes missing, `./bootstrap.sh` downloads the pinned version (8.11.1).

## Build

From the repo root:

```bash
./gradlew assembleDebug            # debug APK at app/build/outputs/apk/debug/
./gradlew installDebug             # install on a connected device
./gradlew assembleRelease          # minified release APK (see Signing below)
./gradlew bundleRelease            # signed AAB for Google Play
./gradlew :app:lintDebug           # Android Lint
./gradlew :app:compileDebugKotlin  # fast type-check loop
```

## Signing a release build

1. Generate a keystore (keep the file and passwords safe — losing them
   means you can't ship updates to anyone who installed an earlier build):

   ```bash
   keytool -genkeypair -v \
       -keystore release.keystore \
       -keyalg RSA -keysize 4096 -validity 10000 \
       -alias rdiocast
   ```

2. Copy `signing.properties.example` to `signing.properties` in the
   repo root and point it at the keystore:

   ```properties
   storeFile=release.keystore
   storePassword=…
   keyAlias=rdiocast
   keyPassword=…
   ```

   `signing.properties` is gitignored. For CI, set `RDIOCAST_STOREFILE`,
   `RDIOCAST_STOREPASSWORD`, `RDIOCAST_KEYALIAS`, `RDIOCAST_KEYPASSWORD` env vars
   instead.

3. `./gradlew assembleRelease` — APK at `app/build/outputs/apk/release/`.

If no credentials are provided the release build still succeeds but is
signed with the debug key (a warning is logged). That APK is fine for
sideloading but rejected by the Play Store.

## Replacing the launcher icon

The adaptive icon lives entirely in vector XML:

- `app/src/main/res/drawable/ic_launcher_foreground.xml` — full-color foreground
- `app/src/main/res/drawable/ic_launcher_monochrome.xml` — Android 13+ themed-icon silhouette
- `app/src/main/res/values/colors.xml` → `ic_launcher_background` — adaptive-icon background color

Keep the primary content inside the center 66dp of the 108dp viewport so
it survives circle / squircle / squared masking on different OEM launchers.
Replace either drawable with your own vector and the launcher / notification
/ Auto surfaces pick it up automatically.

## Run

1. Build and install a debug APK (`./gradlew installDebug`) or sideload
   the APK from `app/build/outputs/apk/debug/`.
2. On first launch, enter the server URL. Accepted forms:
   - `https://server.example.com` → upgrades to `wss://…`
   - `http://1.2.3.4:3000` → upgrades to `ws://…`
   - `ws://…` / `wss://…` passed through as-is
3. If the server is restricted, enter the access code. Stored in DataStore.
4. Turn on LIVE FEED to play incoming calls. It is off after connecting.
   SELECT TG picks which systems/talkgroups to subscribe to.
5. Going back to the connection screen keeps you connected. DISCONNECT, or
   connecting to another server, ends the session.

## Project layout

```
rdiocast-android/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── kotlin/xyz/forcequit/rdiocast/
│   │   ├── RdioApplication.kt           # manual DI container
│   │   ├── MainActivity.kt
│   │   ├── audio/
│   │   │   ├── AudioService.kt          # MediaSessionService
│   │   │   ├── CallPlayer.kt            # ExoPlayer wrapper + queue
│   │   │   └── TapSounds.kt             # button tones
│   │   ├── data/
│   │   │   ├── client/RdioClient.kt     # WebSocket + reconnect
│   │   │   ├── prefs/SettingsStore.kt   # DataStore
│   │   │   ├── protocol/
│   │   │   │   ├── Messages.kt          # Wire codec (CMD + payload + flag)
│   │   │   │   ├── Models.kt            # CallDto, ConfigDto, SystemDto…
│   │   │   │   └── SelectorPanels.kt    # group / tag panels for the talkgroup picker
│   │   │   └── repository/RdioRepository.kt
│   │   └── ui/
│   │       ├── Navigation.kt            # NavHost
│   │       ├── ScannerViewModel.kt
│   │       ├── components/              # console buttons, top bar, system messages…
│   │       ├── theme/Theme.kt
│   │       └── screens/
│   │           ├── ConnectScreen.kt        # profile list + editor
│   │           ├── LivefeedScreen.kt       # live screen and call list
│   │           ├── CurrentCall.kt          # the call playing now
│   │           ├── LivefeedControls.kt     # main buttons and the MORE sheet
│   │           ├── SearchScreen.kt         # call search, filter panel + download
│   │           └── SelectorScreen.kt       # talkgroup picker + presets
│   └── res/                             # strings, themes, launcher icons
├── build.gradle.kts                     # root build
├── settings.gradle.kts
├── gradle.properties
├── gradle/libs.versions.toml            # pinned dependency catalog
├── gradlew / gradlew.bat
└── bootstrap.sh                         # fetches gradle-wrapper.jar
```

## Protocol notes

The app speaks the JSON-over-WebSocket protocol of Rdio Scanner compatible
servers. Frames are `[command, payload?, flag?]` arrays. See
`data/protocol/Messages.kt` for supported commands.

Audio arrives embedded in `CAL` messages as `{type: "Buffer", data: [bytes…]}`
(typically MP4/AAC). `BufferAsByteArraySerializer` in `Models.kt` flattens
that to a Kotlin `ByteArray`, which `CallPlayer` writes to the audio cache
and hands to ExoPlayer as a `MediaItem`.

## Known limitations

- No automated tests yet.
- Cleartext traffic is permitted by `network_security_config.xml` so
  self-hosted `http://` / `ws://` LAN servers still work. Tighten to
  `cleartextTrafficPermitted="false"` if you only connect over HTTPS.
- The WebSocket lives in the Application process — if the OS kills the
  process while backgrounded, the live feed stops until the user reopens
  the app. A proper always-on scanner would move the connection into the
  foreground `AudioService`.

## Licence

Copyright (c) 2026-2027 Forcequit. All rights reserved. See [LICENSE](LICENSE).
Versions up to commit 2a1df9d were published under GPLv3.
