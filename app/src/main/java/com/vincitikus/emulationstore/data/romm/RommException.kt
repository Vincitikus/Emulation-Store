package com.vincitikus.emulationstore.data.romm

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class RommException(message: String, val httpCode: Int? = null, cause: Throwable? = null) :
    IOException(message, cause)

/** A short sentence a person can act on, for any error the RomM client can throw. */
fun Throwable.friendlyMessage(): String = when (this) {
    is RommException -> when (httpCode) {
        401 -> "The server didn't accept your sign-in. Sign in again."
        403 -> "Your account or token isn't allowed to do this."
        404 -> message ?: "Not found on the server."
        429 -> "Too many attempts. Wait a minute and try again."
        in 500..599 -> "The server had a problem ($httpCode). Try again later."
        else -> message ?: "The server returned an error."
    }
    is UnknownHostException -> "Couldn't find that server. Check the address."
    is ConnectException -> "Couldn't connect. Check the address and that the server is running."
    is SocketTimeoutException -> "The server took too long to answer."
    is SSLException -> "Secure connection failed. Try http:// if the server has no certificate."
    is kotlinx.serialization.SerializationException ->
        "That doesn't look like a RomM server, or its version isn't supported."
    else -> message ?: javaClass.simpleName
}
