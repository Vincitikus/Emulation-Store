package com.vincitikus.emulationstore.data.download

import com.vincitikus.emulationstore.data.extras.ExtraKind
import com.vincitikus.emulationstore.data.library.FolderScanner
import android.util.JsonReader
import android.util.JsonToken
import com.vincitikus.emulationstore.data.romm.RommApi.Companion.api
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.ServerAuth
import com.vincitikus.emulationstore.data.romm.ServerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Fetches a game that is a folder on a RomM server one file at a time.
 *
 * RomM offers such a game as one zip made while it is sent. That zip cannot be continued
 * after an interruption, which hurts most with a few very large discs, and the server's web
 * server keeps every file of it open until the last byte, so it runs out of files it may hold
 * open long before a game of tens of thousands of files is through. Each file on its own is
 * cheap for the server, can be continued where it stopped, and files that already arrived are
 * never fetched again.
 *
 * The list of files is kept beside the download, so an interrupted game picks up without
 * asking for the list a second time.
 */
class RommFolderDownload(private val client: OkHttpClient, private val config: ServerConfig) {

    /** One file of a game: where the server keeps it and where it goes under the game's folder. */
    class Entry(val id: Long, val size: Long, val path: String, val category: String? = null)

    class Summary(val files: Int, val bytes: Long)

    private var bearer: String? = null

