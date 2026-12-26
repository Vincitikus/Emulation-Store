package com.vincitikus.emulationstore.data.emulators

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.vincitikus.emulationstore.data.library.FolderScanner
import java.io.File
import java.util.zip.ZipFile

/**
 * Puts a console's BIOS files where an emulator looks for them.
 *
 * There are three ways, by emulator. RetroArch reads a folder on shared storage, so the files are
 * copied there. Switch and Wii U emulators keep keys and firmware in their own folder, which the
 * user opens for this app once in the system's folder picker. The rest either let the user pick
 * a BIOS folder inside the emulator, or import the files themselves; for those the app can only
 * say what to do.
 *
 * Emulator folders also hold saves, so files are only added or replaced, never removed.
 */
object EmulatorBios {

    /** An emulator whose own folder can be opened in the system's folder picker. */
    data class Folder(val label: String, val authority: String) {
        /** Where the picker should open: the emulator's folder. */
        val start: Uri get() = DocumentsContract.buildRootUri(authority, RootId)
    }

    /** What the user has to do by hand, for emulators the app cannot write to. */
    enum class Advice { PickOurFolder, ImportInside }

    data class Hint(val emulator: String, val advice: Advice)

    /** The folder below RetroArch's system folder where its cores look for [system]'s BIOS, or null when no core needs one. */
    fun retroArchFolder(system: String): String? = when (system) {
        in NotInRetroArch -> null
        "dc", "dreamcast", "naomi", "naomi2", "atomiswave" -> "dc"
        "ps2" -> "pcsx2/bios"
        else -> ""
    }

    /** Emulators the user has to set up by hand for [system]. */
    fun hints(system: String): List<Hint> = when (system) {
        "nds" -> listOf(Hint("melonDS", Advice.PickOurFolder))
        "ps2" -> listOf(Hint("ARMSX2", Advice.PickOurFolder), Hint("NetherSX2", Advice.ImportInside))
        "psx" -> listOf(Hint("DuckStation", Advice.ImportInside))
        "dc", "dreamcast" -> listOf(Hint("Flycast", Advice.ImportInside))
        "ps3" -> listOf(Hint("ARMSX3", Advice.ImportInside))
        "psvita", "vita" -> listOf(Hint("Vita3K", Advice.ImportInside))
        else -> emptyList()
    }

    /** The installed emulators for [system] whose folder the user can open for this app. */
    fun folders(context: Context, system: String): List<Folder> {
        if (system !in Switch && system != WiiU) return emptyList()
        val packages = context.packageManager
        return packages.queryIntentContentProviders(Intent(DocumentsContract.PROVIDER_INTERFACE), 0).mapNotNull { found ->
            val provider = found.providerInfo ?: return@mapNotNull null
            val authority = provider.authority ?: return@mapNotNull null
            val fits = if (system == WiiU) provider.packageName.startsWith(CemuPackage) else authority == provider.packageName + SwitchSuffix
            if (fits) Folder(provider.applicationInfo.loadLabel(packages).toString(), authority) else null
        }.sortedBy { it.label }
    }

    /** True when RetroArch is installed, or has left its folder on shared storage. */
    fun hasRetroArch(context: Context, shared: File): Boolean =
        File(shared, RetroArchFolder).isDirectory ||
            RetroArchPackages.any { name -> runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess }

    /** The BIOS files in [dir] with their path below it; housekeeping files are left out. */
    fun files(dir: File): List<Pair<String, File>> =
        dir.walkTopDown().onEnter { !FolderScanner.isJunk(it.name) || it == dir }
            .filter { it.isFile && !FolderScanner.isJunk(it.name) }
            .map { it.relativeTo(dir).invariantSeparatorsPath to it }
            .sortedBy { it.first }.toList()

    /**
     * Copies [system]'s BIOS files from [dir] into RetroArch's system folder below [shared].
     * @return how many files were written; files already there with the same size are skipped
     */
    fun copyToRetroArch(system: String, dir: File, shared: File): Int {
        val sub = retroArchFolder(system) ?: return 0
        val target = File(File(shared, RetroArchFolder), sub)
        return files(dir).count { (path, file) ->
            val to = File(target, path)
            if (to.isFile && to.length() == file.length()) return@count false
            to.parentFile?.mkdirs()
            file.copyTo(to, overwrite = true)
            true
        }
    }

    /**
     * Where one of [system]'s files belongs inside its emulator's folder, or null when the
     * emulator has no use for it. "" is the folder itself.
     */
    fun place(system: String, fileName: String): String? {
        val name = fileName.lowercase()
        return when {
            system == WiiU -> if (name == "keys.txt") "" else null
            system in Switch && name.endsWith(".keys") -> "keys"
            system in Switch && name.endsWith(".nca") -> "nand/system/Contents/registered"
            else -> null
        }
    }

    /**
     * Copies [system]'s keys and firmware from [dir] into the emulator folder behind [tree].
     * Firmware packed as a zip is unpacked on the way.
     * @return how many files were written; files already there with the same size are skipped
     */
    fun copyToFolder(system: String, dir: File, tree: DocumentTree): Int {
        var written = 0
        for ((path, file) in files(dir)) {
            val name = path.substringAfterLast('/')
            if (system in Switch && name.endsWith(".zip", ignoreCase = true)) {
                ZipFile(file).use { zip ->
                    for (entry in zip.entries()) {
                        val inner = entry.name.substringAfterLast('/')
                        val folder = place(system, inner)?.takeIf { !entry.isDirectory && inner.endsWith(".nca", ignoreCase = true) } ?: continue
                        if (tree.write(tree.folder(folder), inner, entry.size) { zip.getInputStream(entry) }) written++
                    }
                }
            } else {
                val folder = place(system, name) ?: continue
                if (tree.write(tree.folder(folder), name, file.length()) { file.inputStream() }) written++
            }
        }
        return written
    }

    const val RetroArchFolder = "RetroArch/system"
    private const val RootId = "root"
    private const val WiiU = "wiiu"
    private const val CemuPackage = "info.cemu.cemu"
    private const val SwitchSuffix = ".user"
    private val Switch = setOf("switch", "switch-2")
    private val RetroArchPackages = listOf("com.retroarch", "com.retroarch.aarch64", "com.retroarch.ra32")
    private val NotInRetroArch = setOf("switch", "switch-2", "wiiu", "ps3", "psvita", "vita", "xbox", "xbox360", "ps4", "3ds", "n3ds", "wii", "gamecube", "ngc", "gc")
}
