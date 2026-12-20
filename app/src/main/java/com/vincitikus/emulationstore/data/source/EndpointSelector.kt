package com.vincitikus.emulationstore.data.source

import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Chooses which of a source's addresses to use. Addresses are tried in the order the user gave
 * them (LAN first, then internet), and the one that answered is remembered for a while.
 */
class EndpointSelector(http: OkHttpClient, private val now: () -> Long = System::currentTimeMillis) {
    private val probeClient = http.newBuilder()
        .connectTimeout(ProbeTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(ProbeTimeoutMs * 2, TimeUnit.MILLISECONDS)
        .build()
    private val remembered = ConcurrentHashMap<String, Pair<String, Long>>()

    /** The address to show covers from right now, without touching the network. */
    fun last(source: Source): String? =
        remembered[source.id]?.first?.takeIf { it in source.endpoints } ?: source.endpoints.firstOrNull()

    /** The first address that answers. Throws when none does. */
    suspend fun pick(source: Source): String {
        val endpoints = source.endpoints
        if (source.type == SourceType.Local) return ""
        if (endpoints.isEmpty()) throw IOException("This source has no address.")
        if (endpoints.size == 1) return endpoints[0]
        remembered[source.id]?.let { (endpoint, at) ->
            if (endpoint in endpoints && now() - at < RememberMs) return endpoint
        }
        return withContext(Dispatchers.IO) {
            val reachable = endpoints.firstOrNull { reachable(source.type, it) }
                ?: throw IOException("None of this source's addresses answered.")
            remembered[source.id] = reachable to now()
            reachable
        }
    }

    /** Forgets what was learned, so the next [pick] probes again from the first address. */
    fun forget(sourceId: String) {
        remembered.remove(sourceId)
    }

    private fun reachable(type: SourceType, endpoint: String): Boolean = runCatching {
        when (type) {
            SourceType.RomM, SourceType.Web -> {
                val base = ServerConfig.normalizeUrl(endpoint) ?: return false
                val url = if (type == SourceType.RomM) base.newBuilder().addPathSegments("api/heartbeat").build() else base
                probeClient.newCall(Request.Builder().url(url).build()).execute().use { it.code < 500 }
            }
            SourceType.Smb, SourceType.Ftp -> {
                val host = endpoint.substringBefore(':')
                val port = endpoint.substringAfter(':', "").toIntOrNull() ?: if (type == SourceType.Smb) 445 else 21
                Socket().use { it.connect(InetSocketAddress(host, port), ProbeTimeoutMs.toInt()) }
                true
            }
            SourceType.Local -> true
        }
    }.getOrDefault(false)

    private companion object {
        const val ProbeTimeoutMs = 3_000L
        const val RememberMs = 5 * 60_000L
    }
}
