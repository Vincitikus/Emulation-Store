package com.vincitikus.emulationstore.data.library

import android.content.Context
import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosRepository
import com.vincitikus.emulationstore.data.bios.BiosScanner
import com.vincitikus.emulationstore.data.db.AppDatabase
import com.vincitikus.emulationstore.data.db.GameDetail
import com.vincitikus.emulationstore.data.db.GameEntity
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.Firmware
import com.vincitikus.emulationstore.data.romm.Platform
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.source.LocalSource
import com.vincitikus.emulationstore.data.romm.ServerConfig
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.source.SourceGateway
import com.vincitikus.emulationstore.data.source.SourceLayout
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.data.util.AppLog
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
 * Copies each source's game list into the offline cache, and its BIOS file list into [bios].
 * One sync runs at a time; a source that fails keeps its previous games and reports its error
 * without stopping the others.
 */
class LibrarySync(
    private val context: Context,
    private val database: AppDatabase,
    private val settings: SettingsRepository,
    private val gateway: SourceGateway,
    private val installed: InstalledIndex,
    private val bios: BiosRepository,
    private val shelves: ShelfRepository,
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

    private var lastOpenAt = 0L

    /**
     * Counts the app coming to the front and syncs at every third opening, unless automatic sync
     * is off. A library that was never synced is synced at once. Coming back from a file picker
     * or the camera within a few minutes is not a new opening.
     */
    fun startOnOpen(now: Long = System.currentTimeMillis()) {
        val prefs = settings.current.prefs
        if (prefs.autoSyncMinutes <= 0 || settings.current.enabledSources.isEmpty()) return
        if (now - lastOpenAt < ReopenGapMs) return
        lastOpenAt = now
        val opens = prefs.opensSinceSync + 1
        val due = opens >= OpensPerSync || prefs.lastSyncAt == 0L
        scope.launch {
            settings.updatePrefs { it.copy(opensSinceSync = if (due) 0 else opens) }
            if (due) start()
        }
    }

    suspend fun run(onlySystem: String? = null, onlySource: String? = null) = lock.withLock {
        val sources = settings.current.enabledSources.filter { onlySource == null || it.id == onlySource }
        _state.value = SyncState(running = true, total = sources.size)
        val errors = mutableMapOf<String, String>()
        val startedAt = System.currentTimeMillis()
        AppLog.info(
            "Sync",
            "Sync started: ${sources.size} source(s)" + (onlySystem?.let { ", only system $it" } ?: "") + (if (onlySource != null) ", one source only" else ""),
        )
        try {
            // Rows of sources that were deleted or switched off have no owner any more.
            if (onlySystem == null && onlySource == null) {
                val existing = settings.current.sources.map { it.id }
                database.games().deleteSourcesExcept(existing)
                bios.retainSources(existing)
                shelves.retainMirrors(if (settings.current.prefs.rommCollections) existing else emptyList())
            }
            sources.forEachIndexed { index, source ->
                _state.update { it.copy(current = source.name, done = index) }
                try {
                    if (source.type == SourceType.RomM) syncRomm(source, onlySystem) else syncFolders(source, onlySystem)
                    AppLog.info("Sync", "Source \"${source.name}\" (${source.type}) synced")
                } catch (e: CancellationException) {
                    AppLog.info("Sync", "Sync cancelled while reading \"${source.name}\" (${source.type})")
                    throw e
                } catch (e: Throwable) {
                    errors[source.id] = e.friendlyMessage(context)
                    AppLog.warn("Sync", "Source \"${source.name}\" (${source.type}) failed", e)
                }
            }
            if (onlySystem == null && onlySource == null) settings.updatePrefs { it.copy(lastSyncAt = System.currentTimeMillis()) }
            installed.refreshNow()
        } finally {
            _state.value = SyncState(running = false, errors = errors, done = sources.size, total = sources.size, finishedAt = System.currentTimeMillis())
            AppLog.info("Sync", "Sync ended after ${System.currentTimeMillis() - startedAt} ms: ${sources.size} source(s), ${errors.size} failed")
        }
    }

    private suspend fun syncRomm(source: Source, onlySystem: String?) {
        val api = gateway.rommApi()
        val config = gateway.rommConfig(source)
        val platforms = api.platforms(config)
        val bySystem = platforms.groupBy { systemOf(it) }
        rememberFolders(bySystem.mapValues { it.value.first().fsSlug.ifBlank { it.value.first().slug } })
        val firmware = bySystem.filterKeys { onlySystem == null || it == onlySystem }.flatMap { (system, group) ->
            group.flatMap { it.firmware }.filterNot { it.missingFromFs }.map { it.toBiosFile(source.id, system) }
        }
        bios.replace(source.id, firmware, onlySystem)
        val keyByRom = HashMap<String, String>()
        for ((system, group) in bySystem) {
            if (onlySystem != null && system != onlySystem) continue
            val name = SystemCatalog.get(system)?.name ?: group.first().displayName
            _state.update { it.copy(current = "${source.name} · $name") }
            val games = group.flatMap { platform -> api.romsForPlatform(config, platform.id) }
                .map { it.toEntity(source.id, system, name) }
                .distinctBy { it.gameKey }
            games.forEach { keyByRom[it.remoteKey] = it.gameKey }
            database.games().replaceSystem(source.id, system, games)
        }
        if (onlySystem == null) {
            database.games().deleteSystemsExcept(source.id, bySystem.keys.toList())
            if (settings.current.prefs.rommCollections) syncCollections(source, api, config, keyByRom)
        }
    }

    /**
     * Turns the server's collections into shelves of the same name. Trouble here (a server too
     * old to have collections, a token without the right to read them) never fails the sync.
     */
    private suspend fun syncCollections(source: Source, api: RommApi, config: ServerConfig, keyByRom: Map<String, String>) {
        try {
            val made = api.collections(config).map { "c${it.id}" to it }
            val smart = try {
                api.collections(config, smart = true).map { "s${it.id}" to it }
            } catch (e: RommException) {
                emptyList()
            }
            val mirrored = (made + smart).mapNotNull { (id, collection) ->
                val keys = collection.romIds.mapNotNull { keyByRom[it.toString()] }.distinct()
                if (keys.isEmpty() || collection.name.isBlank()) null else id to (collection.name to keys)
            }.toMap()
            shelves.mirrorCollections(source.id, mirrored)
            AppLog.info("Sync", "Collections of \"${source.name}\": ${mirrored.size} shown as shelves")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLog.warn("Sync", "Collections of \"${source.name}\" could not be read", e)
        }
    }

    private suspend fun syncFolders(source: Source, onlySystem: String?) = withContext(Dispatchers.IO) {
        val current = settings.current
        gateway.openFiles(source).use { files ->
            // On the ROM folder itself, folders the user renamed still belong to their system.
            val known = if (source.type == SourceType.Local) {
                current.prefs.suggestedFolders + current.prefs.systems.mapNotNull { (k, v) -> v.folder?.let { k to it } }
            } else emptyMap()
            val layout = gateway.layout(source, files)
            val mappings = gateway.mappings(source, files, known, layout)
            if (source.type != SourceType.Local) rememberFolders(mappings.mapValues { it.value.substringAfterLast('/') })
            for ((system, path) in mappings) {
                if (onlySystem != null && system != onlySystem) continue
                if (source.type == SourceType.Local && RomStorage.ownDir(current, system) != null) continue
                val name = SystemCatalog.get(system)?.name ?: path.substringAfterLast('/')
                _state.update { it.copy(current = "${source.name} · $name") }
                val games = FolderScanner.scan(files, path, system)
                    .map { it.toEntity(source.id, system, name) }
                    .distinctBy { it.gameKey }
                database.games().replaceSystem(source.id, system, games)
            }
            // Consoles whose games the user keeps outside the ROM folder are read from there.
            val elsewhere = if (source.type == SourceType.Local) {
                current.prefs.systems.keys.mapNotNull { system -> RomStorage.ownDir(current, system)?.takeIf { it.isDirectory }?.let { system to it } }.toMap()
            } else emptyMap()
            for ((system, dir) in elsewhere) {
                if (onlySystem != null && system != onlySystem) continue
                val name = SystemCatalog.get(system)?.name ?: dir.name
                LocalSource(dir).use { own ->
                    val games = FolderScanner.scan(own, "", system).map { it.toEntity(source.id, system, name) }.distinctBy { it.gameKey }
                    database.games().replaceSystem(source.id, system, games)
                }
            }
            if (onlySystem == null) database.games().deleteSystemsExcept(source.id, (mappings.keys + elsewhere.keys).toList())
            syncBios(source, files, layout, mappings, onlySystem)
        }
    }

    /** Reads the source's BIOS folder. Trouble there is logged and never fails the games sync. */
    private suspend fun syncBios(source: Source, files: FileSource, layout: SourceLayout, mappings: Map<String, String>, onlySystem: String?) {
        try {
            val found = gateway.biosFolders(files, layout, mappings)
                .filterKeys { onlySystem == null || it == onlySystem }
                .flatMap { (system, path) -> BiosScanner.scan(files, path).map { it.toBiosFile(source.id, system) } }
            bios.replace(source.id, found, onlySystem)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLog.warn("Sync", "BIOS files of \"${source.name}\" (${source.type}) could not be listed", e)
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
        /** Coming back to the app sooner than this after a sync does not sync again. */
        const val ReopenGapMs = 5 * 60_000L
        const val OpensPerSync = 3

        fun systemOf(platform: Platform): String =
            SystemCatalog.find(platform.slug, platform.fsSlug)?.slug ?: platform.slug.lowercase().ifBlank { platform.fsSlug.lowercase() }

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
                raId = raId?.takeIf { it > 0 },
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

        fun Firmware.toBiosFile(sourceId: String, system: String): BiosFile =
            BiosFile(sourceId, system, fileName, remoteKey = id.toString(), sizeBytes = sizeBytes, md5 = md5?.takeIf { it.isNotBlank() })

        /** For an entry found by [BiosScanner], whose name is its path inside the console's BIOS folder. */
        fun RemoteEntry.toBiosFile(sourceId: String, system: String): BiosFile =
            BiosFile(sourceId, system, fileName = name, remoteKey = path, sizeBytes = size)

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
