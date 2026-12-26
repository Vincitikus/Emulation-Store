package com.vincitikus.emulationstore.data.download

import com.vincitikus.emulationstore.data.systems.DeviceKind
import com.vincitikus.emulationstore.data.systems.SystemCatalog

/**
 * Says whether a console's packed games (zip, 7z, rar) are better unpacked or kept as they are,
 * and why, from three things: what kind of file it is, what the console's emulators are known
 * to need, and which emulators are installed on this device.
 *
 * It is the default while the user has not chosen for the console, and the recommendation of
 * the question asked at the console's first packed download.
 */
object UnzipAdvice {
    enum class Reason {
        /** An arcade set only works as the packed file it is. */
        ArcadeSet,
        /** No emulator opens a .rar. */
        RarNeedsUnpacking,
        /** An installed emulator for the console cannot open packed games. */
        EmulatorNeedsFiles,
        /** The console's emulators need the game unpacked. */
        ConsoleNeedsFiles,
        /** RetroArch is installed and opens the console's packed games as they are. */
        EmulatorOpensPacked,
        /** The console's emulators usually open packed games as they are. */
        ConsoleOpensPacked,
    }

    data class Advice(val unpack: Boolean, val reason: Reason, val emulator: String? = null)

    /** An emulator that only opens games that are not packed. */
    private class Standalone(val name: String, val packages: List<String>, val systems: Set<String>)

    private val NeedFiles = listOf(
        Standalone("Dolphin", listOf("org.dolphinemu.dolphinemu"), setOf("ngc", "wii")),
        Standalone("DuckStation", listOf("com.github.stenzek.duckstation"), setOf("psx")),
        Standalone("NetherSX2", listOf("xyz.aethersx2.android"), setOf("ps2")),
        Standalone("PPSSPP", listOf("org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"), setOf("psp")),
        Standalone("Eden", listOf("dev.eden.eden_emulator", "dev.legacy.eden_emulator"), setOf("switch", "switch-2")),
        Standalone("Cemu", listOf("info.cemu.cemu"), setOf("wiiu")),
        Standalone("ARMSX3", listOf("com.armsx3", "com.armsx3.play"), setOf("ps3")),
    )
    private val RetroArch = listOf("com.retroarch", "com.retroarch.aarch64", "com.retroarch.ra32")

    /** Every package [advise] may ask about, for the manifest's list of apps this one may see. */
    val Packages: List<String> get() = NeedFiles.flatMap { it.packages } + RetroArch

    /** [installed] answers whether a package is on this device. */
    fun advise(system: String, fileName: String, installed: (String) -> Boolean): Advice {
        if (SystemCatalog.get(system)?.kind == DeviceKind.Arcade) return Advice(false, Reason.ArcadeSet)
        if (Archives.kind(fileName) == Archives.Kind.Rar) return Advice(true, Reason.RarNeedsUnpacking)
        NeedFiles.firstOrNull { system in it.systems && it.packages.any(installed) }?.let { return Advice(true, Reason.EmulatorNeedsFiles, it.name) }
        if (SystemCatalog.unzipByDefault(system)) return Advice(true, Reason.ConsoleNeedsFiles)
        if (RetroArch.any(installed)) return Advice(false, Reason.EmulatorOpensPacked, "RetroArch")
        return Advice(false, Reason.ConsoleOpensPacked)
    }
}
