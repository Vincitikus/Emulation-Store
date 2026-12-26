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
