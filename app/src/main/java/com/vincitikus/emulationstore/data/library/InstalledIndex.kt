package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.systems.FileNameTags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Knows which games are on this device by looking at the ROM folders, so games copied there by
 * hand count as installed too.
 */
class InstalledIndex(private val settings: SettingsRepository, private val scope: CoroutineScope) {

    /** The file names found in each system's folder at one moment. */
    class Snapshot internal constructor(private val folders: Map<String, Names>, private val resolve: (String) -> String) {
        internal class Names(val exact: Set<String>, val bases: Set<String>)

        fun has(system: String, fileName: String): Boolean {
            val names = folders[resolve(system)] ?: return false
            return fileName.lowercase() in names.exact || FileNameTags.stripExtension(fileName).lowercase() in names.bases
        }

        companion object {
            val Empty = Snapshot(emptyMap()) { it }
        }
    }

    private val _snapshot = MutableStateFlow(Snapshot.Empty)
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()
    private val lock = Mutex()

    init {
        scope.launch {
            // Rescan when the ROM folder or a system's folder name changes.
            settings.settings
                .map { Triple(it.prefs.romRoot, it.prefs.systems, it.prefs.suggestedFolders) }
                .distinctUntilChanged()
                .collectLatest { refreshNow() }
        }
    }

    fun refresh() {
        scope.launch { refreshNow() }
    }

    suspend fun refreshNow() = lock.withLock {
        val current = settings.current
        _snapshot.value = withContext(Dispatchers.IO) { scan(current) }
    }

    private fun scan(current: AppSettings): Snapshot {
        val folders = buildMap {
            current.romRoot.listFiles()?.filter(File::isDirectory)?.forEach { dir ->
                val children = dir.list()?.filterNot(RomStorage::isPartial) ?: return@forEach
                put(
                    dir.name.lowercase(),
                    Snapshot.Names(
                        exact = children.mapTo(HashSet()) { it.lowercase() },
                        bases = children.mapTo(HashSet()) { FileNameTags.stripExtension(it).lowercase() },
                    ),
                )
            }
        }
        // A console whose games are in a folder of their own is listed under its own name, which no folder can have.
        val own = current.prefs.systems.keys.mapNotNull { system -> RomStorage.ownDir(current, system)?.let { system to it } }.toMap()
        val all = folders + own.mapNotNull { (system, dir) ->
            val children = dir.list()?.filterNot(RomStorage::isPartial) ?: return@mapNotNull null
            "/$system" to Snapshot.Names(
                exact = children.mapTo(HashSet()) { it.lowercase() },
                bases = children.mapTo(HashSet()) { FileNameTags.stripExtension(it).lowercase() },
            )
        }
        return Snapshot(all) { system -> if (system in own) "/$system" else RomStorage.safeName(RomStorage.folderName(current, system)).lowercase() }
    }
}
