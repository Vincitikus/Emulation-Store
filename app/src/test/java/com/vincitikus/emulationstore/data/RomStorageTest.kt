package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.settings.AppSettings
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

    @Test fun targetUsesPlatformFolderAndOverrides() {
        val root = tmp.newFolder("ROMs")
        val rom = Rom(id = 1, platformSlug = "genesis", platformFsSlug = "megadrive", fsName = "Sonic.md")
        val plain = AppSettings(null, root, emptyMap())
        assertEquals(File(root, "megadrive/Sonic.md"), RomStorage.target(plain, rom))
        val custom = plain.copy(folderOverrides = mapOf("genesis" to "genesis"))
        assertEquals(File(root, "genesis/Sonic.md"), RomStorage.target(custom, rom))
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
