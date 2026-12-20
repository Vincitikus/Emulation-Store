package com.vincitikus.emulationstore.data.library

import android.content.Context
import com.vincitikus.emulationstore.data.db.AppDatabase
import com.vincitikus.emulationstore.data.db.GameDetail
import com.vincitikus.emulationstore.data.db.GameEntity
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.Platform
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.source.SourceGateway
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class SyncState(
    val running: Boolean = false,
    /** What is being read right now, e.g. "My RomM · Super Nintendo". */
    val current: String? = null,
    val done: Int = 0,
    val total: Int = 0,
    /** Source id -> why its last sync failed. */
    val errors: Map<String, String> = emptyMap(),
    val finishedAt: Long = 0,
)

/**
 * Copies each source's game list into the offline cache. One sync runs at a time; a source that
 * fails keeps its previous games and reports its error without stopping the others.
 */
class LibrarySync(
    private val context: Context,
    private val database: AppDatabase,
    private val settings: SettingsRepository,
    private val gateway: SourceGateway,
    private val installed: InstalledIndex,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()
    private val lock = Mutex()
    private var job: Job? = null

    /** Syncs everything, or only [onlySystem] / [onlySource] when given. Returns at once. */
    fun start(onlySystem: String? = null, onlySource: String? = null) {
        if (job?.isActive == true) return
        job = scope.launch { run(onlySystem, onlySource) }
    }

    /** Syncs when the user's auto-sync interval has passed since the last sync. */
    fun startIfDue() {
        val prefs = settings.current.prefs
        val interval = prefs.autoSyncMinutes
        if (interval <= 0 || settings.current.enabledSources.isEmpty()) return
        if (System.currentTimeMillis() - prefs.lastSyncAt >= interval * 60_000L) start()
    }

    suspend fun run(onlySystem: String? = null, onlySource: String? = null) = lock.withLock {
        val sources = settings.current.enabledSources.filter { onlySource == null || it.id == onlySource }
        _state.value = SyncState(running = true, total = sources.size)
        val errors = mutableMapOf<String, String>()
        try {
            // Rows of sources that were deleted or switched off have no owner any more.
            if (onlySystem == null && onlySource == null) {
                database.games().deleteSourcesExcept(settings.current.sources.map { it.id })
            }
            sources.forEachIndexed { index, source ->
                _state.update { it.copy(current = source.name, done = index) }
                try {
                    if (source.type == SourceType.RomM) syncRomm(source, onlySystem) else syncFolders(source, onlySystem)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    errors[source.id] = e.friendlyMessage(context)
                }
            }
            if (onlySystem == null && onlySource == null) settings.updatePrefs { it.copy(lastSyncAt = System.currentTimeMillis()) }
            installed.refreshNow()
        } finally {
            _state.value = SyncState(running = false, errors = errors, done = sources.size, total = sources.size, finishedAt = System.currentTimeMillis())
        }
    }

    private suspend fun syncRomm(source: Source, onlySystem: String?) {
        val api = gateway.rommApi()
        val config = gateway.rommConfig(source)
        val platforms = api.platforms(config)
        val bySystem = platforms.groupBy { systemOf(it) }
        rememberFolders(bySystem.mapValues { it.value.first().fsSlug.ifBlank { it.value.first().slug } })
        for ((system, group) in bySystem) {
            if (onlySystem != null && system != onlySystem) continue
            val name = SystemCatalog.get(system)?.name ?: group.first().displayName
            _state.update { it.copy(current = "${source.name} · $name") }
            val games = group.flatMap { platform -> api.romsForPlatform(config, platform.id) }
                .map { it.toEntity(source.id, system, name) }
                .distinctBy { it.gameKey }
            database.games().replaceSystem(source.id, system, games)
        }
        if (onlySystem == null) database.games().deleteSystemsExcept(source.id, bySystem.keys.toList())
    }

    private suspend fun syncFolders(source: Source, onlySystem: String?) = withContext(Dispatchers.IO) {
        val current = settings.current
        gateway.openFiles(source).use { files ->
            // On the ROM folder itself, folders the user renamed still belong to their system.
            val known = if (source.type == SourceType.Local) {
                current.prefs.suggestedFolders + current.prefs.systems.mapNotNull { (k, v) -> v.folder?.let { k to it } }
            } else emptyMap()
            val mappings = gateway.mappings(source, files, known)
            if (source.type != SourceType.Local) rememberFolders(mappings.mapValues { it.value.substringAfterLast('/') })
            for ((system, path) in mappings) {
                if (onlySystem != null && system != onlySystem) continue
                val name = SystemCatalog.get(system)?.name ?: path.substringAfterLast('/')
                _state.update { it.copy(current = "${source.name} · $name") }
                val games = files.list(path)
                    .filter { isGame(it, source.type) }
                    .map { it.toEntity(source.id, system, name) }
                    .distinctBy { it.gameKey }
                database.games().replaceSystem(source.id, system, games)
            }
            if (onlySystem == null) database.games().deleteSystemsExcept(source.id, mappings.keys.toList())
        }
    }

    /** Remembers what sources call each system's folder, for systems the user hasn't named. */
    private suspend fun rememberFolders(folders: Map<String, String>) {
        val current = settings.current
        val fresh = folders.filter { (system, folder) ->
            folder.isNotBlank() && system !in current.prefs.suggestedFolders &&
                // A folder already on the device under another common name keeps being used.
                !RomStorage.systemDir(current, system).isDirectory
        }.mapValues { (system, folder) -> existingFolder(system) ?: folder }
        if (fresh.isNotEmpty()) settings.updatePrefs { it.copy(suggestedFolders = fresh + it.suggestedFolders) }
    }

    private fun existingFolder(system: String): String? =
        settings.current.romRoot.listFiles()?.firstOrNull { it.isDirectory && SystemCatalog.find(it.name)?.slug == system }?.name

    companion object {
        private val JunkExtensions = setOf(
            "txt", "nfo", "xml", "json", "dat", "db", "ini", "cfg", "log", "md", "html", "htm", "url",
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "mp4", "mkv", "avi", "mp3", "ogg", "wav", "pdf",
            "sav", "srm", "state", "sta", "bak", "tmp", "part", "sfv", "md5", "sha1", "torrent", "bat", "sh", "exe",
        )
        private val JunkFolders = setOf(
            "images", "media", "videos", "manuals", "saves", "states", "bios", "covers", "boxart", "screenshots",
            "downloaded_images", "downloaded_media", "system volume information", "\$recycle.bin", "lost+found", "@eadir",
        )

        fun systemOf(platform: Platform): String =
            SystemCatalog.find(platform.slug, platform.fsSlug)?.slug ?: platform.slug.lowercase().ifBlank { platform.fsSlug.lowercase() }

        /** Whether a file or folder in a system folder is a game rather than artwork, saves or notes. */
        fun isGame(entry: RemoteEntry, type: SourceType): Boolean {
            if (entry.name.startsWith(".") || RomStorage.isPartial(entry.name)) return false
            if (entry.isDirectory) {
                // Web listings can't be downloaded as folders.
                return type != SourceType.Web && entry.name.lowercase() !in JunkFolders
            }
            return FileNameTags.extension(entry.name) !in JunkExtensions
        }

        fun Rom.toEntity(sourceId: String, system: String, systemName: String): GameEntity {
            val meta = metadatum
            val detail = GameDetail(
                summary = summary?.takeIf { it.isNotBlank() },
                genres = meta?.genres.orEmpty(),
                ageRatings = meta?.ageRatings.orEmpty(),
                players = meta?.playerCount?.takeIf { it.isNotBlank() },
                rating = meta?.averageRating,
                developer = developer,
                publisher = publisher,
                franchises = meta?.franchises.orEmpty(),
                gameModes = meta?.gameModes.orEmpty(),
                revision = revision?.takeIf { it.isNotBlank() },
                screenshots = screenshots,
            )
            return GameEntity(
                sourceId = sourceId,
                remoteKey = id.toString(),
                system = system,
                systemName = systemName,
                fileName = fsName,
                title = title,
                gameKey = GameEntity.keyOf(system, fsName),
                sizeBytes = sizeBytes,
                isFolder = isServedAsZip,
                cover = pathCoverLarge?.takeIf { it.isNotBlank() } ?: pathCoverSmall?.takeIf { it.isNotBlank() }
                    ?: urlCover?.takeIf { it.isNotBlank() } ?: screenshots.firstOrNull(),
                regions = regions.joinToString(","),
                languages = languages.joinToString(","),
                releaseDate = meta?.firstReleaseDate,
                detailJson = LibraryRepository.encodeDetail(detail),
            )
        }

        fun RemoteEntry.toEntity(sourceId: String, system: String, systemName: String): GameEntity {
            val tags = FileNameTags.parse(name)
            return GameEntity(
                sourceId = sourceId,
                remoteKey = path,
                system = system,
                systemName = systemName,
                fileName = name,
                title = tags.title,
                gameKey = GameEntity.keyOf(system, name),
                sizeBytes = size,
                isFolder = isDirectory,
                cover = null,
                regions = tags.regions.joinToString(","),
                languages = tags.languages.joinToString(","),
                releaseDate = null,
                detailJson = if (tags.other.isEmpty()) null else LibraryRepository.encodeDetail(GameDetail(tags = tags.other)),
            )
        }
    }
}
