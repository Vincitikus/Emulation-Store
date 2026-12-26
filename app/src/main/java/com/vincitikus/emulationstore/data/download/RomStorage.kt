package com.vincitikus.emulationstore.data.download

import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.systems.FileNameTags
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/** Where games live on the device, and the file work around them. */
object RomStorage {

    /** The folder name for a system: the user's choice, else what a source calls it, else its slug. */
    fun folderName(settings: AppSettings, system: String): String =
        settings.options(system).folder?.takeIf { it.isNotBlank() }
            ?: settings.prefs.suggestedFolders[system]
            ?: system

    /**
     * The folder of a system's games. A folder that is already there under the same name in
     * other capitals ("Xbox" for "xbox") is that folder, spelled the way it is on the storage.
     */
    fun systemDir(settings: AppSettings, system: String): File =
        ownDir(settings, system) ?: defaultDir(settings, system)

    /** The system's folder inside the ROM folder, where its games are unless the user picked another place. */
    fun defaultDir(settings: AppSettings, system: String): File =
        onDisk(File(settings.romRoot, safeName(folderName(settings, system))))

    /**
     * The folder the user picked for this system's games, which may be on another storage than
     * the ROM folder. Every path of a system (games here, BIOS in BiosStorage) is worked out from
     * the settings in these two objects and nowhere else.
     */
    fun ownDir(settings: AppSettings, system: String): File? =
        settings.options(system).gamesFolder?.takeIf { it.isNotBlank() }?.let(::File)

    /**
     * [file] under the name its folder really lists it by. An SD card finds "xbox" when the
     * folder is called "Xbox", but Android refuses to rename or move anything through a path
     * whose capitals differ from the real ones, so paths are always built from the real name.
     */
    fun onDisk(file: File): File {
        val parent = file.parentFile ?: return file
        val name = nameOnDisk(parent.list()?.asList().orEmpty(), file.name)
        return if (name == file.name) file else File(parent, name)
    }

    /** The entry of [listed] that is [wanted]: spelled the same, else the same in other capitals, else [wanted] itself. */
    fun nameOnDisk(listed: List<String>, wanted: String): String =
        if (wanted in listed) wanted else listed.firstOrNull { it.equals(wanted, ignoreCase = true) } ?: wanted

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
     *
     * The archive's own list says how much room it needs. When the storage has less than that
     * free, nothing is unpacked and [ArchiveTooBigException] says how much is needed.
     */
    fun extractZip(zip: File, destination: File, freeSpace: (File) -> Long = { it.usableSpace }, onProgress: (Long) -> Unit = {}) {
        val root = destination.canonicalFile
        root.mkdirs()
        var written = 0L
        // Read through the archive's list of contents, which copes with every way of writing a zip;
        // reading it front to back fails on archives that RomM makes.
        ZipFile(zip).use { archive ->
            val needed = archive.entries().asSequence().sumOf { maxOf(it.size, 0L) }
            if (needed > freeSpace(root)) {
                root.delete()
                throw ArchiveTooBigException(needed)
            }
            val buffer = ByteArray(BufferSize)
            for (entry in archive.entries()) {
                val out = File(root, entry.name).canonicalFile
                if (!out.path.startsWith(root.path + File.separator)) {
                    throw IOException("Unsafe path in zip: ${entry.name}")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    archive.getInputStream(entry).use { input ->
                        out.outputStream().buffered().use { sink ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                sink.write(buffer, 0, read)
                                written += read
                                // An archive that holds more than its list admits is not to be trusted.
                                if (written > needed) throw IOException("The archive is larger than it says")
                                onProgress(written)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Moves what was unpacked into [staging] to its place in [systemDir] and returns it.
     *
     * A single file takes the archive's name ([baseName]) and keeps its own extension, so the
     * game is found again under the name the library knows. Several files (a disc image in
     * parts) stay together in a folder called [baseName]. A lone wrapping folder is ignored.
     */
    fun installExtracted(staging: File, systemDir: File, baseName: String): File {
        var root = staging
        while (true) {
            val only = root.listFiles()?.singleOrNull()?.takeIf { it.isDirectory } ?: break
            root = only
        }
        matchKeyToDisc(root)
        val children = root.listFiles().orEmpty()
        if (children.isEmpty()) throw IOException("The archive is empty.")
        // A readme packed beside a game does not make it a game of several files.
        val single = children.singleOrNull() ?: children.filterNot(::isNote).singleOrNull()?.takeIf(File::isFile)
        val from = single ?: root
        val name = if (single != null && single.extension.isNotEmpty()) "$baseName.${single.extension}" else baseName
        val target = File(systemDir, safeName(name))
        if (target.exists()) target.deleteRecursively()
        if (!from.renameTo(target)) {
            from.copyRecursively(target, overwrite = true)
        }
        staging.deleteRecursively()
        return target
    }

    /**
     * A disc image that comes with its key as the only other file: emulators look for the key
     * under the image's own name, so a key called something else is renamed to match.
     */
    fun matchKeyToDisc(folder: File) {
        val files = folder.listFiles()?.takeIf { it.size == 2 && it.all(File::isFile) } ?: return
        val disc = files.singleOrNull { it.extension.equals("iso", ignoreCase = true) } ?: return
        val key = files.singleOrNull { it.extension.lowercase() in KeyExtensions } ?: return
        if (key.nameWithoutExtension == disc.nameWithoutExtension) return
        key.renameTo(File(folder, disc.nameWithoutExtension + "." + key.extension))
    }

    private fun isNote(file: File): Boolean = file.isFile && file.extension.lowercase() in NoteExtensions

    private val NoteExtensions = setOf("txt", "nfo", "diz", "url")
    private val KeyExtensions = setOf("key", "dkey")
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
