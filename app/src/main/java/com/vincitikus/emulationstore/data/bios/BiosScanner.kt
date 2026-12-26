package com.vincitikus.emulationstore.data.bios

import com.vincitikus.emulationstore.data.library.FolderScanner
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteEntry

/**
 * Finds the BIOS files in one console's BIOS folder on a share, FTP server or web server.
 *
 * Every file counts, since BIOS files have no common extension. Sub-folders are followed a
 * couple of levels deep because some emulators expect their files in one.
 */
object BiosScanner {
    const val MaxDepth = 2

    /** Returns the files under [root]; each entry's name is its path relative to [root]. */
    fun scan(files: FileSource, root: String): List<RemoteEntry> {
        val found = mutableListOf<RemoteEntry>()

        fun walk(path: String, prefix: String, depth: Int) {
            // The console's own folder must be readable; a broken sub-folder only loses its own files.
            val entries = if (depth == 0) files.list(path) else runCatching { files.list(path) }.getOrElse { return }
            val visible = entries.filter { FolderScanner.isSafeName(it.name) && !it.name.startsWith(".") && !FolderScanner.isJunk(it.name) }
            visible.filterNot { it.isDirectory }.forEach { found += it.copy(name = prefix + it.name) }
            if (depth < MaxDepth) visible.filter { it.isDirectory }.forEach { walk(it.path, prefix + it.name + "/", depth + 1) }
        }

        walk(root, "", 0)
        return found
    }
}
