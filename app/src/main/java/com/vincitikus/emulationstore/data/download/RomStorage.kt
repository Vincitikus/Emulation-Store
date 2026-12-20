package com.vincitikus.emulationstore.data.download

import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.settings.AppSettings
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/** Where games live on the device, and the file work around them. */
object RomStorage {

    /** The folder for a platform, honouring the user's override. */
    fun platformDir(settings: AppSettings, platformSlug: String, platformFsSlug: String): File {
        val name = settings.folderOverrides[platformSlug] ?: platformFsSlug.ifBlank { platformSlug }
        return File(settings.romRoot, safeName(name))
    }

    /** Where a downloaded rom ends up: a file, or a folder for a multi-file rom. */
    fun target(settings: AppSettings, rom: Rom): File =
        File(platformDir(settings, rom.platformSlug, rom.platformFsSlug), safeName(rom.fsName))

    fun isInstalled(settings: AppSettings, rom: Rom): Boolean = target(settings, rom).exists()

    fun delete(settings: AppSettings, rom: Rom): Boolean {
        val file = target(settings, rom)
        return if (file.isDirectory) file.deleteRecursively() else file.delete()
    }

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
     * [onProgress] receives the bytes written so far.
     */
    fun extractZip(zip: File, destination: File, onProgress: (Long) -> Unit = {}) {
        val root = destination.canonicalFile
        root.mkdirs()
        var written = 0L
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER)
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

    private const val DEFAULT_BUFFER = 64 * 1024
}
