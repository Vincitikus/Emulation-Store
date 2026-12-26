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
 *
 * A game is known by its file name, so two games of one console cannot share one. Where a disc
 * image in a sub-folder has a name that says nothing ("game.iso"), or the name of another game,
 * it is listed under a name made from its folder; the file on the source is left as it is.
 */
object FolderScanner {
    const val MaxDepth = 3

    /** Stops runaway scans of huge or looping trees. */
    private const val MaxFolders = 5_000

    private class Found(val entry: RemoteEntry, val folder: String?, val files: List<RemoteEntry>)

    fun scan(files: FileSource, root: String): List<RemoteEntry> {
        val found = mutableListOf<Found>()
        var visited = 0

        fun walk(path: String, depth: Int) {
            if (++visited > MaxFolders) return
            // The console's own folder must be readable; a broken sub-folder only loses its own games.
            val listed = if (depth == 0) files.list(path) else runCatching { files.list(path) }.getOrElse { return }
            val entries = listed.filter { isSafeName(it.name) && !isJunk(it.name) }
            val gameFiles = entries.filter { !it.isDirectory && GameFiles.isGameFile(it.name) }
            val folder = path.substringAfterLast('/')
            fun asFolder() = Found(RemoteEntry(folder, path, true, gameFiles.sumOf { it.size }), null, emptyList())
            when {
                depth == 0 -> found += gameFiles.map { Found(it, null, emptyList()) }
                // An unpacked game is its whole folder, whatever is found inside it.
                isUnpackedGame(entries, gameFiles) -> {
                    found += asFolder()
                    return
                }
                gameFiles.size == 1 -> found += Found(gameFiles[0], folder, gameFiles)
                gameFiles.size > 1 -> found += asFolder()
            }
            if (depth >= MaxDepth) return
            // A folder that is itself a multi-file game is not searched further.
            if (depth > 0 && gameFiles.size > 1) return
            entries.filter { it.isDirectory && !it.name.startsWith(".") }.forEach { walk(it.path, depth + 1) }
        }

        walk(root, 0)
        return named(found)
    }

    /**
     * Gives every game a name of its own. Disc images take their folder's name when their own
     * says nothing or is taken; anything else that shares a name stays in its folder, under the
     * folder's name, so the file itself keeps the name its emulator expects.
     */
    private fun named(found: List<Found>): List<RemoteEntry> {
        val first = found.map { one ->
            val entry = one.entry
            if (one.folder != null && isDiscImage(entry.name) && FileNameTags.stripExtension(entry.name).lowercase() in GenericNames) {
                Found(entry.copy(name = one.folder + "." + FileNameTags.extension(entry.name)), one.folder, one.files)
            } else one
        }
        val taken = HashSet<String>()
        val out = ArrayList<RemoteEntry>(first.size)
        // Games in the console's own folder keep their names; the ones from sub-folders give way.
        for (one in first.sortedBy { if (it.folder == null) 0 else 1 }) {
            val entry = one.entry
            if (taken.add(entry.name.lowercase())) {
                out += entry
                continue
            }
            val folder = one.folder ?: continue
            val renamed = if (isDiscImage(entry.name)) {
                val base = FileNameTags.stripExtension(entry.name)
                entry.copy(name = (if (base.equals(folder, ignoreCase = true)) base else "$base ($folder)") + "." + FileNameTags.extension(entry.name))
            } else {
                RemoteEntry(folder, entry.path.substringBeforeLast('/'), true, entry.size)
            }
            if (taken.add(renamed.name.lowercase())) out += renamed
        }
        return out
    }

    /** One file that is the whole disc, which emulators open under any name. */
    private fun isDiscImage(name: String): Boolean = FileNameTags.extension(name) in DiscImages

    private val DiscImages = setOf("iso", "gcm", "rvz", "gcz", "wbfs", "ciso", "cso", "wia", "chd")

    /** File names that say nothing about the game inside. */
    private val GenericNames = setOf("game", "disc", "disk", "image", "rom", "default", "main", "track", "cd", "dvd")

    /** Programs that are started from inside their game's folder and need the files around them. */
    private val Programs = setOf("default.xex", "default.xbe", "eboot.pbp", "eboot.bin")

    /**
     * True for a folder that is one unpacked game: a known program file (with whatever sits
     * beside it), a Wii U game's code, content and meta folders, or a PS3 disc's PS3_GAME folder.
     */
    private fun isUnpackedGame(entries: List<RemoteEntry>, gameFiles: List<RemoteEntry>): Boolean {
        if (entries.any { !it.isDirectory && it.name.lowercase() in Programs }) return true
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
