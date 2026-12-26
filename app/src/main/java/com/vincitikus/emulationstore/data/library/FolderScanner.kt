package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.systems.GameFiles
import com.vincitikus.emulationstore.data.systems.FileNameTags

/**
 * Finds the games in one console's folder on a share, FTP server, web server or local storage.
 *
 * Game files directly in the folder are games. Sub-folders are searched a few levels deep: a
 * folder holding a single game file counts as that file, and a folder holding several (a disc
 * image in parts, a multi-disc game) counts as one game that is downloaded as a folder. So does
 * a folder that holds an unpacked game: a program file with its data beside it.
 */
object FolderScanner {
    const val MaxDepth = 3

    /** Stops runaway scans of huge or looping trees. */
    private const val MaxFolders = 5_000

    /**
     * Consoles whose games are often kept one folder per game under a file name that says nothing,
     * with the file names that count as saying nothing. GameCube games stored the way a Wii wants
     * them are all called "game.iso"; listed by that name, each download would replace the last.
     * Such a file is listed under its folder's name instead. The source is left as it is.
     */
    private val NamedByFolder = mapOf("ngc" to setOf("game", "disc"))

    /** [system] is the console the folder belongs to, when known; it switches on that console's naming rule. */
    fun scan(files: FileSource, root: String, system: String? = null): List<RemoteEntry> {
        val sayNothing = NamedByFolder[system].orEmpty()
        val games = mutableListOf<RemoteEntry>()
        var visited = 0

        fun walk(path: String, depth: Int) {
            if (++visited > MaxFolders) return
            // The console's own folder must be readable; a broken sub-folder only loses its own games.
            val listed = if (depth == 0) files.list(path) else runCatching { files.list(path) }.getOrElse { return }
            val entries = listed.filter { isSafeName(it.name) && !isJunk(it.name) }
            val gameFiles = entries.filter { !it.isDirectory && GameFiles.isGameFile(it.name) }
            val folder = path.substringAfterLast('/')
            fun asFolder() = RemoteEntry(folder, path, true, gameFiles.sumOf { it.size })
            when {
                depth == 0 -> games += gameFiles
                // An unpacked game is its whole folder, whatever is found inside it.
                isUnpackedGame(entries, gameFiles) -> {
                    games += asFolder()
                    return
                }
                gameFiles.size == 1 -> games += gameFiles[0].let { file ->
                    if (FileNameTags.stripExtension(file.name).lowercase() !in sayNothing) file
                    else file.copy(name = folder + "." + FileNameTags.extension(file.name))
                }
                gameFiles.size > 1 -> games += asFolder()
            }
            if (depth >= MaxDepth) return
            // A folder that is itself a multi-file game is not searched further.
            if (depth > 0 && gameFiles.size > 1) return
            entries.filter { it.isDirectory && !it.name.startsWith(".") }.forEach { walk(it.path, depth + 1) }
        }

        walk(root, 0)
        return games
    }

    /** Programs that are started from inside their game's folder and need the files around them. */
    private val Programs = setOf("default.xex", "default.xbe", "eboot.pbp", "eboot.bin")

    /**
     * True for a folder that is one unpacked game: a program file with other files or folders
     * beside it, a Wii U game's code, content and meta folders, or a PS3 disc's PS3_GAME folder.
     * A program file alone in its folder is still listed as that one file.
     */
    private fun isUnpackedGame(entries: List<RemoteEntry>, gameFiles: List<RemoteEntry>): Boolean {
        if (entries.size > 1 && entries.any { !it.isDirectory && it.name.lowercase() in Programs }) return true
        if (gameFiles.size == 1 && FileNameTags.extension(gameFiles[0].name) in setOf("xex", "xbe", "rpx") && entries.size > 1) return true
        val folders = entries.filter { it.isDirectory }.mapTo(HashSet()) { it.name.lowercase() }
        return "ps3_game" in folders || folders.containsAll(listOf("code", "content", "meta"))
    }

    /** Names that would escape the folder they are in are never followed or downloaded. */
    fun isSafeName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name && name.none { it.code < 0x20 }

    /**
     * Housekeeping that servers and computers leave beside the games: thumbnail folders of a
     * NAS, recycle bins, and the index files of Windows and macOS. Never a game or a part of one.
     */
    fun isJunk(name: String): Boolean = name.lowercase() in Junk || name.startsWith("._")

    private val Junk = setOf(
        "@eadir", "#recycle", "@recycle", "\$recycle.bin", "system volume information", "lost+found", "__macosx",
        ".ds_store", "thumbs.db", "desktop.ini", ".trashes", ".spotlight-v100", ".fseventsd", ".stfolder", ".stversions", ".sync",
    )
}
