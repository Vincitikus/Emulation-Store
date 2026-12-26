package com.vincitikus.emulationstore.data.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosStorage
import com.vincitikus.emulationstore.data.extras.ExtraFile
import com.vincitikus.emulationstore.data.extras.ExtraStorage
import com.vincitikus.emulationstore.data.db.DownloadDao
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.LibraryRepository
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.io.File

/** The download queue: what the UI reads and changes. The work itself runs in [DownloadWorker]. */
class DownloadRepository(
    private val context: Context,
    private val dao: DownloadDao,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) {
    val all: StateFlow<List<DownloadEntity>> = dao.observeAll().stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun observe(gameKey: String): Flow<DownloadEntity?> = dao.observe(gameKey)

    /** What suits [system]'s packed games on this device, going by the file and the emulators installed here. */
    fun advice(system: String, fileName: String, members: List<String>? = null): UnzipAdvice.Advice =
        UnzipAdvice.advise(system, fileName, members) { name -> runCatching { context.packageManager.getPackageInfo(name, 0) }.isSuccess }

    /** Whether a packed game of [system] is unpacked: the user's choice for the console, else the [advice]. */
    fun unpacks(system: String, fileName: String): Boolean =
        settings.current.options(system).autoExtract ?: advice(system, fileName).unpack

    /**
     * Adds a game to the queue from the best source that has it, or re-queues it after a
     * failure or cancel. Returns false when no remote source offers the game.
     */
    suspend fun enqueue(game: LibraryGame): Boolean {
        val current = settings.current
        if (dao.get(game.key)?.status?.isActive == true) return true
        val copy = library.copies(game.key).firstOrNull { it.source.type.isRemote } ?: return false
        val isArchive = Archives.isArchive(game.fileName)
        // RomM serves a multi-file game as one zip that becomes a folder again here.
        val rommFolder = copy.source.type == SourceType.RomM && copy.row.isFolder
        dao.upsert(
            DownloadEntity(
                gameKey = game.key,
                title = game.title,
                system = game.system,
                systemName = game.systemName,
                cover = game.coverUrl,
                sourceId = copy.source.id,
                remoteKey = copy.row.remoteKey,
                fileName = copy.row.fileName,
                targetPath = RomStorage.target(current, game.system, copy.row.fileName).absolutePath,
                isFolder = copy.row.isFolder,
                extract = rommFolder || (!copy.row.isFolder && isArchive && unpacks(game.system, game.fileName)),
                status = DownloadStatus.Queued,
                bytesTotal = copy.row.sizeBytes,
            ),
        )
        startWorker()
        return true
    }

    /** Adds a BIOS file to the queue, or re-queues it after a failure or cancel. It is saved as it comes, never unpacked. */
    suspend fun enqueueBios(file: BiosFile) {
        if (dao.get(file.downloadKey)?.status?.isActive == true) return
        dao.upsert(
            DownloadEntity(
                gameKey = file.downloadKey,
                title = file.fileName,
                system = file.system,
                systemName = SystemCatalog.get(file.system)?.name ?: file.system,
                cover = null,
                sourceId = file.sourceId,
                remoteKey = file.remoteKey,
                fileName = file.fileName,
                targetPath = BiosStorage.target(settings.current, file.system, file.fileName).absolutePath,
                isFolder = false,
                extract = false,
                status = DownloadStatus.Queued,
                bytesTotal = file.sizeBytes,
            ),
        )
        startWorker()
    }

    /** Adds an update or DLC file to the queue, or re-queues it. It is saved as it comes, beside the games. */
    suspend fun enqueueExtra(file: ExtraFile) {
        if (dao.get(file.downloadKey)?.status?.isActive == true) return
        dao.upsert(
            DownloadEntity(
                gameKey = file.downloadKey,
                title = file.name,
                system = file.system,
                systemName = SystemCatalog.get(file.system)?.name ?: file.system,
                cover = file.cover,
                sourceId = file.sourceId,
                remoteKey = file.fileId.toString(),
                fileName = file.name,
                targetPath = ExtraStorage.target(settings.current, file).absolutePath,
                isFolder = false,
                extract = false,
                status = DownloadStatus.Queued,
                bytesTotal = file.sizeBytes,
            ),
        )
        startWorker()
    }

    suspend fun cancel(gameKey: String) {
        val item = dao.get(gameKey) ?: return
        if (!item.status.isActive) return
        // The worker sees the new status at its next progress check and stops this item.
        dao.setStatus(gameKey, DownloadStatus.Cancelled)
        if (item.status == DownloadStatus.Queued) deletePartials(item)
    }

    /** Stops a download and keeps what it has, so [retry] goes on from there. */
    suspend fun pause(gameKey: String) {
        val item = dao.get(gameKey) ?: return
        // The worker sees the new status at its next progress check and lets go of this item.
        if (item.status.isActive) dao.setStatus(gameKey, DownloadStatus.Paused)
    }

    suspend fun pauseAll() = dao.pauseAll()

    suspend fun resumeAll() {
        dao.paused().forEach { retry(it) }
    }

    suspend fun retry(gameKey: String) {
        val item = dao.get(gameKey) ?: return
        // A download that has not noticed its pause yet simply carries on; queueing it would start it twice.
        val status = if (item.status == DownloadStatus.Paused && DownloadRunner.holds(gameKey)) DownloadStatus.Downloading else DownloadStatus.Queued
        dao.upsert(item.copy(status = status, error = null, bytesPerSecond = 0, updatedAt = System.currentTimeMillis()))
        startWorker()
    }

    suspend fun remove(gameKey: String) {
        cancel(gameKey)
        // A worker that still holds the item sees it gone and cleans up after itself too.
        dao.get(gameKey)?.let { if (it.status != DownloadStatus.Completed) deletePartials(it) }
        dao.delete(gameKey)
    }

    suspend fun clearFinished() = dao.clearFinished()

    /** Starts the queue worker if it isn't running. Safe to call at any time. */
    fun startWorker() {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WorkName, ExistingWorkPolicy.KEEP, request)
    }

    companion object {
        const val WorkName = "download-queue"

        /** Where bytes go while downloading: a file, or a folder for a multi-file game from a share. */
        fun partFile(item: DownloadEntity): File = File(item.targetPath + RomStorage.PartSuffix)

        fun stagingDir(item: DownloadEntity): File = File(item.targetPath + RomStorage.StagingSuffix)

        /** Remembers which address a partial file came from; a partial is only resumed from the same one. */
        fun originFile(item: DownloadEntity): File = File(item.targetPath + ".from" + RomStorage.PartSuffix)

        fun deletePartials(item: DownloadEntity) {
            partFile(item).deleteRecursively()
            originFile(item).delete()
            stagingDir(item).deleteRecursively()
            fileList(item).delete()
            File(fileList(item).path + ".new").delete()
        }

        /** The list of a folder game's files on a RomM server, kept while the game downloads. */
        fun fileList(item: DownloadEntity): File = File(item.targetPath + ".files" + RomStorage.PartSuffix)
    }
}
