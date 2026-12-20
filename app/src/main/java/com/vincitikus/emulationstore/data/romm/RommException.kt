package com.vincitikus.emulationstore.data.romm

import android.content.Context
import com.vincitikus.emulationstore.R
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

/** A short sentence a person can act on, for any error a source can throw. */
fun Throwable.friendlyMessage(context: Context): String = when (this) {
    is UserMessageException -> message.orEmpty()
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
