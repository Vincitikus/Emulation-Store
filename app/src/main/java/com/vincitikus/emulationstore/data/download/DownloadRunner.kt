package com.vincitikus.emulationstore.data.download

import android.content.Context
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.bios.BiosStorage
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.library.FolderScanner
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.UserMessageException
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteStream
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.source.WebSource
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import com.vincitikus.emulationstore.data.romm.ServerConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Downloads one queued game or BIOS file from start to finish: picks the address, resumes what is already
 * there, checks that everything arrived, unpacks it if asked, and tries again by itself when
 * the network lets it down. Progress and the outcome are written to the database.
 */
class DownloadRunner(
    private val applicationContext: Context,
    private val container: AppContainer,
    /** How long to wait before retry number n. */
    private val retryDelayMs: (Int) -> Long = { RetryPolicy.delayMs(it) },
    /** A RomM folder game of more files than this is fetched file by file instead of as one zip. For tests of the zip. */
    private val zipUpToFiles: Int = ZipUpToFiles,
    /** Called a few times a second while bytes are moving. */
    private val onProgress: suspend () -> Unit = {},
) {
    private val dao = container.database.downloads()

    /** Thrown inside a transfer when the user cancelled or paused that item. */
    private class Cancelled : IOException()
    private class Paused : IOException()

    /** Cancelled or Paused when the user stopped this item, also when the item is gone from the list. */
    private suspend fun stoppedAs(item: DownloadEntity): DownloadStatus? = when (dao.status(item.gameKey)) {
        DownloadStatus.Paused -> DownloadStatus.Paused
        DownloadStatus.Cancelled, null -> DownloadStatus.Cancelled
        else -> null
    }

    suspend fun run(queued: DownloadEntity) {
        running += queued.gameKey
        try {
            download(queued)
        } finally {
            running -= queued.gameKey
        }
        // Resumed in the moment this download let go of it: back to the queue instead of waiting for nobody.
        if (dao.status(queued.gameKey) == DownloadStatus.Downloading) dao.setStatus(queued.gameKey, DownloadStatus.Queued)
    }

    private suspend fun download(queued: DownloadEntity) {
        // The console's folder under its real name: a path in other capitals reaches the same
        // folder, but Android will not rename the finished download through it.
        val asked = File(queued.targetPath)
        val real = asked.parentFile?.let { File(RomStorage.onDisk(it), asked.name) } ?: asked
        val item = if (real.path == asked.path) queued else queued.copy(targetPath = real.path).also { dao.setTarget(it.gameKey, it.targetPath) }
        var retries = 0
        val what = "\"${item.fileName}\" (${if (item.bytesTotal > 0) formatBytes(item.bytesTotal) else "size unknown"})"
        val startedAt = System.currentTimeMillis()
        AppLog.info(Tag, "Download started: $what" + (if (item.isFolder) ", a folder" else "") + ", into ${File(item.targetPath).parent}")
        while (true) {
            try {
                notes.remove(item.gameKey)
                transfer(item)
                dao.setStatus(item.gameKey, DownloadStatus.Completed, notes.remove(item.gameKey))
                container.installed.refresh()
                AppLog.info(Tag, "Download completed: $what in ${(System.currentTimeMillis() - startedAt) / 1000} s" + if (retries > 0) " after $retries retries" else "")
                return
            } catch (e: CancellationException) {
                // Stopped by the system: leave the item queued so it resumes next time.
                AppLog.info(Tag, "Download interrupted, back in the queue: $what")
                dao.setStatus(item.gameKey, DownloadStatus.Queued)
                throw e
            } catch (e: Cancelled) {
                AppLog.info(Tag, "Download cancelled by the user: $what")
                DownloadRepository.deletePartials(item)
                return
            } catch (e: Paused) {
                AppLog.info(Tag, "Download paused by the user: $what")
                return
            } catch (e: Throwable) {
                when (stoppedAs(item)) {
                    DownloadStatus.Cancelled -> {
                        AppLog.info(Tag, "Download cancelled by the user: $what")
                        DownloadRepository.deletePartials(item)
                        return
                    }
                    DownloadStatus.Paused -> {
                        AppLog.info(Tag, "Download paused by the user: $what")
                        return
                    }
                    else -> Unit
                }
                if (retries >= RetryPolicy.MaxRetries || !RetryPolicy.isRetryable(e)) {
                    AppLog.error(Tag, "Download failed: $what after $retries retries", e)
                    dao.setStatus(item.gameKey, DownloadStatus.Failed, e.friendlyMessage(applicationContext))
                    return
                }
                retries++
                AppLog.warn(Tag, "Download retry $retries of ${RetryPolicy.MaxRetries}: $what · ${e.javaClass.simpleName}: ${e.message}")
                // The address may be the problem (left the house, server moved): probe them all again.
                container.endpoints.forget(item.sourceId)
                dao.setStatus(
                    item.gameKey, DownloadStatus.Downloading,
                    applicationContext.getString(R.string.download_retrying, retries, RetryPolicy.MaxRetries),
                )
                when (waitOrStopped(item, retryDelayMs(retries))) {
                    DownloadStatus.Cancelled -> {
                        AppLog.info(Tag, "Download cancelled by the user while waiting to retry: $what")
                        DownloadRepository.deletePartials(item)
                        return
                    }
                    DownloadStatus.Paused -> {
                        AppLog.info(Tag, "Download paused by the user while waiting to retry: $what")
                        return
                    }
                    else -> Unit
                }
                dao.setStatus(item.gameKey, DownloadStatus.Downloading)
            }
        }
    }

    /** Waits [millis], returning how the user stopped the item as soon as they do, or null. */
    private suspend fun waitOrStopped(item: DownloadEntity, millis: Long): DownloadStatus? {
        var left = millis
        while (left > 0) {
            delay(minOf(left, 500))
            left -= 500
            stoppedAs(item)?.let { return it }
        }
        return null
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

        // Bytes from one address are never continued from another: it may be a different server.
        val endpoint = container.endpoints.pick(source)
        val origin = DownloadRepository.originFile(item)
        if (runCatching { origin.readText() }.getOrNull() != endpoint) {
            DownloadRepository.deletePartials(item)
            runCatching { origin.writeText(endpoint) }
        }

        if (source.type != SourceType.RomM && item.isFolder) {
            // A folder on a share: copy it file by file into a staging folder, then swap it in.
            val staging = DownloadRepository.stagingDir(item)
            container.gateway.openFiles(source).use { files -> copyFolder(files, item.remoteKey, staging, progress) }
            replace(target, staging)
            origin.delete()
            return@withContext
        }

        if (source.type == SourceType.RomM && !item.isBios && !item.isExtra && (item.isFolder || looksLikeFolder(item.fileName))) {
            streamRommFolder(item, source, target, parent, progress)
            origin.delete()
            return@withContext
        }

        val part = DownloadRepository.partFile(item)
        val servedName = if (source.type == SourceType.RomM) {
            val config = container.gateway.rommConfig(source)
            val url = if (item.isBios) container.api.firmwareUrl(config, item.remoteKey, item.fileName)
            else if (item.isExtra) container.api.fileUrl(config, item.remoteKey, item.fileName)
            else container.api.contentUrl(config, item.remoteKey, item.fileName, asZip = item.isFolder)
            copyTo(part, progress, parent) { offset -> openHttp(url.toString(), offset) }
        } else {
            container.gateway.openFiles(source).use { files ->
                copyTo(part, progress, parent) { offset -> files.open(item.remoteKey, offset) }
            }
        }
        origin.delete()

        if (item.isBios || item.isExtra) {
            if (item.isBios) verifyChecksum(item, part)
            replace(target, part)
            return@withContext
        }

        // RomM sometimes zips a game it listed as one file; its answer says so in the file name.
        val surpriseZip = !item.fileName.endsWith(".zip", ignoreCase = true) &&
            servedName?.endsWith(".zip", ignoreCase = true) == true && looksLikeZip(part)
        if (!item.extract && !surpriseZip) {
            replace(target, part)
            return@withContext
        }
        dao.setStatus(item.gameKey, DownloadStatus.Extracting)
        val staging = DownloadRepository.stagingDir(item)
        staging.deleteRecursively()
        try {
            // What RomM zipped on its own is a zip whatever the game is called.
            Archives.extract(part, staging, name = if (item.isFolder || surpriseZip) "a.zip" else item.fileName) { progress.checkCancelled() }
        } catch (e: ArchiveTooBigException) {
            staging.deleteRecursively()
            if (item.isFolder || surpriseZip) throw e
            // An archive there is no room to unpack is still a usable download: keep it as it came, and say so.
            keptPacked(item, e)
            replace(target, part)
            return@withContext
        } catch (e: Throwable) {
            staging.deleteRecursively()
            if (e !is Cancelled && e !is Paused) part.delete() // a broken archive is not worth resuming
            throw e
        }
        if (item.isFolder) {
            // RomM's zip of a multi-file game becomes the game's folder.
            replace(target, staging)
        } else {
            RomStorage.installExtracted(staging, parent, FileNameTags.stripExtension(item.fileName))
        }
        part.delete()
    }

    /**
     * A game that is a folder on a RomM server. A small one comes as one zip that the server
     * makes while it sends, unpacked here as it arrives. A game of very many files cannot come
     * that way (the server gives up partway), so it is fetched file by file instead. Either way
     * the files land in a staging folder that becomes the game's folder at the end, and after
     * an interruption the files that already arrived in full are not fetched again.
     */
    private suspend fun streamRommFolder(item: DownloadEntity, source: Source, target: File, parent: File, progress: Progress) {
        val staging = DownloadRepository.stagingDir(item)
        DownloadRepository.partFile(item).delete()
        // Asked again for a game whose folder is already there: go on from it, the files that are whole are kept.
        if (!staging.exists() && target.isDirectory) target.renameTo(staging)
        val fresh = !staging.exists()
        val config = container.gateway.rommConfig(source)
        // For a game of very many files the server needs minutes before its first byte.
        val patient = container.httpClient.newBuilder().readTimeout(FolderGameWaitMinutes, TimeUnit.MINUTES).build()
        val files = RommFolderDownload(patient, config)
        val list = DownloadRepository.fileList(item)
        val known = RommFolderDownload.summary(list) ?: run {
            AppLog.info(Tag, "Asking the server which files \"${item.fileName}\" has")
            val asked = System.currentTimeMillis()
            files.fetchList(item.remoteKey, list).also {
                AppLog.info(Tag, "\"${item.fileName}\" has ${it.files} files, ${it.bytes} bytes; the list took ${(System.currentTimeMillis() - asked) / 1000} s")
            }
        }
        if (known.files == 0) {
            list.delete()
            throw IOException("The server lists no files for ${item.fileName}")
        }
        if (fresh && parent.usableSpace < known.bytes) {
            throw UserMessageException(applicationContext.getString(R.string.error_no_space, formatBytes(known.bytes)))
        }
        val lock = Mutex()
        val onBytes: suspend (Long) -> Unit = { bytes -> lock.withLock { progress.add(bytes) } }
        progress.begin(0, known.bytes)
        val single = if (item.isFolder) null else RommFolderDownload.onlyFile(list)
        // A game of exactly one file is never zipped by the server, wherever that file sits.
        if (known.files > zipUpToFiles || known.files == 1) {
            AppLog.info(Tag, "Fetching \"${item.fileName}\" file by file" + if (fresh) "" else ", continuing an earlier attempt")
            try {
                files.download(list, staging, onBytes = onBytes)
            } catch (e: IOException) {
                // A server too old to hand out single files still has the zip.
                if (known.files == 1 || !e.saysNoSuchAddress()) throw e
                AppLog.warn(Tag, "The server does not hand out single files (${e.message}), asking for the zip instead")
                progress.begin(0, known.bytes)
                streamZip(item, patient, config, staging, fresh = false, progress)
            }
        } else {
            streamZip(item, patient, config, staging, fresh, progress)
        }
        progress.flush()
        // The server's zip brings a playlist for a game of several discs; fetched file by file, the app writes it.
        if (single == null && staging.list()?.none { it.endsWith(".m3u", ignoreCase = true) } == true) {
            RommFolderDownload.playlist(list)?.let { File(staging, RomStorage.safeName(item.fileName) + ".m3u").writeText(it) }
        }
        list.delete()
        if (single != null) {
            // Listed as a game of one file after all: it goes where a single file goes.
            replace(target, File(staging, RomStorage.safeName(single)))
            staging.deleteRecursively()
        } else if (unzipInside(item, staging, target, parent, progress)) {
            AppLog.info(Tag, "\"${item.fileName}\": the zip inside the folder was unpacked")
            return
        } else {
            replace(target, staging)
        }
        AppLog.info(Tag, "\"${item.fileName}\": all ${known.files} files are in")
    }

    /**
     * A game kept on the server as a folder with nothing in it but one zip is still a zipped
     * game: with Unzip on for its console it is unpacked like any other. Returns false when
     * the folder is something else, or the archive is too big to unpack here, and the folder
     * should be kept as it came.
     */
    private suspend fun unzipInside(item: DownloadEntity, staging: File, target: File, parent: File, progress: Progress): Boolean {
        if (!container.settings.current.options(item.system).autoExtract) return false
        val zip = staging.listFiles()?.singleOrNull()?.takeIf { it.isFile && Archives.isArchive(it.name) } ?: return false
        dao.setStatus(item.gameKey, DownloadStatus.Extracting)
        val unpacked = File(target.path + ".unzip" + RomStorage.StagingSuffix)
        unpacked.deleteRecursively()
        try {
            Archives.extract(zip, unpacked) { progress.checkCancelled() }
        } catch (e: ArchiveTooBigException) {
            unpacked.deleteRecursively()
            keptPacked(item, e)
            return false
        } catch (e: Throwable) {
            unpacked.deleteRecursively()
            throw e
        }
        if (target.exists()) target.deleteRecursively()
        RomStorage.installExtracted(unpacked, parent, FileNameTags.stripExtension(item.fileName))
        staging.deleteRecursively()
        return true
    }

    /** Remembers that [item]'s zip stays packed for lack of room, to show in place of a plain "Completed". */
    private fun keptPacked(item: DownloadEntity, e: ArchiveTooBigException) {
        AppLog.warn(Tag, "\"${item.fileName}\" is kept packed: unpacking needs ${e.needed} bytes of free space")
        notes[item.gameKey] = applicationContext.getString(R.string.status_kept_zipped, formatBytes(e.needed))
    }

    /** What to show beside a finished download that did not end the usual way, by game. */
    private val notes = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun Throwable.saysNoSuchAddress(): Boolean =
        generateSequence(this) { it.cause }.any { it is RommException && (it.httpCode == 404 || it.httpCode == 405) }

    private suspend fun streamZip(item: DownloadEntity, patient: OkHttpClient, config: ServerConfig, staging: File, fresh: Boolean, progress: Progress) {
        val url = container.api.contentUrl(config, item.remoteKey, item.fileName, asZip = true)
        AppLog.info(Tag, "Asking the server for \"${item.fileName}\" as a stream" + if (fresh) "" else ", continuing an earlier attempt")
        val asked = System.currentTimeMillis()
        val response = patient.newCall(Request.Builder().url(url.toString()).build()).execute()
        val result = response.use {
            val served = WebSource.dispositionName(it.header("Content-Disposition"))
            val waited = (System.currentTimeMillis() - asked) / 1000
            AppLog.info(Tag, "The server answered ${it.code} after $waited s, sending \"${served ?: "?"}\", ${it.body.contentLength()} bytes")
            if (!it.isSuccessful) throw RommException("HTTP ${it.code}", it.code)
            StreamedZip.unpack(it.body.byteStream().buffered(1 shl 20), staging) { bytes ->
                coroutineContext.ensureActive()
                progress.add(bytes)
            }
        }
        if (result.files == 0) {
            staging.deleteRecursively()
            throw IOException("The server sent no files for ${item.fileName}")
        }
        AppLog.info(Tag, "\"${item.fileName}\": ${result.files} files, ${result.skipped} of them already there")
    }

    /**
     * A game file always has an extension, a game folder rarely does. This catches folder
     * games that the library still lists as one file, from before it learned to tell.
     */
    private fun looksLikeFolder(fileName: String): Boolean {
        val extension = fileName.substringAfterLast('.', "")
        return extension.isEmpty() || extension.length > 5 || extension.any { !it.isLetterOrDigit() }
    }

    /**
     * Compares a downloaded BIOS file with the checksum its source lists, when it lists one.
     * A file that differs is deleted: an emulator would reject it or misbehave.
     */
    private fun verifyChecksum(item: DownloadEntity, file: File) {
        val expected = container.bios.find(item.gameKey)?.md5 ?: return
        if (BiosStorage.md5(file).equals(expected, ignoreCase = true)) return
        file.delete()
        throw UserMessageException(applicationContext.getString(R.string.error_bios_checksum, item.fileName))
    }

    private fun looksLikeZip(file: File): Boolean = runCatching {
        file.inputStream().use { it.read() == 'P'.code && it.read() == 'K'.code }
    }.getOrDefault(false)

    private fun openHttp(url: String, offset: Long): RemoteStream {
        val request = Request.Builder().url(url).apply { if (offset > 0) header("Range", "bytes=$offset-") }.build()
        val response = container.httpClient.newCall(request).execute()
        if (response.code == 416 && offset > 0) {
            // The partial file is already complete or stale: start over.
            response.close()
            return openHttp(url, 0).let { fresh -> RemoteStream(fresh.input, fresh.totalBytes, resumed = false, fileName = fresh.fileName) { fresh.close() } }
        }
        if (!response.isSuccessful) {
            response.close()
            throw RommException("HTTP ${response.code}", response.code)
        }
        val resumed = response.code == 206
        val length = response.body.contentLength()
        val total = if (length < 0) -1 else length + if (resumed) offset else 0
        val name = WebSource.dispositionName(response.header("Content-Disposition"))
        return RemoteStream(response.body.byteStream(), total, resumed || offset == 0L, name) { response.close() }
    }

    /**
     * Streams one file into [part], resuming from what is already there when the source allows,
     * and checks that all of it arrived. Returns the file name the server gave, if any.
     */
    private suspend fun copyTo(part: File, progress: Progress, spaceIn: File, open: (Long) -> RemoteStream): String? {
        if (part.isDirectory) part.deleteRecursively()
        val existing = if (part.isFile) part.length() else 0L
        val name: String?
        val expected: Long
        open(existing).use { stream ->
            name = stream.fileName
            expected = stream.totalBytes
            var start = if (stream.resumed) existing else 0L
            if (expected in 1 until start) {
                // More on disk than the file holds: the partial belongs to something else.
                throw IncompleteDownloadException(start, expected).also { part.delete() }
            }
            val total = expected.takeIf { it > 0 } ?: progress.item.bytesTotal
            if (total > 0 && spaceIn.usableSpace < total - start) {
                throw UserMessageException(applicationContext.getString(R.string.error_no_space, formatBytes(total - start)))
            }
            progress.begin(start, total)
            FileOutputStream(part, start > 0).use { out -> pump(stream, out, progress) }
        }
        progress.flush()
        if (expected > 0 && part.length() != expected) {
            val received = part.length()
            if (received > expected) part.delete()
            throw IncompleteDownloadException(received, expected)
        }
        return name
    }

    private suspend fun copyFolder(files: FileSource, path: String, into: File, progress: Progress) {
        into.mkdirs()
        for (entry in files.list(path)) {
            coroutineContext.ensureActive()
            if (!FolderScanner.isSafeName(entry.name) || entry.name.startsWith(".") || FolderScanner.isJunk(entry.name)) continue
            val out = File(into, RomStorage.safeName(entry.name))
            if (entry.isDirectory) {
                copyFolder(files, entry.path, out, progress)
                continue
            }
            // Files finished by an earlier attempt are marked, since not every source reports sizes.
            val done = File(into, ".${out.name}.done")
            if (out.isFile && done.exists()) {
                progress.add(out.length())
                continue
            }
            files.open(entry.path, 0).use { stream ->
                FileOutputStream(out).use { sink -> pump(stream, sink, progress) }
                if (stream.totalBytes > 0 && out.length() != stream.totalBytes) {
                    throw IncompleteDownloadException(out.length(), stream.totalBytes)
                }
            }
            done.createNewFile()
        }
        into.listFiles { file -> file.name.startsWith(".") && file.name.endsWith(".done") }?.forEach { it.delete() }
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
            runCatching { onProgress() }
            // A hot device gets a rest between pieces; the user can still stop the item meanwhile.
            container.thermal.rest { stoppedAs(item) != null }
            checkCancelledNow()
        }

        suspend fun flush() = dao.setProgress(item.gameKey, done, maxOf(total, done), 0)

        private suspend fun checkCancelledNow() = stop(stoppedAs(item))

        private fun stop(how: DownloadStatus?) {
            if (how == DownloadStatus.Cancelled) throw Cancelled()
            if (how == DownloadStatus.Paused) throw Paused()
        }

        /** For blocking callbacks (zip extraction): checks at most a few times a second. */
        fun checkCancelled() {
            val now = System.currentTimeMillis()
            if (now - lastTick < TickMs) return
            lastTick = now
            stop(kotlinx.coroutines.runBlocking { stoppedAs(item) })
        }
    }

    companion object {
        private const val TickMs = 500L
        private const val Tag = "Download"
        private const val FolderGameWaitMinutes = 30L

        /** The downloads a runner is working on right now, in this process. */
        private val running: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

        fun holds(gameKey: String): Boolean = gameKey in running

        /**
         * Every folder game is fetched file by file: only that can be continued after an
         * interruption, and RomM's zip fails outright on games of many thousands of files. What
         * the zip saves is about a fiftieth of a second per file, seconds for all but huge games.
         */
        private const val ZipUpToFiles = 0
    }
}
