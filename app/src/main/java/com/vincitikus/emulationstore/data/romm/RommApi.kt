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

    /** Platforms that have at least one game. */
    suspend fun platforms(config: ServerConfig): List<Platform> =
        get(config.baseUrl.api("platforms").build(), ListOfPlatforms, config.auth)
            .filter { it.romCount > 0 }
            .sortedBy { it.displayName.lowercase() }

    /** The collections this user can see: the hand-made ones, or the ones a saved filter fills ([smart]). */
    suspend fun collections(config: ServerConfig, smart: Boolean = false): List<RommCollection> =
        get(
            (if (smart) config.baseUrl.api("collections", "smart") else config.baseUrl.api("collections")).build(),
            kotlinx.serialization.builtins.ListSerializer(RommCollection.serializer()), config.auth,
        )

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

    /** The URL that streams a rom's content: the file itself, or a zip for a multi-file rom. */
    fun contentUrl(config: ServerConfig, romId: String, fileName: String, asZip: Boolean): HttpUrl =
        config.baseUrl.api("roms", romId, "content", downloadName(fileName, asZip)).build()

    /** The URL that streams one file of a rom, by the file's own id. */
    fun fileUrl(config: ServerConfig, fileId: String, fileName: String): HttpUrl =
        config.baseUrl.api("roms", fileId, "files", "content", fileName).build()

    /** The URL that streams a platform's BIOS or firmware file. */
    fun firmwareUrl(config: ServerConfig, firmwareId: String, fileName: String): HttpUrl =
        config.baseUrl.api("firmware", firmwareId, "content", fileName).build()

    /** Swaps a one-time pairing code (from a QR code or typed in) for a client token. */
    suspend fun exchangePairCode(base: HttpUrl, code: String): ClientToken {
        val body = buildJsonObject { put("code", PairingLink.normalizeCode(code)) }.toString()
        val request = Request.Builder()
            .url(base.api("client-tokens", "exchange").build())
            .post(body.toRequestBody(JsonMedia))
            .build()
        try {
            return execute(request) { json.decodeFromString(ClientToken.serializer(), it) }
        } catch (e: RommException) {
            val detail = e.message.orEmpty()
            val rejected = e.httpCode in setOf(400, 404, 405, 410, 422) ||
                detail.contains("expired", ignoreCase = true) || detail.contains("invalid", ignoreCase = true)
            if (!rejected) throw e
            // Servers from before pairing existed answer "not found" too: tell the two apart by version.
            val version = runCatching { heartbeat(base).system?.version }.getOrNull()
            throw PairingException(version?.takeIf { !supportsPairing(it) }, e)
        }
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
                    throw kotlinx.serialization.SerializationException("The server answered with a web page, not RomM data.")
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

        /** Pairing codes arrived in RomM 4.8. Unknown or development versions are given the benefit of the doubt. */
        fun supportsPairing(version: String): Boolean {
            val parts = version.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() }
            val major = parts.getOrNull(0) ?: return true
            val minor = parts.getOrNull(1) ?: 0
            return major > 4 || (major == 4 && minor >= 8)
        }

        /** RomM names the zip of a multi-file rom after this path segment. */
        fun downloadName(fileName: String, asZip: Boolean): String =
            if (asZip && !fileName.endsWith(".zip", ignoreCase = true)) "$fileName.zip" else fileName
    }
}
