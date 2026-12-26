package com.vincitikus.emulationstore.data.emulators

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.vincitikus.emulationstore.data.systems.GameFiles
import java.io.File

/**
 * An emulator the app can start a game in.
 *
 * Emulators are started the way they ask other apps to start them. Each of these ways was taken
 * from the emulator's own description of it and still has to be seen working on a device; an
 * emulator without a known way is handed the file like any app that opens files.
 */
class Emulator(
    val id: String,
    val name: String,
    val packages: List<String>,
    val systems: Set<String>,
    private val start: (Start) -> Intent,
) {
    /** What an emulator is started with: its package, the game's file, and the same file as an address other apps may read. */
    class Start(val packageName: String, val file: File, val uri: Uri, val system: String)

    fun intent(context: Context, packageName: String, file: File, system: String): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        return start(Start(packageName, file, uri, system))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}

/** An emulator that is on this device, under the package it is installed as. */
class InstalledEmulator(val emulator: Emulator, val packageName: String)

object EmulatorCatalog {
    private fun view(start: Emulator.Start, activity: String? = null, action: String = Intent.ACTION_VIEW): Intent =
        Intent(action).setDataAndType(start.uri, "application/octet-stream").apply {
            if (activity != null) component = ComponentName(start.packageName, activity) else setPackage(start.packageName)
        }

    private fun extra(start: Emulator.Start, activity: String, name: String, action: String = Intent.ACTION_MAIN): Intent =
        Intent(action).setComponent(ComponentName(start.packageName, activity)).putExtra(name, start.uri.toString())
            .apply { clipData = android.content.ClipData.newRawUri(null, start.uri) }

    /** The RetroArch core that plays each console. A core the user has not downloaded in RetroArch makes RetroArch say so. */
    val RetroArchCores = mapOf(
        "nes" to "fceumm", "fds" to "fceumm", "snes" to "snes9x", "n64" to "mupen64plus_next_gles3",
        "gb" to "gambatte", "gbc" to "gambatte", "gba" to "mgba", "nds" to "melondsds", "virtualboy" to "mednafen_vb",
        "g-and-w" to "gw", "pokemon-mini" to "pokemini",
        "psx" to "swanstation", "psp" to "ppsspp",
        "sg1000" to "genesis_plus_gx", "sms" to "genesis_plus_gx", "genesis" to "genesis_plus_gx", "gamegear" to "genesis_plus_gx",
        "segacd" to "genesis_plus_gx", "sega32" to "picodrive", "saturn" to "yabasanshiro", "dc" to "flycast", "naomi" to "flycast", "atomiswave" to "flycast",
        "atari2600" to "stella", "atari5200" to "a5200", "atari7800" to "prosystem", "lynx" to "handy", "jaguar" to "virtualjaguar",
        "tg16" to "mednafen_pce_fast", "turbografx-cd" to "mednafen_pce_fast", "pc-fx" to "mednafen_pcfx",
        "neogeoaes" to "fbneo", "neogeomvs" to "fbneo", "neo-geo-cd" to "neocd", "neo-geo-pocket" to "mednafen_ngp", "neo-geo-pocket-color" to "mednafen_ngp",
        "wonderswan" to "mednafen_wswan", "wonderswan-color" to "mednafen_wswan", "3do" to "opera",
        "colecovision" to "bluemsx", "intellivision" to "freeintv", "vectrex" to "vecx", "odyssey-2" to "o2em", "supervision" to "potator",
        "msx" to "bluemsx", "msx2" to "bluemsx", "acpc" to "cap32", "c64" to "vice_x64", "amiga" to "puae", "zxs" to "fuse",
        "dos" to "dosbox_pure", "scummvm" to "scummvm", "arcade" to "fbneo", "cps1" to "fbneo", "cps2" to "fbneo", "cps3" to "fbneo",
    )

    private val retroArch = Emulator(
        "retroarch", "RetroArch", listOf("com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra32"), RetroArchCores.keys,
    ) { start ->
        Intent(Intent.ACTION_MAIN).setComponent(ComponentName(start.packageName, "com.retroarch.browser.retroactivity.RetroActivityFuture"))
            .putExtra("ROM", start.file.absolutePath)
            .putExtra("LIBRETRO", "/data/data/${start.packageName}/cores/${RetroArchCores[start.system]}_libretro_android.so")
            .putExtra("CONFIGFILE", "/storage/emulated/0/Android/data/${start.packageName}/files/retroarch.cfg")
            .putExtra("DATADIR", "/data/data/${start.packageName}")
            .putExtra("IME", "com.android.inputmethod.latin/.LatinIME")
    }

