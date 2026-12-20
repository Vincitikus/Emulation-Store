package com.vincitikus.emulationstore.data.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import java.io.File

/** The download queue: what the UI reads and changes. The work itself runs in [DownloadWorker]. */
class DownloadRepository(
    private val context: Context,
    private val dao: DownloadDao,
    private val api: RommApi,
    private val settings: SettingsRepository,
) {
    val all: Flow<List<DownloadEntity>> = dao.observeAll()

    fun observe(romId: Int): Flow<DownloadEntity?> = dao.observe(romId)

    /** Adds a game to the queue, or re-queues it after a failure or cancel. */
    suspend fun enqueue(rom: Rom, coverUrl: String?) {
        val current = settings.settings.value
        val server = current.server ?: return
        val existing = dao.get(rom.id)
        if (existing != null && existing.status.isActive) return
        dao.upsert(
            DownloadEntity(
                romId = rom.id,
                title = rom.title,
                platformName = rom.platformDisplayName,
                platformSlug = rom.platformSlug,
                coverUrl = coverUrl,
                url = api.contentUrl(server, rom).toString(),
                targetPath = RomStorage.target(current, rom).absolutePath,
                extract = rom.isServedAsZip,
                status = DownloadStatus.Queued,
                bytesTotal = rom.sizeBytes,
            ),
        )
        startWorker()
    }

    suspend fun cancel(romId: Int) {
        val item = dao.get(romId) ?: return
        if (!item.status.isActive) return
        // The worker sees the new status at its next progress check and stops this file.
        dao.setStatus(romId, DownloadStatus.Cancelled)
        partFile(item).delete()
    }

    suspend fun retry(romId: Int) {
        val item = dao.get(romId) ?: return
        dao.upsert(item.copy(status = DownloadStatus.Queued, error = null, updatedAt = System.currentTimeMillis()))
        startWorker()
    }

    suspend fun remove(romId: Int) {
        cancel(romId)
        dao.delete(romId)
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

        /** The file bytes go to while downloading; renamed or unzipped when done. */
        fun partFile(item: DownloadEntity): File =
            File(item.targetPath + if (item.extract) ".zip.part" else ".part")
    }
}
