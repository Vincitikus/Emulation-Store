package com.vincitikus.emulationstore.data.download

import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer

/** The packed downloads the app can unpack: zip, 7z and rar. */
object Archives {
    enum class Kind { Zip, SevenZ, Rar }

    fun kind(fileName: String): Kind? = when (fileName.substringAfterLast('.', "").lowercase()) {
        "zip" -> Kind.Zip
        "7z" -> Kind.SevenZ
        "rar" -> Kind.Rar
        else -> null
    }

    fun isArchive(fileName: String): Boolean = kind(fileName) != null

    /**
     * Unpacks [archive] into [destination] by what [name] ends in, refusing entries that would
     * escape it. [onProgress] receives the bytes written so far and may throw to stop.
     *
     * The archive's own list says how much room it needs. When the storage has less than that
     * free, nothing is unpacked and [ArchiveTooBigException] says how much is needed.
     */
    fun extract(
        archive: File,
        destination: File,
        name: String = archive.name,
        freeSpace: (File) -> Long = { it.usableSpace },
        onProgress: (Long) -> Unit = {},
    ) = when (kind(name)) {
        Kind.SevenZ -> extractSevenZ(archive, destination, freeSpace, onProgress)
        Kind.Rar -> extractRar(archive, destination, freeSpace, onProgress)
        else -> RomStorage.extractZip(archive, destination, freeSpace, onProgress)
    }

    private fun extractSevenZ(archive: File, destination: File, freeSpace: (File) -> Long, onProgress: (Long) -> Unit) {
        SevenZFile.builder().setFile(archive).get().use { sevenZ ->
            val out = Unpacked(destination, sevenZ.entries.sumOf { maxOf(it.size, 0L) }, freeSpace, onProgress)
            val buffer = ByteArray(BufferSize)
            while (true) {
                val entry = sevenZ.nextEntry ?: break
                if (entry.isDirectory) {
                    out.folder(entry.name)
                    continue
                }
                out.file(entry.name).use { sink ->
                    while (true) {
                        val read = sevenZ.read(buffer)
                        if (read < 0) break
                        out.write(sink, buffer, read)
                    }
                }
            }
        }
    }

    /**
     * Rar is read by the libarchive library, which is native code and only present for the
     * processors the app is built for. Where it cannot be loaded the caller gets an IOException.
     */
    private fun extractRar(archive: File, destination: File, freeSpace: (File) -> Long, onProgress: (Long) -> Unit) {
        try {
            // A first pass over the headers only, to know how much room the contents need.
            var needed = 0L
            readRar(archive) { handle, entry ->
                if (ArchiveEntry.isEncrypted(entry)) throw IOException("The archive is protected by a password")
                if (ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFREG) needed += maxOf(ArchiveEntry.size(entry), 0L)
                Archive.readDataSkip(handle)
            }
            val out = Unpacked(destination, needed, freeSpace, onProgress)
            val buffer = ByteBuffer.allocateDirect(BufferSize)
            val bytes = ByteArray(BufferSize)
            readRar(archive) { handle, entry ->
                val name = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
                    ?: throw IOException("An entry of the archive has no name")
                when (ArchiveEntry.filetype(entry)) {
                    ArchiveEntry.AE_IFDIR -> out.folder(name)
                    ArchiveEntry.AE_IFREG -> out.file(name).use { sink ->
                        while (true) {
                            buffer.clear()
                            Archive.readData(handle, buffer)
                            buffer.flip()
                            val read = buffer.remaining()
                            if (read == 0) break
                            buffer.get(bytes, 0, read)
                            out.write(sink, bytes, read)
                        }
                    }
                    // Links and device files have no place in a game.
                    else -> Archive.readDataSkip(handle)
                }
            }
        } catch (e: LinkageError) {
            throw IOException("Rar archives cannot be unpacked on this device", e)
        }
    }

    private inline fun readRar(archive: File, onEntry: (handle: Long, entry: Long) -> Unit) {
        val handle = Archive.readNew()
        try {
            Archive.readSupportFilterAll(handle)
            Archive.readSupportFormatRar(handle)
            Archive.readSupportFormatRar5(handle)
            Archive.readOpenFileName(handle, archive.path.toByteArray(Charsets.UTF_8), BufferSize.toLong())
            while (true) {
                val entry = Archive.readNextHeader(handle)
                if (entry == 0L) break
                onEntry(handle, entry)
            }
        } finally {
            runCatching { Archive.readFree(handle) }
        }
    }

    /** Where unpacked files go, with the checks every kind of archive needs. */
    private class Unpacked(destination: File, private val needed: Long, freeSpace: (File) -> Long, private val onProgress: (Long) -> Unit) {
        private val root: File = destination.canonicalFile
        private var written = 0L

        init {
            root.mkdirs()
            if (needed > freeSpace(root)) {
                root.delete()
                throw ArchiveTooBigException(needed)
            }
        }

        private fun inside(name: String): File {
            val out = File(root, name.replace('\\', '/')).canonicalFile
            if (!out.path.startsWith(root.path + File.separator)) throw IOException("Unsafe path in archive: $name")
            return out
        }

        fun folder(name: String) {
            inside(name).mkdirs()
        }

        fun file(name: String): OutputStream {
            val out = inside(name)
            out.parentFile?.mkdirs()
            return out.outputStream().buffered()
        }

        fun write(sink: OutputStream, bytes: ByteArray, count: Int) {
            sink.write(bytes, 0, count)
            written += count
            // An archive that holds more than its list admits is not to be trusted.
            if (written > needed) throw IOException("The archive is larger than it says")
            onProgress(written)
        }
    }

    private const val BufferSize = 256 * 1024
}
