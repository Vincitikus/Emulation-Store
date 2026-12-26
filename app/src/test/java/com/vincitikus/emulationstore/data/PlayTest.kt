package com.vincitikus.emulationstore.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import com.vincitikus.emulationstore.data.emulators.EmulatorCatalog
import com.vincitikus.emulationstore.data.library.PlayTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlayTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun install(vararg packages: String) = packages.forEach { name ->
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = name })
    }

    @Test fun onlyInstalledEmulatorsAreOfferedAndStandaloneOnesComeFirst() {
        assertTrue(EmulatorCatalog.installed(context, "psx").isEmpty())
        install("com.retroarch.aarch64", "com.github.stenzek.duckstation", "org.dolphinemu.dolphinemu")
        assertEquals(listOf("DuckStation", "RetroArch"), EmulatorCatalog.installed(context, "psx").map { it.emulator.name })
        assertEquals(listOf("RetroArch"), EmulatorCatalog.installed(context, "snes").map { it.emulator.name })
        assertEquals(listOf("Dolphin"), EmulatorCatalog.installed(context, "ngc").map { it.emulator.name })
        // RetroArch has no Switch core, so it is not offered for a Switch game.
        assertTrue(EmulatorCatalog.installed(context, "switch").isEmpty())
    }

    @Test fun retroArchIsStartedWithTheGameAndItsConsolesCore() {
        install("com.retroarch.aarch64")
        val game = File(context.cacheDir, "Game (USA).sfc").apply { writeText("rom") }
        val found = EmulatorCatalog.installed(context, "snes").single()
        val intent = found.emulator.intent(context, found.packageName, game, "snes")
        assertEquals("com.retroarch.aarch64", intent.component!!.packageName)
        assertEquals("com.retroarch.browser.retroactivity.RetroActivityFuture", intent.component!!.className)
        assertEquals(game.absolutePath, intent.getStringExtra("ROM"))
        assertEquals("/data/data/com.retroarch.aarch64/cores/snes9x_libretro_android.so", intent.getStringExtra("LIBRETRO"))
    }

    @Test fun aStandaloneEmulatorIsHandedTheFileWithLeaveToReadIt() {
        install("org.ppsspp.ppsspp")
        val game = File(context.cacheDir, "Game.iso").apply { writeText("iso") }
        val found = EmulatorCatalog.installed(context, "psp").single()
        val intent = found.emulator.intent(context, found.packageName, game, "psp")
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("content", intent.data!!.scheme)
        assertTrue(intent.data!!.path!!.endsWith("Game.iso"))
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("org.ppsspp.ppsspp.PpssppActivity", intent.component!!.className)
    }

    @Test fun aFolderGameIsStartedFromItsPlaylistOrItsProgram() {
        val dir = File(context.cacheDir, "play").apply { deleteRecursively(); mkdirs() }
        fun make(path: String, size: Int = 1) = File(dir, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(size)) }
        make("Discs/Game (Disc 1).cue"); make("Discs/Game (Disc 1).bin", 500); make("Discs/Game (Disc 2).cue"); make("Discs/Game.m3u")
        assertEquals("Game.m3u", EmulatorCatalog.playFile(File(dir, "Discs"))!!.name)
        make("Xbox/default.xex"); make("Xbox/data/big.bin", 900)
        assertEquals("default.xex", EmulatorCatalog.playFile(File(dir, "Xbox"))!!.name)
        make("Switch/small.nsp", 10); make("Switch/base.nsp", 800)
        assertEquals("base.nsp", EmulatorCatalog.playFile(File(dir, "Switch"))!!.name)
        assertNull(EmulatorCatalog.playFile(File(dir, "Empty").apply { mkdirs() }))
        assertEquals("small.nsp", EmulatorCatalog.playFile(File(dir, "Switch/small.nsp"))!!.name)
    }

    @Test fun playTimeRunsFromStartingAGameUntilTheAppIsLookedAtAgain() {
        val store = File(context.cacheDir, "play-times-test.json").apply { delete() }
        val minute = 60_000L
        val times = PlayTimes(store)
        times.started("snes:game", now = 1_000 * minute)
        times.returned(now = 1_045 * minute)
        times.returned(now = 1_100 * minute)   // looking at the app again later adds nothing
        assertEquals(45 * minute, times.played.value.getValue("snes:game").totalMs)

        // The app was stopped while a game ran: the sitting is closed when it comes back.
        times.started("snes:game", now = 2_000 * minute)
        val later = PlayTimes(store)
        later.returned(now = 2_030 * minute)
        val played = later.played.value.getValue("snes:game")
        assertEquals(75 * minute, played.totalMs)
        assertEquals(2_000 * minute, played.lastPlayedAt)
        assertEquals(2, played.sessions.size)

        // An emulator that closed at once is not a sitting, and a forgotten one is capped.
        later.started("psx:other", now = 3_000 * minute)
        later.returned(now = 3_000 * minute + 5_000)
        assertEquals(0, later.played.value.getValue("psx:other").totalMs)
        later.started("psx:other", now = 4_000 * minute)
        later.returned(now = 9_000 * minute)
        assertEquals(12 * 60 * minute, later.played.value.getValue("psx:other").totalMs)
    }
}
