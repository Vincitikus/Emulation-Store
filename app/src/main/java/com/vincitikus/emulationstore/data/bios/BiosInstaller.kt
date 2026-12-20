package com.vincitikus.emulationstore.data.bios

import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.download.DownloadRepository
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

enum class BiosState { Installed, Downloading, Missing }

/** One BIOS file and where it stands on this device. */
data class BiosStatus(
    val file: BiosFile,
    val state: BiosState,
    /** Its entry in the download queue, when it was ever queued. */
    val download: DownloadEntity? = null,
)

/** Knows which BIOS files of a console are on this device, and queues the missing ones. */
class BiosInstaller(
    private val bios: BiosRepository,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
) {
    /** The BIOS files of [system] with their state, kept current while downloads run. */
    fun observe(system: String): Flow<List<BiosStatus>> =
        combine(bios.files, downloads.all, settings.settings) { _, queue, _ -> status(system, queue) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    /** The files of [system] that are neither on this device nor on their way. */
    suspend fun missing(system: String): List<BiosFile> = withContext(Dispatchers.IO) {
        status(system, downloads.all.value).filter { it.state == BiosState.Missing }.map { it.file }
    }

    suspend fun download(files: List<BiosFile>) = files.forEach { downloads.enqueueBios(it) }

    /**
     * The files to offer when a game of [system] is downloaded: the missing ones, or none when
     * the user already said no for this console.
     */
    suspend fun offer(system: String): List<BiosFile> =
        if (system in settings.current.prefs.biosOfferDeclined) emptyList() else missing(system)

    /** Stops [offer] from asking about [system] again. */
    suspend fun declineOffer(system: String) =
        settings.updatePrefs { it.copy(biosOfferDeclined = it.biosOfferDeclined + system) }

    /** Looks at the device's storage, so call it off the main thread. */
    private fun status(system: String, queue: List<DownloadEntity>): List<BiosStatus> {
        val current = settings.current
        val queued = queue.associateBy { it.gameKey }
        return bios.offered(system).map { file ->
            val download = queued[file.downloadKey]
            val state = when {
                download?.status?.isActive == true -> BiosState.Downloading
                BiosStorage.isInstalled(current, file) -> BiosState.Installed
                else -> BiosState.Missing
            }
            BiosStatus(file, state, download)
        }
    }
}
