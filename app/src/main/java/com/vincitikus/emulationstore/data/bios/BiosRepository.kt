package com.vincitikus.emulationstore.data.bios

import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * The BIOS files every source offers, as found by the last sync. The list is small, so it is
 * kept in memory and saved as one JSON file ([store]) rather than in the database.
 */
class BiosRepository(private val store: File, private val settings: SettingsRepository) {
    private val _files = MutableStateFlow(load())
    val files: StateFlow<List<BiosFile>> = _files.asStateFlow()
    private val lock = Mutex()

    /** Replaces what [sourceId] offers with [fresh]: for every console, or only for [onlySystem]. */
    suspend fun replace(sourceId: String, fresh: List<BiosFile>, onlySystem: String? = null) = update { all ->
        all.filterNot { it.sourceId == sourceId && (onlySystem == null || it.system == onlySystem) } + fresh
    }

    /** Forgets the files of sources that no longer exist. */
    suspend fun retainSources(sourceIds: Collection<String>) = update { all -> all.filter { it.sourceId in sourceIds } }

    /**
     * The BIOS files of one console, each from the best enabled source that has it. The same file
     * name on two sources is one file.
     */
    fun offered(system: String): List<BiosFile> {
        val priority = settings.current.enabledSources.withIndex().associate { (index, source) -> source.id to index }
        return files.value
            .filter { it.system == system && it.sourceId in priority }
            .sortedBy { priority.getValue(it.sourceId) }
            .distinctBy { it.fileName.lowercase() }
            .sortedBy { it.fileName.lowercase() }
    }

    /** The file behind a download queue key, if a source still offers it. */
    fun find(downloadKey: String): BiosFile? = files.value.firstOrNull { it.downloadKey == downloadKey }

    private suspend fun update(transform: (List<BiosFile>) -> List<BiosFile>) = lock.withLock {
        val next = transform(_files.value)
        if (next == _files.value) return@withLock
        _files.value = next
        withContext(Dispatchers.IO) { save(next) }
    }

    private fun load(): List<BiosFile> = runCatching {
        if (store.isFile) SettingsRepository.Codec.decodeFromString(FileList, store.readText()) else emptyList()
    }.getOrElse {
        AppLog.warn(Tag, "The saved BIOS list could not be read; the next sync rebuilds it", it)
        emptyList()
    }

    /** Writes beside the real file first, so a crash half-way never leaves a broken list. */
    private fun save(list: List<BiosFile>) {
        runCatching {
            val draft = File(store.path + ".tmp")
            draft.writeText(SettingsRepository.Codec.encodeToString(FileList, list))
            if (!draft.renameTo(store)) draft.copyTo(store, overwrite = true).also { draft.delete() }
        }.onFailure { AppLog.warn(Tag, "The BIOS list could not be saved", it) }
    }

    private companion object {
        const val Tag = "Bios"
        val FileList = ListSerializer(BiosFile.serializer())
    }
}
