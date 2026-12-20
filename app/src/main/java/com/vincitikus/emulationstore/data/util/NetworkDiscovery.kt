package com.vincitikus.emulationstore.data.util

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.vincitikus.emulationstore.data.model.SourceType
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.ConcurrentHashMap

/** A server found on the local network. */
data class DiscoveredServer(val name: String, val host: String, val port: Int, val type: SourceType)

/**
 * Looks for file servers announced on the local network (mDNS / Bonjour): SMB shares, FTP
 * servers and web servers. The flow emits the growing list while it is collected.
 */
class NetworkDiscovery(context: Context) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)

    fun search(): Flow<List<DiscoveredServer>> = callbackFlow {
        val found = ConcurrentHashMap<String, DiscoveredServer>()
        val listeners = Services.map { (serviceType, sourceType) ->
            object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    runCatching {
                        nsd.resolveService(info, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                val host = resolved.host?.hostAddress ?: return
                                found["$sourceType/$host:${resolved.port}"] =
                                    DiscoveredServer(resolved.serviceName, host, resolved.port, sourceType)
                                trySend(found.values.sortedBy { it.name })
                            }
                        })
                    }
                }

                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }.also { runCatching { nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, it) } }
        }
        awaitClose { listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } } }
    }

    private companion object {
        val Services = listOf(
            "_smb._tcp" to SourceType.Smb,
            "_ftp._tcp" to SourceType.Ftp,
            "_http._tcp" to SourceType.Web,
        )
    }
}
