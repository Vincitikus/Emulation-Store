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

| Button | Home | Console and game lists |
| --- | --- | --- |
| A / B | Open / exit | Open / back |
| Y | Search | Search |
| X | Shelves | Shelves |
| Select | Downloads | Favorite the highlighted game |
| L1 / R1 | | Previous / next tab |
| L2 / R2 | | Smaller / larger covers |
| Start | Quick menu | Quick menu |

The hints on screen follow the layout you pick in setup (Nintendo, Xbox or PlayStation).

## Install

1. Download `EmulationStore-<version>.apk` from the [releases page](../../releases/latest).
2. Open it on your device and allow installing from that source if Android asks. The app isn't on Google Play.
3. On first launch, follow the setup: allow all-files access so games can be saved into your ROM folders, pick your controller layout, your ROM and BIOS folders, and add a source.

Requires Android 8.0 or newer.

### Updates with Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) can install the app and keep it up to date straight from the releases here. In Obtainium choose **Add App**, paste this address and tap **Add**:

```
https://github.com/Vincitikus/Emulation-Store
```

Each release is tagged `v<version>` and carries a single APK, so no extra settings are needed.

### Folder layout

File servers and local folders are expected to look like this, with one folder per console:

```
Root Folder/
  roms/<console>/<games>
  bios/<console>/<bios files>
```

### Verify your download

Every release lists the SHA-256 checksum of its APK. Compare it with your download:

```sh
sha256sum EmulationStore-<version>.apk        # Linux, macOS: shasum -a 256
certutil -hashfile EmulationStore-<version>.apk SHA256   # Windows
```

All releases are signed with the same key. Its certificate SHA-256 fingerprint is:

```
3A:C2:67:D3:2C:73:9F:65:2F:2A:9D:45:06:96:03:14:7F:66:D2:23:FA:3F:24:D4:20:F4:F8:7E:31:A4:A0:8B
```

Check the signature of an APK with `apksigner verify --print-certs EmulationStore-<version>.apk`. Android itself refuses an update signed with a different key.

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

Console logos are from [Monochrome Gaming Logos](https://github.com/HVR88/Monochrome-Gaming-Logos) by HVR88. Console names and logos are trademarks of their owners and are used only to identify systems. Box art for games without their own artwork comes from the [libretro thumbnails](https://github.com/libretro-thumbnails/libretro-thumbnails) project. Controller button pictures and controller shapes are from [Kenney Input Prompts](https://kenney.nl/assets/input-prompts) (CC0).

## License

GPL-3.0, see [LICENSE](LICENSE).
