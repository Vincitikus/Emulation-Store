package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.model.SystemOptions
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun safeNameStripsPathsAndBadCharacters() {
        assertEquals("game.zip", RomStorage.safeName("../../etc/game.zip"))
        assertEquals("a_b.iso", RomStorage.safeName("a:b.iso"))
        assertEquals("_", RomStorage.safeName(".."))
        assertEquals("Zelda (USA)", RomStorage.safeName("Zelda (USA)."))
    }

    @Test fun targetUsesSuggestedFolderThenTheUsersChoice() {
        val root = tmp.newFolder("ROMs")
        val plain = AppSettings(UserPrefs(romRoot = root.path), emptyList())
        assertEquals(File(root, "genesis/Sonic.md"), RomStorage.target(plain, "genesis", "Sonic.md"))
        val suggested = plain.copy(prefs = plain.prefs.copy(suggestedFolders = mapOf("genesis" to "megadrive")))
        assertEquals(File(root, "megadrive/Sonic.md"), RomStorage.target(suggested, "genesis", "Sonic.md"))
        val custom = suggested.copy(prefs = suggested.prefs.copy(systems = mapOf("genesis" to SystemOptions(folder = "Mega Drive"))))
        assertEquals(File(root, "Mega Drive/Sonic.md"), RomStorage.target(custom, "genesis", "Sonic.md"))
    }

    @Test fun usesAnExistingConsoleFolderWhateverItsCapitals() {
        val root = tmp.newFolder("roms2")
        java.io.File(root, "Switch-2").mkdirs()
        val settings = AppSettings(UserPrefs(romRoot = root.path), emptyList())
        assertEquals("Switch-2", RomStorage.systemDir(settings, "switch-2").name)
        assertEquals(root, RomStorage.systemDir(settings, "switch-2").parentFile)
        // Nothing there yet: the plain name is used.
        assertEquals("snes", RomStorage.systemDir(settings, "snes").name)
    }

    @Test fun aFolderIsCalledWhatTheStorageCallsIt() {
        // An SD card answers to "xbox" when the folder is "Xbox"; the listed name is the one to use.
        assertEquals("Xbox", RomStorage.nameOnDisk(listOf("snes", "Xbox", "Xbox 360"), "xbox"))
        assertEquals("xbox", RomStorage.nameOnDisk(listOf("Xbox", "xbox"), "xbox"))
        assertEquals("xbox", RomStorage.nameOnDisk(listOf("snes"), "xbox"))
        assertEquals("xbox", RomStorage.nameOnDisk(emptyList(), "xbox"))
        val root = tmp.newFolder("roms3")
        File(root, "Xbox").mkdirs()
        assertEquals(File(root, "Xbox"), RomStorage.onDisk(File(root, "xbox")))
        assertEquals(File(root, "Xbox/Game.staging"), RomStorage.onDisk(File(RomStorage.onDisk(File(root, "xbox")), "Game.staging")))
    }

    @Test fun zipsAreUnpackedWhereEmulatorsNeedItUnlessTheUserSaysOtherwise() {
        val plain = AppSettings(UserPrefs(), emptyList())
        listOf("ngc", "wiiu", "xbox", "xbox360", "dc", "ps2", "psp", "3ds", "switch-2").forEach { assertTrue(it, plain.unzips(it)) }
        // Cartridge and arcade emulators read zips; Vita3K installs a game from its zip.
        listOf("snes", "gba", "n64", "arcade", "psvita", "unknown-system").forEach { assertFalse(it, plain.unzips(it)) }
        val chosen = AppSettings(UserPrefs(systems = mapOf("ngc" to SystemOptions(autoExtract = false), "snes" to SystemOptions(autoExtract = true))), emptyList())
        assertFalse(chosen.unzips("ngc"))
        assertTrue(chosen.unzips("snes"))
    }

    @Test fun findsInstalledGamesUnderAnotherExtension() {
        val root = tmp.newFolder("ROMs2")
        val settings = AppSettings(UserPrefs(romRoot = root.path), emptyList())
        File(root, "psx").mkdirs()
        File(root, "psx/Crash (USA).chd").writeText("x")
        File(root, "psx/Spyro.zip.part").writeText("x")
        assertEquals("Crash (USA).chd", RomStorage.findInstalled(settings, "psx", "Crash (USA).zip")?.name)
        assertEquals(null, RomStorage.findInstalled(settings, "psx", "Spyro.zip"))
    }

    @Test fun extractsZipIntoFolder() {
        val zip = zipOf("disc1.cue" to "a", "sub/disc1.bin" to "bbbb")
        val out = File(tmp.root, "Game")
        RomStorage.extractZip(zip, out)
        assertEquals("a", File(out, "disc1.cue").readText())
        assertEquals("bbbb", File(out, "sub/disc1.bin").readText())
    }

    @Test fun refusesZipSlip() {
        val zip = zipOf("../evil.txt" to "x")
        val out = File(tmp.root, "safe")
        try {
            RomStorage.extractZip(zip, out)
            fail("expected an IOException")
        } catch (_: IOException) {
        }
        assertFalse(File(tmp.root, "evil.txt").exists())
        assertTrue(out.exists())
    }

    private fun zipOf(vararg entries: Pair<String, String>): File {
        val file = tmp.newFile("test-${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }
}
