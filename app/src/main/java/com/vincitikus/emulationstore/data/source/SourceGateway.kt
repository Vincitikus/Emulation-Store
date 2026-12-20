package com.vincitikus.emulationstore.data.source

import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.romm.ServerConfig
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Opens connections to sources, picking a reachable address first. */
class SourceGateway(
    private val http: OkHttpClient,
    private val endpoints: EndpointSelector,
    private val timeoutSeconds: () -> Int,
) {
    /** An HTTP client whose calls give up after the user's sync timeout. */
    private fun timedClient(): OkHttpClient =
        http.newBuilder().readTimeout(timeoutSeconds().toLong(), TimeUnit.SECONDS).build()

    fun rommApi(): RommApi = RommApi(timedClient())

    /** The RomM connection for [source] on its first reachable address. */
    suspend fun rommConfig(source: Source): ServerConfig {
        val base = ServerConfig.normalizeUrl(endpoints.pick(source)) ?: throw IOException("Invalid server address.")
        return source.serverConfig(base)
    }

    /** Opens a folder-based source. The caller closes it. */
    suspend fun openFiles(source: Source): FileSource {
        val endpoint = endpoints.pick(source)
        val timeoutMillis = timeoutSeconds() * 1000
        return when (source.type) {
            SourceType.Local -> LocalSource(File(source.path))
            SourceType.Web -> {
                val base = ServerConfig.normalizeUrl(endpoint) ?: throw IOException("Invalid web address.")
                val root = source.path.trim('/').split('/').filter { it.isNotEmpty() }
                    .fold(base.newBuilder()) { builder, segment -> builder.addPathSegment(segment) }.build()
                WebSource(timedClient(), root, source.auth.toServerAuth())
            }
            SourceType.Ftp -> FtpSource(source, endpoint, timeoutMillis)
            SourceType.Smb -> SmbSource(source, endpoint, timeoutMillis)
            SourceType.RomM -> throw IllegalArgumentException("RomM is not a folder source")
        }
    }

    suspend fun <T> withFiles(source: Source, block: (FileSource) -> T): T = withContext(Dispatchers.IO) {
        openFiles(source).use(block)
    }

    /**
     * Checks that [source] can be reached and read. Returns a count worth showing:
     * platforms with games for RomM, entries in the root folder for the others.
     */
    suspend fun test(source: Source): Int = when (source.type) {
        SourceType.RomM -> {
            endpoints.forget(source.id)
            rommApi().platforms(rommConfig(source)).size
        }
        else -> {
            endpoints.forget(source.id)
            withFiles(source) { it.list("").size }
        }
    }

    /**
     * Matches the folders in a folder-based source's root to systems by name, then applies the
     * user's own mappings on top. Returns system slug -> folder path.
     */
    fun mappings(source: Source, files: FileSource, extraFolders: Map<String, String> = emptyMap()): Map<String, String> {
        val result = linkedMapOf<String, String>()
        if (source.autoMap) {
            val folders = files.list("").filter { it.isDirectory && !it.name.startsWith(".") }
            val byName = folders.associateBy { it.name.lowercase() }
            // Folders the user already assigned to a system on this device win over name guesses.
            extraFolders.forEach { (system, folder) -> byName[folder.lowercase()]?.let { result[system] = it.path } }
            folders.forEach { folder ->
                val system = SystemCatalog.find(folder.name)?.slug ?: return@forEach
                if (folder.path !in result.values) result.putIfAbsent(system, folder.path)
            }
        }
        source.mappings.forEach { (system, path) -> if (path.isNotBlank()) result[system] = path.trim('/') }
        return result
    }
}
