package com.vincitikus.emulationstore.data.download

import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.LibraryRepository
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.source.SourceGateway
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/**
 * Looks inside a packed game on its source without downloading it: a zip and a 7z keep the list
 * of their files at the end, so a few small reads are enough. A rar keeps no such list and is
 * not looked into.
 */
class ArchivePeek(
    private val library: LibraryRepository,
    private val gateway: SourceGateway,
    private val api: RommApi,
    private val client: OkHttpClient,
) {
    /** The names of the files packed in [game], or null when they cannot be read in [withinMs]. */
    suspend fun names(game: LibraryGame, withinMs: Long = 8_000): List<String>? = withContext(Dispatchers.IO) {
        val kind = Archives.kind(game.fileName)?.takeIf { it != Archives.Kind.Rar } ?: return@withContext null
        val copy = library.copies(game.key).firstOrNull { it.source.type.isRemote && !it.row.isFolder } ?: return@withContext null
        val size = copy.row.sizeBytes.takeIf { it > 0 } ?: return@withContext null
        runCatching {
            withTimeoutOrNull(withinMs) {
                if (copy.source.type == SourceType.RomM) {
                    val url = api.contentUrl(gateway.rommConfig(copy.source), copy.row.remoteKey, copy.row.fileName, asZip = false)
                    names(kind, size) { offset ->
                        val response = client.newCall(Request.Builder().url(url).header("Range", "bytes=$offset-").build()).execute()
                        // A server that ignores the range would send the whole game for every read.
                        if (response.code != 206) { response.close(); throw IOException("No partial reads: HTTP ${response.code}") }
                        response.body.byteStream()
                    }
                } else {
                    gateway.openFiles(copy.source).use { files ->
                        names(kind, size) { offset ->
                            val stream = files.open(copy.row.remoteKey, offset)
                            if (offset > 0 && !stream.resumed) { stream.close(); throw IOException("No partial reads") }
                            stream.input
                        }
                    }
                }
            }
        }.onFailure { AppLog.info("Unzip", "Could not look inside ${game.fileName}: ${it.message}") }.getOrNull()
    }

    companion object {
        /** The file names in an archive of [size] bytes that is read through [open], which starts a read at an offset. */
        fun names(kind: Archives.Kind, size: Long, open: (Long) -> InputStream): List<String> {
            val channel = RangedChannel(size, open)
            return when (kind) {
                Archives.Kind.Zip -> ZipFile.builder().setSeekableByteChannel(channel).get().use { zip ->
                    zip.entries.asSequence().filter { !it.isDirectory }.map { it.name }.toList()
                }
                Archives.Kind.SevenZ -> SevenZFile.builder().setSeekableByteChannel(channel).get().use { archive ->
                    archive.entries.filter { !it.isDirectory }.map { it.name }
                }
                Archives.Kind.Rar -> emptyList()
            }
        }
    }
}

/**
 * A file somewhere else, read piece by piece. Every jump to another place is a new request, so
 * each one fetches a good piece and nearby reads are served from it.
 */
class RangedChannel(private val size: Long, private val open: (Long) -> InputStream) : SeekableByteChannel {
    private var position = 0L
    private var pieceStart = 0L
    private var piece = ByteArray(0)
    private var closed = false

    override fun read(dst: ByteBuffer): Int {
        if (position >= size) return -1
        if (position < pieceStart || position >= pieceStart + piece.size) fetch(maxOf(dst.remaining(), PieceSize))
        val from = (position - pieceStart).toInt()
        val count = minOf(dst.remaining(), piece.size - from)
        if (count <= 0) return -1
        dst.put(piece, from, count)
        position += count
        return count
    }

    private fun fetch(wanted: Int) {
        val length = minOf(wanted.toLong(), size - position).toInt()
        val buffer = ByteArray(length)
        var have = 0
        open(position).use { input ->
            while (have < length) {
                val read = input.read(buffer, have, length - have)
                if (read < 0) break
                have += read
            }
        }
        if (have == 0) throw IOException("Nothing could be read at $position")
        pieceStart = position
        piece = if (have == length) buffer else buffer.copyOf(have)
    }

    override fun write(src: ByteBuffer): Int = throw UnsupportedOperationException()
    override fun position(): Long = position
    override fun position(newPosition: Long): SeekableByteChannel = apply { position = newPosition }
    override fun size(): Long = size
    override fun truncate(size: Long): SeekableByteChannel = throw UnsupportedOperationException()
    override fun isOpen(): Boolean = !closed
    override fun close() { closed = true }

    private companion object {
        const val PieceSize = 128 * 1024
    }
}
