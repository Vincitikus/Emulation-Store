package com.vincitikus.emulationstore.data.romm

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A console or other system that has games in the RomM library. */
@Serializable
data class Platform(
    val id: Int,
    val slug: String = "",
    @SerialName("fs_slug") val fsSlug: String = "",
    val name: String = "",
    @SerialName("custom_name") val customName: String? = null,
    @SerialName("display_name") val serverDisplayName: String? = null,
    @SerialName("rom_count") val romCount: Int = 0,
    val category: String? = null,
    val firmware: List<Firmware> = emptyList(),
) {
    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() }
            ?: serverDisplayName?.takeIf { it.isNotBlank() }
            ?: name.ifBlank { slug }
}

/** A BIOS or firmware file the server keeps for a platform. */
@Serializable
data class Firmware(
    val id: Int,
    @SerialName("file_name") val fileName: String = "",
    @SerialName("file_size_bytes") val sizeBytes: Long = 0,
    @SerialName("md5_hash") val md5: String? = null,
    /** The server knows the file but no longer has it, so it can't be downloaded. */
    @SerialName("missing_from_fs") val missingFromFs: Boolean = false,
)

@Serializable
data class RomFile(
    val id: Int,
    @SerialName("file_name") val fileName: String = "",
    @SerialName("file_size_bytes") val sizeBytes: Long = 0,
)

@Serializable
data class RomMetadata(
    val genres: List<String> = emptyList(),
    val franchises: List<String> = emptyList(),
    val companies: List<String> = emptyList(),
    val developers: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
    @SerialName("game_modes") val gameModes: List<String> = emptyList(),
    @SerialName("age_ratings") val ageRatings: List<String> = emptyList(),
    @SerialName("player_count") val playerCount: String? = null,
    /** Unix time in milliseconds. */
    @SerialName("first_release_date") val firstReleaseDate: Long? = null,
    @SerialName("average_rating") val averageRating: Double? = null,
)

@Serializable
data class Sibling(
    val id: Int,
    val name: String? = null,
    @SerialName("fs_name_no_ext") val fsNameNoExt: String? = null,
)

/** One game file (or folder of files) on one platform. */
@Serializable
data class Rom(
    val id: Int,
    @SerialName("platform_id") val platformId: Int = 0,
    @SerialName("platform_slug") val platformSlug: String = "",
    @SerialName("platform_fs_slug") val platformFsSlug: String = "",
    @SerialName("platform_display_name") val platformDisplayName: String = "",
    @SerialName("fs_name") val fsName: String = "",
    @SerialName("fs_name_no_ext") val fsNameNoExt: String = "",
    @SerialName("fs_extension") val fsExtension: String = "",
    @SerialName("fs_size_bytes") val sizeBytes: Long = 0,
    val name: String? = null,
    val summary: String? = null,
    val regions: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val revision: String? = null,
    @SerialName("url_cover") val urlCover: String? = null,
    @SerialName("path_cover_small") val pathCoverSmall: String? = null,
    @SerialName("path_cover_large") val pathCoverLarge: String? = null,
    @SerialName("merged_screenshots") val screenshots: List<String> = emptyList(),
    @SerialName("has_multiple_files") val hasMultipleFiles: Boolean = false,
    @SerialName("has_nested_single_file") val hasNestedSingleFile: Boolean = false,
    @SerialName("has_simple_single_file") val hasSimpleSingleFile: Boolean? = null,
    val files: List<RomFile> = emptyList(),
    val metadatum: RomMetadata? = null,
    /** The game's id on RetroAchievements, when the server matched it. */
    @SerialName("ra_id") val raId: Int? = null,
    val siblings: List<Sibling> = emptyList(),
) {
    val title: String get() = name?.takeIf { it.isNotBlank() } ?: fsNameNoExt.ifBlank { fsName }

    /**
     * True for a game that is a folder on the server. RomM says outright when a game is one
     * plain file; everything else is a folder, also one that holds nothing but other folders,
     * for which RomM reports neither several files nor one nested file.
     */
    val isServedAsZip: Boolean get() = hasSimpleSingleFile?.not() ?: (hasMultipleFiles || hasNestedSingleFile || files.size > 1)

    val releaseYear: Int?
        get() = metadatum?.firstReleaseDate?.let {
            java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).year
        }

    val developer: String?
        get() = metadatum?.developers?.firstOrNull() ?: metadatum?.companies?.firstOrNull()

    val publisher: String?
        get() = (metadatum?.publishers?.firstOrNull() ?: metadatum?.companies?.getOrNull(1))
            ?.takeIf { it != developer }
}

@Serializable
data class RomPage(
    val items: List<Rom> = emptyList(),
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
)

@Serializable
data class Heartbeat(@SerialName("SYSTEM") val system: SystemInfo? = null) {
    @Serializable
    data class SystemInfo(@SerialName("VERSION") val version: String? = null)
}

@Serializable
data class ClientToken(
    val id: Int = 0,
    val name: String = "",
    @SerialName("raw_token") val rawToken: String,
)


/** A collection on the server, made by hand or by a saved filter ("smart"). */
@Serializable
data class RommCollection(
    val id: Int,
    val name: String = "",
    @SerialName("rom_ids") val romIds: List<Int> = emptyList(),
)
