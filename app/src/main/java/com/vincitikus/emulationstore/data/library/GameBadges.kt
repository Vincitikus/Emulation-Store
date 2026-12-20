package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.db.DownloadEntity

/** What every game card needs to know besides the game itself. */
class GameBadges(
    private val installed: InstalledIndex.Snapshot = InstalledIndex.Snapshot.Empty,
    val favorites: Set<String> = emptySet(),
    val downloads: Map<String, DownloadEntity> = emptyMap(),
) {
    fun isInstalled(game: LibraryGame): Boolean = installed.has(game.system, game.fileName)
    fun isFavorite(game: LibraryGame): Boolean = game.key in favorites
    fun download(game: LibraryGame): DownloadEntity? = downloads[game.key]
}
