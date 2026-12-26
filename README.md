# Emulation Store

<p align="center"><img src="docs/logo.png" width="180" alt="Emulation Store logo"></p>

A controller-first Android store front for your game collection. Connect a self-hosted [RomM](https://github.com/rommapp/romm) server, a network share, an FTP or web server, then browse every console, look through covers and game details, and download games straight into your ROM folders.

## Screenshots

| | |
| --- | --- |
| ![Setup: file access](docs/screenshots/startup-1.png) | ![Setup: controller layout](docs/screenshots/startup-2.png) |
| ![Setup: ROM folder](docs/screenshots/startup-3.png) | ![Setup: BIOS folder](docs/screenshots/startup-4.png) |
| ![Setup: sources](docs/screenshots/startup-5.png) | ![Home carousel](docs/screenshots/carousel.png) |
| ![Quick menu](docs/screenshots/quick-menu.png) | ![Game list](docs/screenshots/gamelist.png) |

## Features

- **Sources:** RomM servers (scan a QR code, type a pairing code, or use an API token or login), SMB shares, FTP/FTPS servers, web folders and local folders. Add as many as you like; they merge into one library, and the same game on several sources shows as one card with source badges.
- **Fallback addresses:** give a server a home address and an internet address, and the first one that answers is used. File servers on your network can be found automatically.
- **Offline library:** the game list is kept on the device and synced in the background, so browsing and searching work without a connection. All covers can be downloaded for offline use.
- **Home:** every console as a neon carousel or a grid, with empty consoles hidden if you like.
- **Game lists:** All / Installed / Favorites tabs plus your own shelves, search, sort, five cover sizes, and filters for region, language and source in All Games.
- **Shelves:** your own collections, filled by rules ("title contains mario", "everything on GBA") and by hand, in the order you choose.
- **Game pages:** cover, description, genres, release date, developer, regions, size, screenshots, other versions, and which sources have the game.
- **Downloads:** a background queue with several downloads at once, speed and progress, pause and resume, automatic retries, free-space check, and unpacking of zip, 7z and rar per console: on by default where emulators need it, with a recommendation at the first packed download. Downloads slow down when the device gets hot.
- **Collections:** the collections on a RomM server show up as shelves, and Download All on a shelf gets the whole collection.
- **RetroAchievements:** add your account to see each game's achievement badges on its page.
- **Private HTTPS:** add your server's own certificate, or a certificate that identifies your device, in Settings.
- **BIOS files:** each console's BIOS files can be downloaded from your sources into a BIOS folder with a sub-folder per console, and missing ones are offered when you download a game.
- **ROM folders:** pick a ROM folder; each console gets its own sub-folder that you can rename to match your emulator. Games already in those folders show as installed.
- **Controller first:** everything works with a gamepad. On-screen button hints for Nintendo, Xbox or PlayStation layouts, shoulder buttons to switch tabs, triggers to change the cover size, one-press popups, a quick menu on Start, plus menu sounds, background music and vibration. Touch works everywhere too.
- **Seven languages:** English, German, Spanish, French, Japanese, Portuguese and Chinese, following the device language or picked in Settings.
- **Backup:** export and import your sources, shelves, favorites and settings; view and export the app log; reset the app.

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
Root Folder
  ↳ roms
      ↳ <console>
          ↳ <games>
  ↳ bios/
      ↳ <console>
          ↳ <bios files>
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

## Credits

Console logos are from [Monochrome Gaming Logos](https://github.com/HVR88/Monochrome-Gaming-Logos) by HVR88. Console names and logos are trademarks of their owners and are used only to identify systems. Box art for games without their own artwork comes from the [libretro thumbnails](https://github.com/libretro-thumbnails/libretro-thumbnails) project. Controller button pictures and controller shapes are from [Kenney Input Prompts](https://kenney.nl/assets/input-prompts) (CC0). Archives are unpacked with [Apache Commons Compress](https://commons.apache.org/proper/commons-compress/), [XZ for Java](https://tukaani.org/xz/java.html) and [libarchive](https://www.libarchive.org/) through [libarchive-android](https://github.com/zhanghai/libarchive-android). Achievement data comes from [RetroAchievements](https://retroachievements.org) with your own account.

## License

GPL-3.0, see [LICENSE](LICENSE).
