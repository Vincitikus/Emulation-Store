package com.vincitikus.emulationstore.data.download

import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.systems.FileNameTags
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/** Where games live on the device, and the file work around them. */
object RomStorage {

    /** The folder name for a system: the user's choice, else what a source calls it, else its slug. */
    fun folderName(settings: AppSettings, system: String): String =
        settings.options(system).folder?.takeIf { it.isNotBlank() }
            ?: settings.prefs.suggestedFolders[system]
            ?: system

    fun systemDir(settings: AppSettings, system: String): File =
        File(settings.romRoot, safeName(folderName(settings, system)))

    /** Where a downloaded game ends up: a file, or a folder for a multi-file game. */
    fun target(settings: AppSettings, system: String, fileName: String): File =
        File(systemDir(settings, system), safeName(fileName))

    /**
     * The game's file or folder on this device, if it is there: an exact name match, or
     * something with the same name and another extension (an unpacked zip, a .chd of a .cue).
     */
    fun findInstalled(settings: AppSettings, system: String, fileName: String): File? {
        val dir = systemDir(settings, system)
        File(dir, safeName(fileName)).takeIf { it.exists() }?.let { return it }
        val base = FileNameTags.stripExtension(fileName).lowercase()
        return dir.listFiles()?.firstOrNull { !isPartial(it.name) && FileNameTags.stripExtension(it.name).lowercase() == base }
    }

    fun delete(file: File): Boolean = if (file.isDirectory) file.deleteRecursively() else file.delete()

    fun isPartial(name: String): Boolean = name.endsWith(PartSuffix) || name.endsWith(StagingSuffix)

    /**
     * Makes a server-provided name safe to use as a single path element: no separators,
     * no "..", no characters that FAT/exFAT SD cards reject.
     */
    fun safeName(name: String): String {
        val leaf = name.replace('\\', '/').substringAfterLast('/')
        val cleaned = leaf.replace(Regex("""[\u0000-\u001f<>:"|?*]"""), "_").trim().trimEnd('.')
        return when {
            cleaned.isEmpty() || cleaned == "." || cleaned == ".." -> "_"
            else -> cleaned
        }
    }

    /**
     * Unpacks [zip] into [destination], refusing entries that would escape it (zip slip).
     * [onProgress] receives the bytes written so far and may throw to stop.
     */
    fun extractZip(zip: File, destination: File, onProgress: (Long) -> Unit = {}) {
        val root = destination.canonicalFile
        root.mkdirs()
        var written = 0L
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            val buffer = ByteArray(BufferSize)
            while (true) {
                val entry = input.nextEntry ?: break
                val out = File(root, entry.name).canonicalFile
                if (!out.path.startsWith(root.path + File.separator)) {
                    throw IOException("Unsafe path in zip: ${entry.name}")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().buffered().use { sink ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            sink.write(buffer, 0, read)
                            written += read
                            onProgress(written)
                        }
                    }
                }
                input.closeEntry()
            }
        }
    }

    const val PartSuffix = ".part"
    const val StagingSuffix = ".staging"
    private const val BufferSize = 64 * 1024
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value >= 100) "%.0f %s".format(value, units[unit]) else "%.1f %s".format(value, units[unit])
}
