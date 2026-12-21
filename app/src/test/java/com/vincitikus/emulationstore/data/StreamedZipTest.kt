package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.download.StreamedZip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * An archive the way nginx's mod_zip writes one, which is what a RomM server sends for a
 * game that is a folder: stored files, sizes in front, the checksum in a record behind.
 * With [wide] the sizes sit in a zip64 field, as for files over 4 GB.
 */
internal fun serverZip(files: List<Pair<String, ByteArray>>, wide: Boolean = false, damage: Boolean = false): ByteArray {
    val out = ByteArrayOutputStream()
    fun le(size: Int, fill: ByteBuffer.() -> Unit) = out.write(ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply(fill).array())
    for ((name, data) in files) {
        val nameBytes = name.toByteArray()
        val time = 9 // the timestamp field mod_zip always adds
        le(30) {
            putInt(0x04034b50); putShort(if (wide) 45 else 10); putShort((0x0800 or 0x08).toShort()); putShort(0)
            putInt(0); putInt(0)
            putInt(if (wide) -1 else data.size); putInt(if (wide) -1 else data.size)
            putShort(nameBytes.size.toShort()); putShort((time + if (wide) 20 else 0).toShort())
        }
        out.write(nameBytes)
        le(time) { putShort(0x5455); putShort(5); put(3); putInt(0) }
        if (wide) le(20) { putShort(1); putShort(16); putLong(data.size.toLong()); putLong(data.size.toLong()) }
        out.write(data)
        val crc = CRC32().apply { update(data) }.value.toInt() + if (damage) 1 else 0
        if (wide) le(24) { putInt(0x08074b50); putInt(crc); putLong(data.size.toLong()); putLong(data.size.toLong()) }
        else le(16) { putInt(0x08074b50); putInt(crc); putInt(data.size); putInt(data.size) }
    }
    // The list of contents follows; reading stops at its first record.
    le(46) { putInt(0x02014b50) }
    return out.toByteArray()
}

class StreamedZipTest {
    @get:Rule val tmp = TemporaryFolder()

    private val files = listOf(
        "game.nsp" to ByteArray(700_000) { (it * 7).toByte() },
        "romfs/data/a.bin" to ByteArray(3) { 1 },
        "romfs/empty.txt" to ByteArray(0),
        "romfs/data/b: odd?.bin" to "hello".toByteArray(),
    )

    private fun unpack(zip: ByteArray, into: File) = runBlocking {
        var seen = 0L
        val result = StreamedZip.unpack(ByteArrayInputStream(zip), into) { seen += it }
        result to seen
    }

    @Test fun `unpacks a server-made archive while reading it`() {
        val into = File(tmp.root, "game")
        val (result, seen) = unpack(serverZip(files), into)
        assertEquals(4, result.files)
        assertEquals(0, result.skipped)
        assertEquals(files.sumOf { it.second.size }.toLong(), seen)
        assertArrayEquals(files[0].second, File(into, "game.nsp").readBytes())
        assertArrayEquals(files[1].second, File(into, "romfs/data/a.bin").readBytes())
        assertTrue(File(into, "romfs/empty.txt").isFile)
        // Characters an SD card refuses are replaced.
        assertEquals("hello", File(into, "romfs/data/b_ odd_.bin").readText())
    }

    @Test fun `reads sizes from the wide field of big files`() {
        val into = File(tmp.root, "wide")
        val (result, _) = unpack(serverZip(files, wide = true), into)
        assertEquals(4, result.files)
        assertArrayEquals(files[0].second, File(into, "game.nsp").readBytes())
        assertEquals("hello", File(into, "romfs/data/b_ odd_.bin").readText())
    }

    @Test fun `a second pass keeps complete files and rewrites a cut one`() {
        val into = File(tmp.root, "again")
        unpack(serverZip(files), into)
        val kept = File(into, "romfs/data/a.bin")
        val stamp = kept.lastModified()
        File(into, "game.nsp").writeBytes(ByteArray(100)) // as left by an interrupted download
        val (result, seen) = unpack(serverZip(files), into)
        assertEquals(4, result.files)
        assertEquals(3, result.skipped)
        assertEquals(files.sumOf { it.second.size }.toLong(), seen)
        assertArrayEquals(files[0].second, File(into, "game.nsp").readBytes())
        assertEquals(stamp, kept.lastModified())
    }

    @Test fun `an archive that ends early fails and keeps what is complete`() {
        val into = File(tmp.root, "cut")
        val zip = serverZip(files)
        assertThrows(IOException::class.java) { unpack(zip.copyOf(700_100), into) }
        assertThrows(IOException::class.java) { unpack(zip.copyOf(300_000), File(tmp.root, "cut2")) }
        // The whole first file and its record fit in the first cut, so a later pass skips it.
        val (result, _) = unpack(zip, into)
        assertEquals(1, result.skipped)
    }

    @Test fun `an archive cut off right between two files is not taken as complete`() {
        val cut = serverZip(files.take(1)).size - 46
        val error = assertThrows(IOException::class.java) { unpack(serverZip(files).copyOf(cut), File(tmp.root, "between")) }
        assertTrue(error.message, error.message!!.contains("after 1 files"))
    }

    @Test fun `a damaged file is thrown away`() {
        val into = File(tmp.root, "bad")
        assertThrows(IOException::class.java) { unpack(serverZip(files.take(1), damage = true), into) }
        assertFalse(File(into, "game.nsp").exists())
    }

    @Test fun `entries may not leave the folder`() {
        assertThrows(IOException::class.java) { unpack(serverZip(listOf("../evil.txt" to byteArrayOf(1))), File(tmp.root, "slip")) }
        assertFalse(File(tmp.root, "evil.txt").exists())
    }

    @Test fun `also reads a plain stored archive`() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in files.take(2)) {
                zip.putNextEntry(ZipEntry(name).apply {
                    method = ZipEntry.STORED; size = data.size.toLong(); compressedSize = size; crc = CRC32().apply { update(data) }.value
                })
                zip.write(data)
                zip.closeEntry()
            }
        }
        val into = File(tmp.root, "plain")
        val (result, _) = unpack(bytes.toByteArray(), into)
        assertEquals(2, result.files)
        assertArrayEquals(files[0].second, File(into, "game.nsp").readBytes())
    }

    @Test fun `a compressed archive is refused with a clear error`() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip -> zip.putNextEntry(ZipEntry("a.txt")); zip.write(ByteArray(500)); zip.closeEntry() }
        assertThrows(IOException::class.java) { unpack(bytes.toByteArray(), File(tmp.root, "deflated")) }
    }
}