    /**
     * Asks the server for the files of rom [romId] and writes them to [list]. A game of two
     * hundred thousand files makes this a large answer, so it is read as it arrives.
     */
    fun fetchList(romId: String, list: File): Summary {
        val raw = File(list.path + ".new")
        var base: String? = null
        var folder: String? = null
        var name: String? = null
        val request = Request.Builder().url(config.baseUrl.api("roms", romId).build()).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RommException("HTTP ${response.code}", response.code)
            raw.bufferedWriter().use { out ->
                JsonReader(response.body.charStream()).use { json ->
                    json.beginObject()
                    while (json.hasNext()) {
                        when (json.nextName()) {
                            "full_path" -> base = json.textOrNull()
                            "fs_path" -> folder = json.textOrNull()
                            "fs_name" -> name = json.textOrNull()
                            "files" -> {
                                json.beginArray()
                                // Updates and DLC are not part of the game's own download: they have lists of their own on the game's page.
                                while (json.hasNext()) readFile(json)?.takeIf { ExtraKind.of(it.category, emptyList()) == null }?.let { out.write("${it.id}\t${it.size}\t${it.path}\n") }
                                json.endArray()
                            }
                            else -> json.skipValue()
                        }
                    }
                }
            }
        }
        // Paths arrive counted from the library; the game's folder is cut off the front.
        val root = (base ?: listOfNotNull(folder, name).joinToString("/")).trim('/')
        var files = 0
        var bytes = 0L
        list.bufferedWriter().use { out ->
            raw.forEachLine { line ->
                val entry = parse(line) ?: return@forEachLine
                val path = when {
                    entry.path == root -> root.substringAfterLast('/')
                    entry.path.startsWith("$root/") -> entry.path.removePrefix("$root/")
                    else -> entry.path.substringAfterLast('/')
                }
                // A server that names no kinds still keeps them in folders called "update" or "dlc".
                if (ExtraKind.of(null, path.split('/').dropLast(1)) != null) return@forEachLine
                out.write("${entry.id}\t${entry.size}\t$path\n")
                files++
                bytes += entry.size
            }
            out.write("$EndMark\t$files\t$bytes\n")
        }
        raw.delete()
        return Summary(files, bytes)
    }

    private fun readFile(json: JsonReader): Entry? {
        var id = 0L
        var size = 0L
        var name: String? = null
        var folder: String? = null
        var missing = false
        var category: String? = null
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "category" -> category = json.textOrNull()
                "id" -> id = json.nextLong()
                "file_size_bytes" -> size = json.nextLong()
                "file_name" -> name = json.textOrNull()
                "file_path" -> folder = json.textOrNull()
                "missing_from_fs" -> if (json.peek() == JsonToken.BOOLEAN) missing = json.nextBoolean() else json.skipValue()
                else -> json.skipValue()
            }
        }
        json.endObject()
        val file = name?.takeIf { it.isNotBlank() && '\t' !in it && '\n' !in it } ?: return null
        if (missing || id <= 0) return null
        // Housekeeping folders that an older server lists as part of the game are left on the server.
        if (FolderScanner.isJunk(file) || folder?.split('/')?.any(FolderScanner::isJunk) == true) return null
        return Entry(id, size, listOfNotNull(folder?.trim('/')?.takeIf { it.isNotEmpty() }, file).joinToString("/"), category)
    }

    /**
     * Fetches every file of [list] that is not already whole under [into], [lanes] at a time.
     * [onBytes] hears the size of everything that arrived or was already there.
     */
    suspend fun download(list: File, into: File, lanes: Int = Lanes, onBytes: suspend (Long) -> Unit) {
        val root = into.canonicalFile
        root.mkdirs()
        coroutineScope {
            val queue = Channel<Entry>(lanes * 4)
            launch {
                list.useLines { lines -> for (line in lines) parse(line)?.let { queue.send(it) } }
                queue.close()
            }
            repeat(lanes) {
                launch {
                    val buffer = ByteArray(BufferSize)
                    for (entry in queue) fetchWithPatience(entry, StreamedZip.resolve(root, entry.path), buffer, onBytes)
                }
            }
        }
    }

    private suspend fun fetchWithPatience(entry: Entry, out: File, buffer: ByteArray, onBytes: suspend (Long) -> Unit) {
        if (out.isFile && out.length() == entry.size) {
            onBytes(entry.size)
            return
        }
        var attempt = 0
        while (true) {
            try {
                fetch(entry, out, buffer, onBytes)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // One stumble among thousands of files is no reason to start the game over.
                val permanent = e is RommException && e.httpCode != null && e.httpCode !in RetryCodes
                if (permanent || ++attempt > FileRetries) throw IOException("${entry.path}: ${e.message}", e)
                delay(attempt * 1500L)
            }
        }
    }

    private suspend fun fetch(entry: Entry, out: File, buffer: ByteArray, onBytes: suspend (Long) -> Unit) {
        out.parentFile?.mkdirs()
        if (out.isDirectory) out.deleteRecursively()
        // Only a large file is worth continuing; a small one is simply fetched again.
        val have = if (out.isFile && entry.size > ContinueOver && out.length() in 1 until entry.size) out.length() else 0L
        val url = config.baseUrl.api("roms", entry.id.toString(), "files", "content", entry.path.substringAfterLast('/')).build()
        val request = Request.Builder().url(url).apply {
            if (have > 0) header("Range", "bytes=$have-")
            authorization()?.let { header("Authorization", it) }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401 && bearer != null) {
                // The pass ran out: the next attempt signs in again.
                bearer = null
                signedIn = false
                throw IOException("The sign-in ran out")
            }
            if (!response.isSuccessful) throw RommException("HTTP ${response.code}", response.code)
            val continued = have > 0 && response.code == 206
            var written = if (continued) have else 0L
            if (continued) onBytes(have)
            FileOutputStream(out, continued).use { sink ->
                val input = response.body.byteStream()
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    sink.write(buffer, 0, read)
                    written += read
                    coroutineContext.ensureActive()
                    onBytes(read.toLong())
                }
            }
            if (written != entry.size) {
                if (written > entry.size) out.delete()
                throw IncompleteDownloadException(written, entry.size)
            }
        }
    }

    private var signedIn = false

    /**
     * A name and password cost the server a slow check on every single request. For thousands
     * of files they are traded once for a pass that is quick to check; a server that gives
     * none is asked the usual way.
     */
    @Synchronized
    private fun authorization(): String? {
        val basic = config.auth as? ServerAuth.Basic ?: return null
        if (signedIn) return bearer
        signedIn = true
        bearer = runCatching {
            val form = FormBody.Builder()
                .add("grant_type", "password").add("username", basic.username).add("password", basic.password)
                .add("scope", "roms.read").build()
            val request = Request.Builder().url(config.baseUrl.api("token").build()).post(form)
                .tag(ServerAuth::class.java, ServerAuth.None).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                Json.parseToJsonElement(response.body.string()).jsonObject["access_token"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
            }
        }.getOrNull()
        return bearer
    }

    companion object {
        const val Lanes = 4
        private const val FileRetries = 3
        private const val BufferSize = 128 * 1024
        private const val ContinueOver = 4L * 1024 * 1024
        private const val EndMark = "#end"
        private val RetryCodes = setOf(408, 429, 500, 502, 503, 504)

        /** What a finished list holds, or null when it is missing or was cut off while written. */
        fun summary(list: File): Summary? {
            if (!list.isFile) return null
            val last = runCatching { tail(list) }.getOrNull() ?: return null
            val parts = last.split('\t')
            if (parts.size != 3 || parts[0] != EndMark) return null
            return Summary(parts[1].toIntOrNull() ?: return null, parts[2].toLongOrNull() ?: return null)
        }

        /**
         * The playlist a game of several discs needs so that an emulator can swap between
         * them: the discs straight in the game's folder, in order, one per line. Null when the
         * game is not such a set (fewer than two numbered discs).
         *
         * Where a disc comes as a sheet with its tracks (.cue with .bin files), the sheet is
         * the disc and the tracks are left out.
         */
        fun playlist(list: File): String? {
            val names = list.useLines { lines -> lines.mapNotNull(::parse).map { it.path }.filter { '/' !in it }.toList() }
            val sheets = names.any { it.extension() in SheetExtensions }
            val discs = names
                .filter { it.extension() != "m3u" && !(sheets && it.extension() in TrackExtensions) }
                .mapNotNull { name -> discNumber(name)?.let { it to name } }
                .sortedWith(compareBy({ it.first }, { it.second }))
            return if (discs.size < 2) null else discs.joinToString("\n") { it.second } + "\n"
        }

        /** The disc a file name says it is: "(Disc 2)", "(CD 2)", "(Disk 1 of 2)", "(Disc B)". */
        fun discNumber(name: String): Int? {
            val match = DiscTag.find(name) ?: return null
            return match.groupValues[1].toIntOrNull() ?: match.groupValues[2].firstOrNull()?.let { it.lowercaseChar() - 'a' + 1 }
        }

        private val DiscTag = Regex("""\((?:disc|disk|cd|disque)(?:\s*([0-9]+)[a-z]?|\s+([a-z]))(?:\s+of\s+[0-9]+)?\)""", RegexOption.IGNORE_CASE)
        private val SheetExtensions = setOf("cue", "gdi", "ccd", "mds")
        private val TrackExtensions = setOf("bin", "raw", "img", "sub", "mdf", "wav", "ogg", "flac", "mp3")

        private fun String.extension(): String = substringAfterLast('.', "").lowercase()

        /** The only file of a list that holds exactly one, straight in the game's place. */
        fun onlyFile(list: File): String? =
            list.useLines { lines -> lines.mapNotNull(::parse).take(2).toList() }.singleOrNull()?.path?.takeIf { '/' !in it }

        private fun tail(file: File): String? = java.io.RandomAccessFile(file, "r").use { raf ->
            val from = maxOf(0L, raf.length() - 200)
            raf.seek(from)
            val bytes = ByteArray((raf.length() - from).toInt())
            raf.readFully(bytes)
            String(bytes, Charsets.UTF_8).trimEnd('\n').substringAfterLast('\n')
        }

        private fun parse(line: String): Entry? {
            if (line.startsWith("#")) return null
            val parts = line.split('\t', limit = 3)
            if (parts.size != 3) return null
            return Entry(parts[0].toLongOrNull() ?: return null, parts[1].toLongOrNull() ?: return null, parts[2])
        }

        private fun JsonReader.textOrNull(): String? =
            if (peek() == JsonToken.NULL) { nextNull(); null } else nextString()
    }
}
