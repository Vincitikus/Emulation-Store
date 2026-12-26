package com.vincitikus.emulationstore.data.extras

import android.util.JsonReader
import android.util.JsonToken
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.download.DownloadRepository
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.library.FolderScanner
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.LibraryRepository
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.RommApi.Companion.api
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.ServerConfig
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.source.SourceGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.Reader

/** What a game's extra file is. [folder] is where it is kept below the game's own folder of extras. */
enum class ExtraKind(val folder: String) {
    Update("updates"), Dlc("dlc");

    companion object {
        /**
         * The kind of a file of a game: what the server calls it, else what its folder inside the
         * game says, by the rule RomM itself uses (the first folder is "update", "updates",
         * "dlc" or "dlcs"). Null for the game's own files and everything else.
         */
        fun of(category: String?, folders: List<String>): ExtraKind? = when (category?.lowercase()) {
            "update" -> Update
            "dlc" -> Dlc
            null, "", "game" -> when (folders.firstOrNull()?.lowercase()) {
                "update", "updates" -> Update
                "dlc", "dlcs" -> Dlc
                else -> null
            }
            else -> null
        }
    }
}

/** One update or DLC file of a game, on the source that has it. */
data class ExtraFile(
    val kind: ExtraKind,
    val sourceId: String,
    /** The server's id of the file. */
    val fileId: Long,
    val name: String,
    val sizeBytes: Long,
    val system: String,
    /** The game's folder name, which names its folder of extras too. */
    val game: String,
    val title: String,
    val cover: String?,
) {
    /** Its key in the download queue, where games are keyed by their game key. */
    val downloadKey: String get() = "$KeyPrefix$sourceId:$fileId"

    companion object {
        const val KeyPrefix = "extra:"
    }
}

enum class ExtraState { Installed, Downloading, Missing }

data class ExtraStatus(val file: ExtraFile, val state: ExtraState, val download: DownloadEntity? = null)

/**
 * Where updates and DLC are kept: beside the games, never among them, so that no launcher lists
 * them as games and an emulator needs one folder added once.
 *
 *     <root>/roms/<console>/...
 *     <root>/updates and dlc/<console>/<Game>/updates/<file>
 *     <root>/updates and dlc/<console>/<Game>/dlc/<file>
 *
 * A console whose games have a folder of their own keeps its extras next to that folder, on the
 * same storage. The user can pick any other folder per console.
 */
object ExtraStorage {
    const val Folder = "updates and dlc"

    /** The folder of [system]'s updates and DLC: the user's pick, else the one beside its games. */
    fun systemDir(settings: AppSettings, system: String): File =
        settings.options(system).extrasFolder?.takeIf { it.isNotBlank() }?.let(::File) ?: defaultDir(settings, system)

    fun defaultDir(settings: AppSettings, system: String): File {
        val games = RomStorage.ownDir(settings, system) ?: File(settings.romRoot.path)
        val beside = games.absoluteFile.parentFile ?: games
        return File(File(beside, Folder), RomStorage.safeName(RomStorage.folderName(settings, system)))
    }

    /** Where [file] ends up. The file sits three folders below [systemDir] at most, which is as deep as Eden looks. */
    fun target(settings: AppSettings, file: ExtraFile): File =
        File(File(File(systemDir(settings, file.system), RomStorage.safeName(file.game)), file.kind.folder), RomStorage.safeName(file.name))

    fun isInstalled(settings: AppSettings, file: ExtraFile): Boolean {
        val target = target(settings, file)
        return target.isFile && (file.sizeBytes <= 0 || target.length() == file.sizeBytes)
    }
}

/** Reads which update and DLC files a RomM game has. */
object RommExtras {
    class Listed(val kind: ExtraKind, val id: Long, val name: String, val size: Long)

    private class Raw(val id: Long, val size: Long, val name: String, val folder: String, val category: String?)

    /** A note somebody wrote about the game on the server. */
    class Note(val title: String, val author: String, val text: String)

    /** What the server says about one game beyond the library list. */
    class Details(val extras: List<Listed>, val manualPath: String?, val manualFile: Listed?, val notes: List<Note>)

