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
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Works through the download queue one game at a time until it is empty.
 *
 * Progress and state live in Room, so the queue survives restarts; a partly downloaded file is
 * resumed with an HTTP range request when the server supports it.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as EmulationStoreApp).container
    private val dao = container.database.downloads()

    override suspend fun doWork(): Result {
        dao.requeueInterrupted()
        while (true) {
            val item = dao.nextQueued() ?: break
            runCatching { setForeground(foregroundInfo(item, 0, 0)) }
            try {
                download(item)
            } catch (e: CancellationException) {
                // Stopped by the system: leave the item queued so it resumes next time.
                dao.setStatus(item.romId, DownloadStatus.Queued)
                throw e
            } catch (e: Throwable) {
                if (dao.status(item.romId) == DownloadStatus.Cancelled) continue
                dao.setStatus(item.romId, DownloadStatus.Failed, e.friendlyMessage())
            }
        }
        return Result.success()
    }

    private suspend fun download(item: DownloadEntity) = withContext(Dispatchers.IO) {
        val target = File(item.targetPath)
        val part = DownloadRepository.partFile(item)
        val parent = target.parentFile ?: throw IOException("Invalid target folder")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Can't create ${parent.path}. Allow storage access in Settings.")
        }
        dao.setStatus(item.romId, DownloadStatus.Downloading)

        val resumeFrom = if (part.exists()) part.length() else 0L
        val request = Request.Builder().url(item.url).apply {
            if (resumeFrom > 0) header("Range", "bytes=$resumeFrom-")
        }.build()

        container.httpClient.newCall(request).execute().use { response ->
            if (response.code == 416) part.delete()
            if (!response.isSuccessful) throw RommException("Download failed (HTTP ${response.code})", response.code)
            val append = response.code == 206
            val start = if (append) resumeFrom else 0L
            val total = response.body.contentLength().takeIf { it > 0 }?.plus(start) ?: item.bytesTotal
            if (total > 0 && parent.usableSpace < total - start) {
                throw IOException("Not enough free space: ${formatBytes(total - start)} needed.")
            }

            var done = start
            var lastTick = 0L
            FileOutputStream(part, append).use { out ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastTick > ProgressIntervalMs) {
                            lastTick = now
                            if (dao.status(item.romId) == DownloadStatus.Cancelled) {
                                part.delete()
                                return@withContext
                            }
                            dao.setProgress(item.romId, done, total)
                            runCatching { setForeground(foregroundInfo(item, done, total)) }
                        }
                    }
                }
            }
            dao.setProgress(item.romId, done, maxOf(total, done))
        }

        if (item.extract) {
            dao.setStatus(item.romId, DownloadStatus.Extracting)
            val staging = File(parent, ".${target.name}.extracting")
            staging.deleteRecursively()
            RomStorage.extractZip(part, staging)
            if (target.exists()) target.deleteRecursively()
            if (!staging.renameTo(target)) throw IOException("Couldn't move the extracted files into place.")
            part.delete()
        } else {
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw IOException("Couldn't save the file.")
        }
        dao.setStatus(item.romId, DownloadStatus.Completed)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(NotificationId, buildNotification("Preparing downloads", 0, 0))

    private fun foregroundInfo(item: DownloadEntity, done: Long, total: Long): ForegroundInfo {
        val notification = buildNotification(item.title, done, total)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NotificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NotificationId, notification)
        }
    }

    private fun buildNotification(title: String, done: Long, total: Long): Notification =
        NotificationCompat.Builder(applicationContext, EmulationStoreApp.DownloadChannel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (total > 0) "${formatBytes(done)} of ${formatBytes(total)}" else applicationContext.getString(R.string.app_name))
            .setProgress(100, if (total > 0) (done * 100 / total).toInt() else 0, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()

    private companion object {
        const val NotificationId = 1001
        const val ProgressIntervalMs = 400L
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value >= 100) "%.0f %s".format(value, units[unit]) else "%.1f %s".format(value, units[unit])
}
