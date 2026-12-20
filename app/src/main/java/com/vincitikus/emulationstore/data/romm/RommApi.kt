package com.vincitikus.emulationstore.data.romm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * A thin client for the parts of the RomM REST API the app uses.
 *
 * Credentials are attached by [ServerAuthInterceptor] in the shared [OkHttpClient], never here,
 * so they only ever go to the configured server.
 */
class RommApi(private val client: OkHttpClient, private val json: Json = DefaultJson) {

    suspend fun heartbeat(base: HttpUrl): Heartbeat =
        get(base.api("heartbeat").build(), Heartbeat.serializer())

    suspend fun currentUser(config: ServerConfig): CurrentUser =
        get(config.baseUrl.api("users", "me").build(), CurrentUser.serializer(), config.auth)

    suspend fun platforms(config: ServerConfig): List<Platform> =
        get(config.baseUrl.api("platforms").build(), ListOfPlatforms, config.auth)
            .filter { it.romCount > 0 }
            .sortedBy { it.displayName.lowercase() }

    /** Every rom of one platform, fetched page by page. */
    suspend fun romsForPlatform(config: ServerConfig, platformId: Int): List<Rom> =
        fetchAllPages(config) { offset ->
            config.baseUrl.api("roms")
                .addQueryParameter("platform_ids", platformId.toString())
                .addQueryParameter("order_by", "name")
                .addQueryParameter("order_dir", "asc")
                .addQueryParameter("with_char_index", "false")
                .page(offset)
        }

    /** A search across the whole library. Returns the first [limit] matches. */
    suspend fun search(config: ServerConfig, term: String, limit: Int = 200): List<Rom> {
        val url = config.baseUrl.api("roms")
            .addQueryParameter("search_term", term)
            .addQueryParameter("with_char_index", "false")
            .addQueryParameter("limit", limit.toString())
            .build()
        return get(url, RomPage.serializer(), config.auth).items
    }

    suspend fun rom(config: ServerConfig, id: Int): Rom =
        get(config.baseUrl.api("roms", id.toString()).build(), Rom.serializer(), config.auth)

    /** The URL that streams a rom's content: the file itself, or a zip for a folder rom. */
    fun contentUrl(config: ServerConfig, rom: Rom): HttpUrl =
        config.baseUrl.api("roms", rom.id.toString(), "content", downloadName(rom)).build()

    /** Swaps a one-time pairing code (from a QR code or typed in) for a client token. */
    suspend fun exchangePairCode(base: HttpUrl, code: String): ClientToken {
        val body = buildJsonObject { put("code", PairingLink.normalizeCode(code)) }.toString()
        val request = Request.Builder()
            .url(base.api("client-tokens", "exchange").build())
            .post(body.toRequestBody(JsonMedia))
            .build()
        return execute(request) { json.decodeFromString(ClientToken.serializer(), it) }
    }

    private suspend fun <T> get(
        url: HttpUrl,
        serializer: kotlinx.serialization.KSerializer<T>,
        auth: ServerAuth = ServerAuth.None,
    ): T {
        val request = Request.Builder().url(url).get().tag(ServerAuth::class.java, auth).build()
        return execute(request) { json.decodeFromString(serializer, it) }
    }

    private suspend fun <T> execute(request: Request, parse: (String) -> T): T =
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) throw response.toException(body)
                if (body.trimStart().startsWith("<")) {
                    throw RommException("The server answered with a web page, not RomM data. Check the address.")
                }
                parse(body)
            }
        }

    private fun Response.toException(body: String): RommException {
        val detail = runCatching {
            json.parseToJsonElement(body).let { (it as? kotlinx.serialization.json.JsonObject)?.get("detail") }
                ?.let { d -> (d as? kotlinx.serialization.json.JsonPrimitive)?.content }
        }.getOrNull()
        return RommException(detail ?: "HTTP $code", code)
    }

    private suspend fun fetchAllPages(config: ServerConfig, pageUrl: (Int) -> HttpUrl): List<Rom> {
        val all = mutableListOf<Rom>()
        var offset = 0
        while (true) {
            val page = get(pageUrl(offset), RomPage.serializer(), config.auth)
            all += page.items
            offset += page.items.size
            if (page.items.isEmpty() || offset >= page.total || offset >= MaxRoms) break
        }
        return all
    }

    private fun HttpUrl.Builder.page(offset: Int): HttpUrl =
        addQueryParameter("limit", PageSize.toString())
            .addQueryParameter("offset", offset.toString())
            .build()

    companion object {
        const val PageSize = 500
        private const val MaxRoms = 50_000
        private val JsonMedia = "application/json".toMediaType()
        private val ListOfPlatforms = kotlinx.serialization.builtins.ListSerializer(Platform.serializer())

        val DefaultJson = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
            isLenient = true
        }

        fun HttpUrl.api(vararg segments: String): HttpUrl.Builder =
            newBuilder().addPathSegment("api").apply { segments.forEach { addPathSegment(it) } }

        /** RomM names the zip of a folder rom after this path segment. */
        fun downloadName(rom: Rom): String =
            if (rom.isServedAsZip && !rom.fsName.endsWith(".zip", ignoreCase = true)) "${rom.fsName}.zip"
            else rom.fsName
    }
}
