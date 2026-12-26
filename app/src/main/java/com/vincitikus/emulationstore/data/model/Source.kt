package com.vincitikus.emulationstore.data.model

import com.vincitikus.emulationstore.data.romm.ServerAuth
import com.vincitikus.emulationstore.data.romm.ServerConfig
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl

@Serializable
enum class SourceType {
    RomM, Smb, Ftp, Web, Local;

    /** RomM describes its own systems; the others are folders that must be matched to systems. */
    val isFolderBased: Boolean get() = this != RomM
    val isRemote: Boolean get() = this != Local
    val usesHttp: Boolean get() = this == RomM || this == Web
}

@Serializable
data class SourceAuth(
    /** RomM client token or API token. */
    val token: String? = null,
    val username: String? = null,
    val password: String? = null,
    /** SMB domain or workgroup. */
    val domain: String? = null,
) {
    val isEmpty: Boolean get() = token.isNullOrEmpty() && username.isNullOrEmpty()

    fun toServerAuth(): ServerAuth = when {
        !token.isNullOrEmpty() -> ServerAuth.Token(token)
        !username.isNullOrEmpty() -> ServerAuth.Basic(username, password.orEmpty())
        else -> ServerAuth.None
    }
}

/**
 * A place games come from: a RomM server, a network share, an FTP or web server, or a folder on
 * this device.
 */
@Serializable
data class Source(
    val id: String,
    val name: String,
    val type: SourceType,
    /**
     * Addresses of the same server, tried in order (for example LAN first, then internet).
     * RomM and Web: base URLs. SMB and FTP: `host` or `host:port`. Local: unused.
     */
    val endpoints: List<String> = emptyList(),
    /** SMB share name. */
    val share: String? = null,
    /**
     * The source's root: the folder inside the share / FTP or web server that holds the `roms` and
     * `bios` folders (or the system folders themselves), or a device path for Local.
     */
    val path: String = "",
    val auth: SourceAuth = SourceAuth(),
    /** Lower wins when the same game is on several sources. */
    val priority: Int = 0,
    val enabled: Boolean = true,
    /** Folder-based sources: match system folders by name on every sync. */
    val autoMap: Boolean = true,
    /**
     * Folder-based sources: system slug -> folder path relative to the folder that holds the
     * system folders (the `roms` folder when [path] has one, else [path]). Overrides auto-matching.
     */
    val mappings: Map<String, String> = emptyMap(),
    /** FTP over TLS. */
    val secure: Boolean = false,
) {
    val httpEndpoints: List<HttpUrl>
        get() = if (type.usesHttp) endpoints.mapNotNull(ServerConfig::normalizeUrl) else emptyList()

    fun serverConfig(base: HttpUrl): ServerConfig = ServerConfig(base, auth.toServerAuth())

    /** A short description of where this source points, for lists. */
    val summary: String
        get() = when (type) {
            SourceType.RomM, SourceType.Web -> endpoints.firstOrNull().orEmpty()
            SourceType.Smb -> "//" + endpoints.firstOrNull().orEmpty() + "/" + share.orEmpty() + path.prefixSlash()
            SourceType.Ftp -> (if (secure) "ftps://" else "ftp://") + endpoints.firstOrNull().orEmpty() + path.prefixSlash()
            SourceType.Local -> path
        }

    private fun String.prefixSlash() = if (isBlank()) "" else "/" + trim('/')
}

/** Per-system choices the user can change. */
@Serializable
data class SystemOptions(
    /** Folder name inside the ROM folder; null uses the system's default. */
    val folder: String? = null,
    /** Unpack downloaded .zip, .7z and .rar files and delete the archive; null does what suits the system's emulators. */
    val autoExtract: Boolean? = null,
    /** Absolute path of this system's games folder, anywhere on the device; null uses [folder] inside the ROM folder. */
    val gamesFolder: String? = null,
    /** Absolute path of this system's BIOS folder; null uses its sub-folder of the BIOS folder. */
    val biosFolder: String? = null,
    /** Absolute path of this system's folder of updates and DLC; null keeps them beside its games. */
    val extrasFolder: String? = null,
)
