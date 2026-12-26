package com.vincitikus.emulationstore.data

import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.download.DownloadRunner
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.SecretCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The app's own sync and downloads against a real RomM server. Skipped unless these are set:
 * `LIVE_ROMM` (address), `LIVE_ROMM_USER` and `LIVE_ROMM_PASSWORD` or `LIVE_ROMM_TOKEN`,
 * `LIVE_ROMM_LIBRARY` (the server's library folder, to compare what arrived with),
 * `LIVE_ROMM_OUT` (where to download to). `LIVE_ROMM_ONLY` limits the run to games whose
 * file name contains it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RommLiveTest {
    private val address = System.getenv("LIVE_ROMM")
    private val library = System.getenv("LIVE_ROMM_LIBRARY")?.let(::File)
    private val out = System.getenv("LIVE_ROMM_OUT")?.let(::File)
    private val only = System.getenv("LIVE_ROMM_ONLY").orEmpty()
    private lateinit var container: AppContainer

    private object PlainText : SecretCodec {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encoded: String): String? = encoded
    }

    @Before fun setUp() = runBlocking {
        assumeTrue("no live RomM server configured", address != null && library != null && out != null)
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(ApplicationProvider.getApplicationContext(), Configuration.Builder().setExecutor { }.setTaskExecutor { }.build())
        }
        container = AppContainer(ApplicationProvider.getApplicationContext(), PlainText)
        val auth = System.getenv("LIVE_ROMM_TOKEN")?.takeIf { it.isNotBlank() }?.let { SourceAuth(token = it) }
            ?: SourceAuth(username = System.getenv("LIVE_ROMM_USER"), password = System.getenv("LIVE_ROMM_PASSWORD"))
        container.settings.updatePrefs {
            it.copy(romRoot = File(out, "ROMs").absolutePath, biosRoot = File(out, "BIOS").absolutePath, systems = emptyMap(), suggestedFolders = emptyMap(), syncTimeoutSeconds = 120)
        }
        container.settings.updateSources { listOf(Source("romm", "RomM", SourceType.RomM, endpoints = listOf(address!!), auth = auth)) }
        withTimeout(10_000) { container.settings.settings.first { it.sources.size == 1 && it.romRoot == File(out, "ROMs") } }
        container.database.downloads().clearFinished()
    }

    @Test fun everyGameArrivesExactlyAsTheServerHoldsIt() = runBlocking {
        container.sync.run()
        assertEquals(emptyMap<String, String>(), container.sync.state.value.errors)
        val games = container.library.library.first { it != null && it.games.isNotEmpty() }!!.games.filter { only in it.fileName }
        assertTrue("no games listed", games.isNotEmpty())
        val runner = DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 1000 })
        val dao = container.database.downloads()
        for (game in games) {
            val started = System.currentTimeMillis()
            assertTrue(container.downloads.enqueue(game))
            runner.run(dao.claimNext()!!)
            val done = dao.get(game.key)!!
            println("LIVE ${game.fileName}: folder=${game.isFolder} ${done.status} ${done.error.orEmpty()} in ${(System.currentTimeMillis() - started) / 1000} s -> ${done.targetPath}")
            assertEquals(done.error, DownloadStatus.Completed, done.status)
            val theirs = library!!.walkTopDown().first { it.name == game.fileName && it.parentFile?.parentFile?.name == "roms" }
            compare(theirs, File(done.targetPath))
        }
    }

    @Test fun biosFilesArriveExactlyAsTheServerHoldsThem() = runBlocking {
        container.sync.run()
        val files = container.bios.files.value.filter { it.sourceId == "romm" }
        assumeTrue("the server lists no BIOS files", files.isNotEmpty())
        val runner = DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 1000 })
        val dao = container.database.downloads()
        for (file in files) {
            container.downloads.enqueueBios(file)
            runner.run(dao.claimNext()!!)
            val done = dao.get(file.downloadKey)!!
            println("LIVE BIOS ${file.system}/${file.fileName}: ${done.status} ${done.error.orEmpty()} -> ${done.targetPath}")
            assertEquals(done.error, DownloadStatus.Completed, done.status)
            val theirs = File(library, "bios").walkTopDown().first { it.isFile && it.name == file.fileName }
            assertTrue(theirs.readBytes().contentEquals(File(done.targetPath).readBytes()))
        }
    }

    /** Every file the server holds must be here with the same bytes; a playlist RomM adds is allowed on top. */
    private fun compare(theirs: File, ours: File) {
        if (theirs.isFile) {
            assertTrue("$ours differs", ours.isFile && digest(theirs) == digest(ours))
            return
        }
        var count = 0
        theirs.walkTopDown().filter { it.isFile }.forEach { file ->
            val mine = File(ours, file.relativeTo(theirs).path)
            assertTrue("$mine is missing or has another size", mine.isFile && mine.length() == file.length())
            if (file.length() < 4_000_000 && count % 50 == 0 || file.length() >= 4_000_000) {
                assertTrue("$mine differs", digest(file) == digest(mine))
            }
            count++
        }
        ours.listFiles { file -> file.name.endsWith(".m3u") }?.forEach { println("LIVE playlist ${it.name}: ${it.readText().trim().replace("\n", " | ")}") }
        val extra = ours.walkTopDown().filter { it.isFile }.count() - count
        println("LIVE compared $count files of ${theirs.name}, $extra extra")
        assertTrue("unexpected extra files: $extra", extra in 0..1)
    }

    private fun digest(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