    val all: List<Emulator> = listOf(
        retroArch,
        Emulator("duckstation", "DuckStation", listOf("com.github.stenzek.duckstation"), setOf("psx")) { extra(it, "com.github.stenzek.duckstation.EmulationActivity", "bootPath") },
        Emulator("nethersx2", "NetherSX2", listOf("xyz.aethersx2.android"), setOf("ps2")) { extra(it, "xyz.aethersx2.android.EmulationActivity", "bootPath") },
        Emulator("ppsspp", "PPSSPP", listOf("org.ppsspp.ppssppgold", "org.ppsspp.ppsspp"), setOf("psp")) { view(it, "org.ppsspp.ppsspp.PpssppActivity") },
        Emulator("dolphin", "Dolphin", listOf("org.dolphinemu.dolphinemu"), setOf("ngc", "wii")) { extra(it, "org.dolphinemu.dolphinemu.ui.main.MainActivity", "AutoStartFile") },
        Emulator("eden", "Eden", listOf("dev.eden.eden_emulator", "dev.legacy.eden_emulator"), setOf("switch", "switch-2")) {
            view(it, "org.yuzu.yuzu_emu.activities.EmulationActivity", "android.nfc.action.TECH_DISCOVERED")
        },
        Emulator("melonds", "melonDS", listOf("me.magnum.melonds"), setOf("nds")) { extra(it, "me.magnum.melonds.ui.emulator.EmulatorActivity", "uri") },
        Emulator("m64plus", "M64Plus FZ", listOf("org.mupen64plusae.v3.fzurita.pro", "org.mupen64plusae.v3.fzurita"), setOf("n64")) {
            view(it, "paulscode.android.mupen64plusae.SplashActivity")
        },
        Emulator("flycast", "Flycast", listOf("com.flycast.emulator"), setOf("dc", "naomi", "atomiswave")) { view(it, "com.flycast.emulator.MainActivity") },
        Emulator("azahar", "Azahar", listOf("io.github.azahar_emu.azahar", "org.azahar_emu.azahar"), setOf("3ds")) { view(it) },
        Emulator("cemu", "Cemu", listOf("info.cemu.cemu"), setOf("wiiu")) { view(it) },
        Emulator("armsx3", "ARMSX3", listOf("com.armsx3", "com.armsx3.play"), setOf("ps3")) { view(it) },
        Emulator("vita3k", "Vita3K", listOf("org.vita3k.emulator"), setOf("psvita")) { view(it) },
    )

    /** Every package the app may ask about, for the manifest's list of apps this one may see. */
    val packages: List<String> get() = all.flatMap { it.packages }

    /** The emulators for [system] that are on this device, standalone ones before RetroArch. */
    fun installed(context: Context, system: String): List<InstalledEmulator> =
        all.filter { system in it.systems }.mapNotNull { emulator ->
            emulator.packages.firstOrNull { name -> runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess }?.let { InstalledEmulator(emulator, it) }
        }.sortedBy { it.emulator.id == "retroarch" }

    /**
     * The file an emulator is given for a game on this device: the game's file, or for a game
     * kept as a folder its playlist, its cue sheet, its program, else its largest game file.
     */
    fun playFile(game: File): File? {
        if (game.isFile) return game
        val files = game.walkTopDown().maxDepth(3).filter { it.isFile }.toList()
        for (ending in listOf("m3u", "cue", "gdi", "xex", "xbe", "rpx")) files.filter { it.extension.equals(ending, ignoreCase = true) }.minByOrNull { it.name }?.let { return it }
        files.firstOrNull { it.name.equals("EBOOT.PBP", ignoreCase = true) || it.name.equals("EBOOT.BIN", ignoreCase = true) }?.let { return it }
        return files.filter { GameFiles.isGameFile(it.name) }.maxByOrNull { it.length() }
    }
}
