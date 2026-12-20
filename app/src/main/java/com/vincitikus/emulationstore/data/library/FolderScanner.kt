package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.systems.GameFiles

/**
 * Finds the games in one console's folder on a share, FTP server, web server or local storage.
 *
 * Game files directly in the folder are games. Sub-folders are searched a few levels deep: a
 * folder holding a single game file counts as that file, and a folder holding several (a disc
 * image in parts, a multi-disc game) counts as one game that is downloaded as a folder.
 */
object FolderScanner {
    const val MaxDepth = 3

    /** Stops runaway scans of huge or looping trees. */
    private const val MaxFolders = 5_000

    fun scan(files: FileSource, root: String): List<RemoteEntry> {
        val games = mutableListOf<RemoteEntry>()
        var visited = 0

        fun walk(path: String, depth: Int) {
            if (++visited > MaxFolders) return
            // The console's own folder must be readable; a broken sub-folder only loses its own games.
            val entries = if (depth == 0) files.list(path) else runCatching { files.list(path) }.getOrElse { return }
            val gameFiles = entries.filter { !it.isDirectory && isSafeName(it.name) && GameFiles.isGameFile(it.name) }
            when {
                depth == 0 -> games += gameFiles
                gameFiles.size == 1 -> games += gameFiles[0]
                gameFiles.size > 1 -> games += RemoteEntry(path.substringAfterLast('/'), path, true, gameFiles.sumOf { it.size })
            }
            if (depth >= MaxDepth) return
            // A folder that is itself a multi-file game is not searched further.
            if (depth > 0 && gameFiles.size > 1) return
            entries.filter { it.isDirectory && isSafeName(it.name) && !it.name.startsWith(".") }
                .forEach { walk(it.path, depth + 1) }
        }

        walk(root, 0)
        return games
    }

    /** Names that would escape the folder they are in are never followed or downloaded. */
    fun isSafeName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name && name.none { it.code < 0x20 }
}
