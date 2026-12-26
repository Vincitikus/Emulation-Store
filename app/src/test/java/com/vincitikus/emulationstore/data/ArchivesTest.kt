package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.download.ArchiveTooBigException
import com.vincitikus.emulationstore.data.download.Archives
import com.vincitikus.emulationstore.data.download.Heat
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.download.ThermalGuard
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ArchivesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun sevenZ(vararg entries: Pair<String, ByteArray>): File {
        val file = File(temp.root, "game.7z")
        SevenZOutputFile(file).use { out ->
            entries.forEach { (name, bytes) ->
                val entry = out.createArchiveEntry(File(name), name)
                out.putArchiveEntry(entry)
                out.write(bytes)
                out.closeArchiveEntry()
            }
        }
        return file
    }

    @Test fun knowsWhatItCanUnpack() {
        assertEquals(Archives.Kind.Zip, Archives.kind("Game (USA).ZIP"))
        assertEquals(Archives.Kind.SevenZ, Archives.kind("Game (USA).7z"))
        assertEquals(Archives.Kind.Rar, Archives.kind("Game (USA).Rar"))
        assertNull(Archives.kind("Game (USA).iso"))
        assertNull(Archives.kind("Game"))
    }

    @Test fun sevenZipUnpacksWithItsFolders() {
        val big = ByteArray(700_000) { (it * 31 % 251).toByte() }
        val archive = sevenZ("Game (USA)/game.cue" to "sheet".toByteArray(), "Game (USA)/game.bin" to big)
        val staging = File(temp.root, "out.staging")
        var last = 0L
        Archives.extract(archive, staging) { last = it }
        assertEquals("sheet", File(staging, "Game (USA)/game.cue").readText())
        assertTrue(big.contentEquals(File(staging, "Game (USA)/game.bin").readBytes()))
        assertEquals(700_005L, last)
        // It lands like an unpacked zip does: the wrapping folder goes, the pair stays together.
        val installed = RomStorage.installExtracted(staging, temp.newFolder("psx"), "Game (USA)")
        assertTrue(installed.isDirectory)
        assertEquals(setOf("game.cue", "game.bin"), installed.list()!!.toSet())
    }

    @Test fun sevenZipThatDoesNotFitIsNotUnpacked() {
        val archive = sevenZ("game.iso" to ByteArray(5000))
        val staging = File(temp.root, "out.staging")
        val error = assertThrows(ArchiveTooBigException::class.java) { Archives.extract(archive, staging, freeSpace = { 4999 }) }
        assertEquals(5000L, error.needed)
        assertFalse(staging.exists())
    }

    @Test fun sevenZipCannotWriteOutsideItsFolder() {
        val archive = sevenZ("../escaped.txt" to "x".toByteArray())
        assertThrows(IOException::class.java) { Archives.extract(archive, File(temp.root, "out.staging")) }
        assertFalse(File(temp.root, "escaped.txt").exists())
    }

    @Test fun hotDeviceSlowsDownloadsAndVeryHotStopsThem() = runTest {
        var status = 0
        var on = true
        val guard = ThermalGuard({ status }, { on })
        guard.rest()
        assertEquals(0L, currentTime)
        assertEquals(Heat.Fine, guard.heat.value)

        status = ThermalGuard.Severe
        guard.rest()
        assertEquals(ThermalGuard.SlowRestMs, currentTime)
        assertEquals(Heat.Slowed, guard.heat.value)

        // Very hot: nothing moves until the device has cooled.
        status = ThermalGuard.Critical
        var checks = 0
        guard.rest { if (++checks == 3) status = 1; false }
        assertEquals(ThermalGuard.SlowRestMs + 3 * ThermalGuard.CoolCheckMs, currentTime)
        assertEquals(Heat.Fine, guard.level())

        // The user stopping the download ends the wait.
        status = ThermalGuard.Critical
        val before = currentTime
        guard.rest { true }
        assertEquals(before, currentTime)

        // Switched off in Settings: heat is ignored.
        on = false
        guard.rest()
        assertEquals(before, currentTime)
        assertEquals(Heat.Fine, guard.heat.value)
    }
}
