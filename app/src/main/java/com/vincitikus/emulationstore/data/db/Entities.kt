package com.vincitikus.emulationstore.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * One game as one source offers it. The same game on two sources is two rows that share a
 * [gameKey]; the library merges them into one card.
 */
@Entity(
    tableName = "games",
    indices = [Index(value = ["sourceId", "remoteKey"], unique = true), Index("gameKey"), Index("system")],
)
data class GameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    /** How the source finds it again: RomM rom id, or the file path inside the source. */
    val remoteKey: String,
    /** Canonical system slug. */
    val system: String,
    val systemName: String,
    /** File or folder name, extension included. */
    val fileName: String,
    val title: String,
    val gameKey: String,
    val sizeBytes: Long,
    /** A multi-file game: a folder, or a RomM rom served as a zip. */
    val isFolder: Boolean,
    /** Absolute URL, or a path on the source's server. Null when the source has no art. */
    val cover: String?,
    /** Comma-separated. */
    val regions: String,
    val languages: String,
    val releaseDate: Long?,
    /** [GameDetail] as JSON; kept out of list queries. */
    val detailJson: String?,
) {
    companion object {
        fun keyOf(system: String, fileName: String): String = system + "/" + fileName.lowercase()
    }
}

/** The columns lists need; leaves the heavy detail JSON in the database. */
data class GameRow(
    val id: Long,
    val sourceId: String,
    val remoteKey: String,
    val system: String,
    val systemName: String,
    val fileName: String,
    val title: String,
    val gameKey: String,
    val sizeBytes: Long,
    val isFolder: Boolean,
    val cover: String?,
    val regions: String,
    val languages: String,
    val releaseDate: Long?,
)

/** Metadata shown on a game's page. */
@Serializable
data class GameDetail(
    val summary: String? = null,
    val genres: List<String> = emptyList(),
    val ageRatings: List<String> = emptyList(),
    val players: String? = null,
    val rating: Double? = null,
    val developer: String? = null,
    val publisher: String? = null,
    val franchises: List<String> = emptyList(),
    val gameModes: List<String> = emptyList(),
    val revision: String? = null,
    val screenshots: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    /** The game's id on RetroAchievements, when a server knows it. */
    val raId: Int? = null,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val gameKey: String, val addedAt: Long = System.currentTimeMillis())

enum class ShelfSort { Alphabetical, BySystem, Manual }

/** One rule of a shelf: games whose title contains [text] and whose system is in [systems] (empty = any). */
@Serializable
data class ShelfRule(val text: String = "", val systems: List<String> = emptyList())

/** A user-made collection: games picked by hand plus games matching rules. */
@Entity(tableName = "shelves")
data class ShelfEntity(
    @PrimaryKey val id: String,
    val name: String,
    val position: Int,
    val sort: ShelfSort,
    /** JSON list of [ShelfRule]. */
    val rulesJson: String,
    /** JSON list of game keys added by hand, in the user's order. */
    val manualJson: String,
    /** JSON list of game keys removed by hand although a rule matches them. */
    val excludedJson: String,
)

enum class DownloadStatus {
    Queued, Downloading, Extracting, Completed, Failed, Cancelled,

    /** Stopped by the user; what was downloaded is kept and the download goes on from there. */
    Paused;

    val isActive get() = this == Queued || this == Downloading || this == Extracting
}

/**
 * One game in the download queue, kept across app restarts. BIOS files wait in the same queue
 * under a [biosKey], which no game's key can equal.
 */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val gameKey: String,
    val title: String,
    val system: String,
    val systemName: String,
    val cover: String?,
    val sourceId: String,
    val remoteKey: String,
    val fileName: String,
    /** Final location: a file, or a folder for a multi-file game. */
    val targetPath: String,
    val isFolder: Boolean,
    /** Unpack the downloaded zip when done. */
    val extract: Boolean,
    val status: DownloadStatus,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val bytesPerSecond: Long = 0,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val progress: Float get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else 0f

    /** A BIOS file rather than a game. */
    val isBios: Boolean get() = gameKey.startsWith(BiosKeyPrefix)

    /** An update or DLC file of a game. */
    val isExtra: Boolean get() = gameKey.startsWith(ExtraKeyPrefix)

    companion object {
        private const val ExtraKeyPrefix = "extra:"
        private const val BiosKeyPrefix = "bios:"

        /** The queue key of a BIOS file: one per source, console and file name. */
        fun biosKey(sourceId: String, system: String, fileName: String): String =
            BiosKeyPrefix + sourceId + ":" + system + "/" + fileName.lowercase()
    }
}