    fun fetch(client: OkHttpClient, config: ServerConfig, romId: String): Details {
        val request = Request.Builder().url(config.baseUrl.api("roms", romId).build()).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw RommException("HTTP ${response.code}", response.code)
            details(response.body.charStream())
        }
    }

    fun parse(answer: Reader): List<Listed> = details(answer).extras

    /** A game can have a great many files, so the answer is read as it arrives and only the extras are kept. */
    fun details(answer: Reader): Details {
        var manualPath: String? = null
        val notes = ArrayList<Note>()
        var base: String? = null
        var folder: String? = null
        var name: String? = null
        val raw = ArrayList<Raw>()
        JsonReader(answer).use { json ->
            json.beginObject()
            while (json.hasNext()) {
                when (json.nextName()) {
                    "full_path" -> base = json.textOrNull()
                    "fs_path" -> folder = json.textOrNull()
                    "fs_name" -> name = json.textOrNull()
                    "path_manual" -> manualPath = json.textOrNull()?.takeIf { it.isNotBlank() }
                    "all_user_notes" -> {
                        if (json.peek() != JsonToken.BEGIN_ARRAY) { json.skipValue(); continue }
                        json.beginArray()
                        while (json.hasNext()) readNote(json)?.let(notes::add)
                        json.endArray()
                    }
                    "files" -> {
                        if (json.peek() != JsonToken.BEGIN_ARRAY) { json.skipValue(); continue }
                        json.beginArray()
                        while (json.hasNext()) readFile(json)?.let(raw::add)
                        json.endArray()
                    }
                    else -> json.skipValue()
                }
            }
        }
        val root = (base ?: listOfNotNull(folder, name).joinToString("/")).trim('/')
        val manuals = raw.filter { it.category?.lowercase() == Manual }
        val extras = (raw - manuals.toSet()).mapNotNull { file ->
            val kind = ExtraKind.of(file.category, below(root, file.folder)) ?: return@mapNotNull null
            Listed(kind, file.id, file.name, file.size)
        }.sortedWith(compareBy({ it.kind }, { it.name.lowercase() }))
        return Details(extras, manualPath, manuals.minByOrNull { it.name.lowercase() }?.let { Listed(ExtraKind.Update, it.id, it.name, it.size) }, notes)
    }

    private fun readNote(json: JsonReader): Note? {
        var title = ""
        var author = ""
        var text = ""
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "title" -> title = json.textOrNull().orEmpty()
                "username" -> author = json.textOrNull().orEmpty()
                "content" -> text = json.textOrNull().orEmpty()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return if (text.isBlank() && title.isBlank()) null else Note(title.trim(), author.trim(), text.trim())
    }

    /** The folders of [path] inside the game's folder [root]. */
    fun below(root: String, path: String): List<String> {
        val trimmed = path.trim('/')
        val inside = when {
            trimmed == root -> ""
            trimmed.startsWith("$root/") -> trimmed.removePrefix("$root/")
            else -> ""
        }
        return inside.split('/').filter { it.isNotBlank() }
    }

    private fun readFile(json: JsonReader): Raw? {
        var id = 0L
        var size = 0L
        var name: String? = null
        var folder: String? = null
        var category: String? = null
        var missing = false
        json.beginObject()
        while (json.hasNext()) {
            when (json.nextName()) {
                "id" -> id = json.nextLong()
                "file_size_bytes" -> size = json.nextLong()
                "file_name" -> name = json.textOrNull()
                "file_path" -> folder = json.textOrNull()
                "category" -> category = json.textOrNull()
                "missing_from_fs" -> if (json.peek() == JsonToken.BOOLEAN) missing = json.nextBoolean() else json.skipValue()
                else -> json.skipValue()
            }
        }
        json.endObject()
        val file = name?.takeIf { it.isNotBlank() } ?: return null
        if (missing || id <= 0 || FolderScanner.isJunk(file)) return null
        // Kept only when it can still turn out to be an extra: the rest of a large game is dropped here.
        val named = folder.orEmpty().lowercase().split('/').any { it in FolderNames }
        val manual = category?.lowercase() == Manual && file.endsWith(".pdf", ignoreCase = true)
        if (category?.lowercase() !in Categories && !named && !manual) return null
        return Raw(id, size, file, folder.orEmpty(), category)
    }

    private fun JsonReader.textOrNull(): String? =
        if (peek() == JsonToken.NULL) { nextNull(); null } else if (peek() == JsonToken.STRING) nextString() else { skipValue(); null }

    private val Categories = setOf("update", "dlc")
    private const val Manual = "manual"
    private val FolderNames = setOf("update", "updates", "dlc", "dlcs")
}

