package com.vincitikus.emulationstore.data.download

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.vincitikus.emulationstore.EmulationStoreApp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Works through the download queue, several games at a time, until it is empty.
 *
 * Progress and state live in the database, so the queue survives restarts; a partly downloaded
 * file is resumed where the source supports it.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as EmulationStoreApp).container
    private val dao = container.database.downloads()

    private val runner = DownloadRunner(applicationContext, container) { keepRunning() }

    override suspend fun doWork(): Result {
        dao.requeueInterrupted()
        keepRunning()
        val lanes = container.settings.current.prefs.simultaneousDownloads.coerceIn(1, MaxLanes)
        AppLog.info("Worker", "Download worker started: $lanes at a time, attempt ${runAttemptCount + 1}")
        try {
            coroutineScope {
                repeat(lanes) {
                    launch {
                        while (true) {
                            val item = dao.claimNext() ?: break
                            runner.run(item)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            AppLog.warn("Worker", "Download worker stopped before the queue was empty")
            throw e
        } catch (e: Throwable) {
            AppLog.error("Worker", "Download worker failed", e)
            throw e
        }
        container.thermal.idle()
        container.installed.refresh()
        AppLog.info("Worker", "Download worker finished: nothing is left in the queue")
        return Result.success()
    }

    /** Without this the system stops the work after ten minutes, so a refusal is worth knowing about. */
    private suspend fun keepRunning() {
        try {
            setForeground(foregroundInfo())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (!foregroundRefused) AppLog.warn("Worker", "The system refused to keep downloads running in the background", e)
            foregroundRefused = true
        }
    }

    private var foregroundRefused = false

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()

    private suspend fun foregroundInfo(): ForegroundInfo {
        val active = container.downloads.all.value.filter { it.status.isActive }
        val running = active.filter { it.status != DownloadStatus.Queued }
        val title = when {
            running.size == 1 -> running[0].title
            else -> applicationContext.resources.getQuantityString(R.plurals.downloading_games, active.size.coerceAtLeast(1), active.size.coerceAtLeast(1))
        }
        val done = running.sumOf { it.bytesDone }
        val total = running.sumOf { it.bytesTotal }
        val notification = notification(title, done, total)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NotificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NotificationId, notification)
        }
    }

    private fun notification(title: String, done: Long, total: Long): Notification =
        NotificationCompat.Builder(applicationContext, EmulationStoreApp.DownloadChannel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (total > 0) "${formatBytes(done)} / ${formatBytes(total)}" else applicationContext.getString(R.string.app_name))
            .setProgress(100, if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()

    companion object {
        const val MaxLanes = 4
        private const val NotificationId = 1001
    }
}
