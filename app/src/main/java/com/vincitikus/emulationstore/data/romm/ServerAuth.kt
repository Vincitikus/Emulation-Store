package com.vincitikus.emulationstore.data.romm

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** How the app proves who it is to a RomM server. */
sealed interface ServerAuth {
    fun header(): String?

    /** A client token from pairing, or an API token the user pasted. */
    data class Token(val token: String) : ServerAuth {
        override fun header() = "Bearer $token"
    }

    data class Basic(val username: String, val password: String) : ServerAuth {
        override fun header(): String = Credentials.basic(username, password, Charsets.UTF_8)
    }

    data object None : ServerAuth {
        override fun header(): String? = null
    }
}

/** A saved RomM connection. */
data class ServerConfig(val baseUrl: HttpUrl, val auth: ServerAuth) {
    /** True when [url] is on this server, so it may carry the server's credentials. */
    fun owns(url: HttpUrl): Boolean =
        url.scheme == baseUrl.scheme && url.host == baseUrl.host && url.port == baseUrl.port &&
            url.encodedPath.startsWith(baseUrl.encodedPath.trimEnd('/'))

    /** Resolves a server path such as `/assets/romm/resources/...` or an absolute URL. */
    fun resolve(pathOrUrl: String?): String? {
        if (pathOrUrl.isNullOrBlank()) return null
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) return pathOrUrl
        val base = baseUrl.toString().trimEnd('/')
        return base + "/" + pathOrUrl.trimStart('/')
    }

    companion object {
        /**
         * Turns what a person typed ("192.168.1.5:8080", "romm.example.com/") into a base URL.
         * Plain hosts default to https unless they look like a LAN address.
         */
        fun normalizeUrl(input: String): HttpUrl? {
            var text = input.trim().trimEnd('/')
            if (text.isEmpty()) return null
            if (!text.contains("://")) {
                val host = text.substringBefore('/').substringBefore(':')
                val lan = host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") ||
                    host.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))
                text = (if (lan) "http://" else "https://") + text
            }
            val url = text.toHttpUrlOrNull() ?: return null
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            return url.newBuilder().query(null).fragment(null).apply {
                // "/romm/" and "/romm" mean the same server; keep one form.
                if (url.pathSize > 1 && url.pathSegments.last().isEmpty()) removePathSegment(url.pathSize - 1)
            }.build()
        }
    }
}