/** A note about a game, written by somebody on the server. */
data class GameNote(val title: String, val author: String, val text: String)

data class GamePage(val extras: List<ExtraFile> = emptyList(), val manualUrl: String? = null, val notes: List<GameNote> = emptyList())

/** Lists a game's updates and DLC, knows which are on this device, and queues the others. */
class GameExtras(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val gateway: SourceGateway,
    private val client: OkHttpClient,
    private val downloads: DownloadRepository,
) {
    /** The update and DLC files of [game]. Only RomM knows them, and only for a game kept as a folder. */
    suspend fun list(game: LibraryGame): List<ExtraFile> = page(game).extras

    /** What a RomM server adds to [game]'s page: updates and DLC, a manual, and notes written on the server. */
    suspend fun page(game: LibraryGame): GamePage = withContext(Dispatchers.IO) {
        // The server reads every file of the game to answer, so one answer serves a while.
        known[game.key]?.takeIf { System.currentTimeMillis() - it.first < KeepMs }?.let { return@withContext it.second }
        fetch(game).also { known[game.key] = System.currentTimeMillis() to it }
    }

    private suspend fun fetch(game: LibraryGame): GamePage {
        val copy = library.copies(game.key).firstOrNull { it.source.type == SourceType.RomM } ?: return GamePage()
        val config = gateway.rommConfig(copy.source)
        val details = RommExtras.fetch(client, config, copy.row.remoteKey)
        val extras = if (!copy.row.isFolder) emptyList() else details.extras.map {
            ExtraFile(it.kind, copy.source.id, it.id, it.name, it.size, game.system, copy.row.fileName, game.title, game.coverUrl)
        }
        val manual = details.manualPath?.let { config.resolve("/assets/romm/resources/" + it.trimStart('/')) }
            ?: details.manualFile?.let { config.baseUrl.api("roms", it.id.toString(), "files", "content", it.name).build().toString() }
        return GamePage(extras, manual, details.notes.map { GameNote(it.title, it.author, it.text) })
    }

    /** Fetches the manual at [url] into [folder], once, and returns the file. */
    suspend fun manual(game: LibraryGame, url: String, folder: File): File = withContext(Dispatchers.IO) {
        val target = File(folder, RomStorage.safeName(game.title).take(80) + ".pdf")
        if (target.isFile && target.length() > 0) return@withContext target
        folder.mkdirs()
        val part = File(target.path + ".part")
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw RommException("HTTP ${response.code}", response.code)
            part.outputStream().use { out -> response.body.byteStream().copyTo(out) }
        }
        if (!part.renameTo(target)) throw java.io.IOException("The manual could not be saved")
        target
    }

    /** [files] with their state, kept current while downloads run. */
    fun observe(files: List<ExtraFile>): Flow<List<ExtraStatus>> =
        combine(downloads.all, settings.settings) { queue, current ->
            val queued = queue.associateBy { it.gameKey }
            files.map { file ->
                val download = queued[file.downloadKey]
                val state = when {
                    download?.status?.isActive == true -> ExtraState.Downloading
                    ExtraStorage.isInstalled(current, file) -> ExtraState.Installed
                    else -> ExtraState.Missing
                }
                ExtraStatus(file, state, download)
            }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    suspend fun download(files: List<ExtraFile>) = files.forEach { downloads.enqueueExtra(it) }

    private val known = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, GamePage>>()

    private companion object {
        const val KeepMs = 10 * 60 * 1000L
    }
}
