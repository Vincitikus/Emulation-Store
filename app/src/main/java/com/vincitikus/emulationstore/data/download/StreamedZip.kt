package com.vincitikus.emulationstore.data.download

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32

/**
 * Unpacks a zip while it arrives, without ever holding the archive itself.
 *
 * A RomM server sends a game that is a folder as one zip made on the fly: every file is stored
 * as it is (not compressed), with its size in front and its checksum behind. Java's own stream
 * reader refuses that combination, and keeping the archive first would need the space twice
 * and puts a limit on its size. Here each file is written straight to its place as it comes in,
 * so a game of any size and any number of files works.
 *
 * Files that are already there in full are not written again: an interrupted download that
 * starts over only has to fetch what is missing onto the disk.
 */
object StreamedZip {

    class Result(val files: Int, val skipped: Int)

    /**
     * Reads the zip on [input] into [into]. [onBytes] hears every chunk of file content that
     * went by, written or skipped, and may throw to stop.
     */
    suspend fun unpack(input: InputStream, into: File, onBytes: suspend (Long) -> Unit = {}): Result {
        val root = into.canonicalFile
        root.mkdirs()
        val buffer = ByteArray(BufferSize)
        val head = ByteArray(LocalHeaderSize)
        var files = 0
        var skipped = 0
        var last: String? = null
        while (true) {
            // Only the list of contents that closes an archive says that every file is in. A
            // stream that just stops between two files was cut off on the way.
            if (!readFully(input, head, 0, 4, eofAllowed = true)) {
                throw EOFException("The download ended early, after $files files" + (last?.let { " (the last one was $it)" } ?: ""))
            }
            val signature = int(head, 0)
            if (signature == ContentsSignature || signature == EndSignature) break
            if (signature != LocalHeaderSignature) {
                throw IOException("The download is not readable after $files files" + (last?.let { " (the last one was $it)" } ?: ""))
            }
            readFully(input, head, 4, LocalHeaderSize - 4)
            val flags = short(head, 6)
            val method = short(head, 8)
            var size = int(head, 18).toLong() and 0xffffffffL
            var unpacked = int(head, 22).toLong() and 0xffffffffL
            val name = String(read(input, short(head, 26)), Charsets.UTF_8)
            val extra = read(input, short(head, 28))
            // Sizes that don't fit in four bytes are in an extra field, and so is the checksum record's width.
            val wide = size == 0xffffffffL || unpacked == 0xffffffffL
            if (wide) {
                val at = extraField(extra, Zip64Tag) ?: throw IOException("The archive gives no size for $name")
                unpacked = long(extra, at)
                size = long(extra, at + 8)
            }
            if (method != Stored || size != unpacked) throw IOException("The archive is compressed in a way this app can't read while downloading ($name)")

            last = name
            if (name.endsWith("/")) {
                resolve(root, name).mkdirs()
            } else {
                val out = resolve(root, name)
                if (out.isFile && out.length() == size) {
                    skip(input, size, buffer, onBytes)
                    skipped++
                } else {
                    out.parentFile?.mkdirs()
                    val crc = write(input, out, size, buffer, onBytes)
                    if (flags and HasDescriptor != 0) {
                        val expected = descriptorCrc(input, wide)
                        if (expected != crc) {
                            out.delete()
                            throw IOException("$name arrived damaged")
                        }
                        files++
                        continue
                    }
                    val expected = int(head, 14).toLong() and 0xffffffffL
                    if (expected != 0L && expected != crc) {
                        out.delete()
                        throw IOException("$name arrived damaged")
                    }
                }
                files++
            }
            if (flags and HasDescriptor != 0) descriptorCrc(input, wide)
        }
        return Result(files, skipped)
    }

    private suspend fun write(input: InputStream, out: File, size: Long, buffer: ByteArray, onBytes: suspend (Long) -> Unit): Long {
        val crc = CRC32()
        var left = size
        out.outputStream().use { sink ->
            while (left > 0) {
                val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (read < 0) throw EOFException("The download ended in the middle of ${out.name}")
                sink.write(buffer, 0, read)
                crc.update(buffer, 0, read)
                left -= read
                onBytes(read.toLong())
            }
        }
        return crc.value
    }

    private suspend fun skip(input: InputStream, size: Long, buffer: ByteArray, onBytes: suspend (Long) -> Unit) {
        var left = size
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) throw EOFException("The download ended early")
            left -= read
            onBytes(read.toLong())
        }
    }

    /** The record behind a file's content: an optional signature, the checksum, then both sizes. */
    private fun descriptorCrc(input: InputStream, wide: Boolean): Long {
        val sizes = if (wide) 16 else 8
        val first = read(input, 4)
        val crc = if (int(first, 0) == DescriptorSignature) read(input, 4) else first
        read(input, sizes)
        return int(crc, 0).toLong() and 0xffffffffL
    }

    /** The place of an entry under [root]; each part of its path is made safe, and none may lead outside. */
    internal fun resolve(root: File, name: String): File {
        val parts = name.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." }
        if (parts.isEmpty() || parts.any { it == ".." }) throw IOException("Unsafe path in zip: $name")
        val out = parts.fold(root) { dir, part -> File(dir, RomStorage.safeName(part)) }.canonicalFile
        if (!out.path.startsWith(root.path + File.separator)) throw IOException("Unsafe path in zip: $name")
        return out
    }

    private fun extraField(extra: ByteArray, tag: Int): Int? {
        var at = 0
        while (at + 4 <= extra.size) {
            val length = short(extra, at + 2)
            if (short(extra, at) == tag && at + 4 + 16 <= extra.size && length >= 16) return at + 4
            at += 4 + length
        }
        return null
    }

    private fun read(input: InputStream, count: Int): ByteArray = ByteArray(count).also { readFully(input, it, 0, count) }

    private fun readFully(input: InputStream, into: ByteArray, offset: Int, count: Int, eofAllowed: Boolean = false): Boolean {
        var done = 0
        while (done < count) {
            val read = input.read(into, offset + done, count - done)
            if (read < 0) {
                if (eofAllowed && done == 0) return false
                throw EOFException("The download ended early")
            }
            done += read
        }
        return true
    }

    private fun short(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)

    private fun int(b: ByteArray, at: Int): Int = short(b, at) or (short(b, at + 2) shl 16)

    private fun long(b: ByteArray, at: Int): Long = (int(b, at).toLong() and 0xffffffffL) or (int(b, at + 4).toLong() shl 32)

    private const val LocalHeaderSignature = 0x04034b50
    private const val ContentsSignature = 0x02014b50
    private const val EndSignature = 0x06054b50
    private const val DescriptorSignature = 0x08074b50
    private const val LocalHeaderSize = 30
    private const val HasDescriptor = 0x08
    private const val Stored = 0
    private const val Zip64Tag = 0x0001
    private const val BufferSize = 256 * 1024
}
