package com.vincitikus.emulationstore.data.bios

import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.settings.AppSettings
import java.io.File
import java.security.MessageDigest

/** Where BIOS files live on the device, and the file checks around them. */
object BiosStorage {

    /** A console's sub-folder of the BIOS folder, named like its folder of games. */
    fun defaultDir(settings: AppSettings, system: String): File =
        File(settings.biosRoot, RomStorage.safeName(RomStorage.folderName(settings, system)))

    /** A console's BIOS folder: the one the user picked for it, else [defaultDir]. */
    fun systemDir(settings: AppSettings, system: String): File =
        settings.options(system).biosFolder?.takeIf { it.isNotBlank() }?.let(::File) ?: defaultDir(settings, system)

    /** Where a BIOS file ends up. Sub-folders in [fileName] are kept, each made safe on its own. */
    fun target(settings: AppSettings, system: String, fileName: String): File =
        fileName.split('/').filter { it.isNotBlank() }.fold(systemDir(settings, system)) { dir, part -> File(dir, RomStorage.safeName(part)) }

    /** True when the file is on this device, with the size its source lists when it lists one. */
    fun isInstalled(settings: AppSettings, file: BiosFile): Boolean {
        val target = target(settings, file.system, file.fileName)
        return target.isFile && (file.sizeBytes <= 0 || target.length() == file.sizeBytes)
    }

    /** The MD5 of [file] as lower-case hex. */
    fun md5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(BufferSize)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private const val BufferSize = 64 * 1024
}
