# Emulation Store

<p align="center"><img src="docs/logo.png" width="180" alt="Emulation Store logo"></p>

A controller-first Android store front for your self-hosted [RomM](https://github.com/rommapp/romm) library. Browse every system on your server, look through covers and game details, and download games straight into your ROM folders.

## Features

- **Fast pairing:** scan the pairing QR code from RomM, type the pairing code, paste an API token, or sign in with username and password.
- **Console shelf:** every system on your server in a neon carousel, plus an "All games" library.
- **Game grid:** cover art, All / Installed / Favorites filters, sort by name, date or size, and instant filtering.
- **Game pages:** cover, genres, age ratings, release date, developer, regions, size, summary, screenshots and other versions.
- **Search:** searches your whole RomM library.
- **Download queue:** runs in the background with a progress notification, resumes interrupted downloads, unpacks multi-file games, and checks free space first.
- **ROM folders:** pick a ROM folder; each system gets its own sub-folder, and you can rename any of them to match your emulator.
- **Controller support:** D-pad focus everywhere, A to select, B to go back, plus Y, X, L1/R1 and Start shortcuts with on-screen button hints.

## Install

Download the APK from the releases page and install it. The app isn't on Google Play. On first launch, allow all-files access in Settings so games can be saved into your ROM folders.

## Build

Requires JDK 17+ and the Android SDK (compile SDK 37.2).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests
```

Release builds are signed when a `keystore.properties` file (storeFile, storePassword, keyAlias, keyPassword) sits in the project root.

## Credits

Console logos are from [Monochrome Gaming Logos](https://github.com/HVR88/Monochrome-Gaming-Logos) by HVR88. Console names and logos are trademarks of their owners and are used only to identify systems.
