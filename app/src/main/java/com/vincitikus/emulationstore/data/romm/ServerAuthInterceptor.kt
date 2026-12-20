package com.vincitikus.emulationstore.data.romm

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Adds a server's credentials to requests for that server only.
 *
 * A request can carry its own [ServerAuth] as a tag (used while testing a new connection);
 * otherwise the saved servers from [servers] are matched by address. Cover art hosted elsewhere
 * never receives a token or password.
 */
class ServerAuthInterceptor(
    private val servers: () -> List<ServerConfig>,
    private val allowHttp: () -> Boolean = { true },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.isHttps && !allowHttp()) {
            throw IOException("Insecure (http) connections are turned off in Settings.")
        }
        if (request.header("Authorization") != null) return chain.proceed(request)
        val tagged = request.tag(ServerAuth::class.java)
        val header = when {
            tagged != null && tagged != ServerAuth.None -> tagged.header()
            // The longest matching base wins when two servers share a host.
            else -> servers().filter { it.owns(request.url) }.maxByOrNull { it.baseUrl.encodedPath.length }?.auth?.header()
        } ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", header).build())
    }
}
