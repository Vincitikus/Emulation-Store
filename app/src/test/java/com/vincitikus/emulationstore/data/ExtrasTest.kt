package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.emulators.Armsx3
import com.vincitikus.emulationstore.data.extras.ExtraFile
import com.vincitikus.emulationstore.data.extras.ExtraKind
import com.vincitikus.emulationstore.data.extras.ExtraStorage
import com.vincitikus.emulationstore.data.extras.RommExtras
import com.vincitikus.emulationstore.data.model.SystemOptions
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.UserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ExtrasTest {

    @Test fun theServersWordDecidesAndTheFolderIsTheFallback() {
        assertEquals(ExtraKind.Update, ExtraKind.of("update", emptyList()))
        assertEquals(ExtraKind.Dlc, ExtraKind.of("dlc", listOf("anything")))
        // An older server names no kinds: the first folder inside the game says it, as RomM reads it.
        assertEquals(ExtraKind.Update, ExtraKind.of(null, listOf("Updates")))
        assertEquals(ExtraKind.Dlc, ExtraKind.of("game", listOf("dlc", "pack 1")))
        assertNull(ExtraKind.of(null, listOf("data", "dlc")))
        assertNull(ExtraKind.of("manual", listOf("update")))
        assertNull(ExtraKind.of(null, emptyList()))
    }

    @Test fun onlyUpdatesAndDlcAreReadFromAGamesFiles() {
        val answer = """{"id":5,"fs_name":"Game","fs_path":"roms/switch","files":[
            {"id":1,"file_name":"Game.nsp","file_path":"roms/switch/Game","file_size_bytes":10,"category":"game"},
            {"id":2,"file_name":"b.nsp","file_path":"roms/switch/Game/update","file_size_bytes":20,"category":"update"},
            {"id":3,"file_name":"a.nsp","file_path":"roms/switch/Game/update","file_size_bytes":30,"category":null},
            {"id":4,"file_name":"pack.nsp","file_path":"roms/switch/Game/dlcs/one","file_size_bytes":40},
            {"id":5,"file_name":"gone.nsp","file_path":"roms/switch/Game/dlc","file_size_bytes":40,"category":"dlc","missing_from_fs":true},
            {"id":6,"file_name":"Manual.pdf","file_path":"roms/switch/Game/manual","file_size_bytes":5,"category":"manual"},
            {"id":7,"file_name":"x.bin","file_path":"roms/switch/Game/data/dlc","file_size_bytes":5,"category":"game"}
        ],"full_path":"roms/switch/Game"}"""
        val listed = RommExtras.parse(answer.reader())
        assertEquals(listOf("Update 3 a.nsp 30", "Update 2 b.nsp 20", "Dlc 4 pack.nsp 40"), listed.map { "${it.kind} ${it.id} ${it.name} ${it.size}" })
    }

    @Test fun theManualAndTheServersNotesAreReadWithTheGame() {
        val answer = """{"id":5,"fs_name":"Game.sfc","fs_path":"roms/snes","path_manual":"roms/7/5/manual/5.pdf","files":[
            {"id":1,"file_name":"Game.sfc","file_path":"roms/snes","file_size_bytes":10,"category":"game"},
            {"id":6,"file_name":"Guide.pdf","file_path":"roms/snes/Game/manual","file_size_bytes":5,"category":"manual"},
            {"id":8,"file_name":"scan.jpg","file_path":"roms/snes/Game/manual","file_size_bytes":5,"category":"manual"}
        ],"all_user_notes":[
            {"id":1,"title":"Still Great","content":"Holds up well.","is_public":true,"username":"player","tags":null},
            {"id":2,"title":"","content":"  ","is_public":true,"username":"other"}
        ],"rom_user":{"rating":9}}"""
        val details = RommExtras.details(answer.reader())
        assertEquals("roms/7/5/manual/5.pdf", details.manualPath)
        assertEquals("Guide.pdf", details.manualFile?.name)
        assertEquals(listOf("Still Great|player|Holds up well."), details.notes.map { "${it.title}|${it.author}|${it.text}" })
        assertTrue(details.extras.isEmpty())
        // A server that sends none of this is fine too.
        val bare = RommExtras.details("""{"id":5,"path_manual":"","files":[]}""".reader())
        assertNull(bare.manualPath)
        assertNull(bare.manualFile)
        assertTrue(bare.notes.isEmpty())
    }

    @Test fun theCalendarAddsUpEachDaysSittingsInWholeWeeks() {
        val zone = java.util.TimeZone.getTimeZone("UTC")
        val hour = 3_600_000L
        // Friday 2026-12-25 12:00 UTC.
        val now = 1_798_200_000_000L
        val days = com.vincitikus.emulationstore.ui.detail.playDays(
            listOf(
                com.vincitikus.emulationstore.data.library.PlaySession(now - 2 * hour, hour),
                com.vincitikus.emulationstore.data.library.PlaySession(now - hour / 2, hour / 4),
                com.vincitikus.emulationstore.data.library.PlaySession(now - 24 * hour, 2 * hour),
                com.vincitikus.emulationstore.data.library.PlaySession(now - 400 * 24 * hour, hour),
            ),
            now, weeks = 4, zone = zone,
        )
        assertEquals(28, days.size)
        val played = days.filter { it.second > 0 }.map { java.time.Instant.ofEpochMilli(it.first).toString().take(10) to it.second }
        assertEquals(listOf("2026-12-24" to 120, "2026-12-25" to 75), played)
        // The last week shown is the one today is in.
        assertTrue(days.last().first > now - 7 * 24 * hour && days.takeLast(7).first().first <= now)
    }

    private fun settings(vararg systems: Pair<String, SystemOptions>) =
        AppSettings(UserPrefs(romRoot = "/storage/emulated/0/Emulation/roms", systems = systems.toMap()), emptyList())

    private val update = ExtraFile(ExtraKind.Update, "romm", 2, "Game [v1].nsp", 20, "switch", "Game [0100]", "Game", null)

    @Test fun extrasSitBesideTheRomFolder() {
        assertEquals(
            File("/storage/emulated/0/Emulation/updates and dlc/switch/Game [0100]/updates/Game [v1].nsp"),
            ExtraStorage.target(settings(), update),
        )
        assertEquals(
            File("/storage/emulated/0/Emulation/updates and dlc/switch/Game [0100]/dlc/Pack.nsp"),
            ExtraStorage.target(settings(), update.copy(kind = ExtraKind.Dlc, name = "Pack.nsp")),
        )
    }

    @Test fun aConsoleWithItsOwnGamesFolderKeepsItsExtrasOnThatStorage() {
        val onCard = settings("switch" to SystemOptions(gamesFolder = "/storage/1234-5678/Switch Games"))
        assertEquals(File("/storage/1234-5678/updates and dlc/switch"), ExtraStorage.systemDir(onCard, "switch"))
        // Other consoles stay where they were.
        assertEquals(File("/storage/emulated/0/Emulation/updates and dlc/wiiu"), ExtraStorage.systemDir(onCard, "wiiu"))
        // And any folder can be picked instead.
        val picked = settings("switch" to SystemOptions(gamesFolder = "/storage/1234-5678/Switch Games", extrasFolder = "/storage/1234-5678/Extras"))
        assertEquals(File("/storage/1234-5678/Extras/Game [0100]/updates/Game [v1].nsp"), ExtraStorage.target(picked, update))
    }

    @Test fun armsx3GetsUpdatesOldestFirstThenDlcThenLicenses() {
        val files = listOf(
            ExtraKind.Dlc to File("/x/dlc/Pack.pkg"), ExtraKind.Dlc to File("/x/dlc/Pack.rap"), ExtraKind.Dlc to File("/x/dlc/notes.txt"),
            ExtraKind.Update to File("/x/updates/Game v1.02.pkg"), ExtraKind.Update to File("/x/updates/Game v1.01.pkg"),
        )
        assertEquals(listOf("Game v1.01.pkg", "Game v1.02.pkg", "Pack.pkg", "Pack.rap"), Armsx3.ordered(files).map { it.name })
    }
}
