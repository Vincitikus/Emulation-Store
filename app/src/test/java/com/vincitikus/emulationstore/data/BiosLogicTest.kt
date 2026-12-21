package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosScanner
import com.vincitikus.emulationstore.data.bios.BiosStorage
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.GameEntity
import com.vincitikus.emulationstore.data.library.FolderScanner
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.model.SystemOptions
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.UserPrefs
import com.vincitikus.emulationstore.data.source.EndpointSelector
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.source.RemoteStream
import com.vincitikus.emulationstore.data.source.SourceGateway
import com.vincitikus.emulationstore.data.source.SourceLayout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Where BIOS files are looked for on folder sources, and where they are put on the device. */
class BiosLogicTest {
    @get:Rule val temp = TemporaryFolder()

    private val gateway = OkHttpClient().let { client -> SourceGateway(client, EndpointSelector(client)) { 30 } }
    private val nas = Source("nas", "NAS", SourceType.Smb, endpoints = listOf("nas"))

    /** A tree of "folder/file" paths served as a [FileSource]. A path ending in "/" is an empty folder. */
    private fun tree(vararg paths: String) = object : FileSource {
        override fun list(path: String): List<RemoteEntry> {
            val prefix = if (path.isEmpty()) "" else "$path/"
            if (path.isNotEmpty() && paths.none { it.startsWith(prefix) }) throw java.io.FileNotFoundException(path)
            return paths.filter { it.startsWith(prefix) && it.length > prefix.length }.map { it.removePrefix(prefix) }.groupBy { it.substringBefore('/') }
                .map { (name, below) -> RemoteEntry(name, prefix + name, below.any { '/' in it }, if (below.any { '/' in it }) 0 else 10) }
        }
        override fun open(path: String, offset: Long): RemoteStream = throw UnsupportedOperationException()
        override fun close() = Unit
    }

    private val library = tree(
        "ROMs/snes/Game.sfc",
        "ROMs/psx/Game.chd",
        "ROMs/Sony Stuff/Other.chd",
        "ROMs/.cache/x",
        "Bios/psx/scph1001.bin",
        "Bios/snes/",
        "Bios/dc/dc_boot.bin",
        "Bios/misc/readme.txt",
        "Bios/loose.bin",
        "psx/Decoy.chd",
    )

    @Test fun aRootWithARomsFolderIsALibraryLayout() {
        val layout = gateway.layout(nas, library)
        assertEquals(SourceLayout(romsPath = "ROMs", biosPath = "Bios"), layout)
        assertEquals(SourceLayout("roms", null), gateway.layout(nas, tree("roms/snes/Game.sfc", "bios.txt")))
    }

    @Test fun aRootWithoutARomsFolderStaysAsItWas() {
        val legacy = tree("snes/Game.sfc", "psx/Game.chd", "bios/psx/scph1001.bin", "roms.txt")
        val layout = gateway.layout(nas, legacy)
        assertEquals(SourceLayout.Flat, layout)
        val saved = nas.copy(mappings = mapOf("dreamcast" to "psx"))
        assertEquals(mapOf("snes" to "snes", "psx" to "psx", "dreamcast" to "psx"), gateway.mappings(saved, legacy))
        assertTrue(gateway.biosFolders(legacy, layout, gateway.mappings(saved, legacy)).isEmpty())
    }

    @Test fun theDeviceFolderIsNeverTreatedAsALibraryLayout() {
        val device = Source("local", "This device", SourceType.Local, path = "/storage/ROMs")
        assertEquals(SourceLayout.Flat, gateway.layout(device, library))
    }

    @Test fun gamesAreMappedInsideTheRomsFolder() {
        val auto = gateway.mappings(nas, library)
        assertEquals(mapOf("snes" to "ROMs/snes", "psx" to "ROMs/psx"), auto)
        assertEquals(listOf("Game.chd"), FolderScanner.scan(library, auto.getValue("psx")).map { it.name })
        assertEquals(listOf("psx", "snes", "Sony Stuff"), gateway.consoleFolders(library, gateway.layout(nas, library)).map { it.name }.sortedBy { it.lowercase() })
        // The user's own choices are paths inside the roms folder.
        val chosen = nas.copy(mappings = mapOf("ps2" to "Sony Stuff"))
        assertEquals("ROMs/Sony Stuff", gateway.mappings(chosen, library)["ps2"])
        assertEquals(mapOf("ps2" to "ROMs/Sony Stuff"), gateway.mappings(chosen.copy(autoMap = false), library))
    }

    @Test fun biosFoldersAreMatchedLikeGameFolders() {
        val layout = gateway.layout(nas, library)
        val folders = gateway.biosFolders(library, layout, gateway.mappings(nas, library))
        // "dc" has no games folder and is matched by name; "misc" is no console.
        assertEquals(mapOf("psx" to "Bios/psx", "snes" to "Bios/snes", "dc" to "Bios/dc"), folders)

        val renamed = tree("roms/Sony Stuff/Game.chd", "bios/Sony Stuff/scph1001.bin", "bios/.hidden/x.bin")
        val chosen = nas.copy(mappings = mapOf("psx" to "Sony Stuff"))
        val mappings = gateway.mappings(chosen, renamed)
        assertEquals(mapOf("psx" to "bios/Sony Stuff"), gateway.biosFolders(renamed, gateway.layout(chosen, renamed), mappings))
    }

