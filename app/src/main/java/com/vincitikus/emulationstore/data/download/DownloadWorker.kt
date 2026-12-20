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
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.UserMessageException
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Works through the download queue, several games at a time, until it is empty.
 *
 * Progress and state live in the database, so the queue survives restarts; a partly downloaded
 * file is resumed where the source supports it.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as EmulationStoreApp).container
    private val dao = container.database.downloads()

    /** Thrown inside a transfer when the user cancelled that item. */
    private class Cancelled : IOException()

    override suspend fun doWork(): Result {
        dao.requeueInterrupted()
        runCatching { setForeground(foregroundInfo()) }
        val lanes = container.settings.current.prefs.simultaneousDownloads.coerceIn(1, MaxLanes)
        coroutineScope {
            repeat(lanes) {
                launch {
                    while (true) {
                        val item = dao.claimNext() ?: break
                        runOne(item)
                    }
                }
            }
        }
        container.installed.refresh()
        return Result.success()
    }

    private suspend fun runOne(item: DownloadEntity) {
        try {
            transfer(item)
            dao.setStatus(item.gameKey, DownloadStatus.Completed)
            container.installed.refresh()
        } catch (e: CancellationException) {
            // Stopped by the system: leave the item queued so it resumes next time.
            dao.setStatus(item.gameKey, DownloadStatus.Queued)
            throw e
        } catch (e: Cancelled) {
            DownloadRepository.deletePartials(item)
        } catch (e: Throwable) {
            if (dao.status(item.gameKey) == DownloadStatus.Cancelled) DownloadRepository.deletePartials(item)
            else dao.setStatus(item.gameKey, DownloadStatus.Failed, e.friendlyMessage(applicationContext))
        }
    }

    private suspend fun transfer(item: DownloadEntity) = withContext(Dispatchers.IO) {
        val source = container.settings.current.source(item.sourceId)
            ?: throw UserMessageException(applicationContext.getString(R.string.error_source_removed))
        val target = File(item.targetPath)
        val parent = target.parentFile ?: throw IOException("Invalid target folder")
        if (!parent.exists() && !parent.mkdirs()) {
            throw UserMessageException(applicationContext.getString(R.string.error_cant_create_folder, parent.path))
        }
        val progress = Progress(item)

        if (source.type != SourceType.RomM && item.isFolder) {
            // A folder on a share: copy it file by file into a staging folder, then swap it in.
            val staging = DownloadRepository.stagingDir(item)
            container.gateway.openFiles(source).use { files -> copyFolder(files, item.remoteKey, staging, progress) }
            replace(target, staging)
            return@withContext
        }

        val part = DownloadRepository.partFile(item)
        if (source.type == SourceType.RomM) {
            val config = container.gateway.rommConfig(source)
            val url = container.api.contentUrl(config, item.remoteKey, item.fileName, asZip = item.isFolder)
            copyTo(part, progress, parent) { offset -> openHttp(url.toString(), offset) }
        } else {
            container.gateway.openFiles(source).use { files ->
                copyTo(part, progress, parent) { offset -> files.open(item.remoteKey, offset) }
            }
        }

        if (!item.extract) {
            replace(target, part)
            return@withContext
        }
        dao.setStatus(item.gameKey, DownloadStatus.Extracting)
        if (item.isFolder) {
            // RomM's zip of a multi-file game becomes the game's folder.
            val staging = DownloadRepository.stagingDir(item)
            staging.deleteRecursively()
            RomStorage.extractZip(part, staging) { progress.checkCancelled() }
            replace(target, staging)
        } else {
            // Auto-extract: the zip's files go straight into the system folder.
            RomStorage.extractZip(part, parent) { progress.checkCancelled() }
        }
        part.delete()
    }

    private fun openHttp(url: String, offset: Long): RemoteStream {
        val request = Request.Builder().url(url).apply { if (offset > 0) header("Range", "bytes=$offset-") }.build()
        val response = container.httpClient.newCall(request).execute()
        if (response.code == 416) {
            // The partial file is already complete or stale: start over.
            response.close()
            return openHttp(url, 0).let { RemoteStream(it.input, it.totalBytes, resumed = false) { it.close() } }
        }
        if (!response.isSuccessful) {
            response.close()
            throw RommException("HTTP ${response.code}", response.code)
        }
        val resumed = response.code == 206
        val length = response.body.contentLength()
        val total = if (length < 0) -1 else length + if (resumed) offset else 0
        return RemoteStream(response.body.byteStream(), total, resumed || offset == 0L) { response.close() }
    }

    /** Streams one file into [part], resuming from what is already there when the source allows. */
    private suspend fun copyTo(part: File, progress: Progress, spaceIn: File, open: (Long) -> RemoteStream) {
        val existing = if (part.isFile) part.length() else 0L
        if (part.isDirectory) part.deleteRecursively()
        open(existing).use { stream ->
            val start = if (stream.resumed) existing else 0L
            val total = stream.totalBytes.takeIf { it > 0 } ?: progress.item.bytesTotal
            if (total > 0 && spaceIn.usableSpace < total - start) {
                throw UserMessageException(applicationContext.getString(R.string.error_no_space, formatBytes(total - start)))
            }
            progress.begin(start, total)
            FileOutputStream(part, start > 0).use { out -> pump(stream, out, progress) }
        }
        progress.flush()
    }

    private suspend fun copyFolder(files: FileSource, path: String, into: File, progress: Progress) {
        into.mkdirs()
        for (entry in files.list(path)) {
            coroutineContext.ensureActive()
            val out = File(into, RomStorage.safeName(entry.name))
            if (entry.isDirectory) {
                copyFolder(files, entry.path, out, progress)
            } else if (!out.exists() || out.length() != entry.size || entry.size == 0L) {
                files.open(entry.path, 0).use { stream -> FileOutputStream(out).use { sink -> pump(stream, sink, progress) } }
            } else {
                progress.add(entry.size) // already copied by an earlier attempt
            }
        }
        progress.flush()
    }

    private suspend fun pump(stream: RemoteStream, out: FileOutputStream, progress: Progress) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val read = stream.input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            progress.add(read.toLong())
        }
    }

    private fun replace(target: File, from: File) {
        if (target.exists()) target.deleteRecursively()
        if (!from.renameTo(target)) throw UserMessageException(applicationContext.getString(R.string.error_cant_save))
    }

    /** Tracks one item's bytes and speed, and writes them to the database a few times a second. */
    private inner class Progress(val item: DownloadEntity) {
        private var done = 0L
        private var total = item.bytesTotal
        private var lastTick = 0L
        private var lastBytes = 0L
        private var speed = 0L

        fun begin(start: Long, totalBytes: Long) {
            done = start
            lastBytes = start
            total = totalBytes
            lastTick = System.currentTimeMillis()
        }

        suspend fun add(bytes: Long) {
            done += bytes
            val now = System.currentTimeMillis()
            val elapsed = now - lastTick
            if (elapsed < TickMs) return
            speed = (done - lastBytes) * 1000 / elapsed
            lastTick = now
            lastBytes = done
            checkCancelledNow()
            dao.setProgress(item.gameKey, done, maxOf(total, done), speed)
            runCatching { setForeground(foregroundInfo()) }
        }

        suspend fun flush() = dao.setProgress(item.gameKey, done, maxOf(total, done), 0)

        private suspend fun checkCancelledNow() {
            if (dao.status(item.gameKey) == DownloadStatus.Cancelled) throw Cancelled()
        }

        /** For blocking callbacks (zip extraction): checks at most a few times a second. */
        fun checkCancelled() {
            val now = System.currentTimeMillis()
            if (now - lastTick < TickMs) return
            lastTick = now
            if (kotlinx.coroutines.runBlocking { dao.status(item.gameKey) } == DownloadStatus.Cancelled) throw Cancelled()
        }
    }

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
        private const val TickMs = 500L
    }
}
