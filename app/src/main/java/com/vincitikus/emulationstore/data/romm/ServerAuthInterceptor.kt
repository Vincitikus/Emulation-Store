package com.vincitikus.emulationstore.data.romm

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds the RomM credentials to requests for the configured server only.
 *
 * A request can carry its own [ServerAuth] as a tag (used while testing a new connection);
 * otherwise the saved server from [current] is used. Cover art hosted elsewhere (IGDB, etc.)
 * never receives the token.
 */
class ServerAuthInterceptor(private val current: () -> ServerConfig?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Authorization") != null) return chain.proceed(request)
        val tagged = request.tag(ServerAuth::class.java)
        val header = when {
            tagged != null && tagged != ServerAuth.None -> tagged.header()
            else -> current()?.takeIf { it.owns(request.url) }?.auth?.header()
        } ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", header).build())
    }
}
