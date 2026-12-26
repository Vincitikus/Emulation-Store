package com.vincitikus.emulationstore.data.source

import com.vincitikus.emulationstore.data.library.FolderScanner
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

    /** Finds out how [source] is laid out. The folder on this device is always the ROM folder itself. */
    fun layout(source: Source, files: FileSource): SourceLayout =
        if (source.type == SourceType.Local) SourceLayout.Flat else SourceLayout.detect(files.list(""))

    /** The folders that may each hold one console's games. */
    fun consoleFolders(files: FileSource, layout: SourceLayout): List<RemoteEntry> =
        files.list(layout.romsPath).filter { it.isDirectory && !it.name.startsWith(".") && !FolderScanner.isJunk(it.name) }

    /**
     * Matches a folder-based source's console folders to systems by name, then applies the
     * user's own mappings on top. Returns system slug -> folder path from the source's root.
     */
    fun mappings(
        source: Source,
        files: FileSource,
        extraFolders: Map<String, String> = emptyMap(),
        layout: SourceLayout = layout(source, files),
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        if (source.autoMap) {
            val folders = consoleFolders(files, layout)
            val byName = folders.associateBy { it.name.lowercase() }
            // Folders the user already assigned to a system on this device win over name guesses.
            extraFolders.forEach { (system, folder) -> byName[folder.lowercase()]?.let { result[system] = it.path } }
            folders.forEach { folder ->
                val system = SystemCatalog.find(folder.name)?.slug ?: return@forEach
                if (folder.path !in result.values) result.putIfAbsent(system, folder.path)
            }
        }
        source.mappings.forEach { (system, path) -> if (path.isNotBlank()) result[system] = FileSource.join(layout.romsPath, path) }
        return result
    }

    /**
     * Matches the console folders inside a source's BIOS folder to systems. A folder named like
     * a console's game folder ([romMappings], so the user's own choices count) belongs to that
     * console; any other is matched by name. Returns system slug -> folder path.
     */
    fun biosFolders(files: FileSource, layout: SourceLayout, romMappings: Map<String, String>): Map<String, String> {
        val biosPath = layout.biosPath ?: return emptyMap()
        val byFolderName = romMappings.entries.associate { (system, path) -> path.substringAfterLast('/').lowercase() to system }
        val result = linkedMapOf<String, String>()
        files.list(biosPath).filter { it.isDirectory && !it.name.startsWith(".") && FolderScanner.isSafeName(it.name) }.forEach { folder ->
            val system = byFolderName[folder.name.lowercase()] ?: SystemCatalog.find(folder.name)?.slug ?: return@forEach
            result.putIfAbsent(system, folder.path)
        }
        return result
    }
}
