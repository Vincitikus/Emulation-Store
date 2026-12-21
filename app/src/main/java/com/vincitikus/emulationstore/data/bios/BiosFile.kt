package com.vincitikus.emulationstore.data.bios

import com.vincitikus.emulationstore.data.db.DownloadEntity
import kotlinx.serialization.Serializable

/** One BIOS or firmware file as one source offers it for one console. */
@Serializable
data class BiosFile(
    val sourceId: String,
    /** Canonical system slug. */
    val system: String,
    /** File name, with `/`-separated sub-folders in front when the file sits in one. */
    val fileName: String,
    /** How the source finds it again: RomM firmware id, or the file path inside the source. */
    val remoteKey: String,
    /** Size in bytes, or 0 when the source doesn't say. */
    val sizeBytes: Long = 0,
    /** Hex MD5 of the file, when the source lists one. */
    val md5: String? = null,
) {
    /** The key this file has in the download queue. */
    val downloadKey: String get() = DownloadEntity.biosKey(sourceId, system, fileName)
}
