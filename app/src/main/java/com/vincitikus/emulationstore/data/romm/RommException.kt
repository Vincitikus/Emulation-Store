package com.vincitikus.emulationstore.data.romm

import android.content.Context
import com.vincitikus.emulationstore.R
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.common.SMBRuntimeException
import com.vincitikus.emulationstore.data.download.ArchiveTooBigException
import com.vincitikus.emulationstore.data.download.IncompleteDownloadException
import com.vincitikus.emulationstore.data.download.formatBytes
import com.vincitikus.emulationstore.data.source.ShareNotFoundException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** An error answer from a server, with its HTTP status when there is one. */
class RommException(message: String, val httpCode: Int? = null, cause: Throwable? = null) :
    IOException(message, cause)

/** An error whose message is already a sentence for the user, in their language. */
class UserMessageException(message: String) : IOException(message)

/** Why trading a pairing code for a token failed. [serverVersion] is set when the server is too old. */
class PairingException(val serverVersion: String? = null, cause: Throwable? = null) :
    IOException(if (serverVersion == null) "Pairing code invalid or expired" else "Pairing needs a newer RomM", cause)

/** A short sentence a person can act on, for any error a source can throw. */
fun Throwable.friendlyMessage(context: Context): String = when (this) {
    is UserMessageException -> message.orEmpty()
    is PairingException ->
        if (serverVersion == null) context.getString(R.string.error_pair_invalid)
        else context.getString(R.string.error_pair_unsupported, serverVersion)
    is IncompleteDownloadException -> context.getString(R.string.error_incomplete, formatBytes(received), formatBytes(expected))
    is ArchiveTooBigException -> context.getString(R.string.error_zip_too_big)
    is ShareNotFoundException -> context.getString(R.string.error_smb_share_not_found)
    is SMBApiException -> when (status) {
        NtStatus.STATUS_ACCESS_DENIED -> context.getString(R.string.error_smb_access_denied)
        NtStatus.STATUS_BAD_NETWORK_NAME -> context.getString(R.string.error_smb_share_not_found)
        NtStatus.STATUS_LOGON_FAILURE -> context.getString(R.string.error_smb_logon)
        NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE ->
            context.getString(R.string.error_path_not_found)
        else -> message?.takeIf { it.isNotBlank() } ?: status.name
    }
    // smbj wraps socket trouble; the cause says whether it was a timeout or a refused connection.
    is SMBRuntimeException -> rootIo()?.friendlyMessage(context) ?: context.getString(R.string.error_connect)
    is RommException -> when (httpCode) {
        401 -> context.getString(R.string.error_unauthorized)
        403 -> context.getString(R.string.error_forbidden)
        404 -> message?.takeIf { !it.startsWith("HTTP ") } ?: context.getString(R.string.error_not_found)
        429 -> context.getString(R.string.error_rate_limited)
        in 500..599 -> context.getString(R.string.error_server, httpCode)
        else -> message ?: context.getString(R.string.error_generic)
    }
    is UnknownHostException -> context.getString(R.string.error_unknown_host)
    is NoRouteToHostException -> context.getString(R.string.error_no_route)
    is ConnectException -> context.getString(R.string.error_connect)
    is SocketTimeoutException -> context.getString(R.string.error_timeout)
    is SSLException -> context.getString(R.string.error_ssl)
    is FileNotFoundException -> context.getString(R.string.error_file_not_found, message.orEmpty())
    is kotlinx.serialization.SerializationException -> context.getString(R.string.error_not_romm)
    else -> message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}

/** The first plain socket error under a wrapped one, if any. */
private fun Throwable.rootIo(): Throwable? =
    generateSequence(cause) { it.cause }.take(8).firstOrNull {
        it is UnknownHostException || it is NoRouteToHostException || it is ConnectException || it is SocketTimeoutException
    }
