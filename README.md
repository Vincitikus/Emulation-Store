# Emulation Store

<p align="center"><img src="docs/logo.png" width="180" alt="Emulation Store logo"></p>

A controller-first Android store front for your game collection. Connect a self-hosted [RomM](https://github.com/rommapp/romm) server, a network share, an FTP or web server, or just the folders on your device, then browse every console, look through covers and game details, and download games straight into your ROM folders.

## Features

- **Sources:** RomM servers (QR pairing, pairing code, API token or login), SMB shares, FTP/FTPS servers, web folders and local folders. Add as many as you like; the same game on several sources shows as one card with source badges.
- **Fallback addresses:** give a server a home address and an internet address, and the first one that answers is used. File servers on your network can be found automatically.
- **Offline library:** the game list is kept on the device and synced in the background, so browsing and searching work without a connection. All covers can be downloaded for offline use.
- **Home:** every console as a neon carousel or a grid, with empty consoles hidden if you like.
- **Library:** All / Installed / Favorites tabs plus your own shelves, sort, filters for region, language and source, and five cover sizes.
- **Shelves:** your own collections, filled by rules ("title contains mario", "everything on GBA") and by hand, in the order you choose.
- **Game pages:** cover, description, genres, release date, developer, regions, size, screenshots, other versions, and which sources have the game.
- **Downloads:** a background queue with several downloads at once, speed and progress, resume after interruptions, free-space check, and optional unzip per console.
- **ROM folders:** pick a ROM folder; each console gets its own sub-folder that you can rename to match your emulator. Games already in those folders show as installed.
- **Controller support:** D-pad focus everywhere, on-screen button hints for Nintendo, Xbox or PlayStation layouts, a quick menu on Start, plus menu sounds, background music and vibration.
- **Seven languages:** English, German, Spanish, French, Japanese, Portuguese and Chinese.
- **Backup:** export and import your sources, shelves, favorites and settings; export an error log; reset the app.

### Controller buttons

| Button | Action |
| --- | --- |
| A / B | Select / back |
| Y | Search |
| X | Downloads, or filter in a games list |
| Select | Favorite the highlighted game |
| L1 / R1 | Smaller / larger covers |
| L2 / R2 | Previous / next tab |
| Start | Quick menu |

## Install

Download the APK from the releases page and install it. The app isn't on Google Play. On first launch, allow all-files access in Settings so games can be saved into your ROM folders.

## Build

Requires JDK 17+ and the Android SDK (compile SDK 37.2).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit tests
```

Release builds are signed when a `keystore.properties` file (storeFile, storePassword, keyAlias, keyPassword) sits in the project root.

### Tests against real servers

`SourcesLiveTest` and `DownloadsLiveTest` list, scan and download from real web, FTP and SMB
servers and compare every byte with a local copy. They are skipped unless these are set:

| Variable | Meaning |
| --- | --- |
| `LIVE_ROOT` | Local copy of the shared folder (console folders with a few games) |
| `LIVE_WEB` | URL of a directory-listing web server serving it (nginx `autoindex`) |
| `LIVE_WEB_LOGIN` | URL of one that asks for a login and has it under `roms/` |
| `LIVE_FTP` | `host:port` of an FTP server with it under `roms/` |
| `LIVE_SMB`, `LIVE_SMB_SHARE` | `host:port` and share name of an SMB server sharing it |
| `LIVE_SMB_GUEST` | `host:port` of an SMB server sharing it as `roms` to guests |
| `LIVE_USER`, `LIVE_PASSWORD` | The login for the above |

## Credits

Console logos are from [Monochrome Gaming Logos](https://github.com/HVR88/Monochrome-Gaming-Logos) by HVR88. Console names and logos are trademarks of their owners and are used only to identify systems. Box art for games without their own artwork comes from the [libretro thumbnails](https://github.com/libretro-thumbnails/libretro-thumbnails) project.
