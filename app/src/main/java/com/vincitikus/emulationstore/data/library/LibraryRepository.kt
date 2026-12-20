package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.romm.Platform
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.romm.ServerConfig
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reads the RomM library, keeping what it fetched in memory for the session so going back and
 * forth between screens is instant. [refresh] flags force a new fetch.
 */
class LibraryRepository(private val api: RommApi, private val settings: SettingsRepository) {
    private val lock = Mutex()
    private var cacheKey: String? = null
    private var platforms: List<Platform>? = null
    private val roms = mutableMapOf<Int, List<Rom>>()

    private fun server(): ServerConfig =
        settings.currentServer ?: throw IllegalStateException("Not connected to a RomM server.")

    suspend fun platforms(refresh: Boolean = false): List<Platform> = lock.withLock {
        val server = server()
        resetIfServerChanged(server)
        platforms.takeUnless { refresh } ?: api.platforms(server).also { platforms = it }
    }

    suspend fun platform(id: Int): Platform? = platforms().firstOrNull { it.id == id }

    suspend fun roms(platformId: Int, refresh: Boolean = false): List<Rom> {
        val server = server()
        lock.withLock {
            resetIfServerChanged(server)
            if (!refresh) roms[platformId]?.let { return it }
        }
        val fetched = api.romsForPlatform(server, platformId)
        lock.withLock { roms[platformId] = fetched }
        return fetched
    }

    suspend fun rom(id: Int): Rom = api.rom(server(), id)

    suspend fun search(term: String): List<Rom> = api.search(server(), term)

    /** Cover art, preferring the server's own resized copy; null when the game has none. */
    fun coverUrl(rom: Rom, large: Boolean = false): String? {
        val server = settings.currentServer ?: return null
        val local = if (large) rom.pathCoverLarge ?: rom.pathCoverSmall else rom.pathCoverSmall ?: rom.pathCoverLarge
        return server.resolve(local)
            ?: server.resolve(rom.urlCover)
            ?: server.resolve(rom.screenshots.firstOrNull())
    }

    fun screenshotUrls(rom: Rom): List<String> {
        val server = settings.currentServer ?: return emptyList()
        return rom.screenshots.mapNotNull { server.resolve(it) }
    }

    fun clear() {
        cacheKey = null
        platforms = null
        roms.clear()
    }

    private fun resetIfServerChanged(server: ServerConfig) {
        val key = server.baseUrl.toString() + server.auth.hashCode()
        if (key != cacheKey) {
            cacheKey = key
            platforms = null
            roms.clear()
        }
    }

}
