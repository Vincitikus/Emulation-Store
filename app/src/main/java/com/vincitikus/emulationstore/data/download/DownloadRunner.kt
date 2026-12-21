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
    /** Called a few times a second while bytes are moving. */
    private val onProgress: suspend () -> Unit = {},
) {
    private val dao = container.database.downloads()

    /** Thrown inside a transfer when the user cancelled that item. */
    private class Cancelled : IOException()

    suspend fun run(item: DownloadEntity) {
        var retries = 0
        val what = "\"${item.fileName}\" (${if (item.bytesTotal > 0) formatBytes(item.bytesTotal) else "size unknown"})"
        val startedAt = System.currentTimeMillis()
        AppLog.info(Tag, "Download started: $what" + (if (item.isFolder) ", a folder" else "") + ", into ${File(item.targetPath).parent}")
        while (true) {
            try {
                transfer(item)
                dao.setStatus(item.gameKey, DownloadStatus.Completed)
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
            } catch (e: Throwable) {
                if (dao.status(item.gameKey) == DownloadStatus.Cancelled) {
                    AppLog.info(Tag, "Download cancelled by the user: $what")
                    DownloadRepository.deletePartials(item)
                    return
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
                if (!waitOrCancelled(item, retryDelayMs(retries))) {
                    AppLog.info(Tag, "Download cancelled by the user while waiting to retry: $what")
                    DownloadRepository.deletePartials(item)
                    return
                }
                dao.setStatus(item.gameKey, DownloadStatus.Downloading)
            }
        }
    }

    /** Waits [millis], returning false as soon as the user cancels the item. */
    private suspend fun waitOrCancelled(item: DownloadEntity, millis: Long): Boolean {
        var left = millis
        while (left > 0) {
            delay(minOf(left, 500))
            left -= 500
            if (dao.status(item.gameKey) == DownloadStatus.Cancelled) return false
        }
        return true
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

        if (source.type == SourceType.RomM && !item.isBios && (item.isFolder || looksLikeFolder(item.fileName))) {
            streamRommFolder(item, source, target, parent, progress)
            origin.delete()
            return@withContext
        }

        val part = DownloadRepository.partFile(item)
        val servedName = if (source.type == SourceType.RomM) {
            val config = container.gateway.rommConfig(source)
            val url = if (item.isBios) container.api.firmwareUrl(config, item.remoteKey, item.fileName)
            else container.api.contentUrl(config, item.remoteKey, item.fileName, asZip = item.isFolder)
            copyTo(part, progress, parent) { offset -> openHttp(url.toString(), offset) }
        } else {
            container.gateway.openFiles(source).use { files ->
                copyTo(part, progress, parent) { offset -> files.open(item.remoteKey, offset) }
            }
        }
        origin.delete()

        if (item.isBios) {
            verifyChecksum(item, part)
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
            RomStorage.extractZip(part, staging) { progress.checkCancelled() }
        } catch (e: ArchiveTooBigException) {
            staging.deleteRecursively()
            if (item.isFolder || surpriseZip) throw e
            // An oversized archive is still a usable download: keep it as it came.
            replace(target, part)
            return@withContext
        } catch (e: Throwable) {
            staging.deleteRecursively()
            if (e !is Cancelled) part.delete() // a broken archive is not worth resuming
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
     * A game that is a folder on a RomM server comes as one zip that the server makes while it
     * sends. It is unpacked as it arrives, file by file, into a staging folder that becomes the
     * game's folder at the end.
     *
     * The request never asks to continue from a position: RomM answers that by first building
     * the whole zip on its own disk. After an interruption the zip is simply read again, and
     * the files that already arrived in full are passed over instead of written twice.
     */
    private suspend fun streamRommFolder(item: DownloadEntity, source: Source, target: File, parent: File, progress: Progress) {
        val staging = DownloadRepository.stagingDir(item)
        DownloadRepository.partFile(item).delete()
        // Asked again for a game whose folder is already there: go on from it, the files that are whole are kept.
        if (!staging.exists() && target.isDirectory) target.renameTo(staging)
        val fresh = !staging.exists()
        if (fresh && item.bytesTotal > 0 && parent.usableSpace < item.bytesTotal) {
            throw UserMessageException(applicationContext.getString(R.string.error_no_space, formatBytes(item.bytesTotal)))
        }
        val config = container.gateway.rommConfig(source)
        val url = container.api.contentUrl(config, item.remoteKey, item.fileName, asZip = true)
        // For a game of very many files the server needs minutes to list them before the first byte.
        val patient = container.httpClient.newBuilder().readTimeout(FolderGameWaitMinutes, TimeUnit.MINUTES).build()
        AppLog.info(Tag, "Asking the server for \"${item.fileName}\" as a stream" + if (fresh) "" else ", continuing an earlier attempt")
        val asked = System.currentTimeMillis()
        val response = patient.newCall(Request.Builder().url(url.toString()).build()).execute()
        var single: File? = null
        val result = response.use {
            val served = WebSource.dispositionName(it.header("Content-Disposition"))
            val waited = (System.currentTimeMillis() - asked) / 1000
            AppLog.info(Tag, "The server answered ${it.code} after $waited s, sending \"${served ?: "?"}\", ${it.body.contentLength()} bytes")
            if (!it.isSuccessful) throw RommException("HTTP ${it.code}", it.code)
            val length = it.body.contentLength()
            progress.begin(0, maxOf(length, item.bytesTotal))
            val input = it.body.byteStream().buffered(1 shl 20)
            val onBytes: suspend (Long) -> Unit = { bytes ->
                coroutineContext.ensureActive()
                progress.add(bytes)
            }
            val zipName = RommApi.downloadName(item.fileName, asZip = true)
            if (startsLikeZip(input) && (served == null || served.equals(zipName, ignoreCase = true))) {
                StreamedZip.unpack(input, staging, onBytes)
            } else {
                // The game turned out to be one file: the server sends it as it is.
                val name = RomStorage.safeName(served ?: item.fileName)
                val out = if (item.isFolder) File(staging.also { dir -> dir.mkdirs() }, name) else DownloadRepository.partFile(item)
                FileOutputStream(out).use { sink ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        sink.write(buffer, 0, n)
                        onBytes(n.toLong())
                    }
                }
                if (length > 0 && out.length() != length) throw IncompleteDownloadException(out.length(), length)
                if (!item.isFolder) single = out
                StreamedZip.Result(1, 0)
            }
        }
        progress.flush()
        single?.let {
            replace(target, it)
            return
        }
        if (result.files == 0) {
            staging.deleteRecursively()
            throw IOException("The server sent no files for ${item.fileName}")
        }
        AppLog.info(Tag, "\"${item.fileName}\": ${result.files} files, ${result.skipped} of them already there")
        replace(target, staging)
    }

    /** True when the stream starts with a zip's first file header; the stream is left untouched. */
    private fun startsLikeZip(input: java.io.BufferedInputStream): Boolean {
        input.mark(4)
        val head = ByteArray(4)
        var got = 0
        while (got < 4) {
            val n = input.read(head, got, 4 - got)
            if (n < 0) break
            got += n
        }
        input.reset()
        return got == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()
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
            if (!FolderScanner.isSafeName(entry.name) || entry.name.startsWith(".")) continue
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

    private companion object {
        const val TickMs = 500L
        const val Tag = "Download"
        const val FolderGameWaitMinutes = 30L
    }
}
