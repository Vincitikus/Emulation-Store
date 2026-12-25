package com.vincitikus.emulationstore.data.download

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.common.SMBRuntimeException
import com.vincitikus.emulationstore.data.romm.PairingException
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.UserMessageException
import com.vincitikus.emulationstore.data.source.ShareNotFoundException
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.random.Random

/** A transfer that ended before the whole file arrived. What was received is kept for a resume. */
class IncompleteDownloadException(val received: Long, val expected: Long) :
    IOException("Received $received of $expected bytes")

/** An archive that needs [needed] bytes to unpack, more than the storage has free. */
class ArchiveTooBigException(val needed: Long = 0) : IOException("Not enough free space to unpack the archive")

/** Decides which failed downloads are worth trying again without asking, and how long to wait. */
object RetryPolicy {
    const val MaxRetries = 3
    private val DelaysMs = longArrayOf(5_000, 15_000, 45_000)

    /** Network trouble and busy servers pass; wrong passwords, missing files and full disks don't. */
    fun isRetryable(error: Throwable): Boolean = when (error) {
        is UserMessageException, is PairingException, is FileNotFoundException, is ArchiveTooBigException,
        is ShareNotFoundException -> false
        is RommException -> error.httpCode.let { it == null || it == 408 || it == 429 || it in 500..599 }
        is SMBApiException -> error.status !in SmbPermanent
        is SMBRuntimeException -> true
        is IOException -> true
        else -> false
    }

    /** The wait before retry number [attempt] (1-based), with a little jitter so lanes don't line up. */
    fun delayMs(attempt: Int, random: Random = Random.Default): Long {
        val base = DelaysMs[(attempt - 1).coerceIn(0, DelaysMs.lastIndex)]
        return base + random.nextLong(base / 5 + 1)
    }

    private val SmbPermanent = setOf(
        NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_BAD_NETWORK_NAME,
        NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE,
    )
}
