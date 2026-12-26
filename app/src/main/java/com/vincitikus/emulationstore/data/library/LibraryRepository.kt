package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.db.AppDatabase
import com.vincitikus.emulationstore.data.db.FavoriteEntity
import com.vincitikus.emulationstore.data.db.GameDetail
import com.vincitikus.emulationstore.data.db.GameEntity
import com.vincitikus.emulationstore.data.db.GameRow
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.source.EndpointSelector
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.data.systems.SystemInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

/** One game as the library shows it: every source that has it, merged into one entry. */
data class LibraryGame(
    val key: String,
    val system: String,
    val systemName: String,
    val title: String,
    /** Lower-case, accent-free title for sorting and searching. */
    val sortKey: String,
    val fileName: String,
    val coverUrl: String?,
    val sizeBytes: Long,
    val regions: List<String>,
    val languages: List<String>,
    val releaseDate: Long?,
    val isFolder: Boolean,
    /** Ids of the sources that have it, best first. */
    val sourceIds: List<String>,
    /** False when it only exists on this device, so there is nothing to download. */
    val downloadable: Boolean,
)

data class LibrarySystem(val slug: String, val name: String, val count: Int, val info: SystemInfo?)

class Library(val games: List<LibraryGame>, val systems: List<LibrarySystem>) {
    val byKey: Map<String, LibraryGame> by lazy { games.associateBy { it.key } }

    companion object {
        val Empty = Library(emptyList(), emptyList())
    }
}

/**
 * Reads the offline library cache. Everything the screens show comes from here, so browsing
 * works without a connection; [LibrarySync] is what fills the cache.
 */
