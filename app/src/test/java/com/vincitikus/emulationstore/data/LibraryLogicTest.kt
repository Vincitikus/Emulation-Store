package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.db.ShelfRule
import com.vincitikus.emulationstore.data.db.ShelfSort
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.LibraryRepository
import com.vincitikus.emulationstore.data.library.FolderScanner
import com.vincitikus.emulationstore.data.systems.GameFiles
import com.vincitikus.emulationstore.data.library.LibrarySync
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.data.source.EndpointSelector
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.source.RemoteStream
import com.vincitikus.emulationstore.data.source.SourceGateway
import com.vincitikus.emulationstore.data.source.WebSource
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.glyph
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryLogicTest {
    private fun game(system: String, file: String): LibraryGame {
        val tags = FileNameTags.parse(file)
        return LibraryGame(
            key = "$system/${file.lowercase()}", system = system, systemName = system.uppercase(), title = tags.title,
            sortKey = FileNameTags.searchKey(tags.title), fileName = file, coverUrl = null, sizeBytes = 0,
            regions = tags.regions, languages = tags.languages, releaseDate = null, isFolder = false,
            sourceIds = listOf("a"), downloadable = true,
        )
    }

    private val library = Library(
        listOf(
            game("snes", "Super Mario World (USA).sfc"),
            game("snes", "Zelda, The - A Link to the Past (Europe) (En,Fr,De).sfc"),
            game("n64", "Super Mario 64 (Japan).z64"),
            game("gba", "Metroid Fusion (USA) (Rev 1).gba"),
        ),
        emptyList(),
    )

    @Test fun fileNamesAreSplitIntoTitleRegionsAndLanguages() {
        val tags = FileNameTags.parse("Zelda, The - A Link to the Past (Europe) (En,Fr,De) (Rev 2).sfc")
        assertEquals("The Zelda - A Link to the Past", tags.title)
        assertEquals(listOf("Europe"), tags.regions)
        assertEquals(listOf("en", "fr", "de"), tags.languages)
        assertEquals(listOf("Rev 2"), tags.other)
        assertEquals("Game", FileNameTags.stripExtension("Game.tar.gz").substringBefore('.'))
        assertEquals("pokemon", FileNameTags.searchKey("Pokémon"))
    }

    @Test fun shelfRulesManualPicksAndExclusions() {
        val mario = Shelf("s", "Mario", rules = listOf(ShelfRule(text = "mario")))
        assertEquals(listOf("Super Mario 64", "Super Mario World"), mario.resolve(library).map { it.title })

        val onlySnes = mario.copy(rules = listOf(ShelfRule(text = "mario", systems = listOf("snes"))))
        assertEquals(listOf("Super Mario World"), onlySnes.resolve(library).map { it.title })

        val wholeConsole = Shelf("g", "GBA", rules = listOf(ShelfRule(systems = listOf("gba"))))
        assertEquals(1, wholeConsole.resolve(library).size)

        val metroid = library.games.last()
        val picked = mario.copy(sort = ShelfSort.Manual, manual = listOf(metroid.key), excluded = setOf("n64/super mario 64 (japan).z64"))
        assertEquals(listOf("Metroid Fusion", "Super Mario World"), picked.resolve(library).map { it.title })
        assertTrue(picked.contains(metroid, library))
        assertFalse(Shelf("e", "Empty").resolve(library).isNotEmpty())
    }

    @Test fun webListingsBecomeEntries() {
        val html = """
            <html><body><h1>Index of /roms/snes/</h1><pre>
            <a href="../">../</a>
            <a href="?C=N;O=D">Name</a>
            <a href="Super%20Mario%20World%20%28USA%29.sfc">Super Mario World (USA).sfc</a>   12-Jan-2024 10:00   512K
            <a href="hacks/">hacks/</a>   12-Jan-2024 10:00   -
            <a href="https://elsewhere.example/file.zip">mirror</a>
            <a href="/roms/snes/Chrono%20Trigger.zip">Chrono Trigger.zip</a>  1.5M
            </pre></body></html>
        """.trimIndent()
        val entries = WebSource.parseListing(html, "http://nas.local/roms/snes/".toHttpUrl(), "snes")
        assertEquals(listOf("Super Mario World (USA).sfc", "hacks", "Chrono Trigger.zip"), entries.map { it.name })
        assertEquals(512 * 1024L, entries[0].size)
        assertEquals("snes/Super Mario World (USA).sfc", entries[0].path)
        assertTrue(entries[1].isDirectory)
        assertEquals((1.5 * 1024 * 1024).toLong(), entries[2].size)
    }

    @Test fun onlyGameFilesAreGames() {
        assertTrue(GameFiles.isGameFile("Game.iso"))
        assertTrue(GameFiles.isGameFile("Game (USA).ZIP"))
        assertFalse(GameFiles.isGameFile("Game.iso.part"))
        assertFalse(GameFiles.isGameFile("cover.png"))
        assertFalse(GameFiles.isGameFile(".DS_Store"))
        assertFalse(GameFiles.isGameFile("readme.txt"))
    }

    /** A tree of "folder/file" paths served as a [FileSource]. */
    private fun tree(vararg paths: String) = object : FileSource {
        override fun list(path: String): List<RemoteEntry> {
            val prefix = if (path.isEmpty()) "" else "$path/"
            return paths.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.groupBy { it.substringBefore('/') }
                .map { (name, below) -> RemoteEntry(name, prefix + name, below.any { '/' in it }, if (below.any { '/' in it }) 0 else 10) }
        }
        override fun open(path: String, offset: Long): RemoteStream = throw UnsupportedOperationException()
        override fun close() = Unit
    }

    @Test fun foldersAreScannedLikeAGameShelf() {
        val files = tree(
            "psx/Root Game.chd",
            "psx/notes.txt",
            "psx/art/cover.png",
            "psx/Single (USA)/Single (USA).chd",
            "psx/Single (USA)/manual.pdf",
            "psx/Multi (USA)/Multi (USA).cue",
            "psx/Multi (USA)/Multi (USA) (Track 1).bin",
            "psx/Multi (USA)/Multi (USA) (Track 2).bin",
            "psx/.trash/Old.chd",
            "psx/A-M/Deep/Deeper (Japan).iso",
            "psx/a/b/c/d/Too Deep.iso",
        )
        val games = FolderScanner.scan(files, "psx").associateBy { it.name }
        assertEquals(setOf("Root Game.chd", "Single (USA).chd", "Multi (USA)", "Deeper (Japan).iso"), games.keys)
        assertEquals("psx/Single (USA)/Single (USA).chd", games.getValue("Single (USA).chd").path)
        assertTrue(games.getValue("Multi (USA)").isDirectory)
        assertEquals(30L, games.getValue("Multi (USA)").size)
        assertFalse(FolderScanner.isSafeName(".."))
        assertFalse(FolderScanner.isSafeName("a/b"))
    }

    @Test fun housekeepingFoldersAreNeverGames() {
        val files = tree(
            "psx/Game (USA).chd",
            "psx/@eaDir/Game (USA).chd/SYNOPHOTO_THUMB.iso",
            "psx/#recycle/Deleted (USA).chd",
            "psx/System Volume Information/Other.iso",
            "psx/Thumbs.db",
            "psx/Pair (USA)/Pair (USA).chd",
            "psx/Pair (USA)/@eaDir/extra.chd",
        )
        assertEquals(setOf("Game (USA).chd", "Pair (USA).chd"), FolderScanner.scan(files, "psx").map { it.name }.toSet())
        assertTrue(FolderScanner.isJunk("@eaDir") && FolderScanner.isJunk("._Game.iso") && FolderScanner.isJunk("\$RECYCLE.BIN"))
        assertFalse(FolderScanner.isJunk("Game (USA)"))
    }

    @Test fun anUnpackedGameIsItsWholeFolder() {
        val files = tree(
            "xbox360/Halo/default.xex",
            "xbox360/Halo/maps/a.map",
            "xbox360/Halo/sound.dat",
            "xbox360/Lone/Lone.iso",
            "xbox360/Lone/cover.png",
            "wiiu/Kart/code/app.rpx",
            "wiiu/Kart/content/data.bin",
            "wiiu/Kart/meta/meta.xml",
            "ps3/Racer/PS3_GAME/USRDIR/EBOOT.BIN",
            "ps3/Racer/PS3_DISC.SFB",
            "psp/ULUS1/EBOOT.PBP",
            "psp/ULUS2/EBOOT.PBP",
        )
        val xbox = FolderScanner.scan(files, "xbox360").associateBy { it.name }
        assertEquals(setOf("Halo", "Lone.iso"), xbox.keys)
        assertTrue(xbox.getValue("Halo").isDirectory)
        assertEquals("xbox360/Halo", xbox.getValue("Halo").path)
        assertEquals(listOf("Kart" to true), FolderScanner.scan(files, "wiiu").map { it.name to it.isDirectory })
        assertEquals(listOf("Racer" to true), FolderScanner.scan(files, "ps3").map { it.name to it.isDirectory })
        // Two games whose program has the same name stay apart, each in its folder.
        assertEquals(setOf("ULUS1", "ULUS2"), FolderScanner.scan(files, "psp").map { it.name }.toSet())
    }

    @Test fun gamesThatShareAFileNameGetNamesOfTheirOwn() {
        val files = tree(
            "gc/Baldurs Gate/game.iso",
            "gc/Baten Kaitos/game.iso",
            "gc/Zelda (USA).iso",
            "gc/Other Print/Zelda (USA).iso",
            "gc/Same/Same.iso",
            "arcade/set a/pacman.zip",
            "arcade/set b/pacman.zip",
        )
        val gc = FolderScanner.scan(files, "gc").associateBy { it.name }
        assertEquals(setOf("Baldurs Gate.iso", "Baten Kaitos.iso", "Zelda (USA).iso", "Zelda (USA) (Other Print).iso", "Same.iso"), gc.keys)
        // The name is the app's; the file on the source is fetched from where it is.
        assertEquals("gc/Baten Kaitos/game.iso", gc.getValue("Baten Kaitos.iso").path)
        assertEquals("gc/Zelda (USA).iso", gc.getValue("Zelda (USA).iso").path)
        // Arcade sets must keep their file name, so the second one stays in its folder.
        val arcade = FolderScanner.scan(files, "arcade").associateBy { it.name }
        assertEquals(setOf("pacman.zip", "set b"), arcade.keys)
        assertTrue(arcade.getValue("set b").isDirectory)
    }

    @Test fun foldersAreMatchedToConsolesAndOverridden() {
        val files = object : FileSource {
            override fun list(path: String) = listOf("snes", "Mega Drive", "psx", "misc", ".hidden").map { RemoteEntry(it, it, true, 0) }
            override fun open(path: String, offset: Long): RemoteStream = throw UnsupportedOperationException()
            override fun close() = Unit
        }
        val client = OkHttpClient()
        val gateway = SourceGateway(client, EndpointSelector(client)) { 30 }
        val source = Source("id", "NAS", SourceType.Smb, endpoints = listOf("nas"), mappings = mapOf("dreamcast" to "misc"))
        val auto = gateway.mappings(source, files)
        assertEquals("snes", auto["snes"])
        assertEquals("Mega Drive", auto["genesis"])
        assertEquals("psx", auto["psx"])
        assertEquals("misc", auto["dreamcast"])
        assertEquals(mapOf("dreamcast" to "misc"), gateway.mappings(source.copy(autoMap = false), files))
    }

    @Test fun libretroThumbnailNames() {
        assertEquals(
            "https://thumbnails.libretro.com/Nintendo%20-%20Super%20Nintendo%20Entertainment%20System/Named_Boxarts/Kirby_s%20Fun%20Pak%20(Europe).png",
            LibraryRepository.thumbnailUrl("snes", "Kirby&s Fun Pak (Europe).sfc"),
        )
        assertEquals(null, LibraryRepository.thumbnailUrl("switch", "Game.nsp"))
    }

    @Test fun buttonGlyphsFollowTheControllerStyle() {
        assertEquals("A", PadButton.A.glyph(ControllerStyle.Nintendo))
        assertEquals("✕", PadButton.A.glyph(ControllerStyle.PlayStation))
        assertEquals("LB", PadButton.L1.glyph(ControllerStyle.Xbox))
        assertEquals("ZR", PadButton.R2.glyph(ControllerStyle.Nintendo))
    }
}
