package com.vincitikus.emulationstore.data.romm

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * A RomM pairing link, as shown in RomM's QR code: `https://host[:port][/prefix]/pair?code=ABCD-1234`.
 */
data class PairingLink(val serverUrl: HttpUrl, val code: String) {
    companion object {
        fun parse(text: String): PairingLink? {
            val url = text.trim().toHttpUrlOrNull() ?: return null
            val code = url.queryParameter("code")?.takeIf { it.isNotBlank() } ?: return null
            val segments = url.pathSegments.filter { it.isNotEmpty() }
            if (segments.lastOrNull() != "pair") return null
            val base = url.newBuilder().query(null).fragment(null).apply {
                // Drop the trailing "pair" segment, keeping any reverse-proxy prefix.
                for (i in url.pathSize - 1 downTo 0) removePathSegment(i)
                segments.dropLast(1).forEach { addPathSegment(it) }
            }.build()
            return PairingLink(base, normalizeCode(code))
        }

        /** Upper-cases a code and puts the dash in the middle of an 8-character code. */
        fun normalizeCode(code: String): String {
            val clean = code.filter { it.isLetterOrDigit() }.uppercase()
            return if (clean.length == 8) clean.take(4) + "-" + clean.drop(4) else clean
        }
    }
}