class LibraryRepository(
    private val database: AppDatabase,
    private val settings: SettingsRepository,
    private val endpoints: EndpointSelector,
    scope: CoroutineScope,
) {
    /** Null until the first read of the cache finishes. */
    val library: StateFlow<Library?> = combine(
        database.games().observeRows(),
        settings.settings.map { it.sources to it.prefs.duplicateWinners }.distinctUntilChanged(),
    ) { rows, (sources, winners) -> merge(rows, sources, winners) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    val favorites: StateFlow<Set<String>> = database.favorites().observeKeys()
        .map { it.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    suspend fun toggleFavorite(gameKey: String) {
        val dao = database.favorites()
        if (dao.has(gameKey) > 0) dao.remove(gameKey) else dao.add(FavoriteEntity(gameKey))
    }

    /** Every source's copy of one game, best source first, with its metadata decoded. */
    fun observeCopies(gameKey: String): Flow<List<GameCopy>> =
        combine(database.games().observeByKey(gameKey), settings.settings) { rows, current ->
            rows.mapNotNull { row -> current.source(row.sourceId)?.takeIf { it.enabled }?.let { GameCopy(row, it, decodeDetail(row.detailJson)) } }
                .sortedWith(copyOrder(current.prefs.duplicateWinners))
        }

    suspend fun copies(gameKey: String): List<GameCopy> {
        val current = settings.current
        return database.games().byKey(gameKey)
            .mapNotNull { row -> current.source(row.sourceId)?.takeIf { it.enabled }?.let { GameCopy(row, it, decodeDetail(row.detailJson)) } }
            .sortedWith(copyOrder(current.prefs.duplicateWinners))
    }

    private fun copyOrder(winners: Map<String, String>) = compareBy<GameCopy>(
        { if (winners[duplicateId(it.row.system, it.row.fileName)] == it.source.id) 0 else 1 }, { it.source.priority },
    )

    /**
     * The games that more than one enabled source has, also under file names that differ only
     * in capitals, spacing, punctuation or ending. Sorted by console and title.
     */
    suspend fun duplicates(): List<DuplicateGroup> = withContext(Dispatchers.Default) {
        val current = settings.current
        val byId = current.enabledSources.associateBy { it.id }
        database.games().rows().filter { it.sourceId in byId }
            .groupBy { duplicateId(it.system, it.fileName) }
            .mapNotNull { (id, rows) ->
                val sources = rows.map { it.sourceId }.distinct().map(byId::getValue).sortedBy { it.priority }
                if (sources.size < 2) return@mapNotNull null
                val first = rows.minBy { byId.getValue(it.sourceId).priority }
                DuplicateGroup(id, first.title, first.systemName, rows.map { it.fileName }.distinct(), sources, current.prefs.duplicateWinners[id]?.takeIf { it in byId })
            }
            .sortedWith(compareBy({ it.systemName }, { it.title.lowercase() }))
    }

    /** Makes [sourceId] win the group [duplicateId]; null goes back to the order of the sources. */
    suspend fun setDuplicateWinner(duplicateId: String, sourceId: String?) = settings.updatePrefs {
        it.copy(duplicateWinners = if (sourceId == null) it.duplicateWinners - duplicateId else it.duplicateWinners + (duplicateId to sourceId))
    }

    /** Turns a stored cover or screenshot reference into a URL that can be loaded now. */
    fun resolveUrl(source: Source?, reference: String?): String? {
        if (reference.isNullOrBlank()) return null
        if (reference.startsWith("http://") || reference.startsWith("https://")) return reference
        val base = source?.let(endpoints::last)?.trimEnd('/') ?: return null
        return base + "/" + reference.trimStart('/')
    }

    private fun merge(rows: List<GameRow>, sources: List<Source>, winners: Map<String, String>): Library {
        val byId = sources.filter { it.enabled }.associateBy { it.id }
        val order = compareBy<GameRow>(
            { if (winners.isNotEmpty() && winners[duplicateId(it.system, it.fileName)] == it.sourceId) 0 else 1 },
            { byId.getValue(it.sourceId).priority },
        )
        val games = withoutLosers(rows.filter { it.sourceId in byId }, winners).asSequence()
            .groupBy { it.gameKey }
            .map { (key, copies) ->
                val sorted = copies.sortedWith(order)
                val best = sorted.first()
                val withCover = sorted.firstOrNull { it.cover != null }
                LibraryGame(
                    key = key,
                    system = best.system,
                    systemName = best.systemName,
                    title = best.title,
                    sortKey = FileNameTags.searchKey(best.title),
                    fileName = best.fileName,
                    coverUrl = withCover?.let { resolveUrl(byId[it.sourceId], it.cover) } ?: thumbnailUrl(best.system, best.fileName),
                    sizeBytes = sorted.maxOf { it.sizeBytes },
                    regions = split(sorted.firstOrNull { it.regions.isNotEmpty() }?.regions),
                    languages = split(sorted.firstOrNull { it.languages.isNotEmpty() }?.languages),
                    releaseDate = sorted.firstNotNullOfOrNull { it.releaseDate },
                    isFolder = best.isFolder,
                    sourceIds = sorted.map { it.sourceId },
                    downloadable = sorted.any { byId.getValue(it.sourceId).type.isRemote },
                )
            }
            .sortedBy { it.sortKey }
        val systems = games.groupBy { it.system }.map { (slug, list) ->
            val info = SystemCatalog.get(slug)
            LibrarySystem(slug, info?.name ?: list.first().systemName, list.size, info)
        }.sortedWith(compareBy({ it.info?.maker ?: "\uFFFF" }, { it.info?.year ?: 0 }, { it.name }))
        return Library(games, systems)
    }

    companion object {
        private val Codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun encodeDetail(detail: GameDetail): String = Codec.encodeToString(GameDetail.serializer(), detail)

        fun decodeDetail(json: String?): GameDetail =
            json?.let { runCatching { Codec.decodeFromString(GameDetail.serializer(), it) }.getOrNull() } ?: GameDetail()

        /**
         * What copies of one game on several sources have in common: the console and the file
         * name without its ending, capitals, spaces and punctuation.
         */
        fun duplicateId(system: String, fileName: String): String =
            system + "|" + FileNameTags.stripExtension(fileName).lowercase().filter { it.isLetterOrDigit() }

        /**
         * Where the user picked a winner, the same game under another file name on the other
         * sources is left out, so it shows once. Copies under the winner's own file name stay
         * and are merged behind it as usual.
         */
        private fun withoutLosers(rows: List<GameRow>, winners: Map<String, String>): List<GameRow> {
            if (winners.isEmpty()) return rows
            val winning = HashMap<String, MutableSet<String>>()
            for (row in rows) {
                val id = duplicateId(row.system, row.fileName)
                if (winners[id] == row.sourceId) winning.getOrPut(id) { HashSet() } += row.gameKey
            }
            if (winning.isEmpty()) return rows
            return rows.filter { row -> winning[duplicateId(row.system, row.fileName)]?.contains(row.gameKey) != false }
        }

        private fun split(text: String?): List<String> = text?.split(',')?.filter { it.isNotBlank() } ?: emptyList()

        /**
         * Box art from the libretro thumbnail library for games whose source has no art.
         * Files there are named after the game's file name, with a few characters replaced.
         */
        fun thumbnailUrl(system: String, fileName: String): String? {
            val folder = SystemCatalog.get(system)?.libretro ?: return null
            val name = FileNameTags.stripExtension(fileName).replace(Regex("""[&*/:`<>?\\|"]"""), "_")
            return HttpUrl.Builder().scheme("https").host("thumbnails.libretro.com")
                .addPathSegment(folder).addPathSegment("Named_Boxarts").addPathSegment("$name.png")
                .build().toString()
        }
    }
}

/** One game that several sources have, for the user to pick whose copy is used. */
data class DuplicateGroup(
    val id: String,
    val title: String,
    val systemName: String,
    val fileNames: List<String>,
    /** The sources that have it, in their order. */
    val sources: List<Source>,
    /** The picked source's id, or null while the order decides. */
    val winner: String?,
)

/** One source's copy of a game. */
data class GameCopy(val row: GameEntity, val source: Source, val detail: GameDetail)

fun AppSettings.sourceName(id: String): String = source(id)?.name ?: id