    @Test fun biosFilesAreFoundUpToTwoFoldersDeep() {
        val files = tree(
            "bios/dc/dc_boot.bin",
            "bios/dc/readme.txt",
            "bios/dc/.DS_Store",
            "bios/dc/.trash/old.bin",
            "bios/dc/data/naomi.zip",
            "bios/dc/data/jp/flash.bin",
            "bios/dc/data/jp/too/deep.bin",
        )
        val found = BiosScanner.scan(files, "bios/dc").associateBy { it.name }
        assertEquals(setOf("dc_boot.bin", "readme.txt", "data/naomi.zip", "data/jp/flash.bin"), found.keys)
        assertEquals("bios/dc/data/jp/flash.bin", found.getValue("data/jp/flash.bin").path)
        assertEquals(10L, found.getValue("dc_boot.bin").size)
        assertTrue(BiosScanner.scan(library, "Bios/snes").isEmpty())
    }

    @Test fun unsafeBiosNamesAreSkipped() {
        val files = object : FileSource {
            override fun list(path: String) = listOf("good.bin", "..", "a/b.bin", "bad\\name.bin", "tab\tname.bin", " ").map { RemoteEntry(it, "$path/$it", false, 1) }
            override fun open(path: String, offset: Long): RemoteStream = throw UnsupportedOperationException()
            override fun close() = Unit
        }
        assertEquals(listOf("good.bin"), BiosScanner.scan(files, "bios/psx").map { it.name })
    }

    private fun settings(prefs: UserPrefs = UserPrefs()) =
        AppSettings(prefs.copy(romRoot = File(temp.root, "ROMs").path), emptyList())

    @Test fun biosFilesGoInOneFolderPerConsole() {
        val plain = settings()
        assertEquals(File(temp.root, "BIOS"), plain.biosRoot)
        assertEquals(File(temp.root, "BIOS/psx/scph1001.bin"), BiosStorage.target(plain, "psx", "scph1001.bin"))
        assertEquals(File(temp.root, "BIOS/dreamcast/data/jp/flash.bin"), BiosStorage.target(plain, "dreamcast", "data/jp/flash.bin"))
        // Nothing a source says can leave the console's folder.
        assertEquals(File(temp.root, "BIOS/psx/_/_/evil.bin"), BiosStorage.target(plain, "psx", "../../evil.bin"))

        // The console's BIOS folder is named like its folder of games.
        val named = settings(UserPrefs(biosRoot = "/sdcard/Firmware", suggestedFolders = mapOf("psx" to "ps1"), systems = mapOf("genesis" to SystemOptions(folder = "Mega Drive"))))
        assertEquals(File("/sdcard/Firmware/ps1/scph1001.bin"), BiosStorage.target(named, "psx", "scph1001.bin"))
        assertEquals(File("/sdcard/Firmware/Mega Drive/bios_MD.bin"), BiosStorage.target(named, "genesis", "bios_MD.bin"))
    }

    @Test fun aConsoleCanHaveItsOwnBiosFolder() {
        val own = settings(UserPrefs(systems = mapOf("ps2" to SystemOptions(biosFolder = "/sdcard/AetherSX2/bios"))))
        assertEquals(File("/sdcard/AetherSX2/bios/scph39001.bin"), BiosStorage.target(own, "ps2", "scph39001.bin"))
        assertEquals(File(temp.root, "BIOS/ps2"), BiosStorage.defaultDir(own, "ps2"))
        assertEquals(File(temp.root, "BIOS/psx/scph1001.bin"), BiosStorage.target(own, "psx", "scph1001.bin"))
    }

    @Test fun installedMeansThereWithTheListedSize() {
        val current = settings()
        val sized = BiosFile("nas", "psx", "scph1001.bin", "bios/psx/scph1001.bin", sizeBytes = 4)
        assertFalse(BiosStorage.isInstalled(current, sized))
        val target = BiosStorage.target(current, "psx", "scph1001.bin").apply { parentFile!!.mkdirs() }
        target.writeBytes(byteArrayOf(1, 2))
        assertFalse("a cut-off file is not installed", BiosStorage.isInstalled(current, sized))
        assertTrue("without a listed size, being there is enough", BiosStorage.isInstalled(current, sized.copy(sizeBytes = 0)))
        target.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(BiosStorage.isInstalled(current, sized))
    }

    @Test fun md5IsLowerCaseHex() {
        val file = temp.newFile("abc.bin").apply { writeText("abc") }
        assertEquals("900150983cd24fb0d6963f7d28e17f72", BiosStorage.md5(file))
    }

    @Test fun biosQueueKeysNeverLookLikeGames() {
        val file = BiosFile("nas", "psx", "SCPH1001.BIN", "bios/psx/SCPH1001.BIN")
        assertEquals("bios:nas:psx/scph1001.bin", file.downloadKey)
        assertFalse(file.downloadKey == GameEntity.keyOf("psx", "SCPH1001.BIN"))
        fun queued(key: String) = DownloadEntity(key, "t", "psx", "PlayStation", null, "nas", "r", "f", "/tmp/f", false, false, com.vincitikus.emulationstore.data.db.DownloadStatus.Queued)
        assertTrue(queued(file.downloadKey).isBios)
        assertFalse(queued(GameEntity.keyOf("psx", "bios:game.chd")).isBios)
    }
}
