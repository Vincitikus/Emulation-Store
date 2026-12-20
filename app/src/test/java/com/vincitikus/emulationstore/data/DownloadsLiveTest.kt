package com.vincitikus.emulationstore.data

import androidx.test.core.app.ApplicationProvider
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.download.DownloadRepository
import com.vincitikus.emulationstore.data.download.DownloadRunner
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.SecretCodec
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Runs whole downloads the way the queue does, into a temporary ROM folder. The cases that use
 * real servers need the same `LIVE_*` settings as [SourcesLiveTest] and are skipped without them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DownloadsLiveTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var container: AppContainer
    private lateinit var runner: DownloadRunner
    private val server = MockWebServer()
    private val shared = System.getenv("LIVE_ROOT")?.let(::File)
    private val user = System.getenv("LIVE_USER").orEmpty()
    private val password = System.getenv("LIVE_PASSWORD").orEmpty()

    private object PlainText : SecretCodec {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encoded: String): String? = encoded
    }

    @Before fun setUp() = runBlocking {
        server.start()
        container = AppContainer(ApplicationProvider.getApplicationContext(), PlainText)
        container.settings.updatePrefs { it.copy(romRoot = temp.root.absolutePath) }
        val login = SourceAuth(username = user, password = password)
        container.settings.updateSources {
            listOfNotNull(
                Source("mock", "Mock", SourceType.Web, endpoints = listOf(server.url("/").toString())),
                // The first address is dead on purpose: the second must be found and used.
                System.getenv("LIVE_WEB")?.let { Source("web", "Web", SourceType.Web, endpoints = listOf("http://127.0.0.1:9/", it)) },
                System.getenv("LIVE_FTP")?.let { Source("ftp", "FTP", SourceType.Ftp, endpoints = listOf(it), path = "roms", auth = login) },
                System.getenv("LIVE_SMB")?.let { Source("smb", "SMB", SourceType.Smb, endpoints = listOf(it), share = System.getenv("LIVE_SMB_SHARE") ?: "roms", auth = login) },
            )
        }
        container.database.downloads().clearFinished()
        runner = DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 20 })
    }

    @After fun tearDown() = server.close()

    private fun item(source: String, system: String, remote: String, folder: Boolean = false, extract: Boolean = false): DownloadEntity {
        val name = remote.substringAfterLast('/')
        return DownloadEntity(
            gameKey = "$system/${name.lowercase()}", title = name, system = system, systemName = system, cover = null,
            sourceId = source, remoteKey = remote, fileName = name,
            targetPath = RomStorage.target(container.settings.current, system, name).absolutePath,
            isFolder = folder, extract = extract, status = DownloadStatus.Queued, bytesTotal = 0,
        )
    }

    /** Queues [item], runs it like a download lane would, and returns how it ended. */
    private fun download(item: DownloadEntity): DownloadEntity = runBlocking {
        val dao = container.database.downloads()
        dao.upsert(item)
        runner.run(dao.claimNext()!!)
        dao.get(item.gameKey)!!
    }

    private fun live(source: String) {
        assumeTrue("live servers not configured", shared != null && container.settings.current.source(source) != null)
    }

    private fun assertNoLeftovers(dir: File) {
        val odd = dir.walkTopDown().filter { RomStorage.isPartial(it.name) || it.name.endsWith(".done") }.toList()
        assertTrue("left behind: $odd", odd.isEmpty())
    }

    // ---- real servers ----

    @Test fun webFileArrivesWholeThroughTheSecondAddress() {
        live("web")
        val done = download(item("web", "snes", "snes/Big Game (USA).sfc"))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertArrayEquals(File(shared, "snes/Big Game (USA).sfc").readBytes(), File(done.targetPath).readBytes())
        assertEquals(5_000_000L, done.bytesDone)
        assertNoLeftovers(temp.root)
    }

    @Test fun webDownloadContinuesAPartialFile() {
        live("web")
        val item = item("web", "snes", "snes/Big Game (USA).sfc")
        val expected = File(shared, "snes/Big Game (USA).sfc").readBytes()
        // A recognisable first megabyte: if the download really resumes, it is still there afterwards.
        val marker = ByteArray(1_000_000) { 7 }
        File(item.targetPath).parentFile!!.mkdirs()
        DownloadRepository.partFile(item).writeBytes(marker)
        DownloadRepository.originFile(item).writeText(System.getenv("LIVE_WEB"))
        val done = download(item)
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        val got = File(done.targetPath).readBytes()
        assertEquals(expected.size, got.size)
        assertArrayEquals(marker, got.copyOfRange(0, marker.size))
        assertArrayEquals(expected.copyOfRange(marker.size, expected.size), got.copyOfRange(marker.size, got.size))
    }

    @Test fun aPartialFromAnotherAddressIsNotContinued() {
        live("web")
        val item = item("web", "snes", "snes/Big Game (USA).sfc")
        File(item.targetPath).parentFile!!.mkdirs()
        DownloadRepository.partFile(item).writeBytes(ByteArray(1_000_000) { 7 })
        DownloadRepository.originFile(item).writeText("http://somewhere-else.example/")
        val done = download(item)
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertArrayEquals(File(shared, "snes/Big Game (USA).sfc").readBytes(), File(done.targetPath).readBytes())
    }

    @Test fun zipIsUnpackedAndNamedAfterTheGame() {
        live("web")
        val done = download(item("web", "snes", "snes/Chrono Trigger (USA).zip", extract = true))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        val dir = File(temp.root, "snes")
        assertEquals(listOf("Chrono Trigger (USA).sfc"), dir.list()!!.toList())
        assertEquals(File(dir, "Chrono Trigger (USA).sfc"), RomStorage.findInstalled(container.settings.current, "snes", "Chrono Trigger (USA).zip"))
    }

    @Test fun zipIsKeptWhenUnpackingIsOff() {
        live("web")
        val done = download(item("web", "snes", "snes/Chrono Trigger (USA).zip"))
        assertEquals(DownloadStatus.Completed, done.status)
        assertArrayEquals(File(shared, "snes/Chrono Trigger (USA).zip").readBytes(), File(done.targetPath).readBytes())
    }

    private fun folderGame(source: String) {
        live(source)
        val done = download(item(source, "psx", "psx/Final Fantasy VII (USA)", folder = true))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        val from = File(shared, "psx/Final Fantasy VII (USA)")
        val to = File(done.targetPath)
        assertEquals(from.list()!!.toSet(), to.list()!!.toSet())
        from.listFiles()!!.forEach { assertArrayEquals(it.name, it.readBytes(), File(to, it.name).readBytes()) }
        assertNoLeftovers(temp.root)
    }

    @Test fun multiFileGameFromSmb() = folderGame("smb")

    @Test fun multiFileGameFromFtp() = folderGame("ftp")

    @Test fun multiFileGameFromWeb() = folderGame("web")

    private fun oddName(source: String) {
        live(source)
        val path = "snes/Pokémon & Friends #1 100% [!].sfc"
        val done = download(item(source, "snes", path))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertArrayEquals(File(shared, path).readBytes(), File(done.targetPath).readBytes())
    }

    @Test fun oddNamesFromSmb() = oddName("smb")

    @Test fun oddNamesFromFtp() = oddName("ftp")

    @Test fun oddNamesFromWeb() = oddName("web")

    @Test fun smbDownloadContinuesAPartialFile() {
        live("smb")
        val item = item("smb", "snes", "snes/Big Game (USA).sfc")
        val expected = File(shared, "snes/Big Game (USA).sfc").readBytes()
        File(item.targetPath).parentFile!!.mkdirs()
        DownloadRepository.partFile(item).writeBytes(ByteArray(2_000_000) { 7 })
        DownloadRepository.originFile(item).writeText(System.getenv("LIVE_SMB"))
        val got = File(download(item).targetPath).readBytes()
        assertEquals(expected.size, got.size)
        assertTrue(got.take(2_000_000).all { it == 7.toByte() })
        assertArrayEquals(expected.copyOfRange(2_000_000, expected.size), got.copyOfRange(2_000_000, got.size))
    }

    @Test fun ftpDownloadContinuesAPartialFile() {
        live("ftp")
        val item = item("ftp", "snes", "snes/Big Game (USA).sfc")
        val expected = File(shared, "snes/Big Game (USA).sfc").readBytes()
        File(item.targetPath).parentFile!!.mkdirs()
        DownloadRepository.partFile(item).writeBytes(ByteArray(2_000_000) { 7 })
        DownloadRepository.originFile(item).writeText(System.getenv("LIVE_FTP"))
        val got = File(download(item).targetPath).readBytes()
        assertEquals(expected.size, got.size)
        assertTrue(got.take(2_000_000).all { it == 7.toByte() })
        assertArrayEquals(expected.copyOfRange(2_000_000, expected.size), got.copyOfRange(2_000_000, got.size))
    }

    @Test fun aMissingFileFailsWithoutRetrying() {
        live("smb")
        val done = download(item("smb", "snes", "snes/Nope.sfc"))
        assertEquals(DownloadStatus.Failed, done.status)
        assertFalse(done.error.isNullOrBlank())
    }

    // ---- a server that misbehaves on purpose ----

    private val content = ByteArray(300_000) { (it % 251).toByte() }
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** Serves [content], honouring Range, after failing the first [failures] requests with [failure]. */
    private fun serve(failures: Int, failure: () -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                if (requests.size <= failures) return failure()
                val from = request.headers["Range"]?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
                val body = Buffer().write(content, from, content.size - from)
                return MockResponse.Builder().code(if (from > 0) 206 else 200).body(body).build()
            }
        }
    }

    @Test fun aDroppedConnectionIsRetriedAndResumed() {
        serve(failures = 1) { MockResponse.Builder().body(Buffer().write(content)).onResponseBody(SocketEffect.CloseSocket()).build() }
        val done = download(item("mock", "gba", "gba/Game.gba"))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertArrayEquals(content, File(done.targetPath).readBytes())
        assertEquals(2, requests.size)
        assertTrue("second try should ask for the rest only", requests[1].headers["Range"]?.startsWith("bytes=") == true)
    }

    @Test fun aBusyServerIsTriedThreeMoreTimesThenReported() {
        serve(failures = 99) { MockResponse.Builder().code(503).build() }
        val done = download(item("mock", "gba", "gba/Game.gba"))
        assertEquals(DownloadStatus.Failed, done.status)
        assertEquals(4, requests.size)
        assertFalse(done.error.isNullOrBlank())
    }

    @Test fun aRefusedLoginIsNotRetried() {
        serve(failures = 99) { MockResponse.Builder().code(401).build() }
        val done = download(item("mock", "gba", "gba/Game.gba"))
        assertEquals(DownloadStatus.Failed, done.status)
        assertEquals(1, requests.size)
    }
}
