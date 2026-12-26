package com.vincitikus.emulationstore.data

import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosState
import com.vincitikus.emulationstore.data.bios.BiosStorage
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.db.GameEntity
import com.vincitikus.emulationstore.data.download.DownloadRepository
import com.vincitikus.emulationstore.data.download.DownloadRunner
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.model.SystemOptions
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.SecretCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
 * BIOS files from sync to disk: a RomM server and a web folder, both played by one local test
 * server, are synced and downloaded from the way the app does it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class BiosDownloadTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var container: AppContainer
    private lateinit var runner: DownloadRunner
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<String>()

    private val bios = ByteArray(70_000) { (it % 199).toByte() }
    private val biosMd5 = File.createTempFile("bios", ".bin").let { file ->
        file.writeBytes(bios)
        BiosStorage.md5(file).also { file.delete() }
    }

    private object PlainText : SecretCodec {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encoded: String): String? = encoded
    }

    /** What the test server holds: path -> body. Folder listings are HTML pages, the rest files or JSON. */
    private val pages = mutableMapOf<String, ByteArray>()

    /** Paths the test server sends slowly, so a test can act while a download runs. */
    private val slow = CopyOnWriteArrayList<String>()

    private fun page(path: String, body: String) { pages[path] = body.toByteArray() }

    private fun listing(path: String, vararg names: String) =
        page(path, names.joinToString("\n", "<html><body><pre>", "</pre></body></html>") { """<a href="$it">$it</a>""" })

    @Before fun setUp() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                requests += path
                if (request.headers["Range"] != null) requests += "asked to continue"
                val body = pages[path] ?: return MockResponse.Builder().code(404).build()
                val answer = MockResponse.Builder().code(200).body(Buffer().write(body))
                if (path in slow) answer.throttleBody(2048, 100, java.util.concurrent.TimeUnit.MILLISECONDS)
                return answer.build()
            }
        }
        server.start()
        // The queue gets a WorkManager that accepts work and never runs it: the tests run the downloads themselves.
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(ApplicationProvider.getApplicationContext(), Configuration.Builder().setExecutor { }.setTaskExecutor { }.build())
        }
        container = AppContainer(ApplicationProvider.getApplicationContext(), PlainText)
        // Preferences outlive a test in this process, so everything these tests read starts clean.
        container.settings.updatePrefs {
            it.copy(romRoot = File(temp.root, "ROMs").absolutePath, biosRoot = null, systems = emptyMap(), suggestedFolders = emptyMap(), biosOfferDeclined = emptySet())
        }
        container.settings.updateSources {
            listOf(
                Source("romm", "RomM", SourceType.RomM, endpoints = listOf(server.url("/").toString()), auth = SourceAuth(token = "t")),
                Source("web", "Web", SourceType.Web, endpoints = listOf(server.url("/").toString()), path = "library", priority = 1),
            )
        }
        awaitSettings { it.sources.size == 2 && it.romRoot == File(temp.root, "ROMs") && it.prefs.biosOfferDeclined.isEmpty() && it.prefs.systems.isEmpty() }
        container.database.downloads().clearFinished()
        container.bios.retainSources(emptyList())
        runner = DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 20 })

        page(
            "/api/platforms",
            """[{"id":4,"slug":"psx","fs_slug":"ps1","name":"PlayStation","rom_count":1,"firmware":[
               {"id":11,"file_name":"scph1001.bin","file_size_bytes":${bios.size},"md5_hash":"$biosMd5","missing_from_fs":false},
               {"id":12,"file_name":"gone.bin","file_size_bytes":5,"md5_hash":"","missing_from_fs":true}]}]""",
        )
        page("/api/roms", """{"items":[{"id":1,"fs_name":"Game (USA).chd","name":"Game","fs_size_bytes":9}],"total":1}""")
        pages["/api/firmware/11/content/scph1001.bin"] = bios
        listing("/library/", "roms/", "bios/")
        listing("/library/roms/", "snes/", "psx/")
        listing("/library/roms/snes/", "Game.sfc")
        listing("/library/roms/psx/", "Game.chd")
        listing("/library/bios/", "psx/", "dc/")
        listing("/library/bios/psx/", "scph1001.bin", "scph5501.bin")
        listing("/library/bios/dc/", "dc_boot.bin", "data/")
        listing("/library/bios/dc/data/", "naomi.zip")
        pages["/library/bios/psx/scph5501.bin"] = bios
        pages["/library/bios/dc/data/naomi.zip"] = bios
    }

    @After fun tearDown() = server.close()

    /** Saved settings reach readers a moment after they are written; this waits for that moment. */
    private suspend fun awaitSettings(ready: (AppSettings) -> Boolean) {
        withTimeout(10_000) { container.settings.settings.first(ready) }
    }

    private fun sync() = runBlocking {
        container.sync.run()
        assertEquals(emptyMap<String, String>(), container.sync.state.value.errors)
    }

    /** Queues [file], runs it like a download lane would, and returns how it ended. */
    private fun download(file: BiosFile): DownloadEntity = runBlocking {
        container.downloads.enqueueBios(file)
        val dao = container.database.downloads()
        runner.run(dao.claimNext()!!)
        dao.get(file.downloadKey)!!
    }

    private fun offered(system: String) = container.bios.offered(system).associateBy { it.fileName }

    @Test fun syncListsEachSourcesBiosFiles() {
        sync()
        val all = container.bios.files.value
        assertEquals(setOf("scph1001.bin"), all.filter { it.sourceId == "romm" }.map { it.fileName }.toSet())
        assertEquals(
            setOf("psx/scph1001.bin", "psx/scph5501.bin", "dc/dc_boot.bin", "dc/data/naomi.zip"),
            all.filter { it.sourceId == "web" }.map { it.system + "/" + it.fileName }.toSet(),
        )
        // The same file on both sources is offered once, from the source higher in the list.
        val psx = offered("psx")
        assertEquals(setOf("scph1001.bin", "scph5501.bin"), psx.keys)
        assertEquals(BiosFile("romm", "psx", "scph1001.bin", "11", bios.size.toLong(), biosMd5), psx.getValue("scph1001.bin"))
        assertEquals("bios/dc/data/naomi.zip", offered("dc").getValue("data/naomi.zip").remoteKey)
        // Games still come from inside the roms folder.
        val games = runBlocking { container.library.library.first { it != null && it.games.size >= 2 }!!.games }
        assertEquals(setOf("psx/game (usa).chd", "psx/game.chd", "snes/game.sfc"), games.map { it.key }.toSet())
    }

    @Test fun theListSurvivesARestartAndFollowsItsSources() {
        sync()
        val store = File(ApplicationProvider.getApplicationContext<android.app.Application>().filesDir, "bios.json")
        val reloaded = com.vincitikus.emulationstore.data.bios.BiosRepository(store, container.settings)
        assertEquals(container.bios.files.value, reloaded.files.value)

        // Syncing one console leaves the others alone, and a deleted source takes its files with it.
        listing("/library/bios/psx/", "scph7001.bin")
        runBlocking { container.sync.run(onlySystem = "psx") }
        assertEquals(setOf("psx/scph7001.bin", "dc/dc_boot.bin", "dc/data/naomi.zip"), container.bios.files.value.filter { it.sourceId == "web" }.map { it.system + "/" + it.fileName }.toSet())
        runBlocking {
            container.settings.deleteSource("web")
            awaitSettings { it.sources.size == 1 }
        }
        sync()
        assertEquals(setOf("romm"), container.bios.files.value.map { it.sourceId }.toSet())
    }

    /** A game that is a folder on RomM arrives as a zip made on the fly and is unpacked while it downloads. */
    /** What a RomM server answers when asked for one game with its files. */
    private fun detail(id: Int, name: String, files: List<Pair<String, ByteArray>>) {
        val base = "roms/console/$name"
        val rows = files.mapIndexed { i, (path, data) ->
            val folder = (base + "/" + path).substringBeforeLast('/')
            """{"id":${100 + i},"file_name":"${path.substringAfterLast('/')}","file_path":"$folder","file_size_bytes":${data.size},"missing_from_fs":false}"""
        }
        page("/api/roms/$id", """{"id":$id,"fs_name":"$name","fs_path":"roms/console","full_path":"$base","files":[${rows.joinToString(",")}]}""")
        files.forEachIndexed { i, (path, data) -> pages["/api/roms/${100 + i}/files/content/${path.substringAfterLast('/').replace(" ", "%20")}"] = data }
    }

    @Test fun aRommFolderGameIsUnpackedAsItArrives() = runBlocking {
        val source = container.settings.current.source("romm")!!
        val name = "Kart World [0100][v0]"
        val url = container.api.contentUrl(container.gateway.rommConfig(source), "7", name, asZip = true)
        val files = listOf("romfs/a.bin" to ByteArray(300_000) { it.toByte() }, "exefs/main" to "code".toByteArray())
        pages[url.encodedPath] = serverZip(files)
        detail(7, name, files)
        val target = File(temp.root, "ROMs/switch-2/$name")
        val item = DownloadEntity(
            gameKey = "switch-2:$name", title = "Kart World", system = "switch-2", systemName = "Switch 2", cover = null,
            sourceId = "romm", remoteKey = "7", fileName = name, targetPath = target.absolutePath, isFolder = true, extract = true,
            status = DownloadStatus.Queued, bytesTotal = 300_004,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        // An earlier attempt left one file whole and a stray partial behind.
        val staging = DownloadRepository.stagingDir(item)
        File(staging, "exefs").mkdirs()
        File(staging, "exefs/main").writeText("code")
        requests.clear()
        DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 20 }, zipUpToFiles = 2000).run(dao.claimNext()!!)
        val done = dao.get(item.gameKey)!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        // One request, and never one that asks to continue: RomM would build the whole zip on its disk first.
        assertEquals(listOf("/api/roms/7", url.encodedPath), requests.toList())
        assertArrayEquals(files[0].second, File(target, "romfs/a.bin").readBytes())
        assertEquals("code", File(target, "exefs/main").readText())
        assertFalse(staging.exists())
    }

    @Test fun aFolderGameStillListedAsOneFileIsUnpackedToo() = runBlocking {
        val source = container.settings.current.source("romm")!!
        val name = "Kart World [0100][v0]"
        val url = container.api.contentUrl(container.gateway.rommConfig(source), "7", name, asZip = true)
        val files = listOf("romfs/a.bin" to ByteArray(70_000) { it.toByte() }, "exefs/main" to "code".toByteArray())
        pages[url.encodedPath] = serverZip(files)
        detail(7, name, files)
        val target = File(temp.root, "ROMs/switch-2/$name")
        val item = DownloadEntity(
            gameKey = "switch-2:$name", title = "Kart World", system = "switch-2", systemName = "Switch 2", cover = null,
            sourceId = "romm", remoteKey = "7", fileName = name, targetPath = target.absolutePath, isFolder = false, extract = false,
            status = DownloadStatus.Queued, bytesTotal = 70_004,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        requests.clear()
        DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 20 }, zipUpToFiles = 2000).run(dao.claimNext()!!)
        val done = dao.get(item.gameKey)!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertEquals(listOf("/api/roms/7", url.encodedPath), requests.toList())
        assertArrayEquals(files[0].second, File(target, "romfs/a.bin").readBytes())
        assertEquals("code", File(target, "exefs/main").readText())
    }

    @Test fun aRommGameOfVeryManyFilesComesFileByFile() = runBlocking {
        val source = container.settings.current.source("romm")!!
        val name = "Kart World [0100][v0]"
        val files = listOf(
            "romfs/a.bin" to ByteArray(70_000) { it.toByte() }, "romfs/deep/b c.bin" to ByteArray(9) { 7 },
            "exefs/main" to "code".toByteArray(), "empty" to ByteArray(0),
        )
        detail(7, name, files)
        val target = File(temp.root, "ROMs/switch-2/$name")
        val item = DownloadEntity(
            gameKey = "switch-2:$name", title = "Kart World", system = "switch-2", systemName = "Switch 2", cover = null,
            sourceId = "romm", remoteKey = "7", fileName = name, targetPath = target.absolutePath, isFolder = true, extract = true,
            status = DownloadStatus.Queued, bytesTotal = 70_013,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        // An earlier attempt left one file whole and another cut short.
        val staging = DownloadRepository.stagingDir(item)
        File(staging, "exefs").mkdirs()
        File(staging, "exefs/main").writeText("code")
        File(staging, "romfs/deep").mkdirs()
        File(staging, "romfs/deep/b c.bin").writeText("cut")
        DownloadRepository.originFile(item).writeText(container.endpoints.pick(source))
        requests.clear()
        DownloadRunner(ApplicationProvider.getApplicationContext(), container, retryDelayMs = { 20 }, zipUpToFiles = 3).run(dao.claimNext()!!)
        val done = dao.get(item.gameKey)!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        // The whole file is not asked for again, and nothing asks to continue: the cut file is small.
        assertEquals(
            setOf("/api/roms/7", "/api/roms/100/files/content/a.bin", "/api/roms/101/files/content/b%20c.bin", "/api/roms/103/files/content/empty"),
            requests.toSet(),
        )
        for ((path, data) in files) assertArrayEquals(path, data, File(target, path).readBytes())
        assertFalse(staging.exists() || DownloadRepository.fileList(item).exists())
        assertEquals(70_013L, done.bytesDone)
    }

    @Test fun aPausedDownloadKeepsWhatItHasAndGoesOnFromThere() = runBlocking {
        val name = "Paused Game"
        val files = listOf("one.bin" to ByteArray(9) { 1 }, "two.bin" to ByteArray(200_000) { it.toByte() }, "three.bin" to ByteArray(9) { 3 })
        detail(8, name, files)
        val target = File(temp.root, "ROMs/switch-2/$name")
        val item = DownloadEntity(
            gameKey = "switch-2:$name", title = name, system = "switch-2", systemName = "Switch 2", cover = null,
            sourceId = "romm", remoteKey = "8", fileName = name, targetPath = target.absolutePath, isFolder = true, extract = true,
            status = DownloadStatus.Queued, bytesTotal = 200_018,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        slow += "/api/roms/101/files/content/two.bin"
        val running = async(Dispatchers.IO) { runner.run(dao.claimNext()!!) }
        val staging = DownloadRepository.stagingDir(item)
        withTimeout(10_000) { while (!File(staging, "one.bin").exists()) delay(20) }
        container.downloads.pause(item.gameKey)
        withTimeout(10_000) { running.await() }
        assertEquals(DownloadStatus.Paused, dao.get(item.gameKey)!!.status)
        assertFalse(DownloadRunner.holds(item.gameKey))
        // Nothing is thrown away, and the queue leaves a paused game alone.
        assertTrue(File(staging, "one.bin").exists() && DownloadRepository.fileList(item).exists())
        assertFalse(target.exists())
        assertNull(dao.claimNext())

        slow.clear()
        requests.clear()
        container.downloads.retry(item.gameKey)
        runner.run(dao.claimNext()!!)
        val done = dao.get(item.gameKey)!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        for ((path, data) in files) assertArrayEquals(path, data, File(target, path).readBytes())
        // The list of files and the file that was whole are not asked for again.
        assertFalse("/api/roms/8" in requests || "/api/roms/100/files/content/one.bin" in requests)
    }

    @Test fun aServersCollectionsBecomeShelves() = runBlocking {
        container.shelves.replaceAll(emptyList())
        page("/api/collections", """[{"id":3,"name":"Couch Games","rom_ids":[1,999],"is_public":false},{"id":4,"name":"Empty","rom_ids":[]}]""")
        page("/api/collections/smart", """[{"id":3,"name":"Short Ones","rom_ids":[1],"filter_criteria":{}}]""")
        sync()
        val library = container.library.library.first { it?.games?.isNotEmpty() == true }!!
        val shelves = container.shelves.all().associateBy { it.name }
        assertEquals(setOf("Couch Games", "Short Ones"), shelves.keys)
        // A game the server lists but the library does not have is left out.
        assertEquals(listOf("Game"), shelves.getValue("Couch Games").resolve(library).map { it.title })
        assertTrue(shelves.values.all { com.vincitikus.emulationstore.data.library.ShelfRepository.isMirror(it.id) })

        // What the user did to the shelf stays; a collection deleted on the server goes.
        val mine = container.shelves.create("Mine")
        container.shelves.save(shelves.getValue("Couch Games").copy(position = 9, sort = com.vincitikus.emulationstore.data.db.ShelfSort.BySystem))
        page("/api/collections/smart", "[]")
        sync()
        val after = container.shelves.all().associateBy { it.name }
        assertEquals(setOf("Couch Games", "Mine"), after.keys)
        assertEquals(9, after.getValue("Couch Games").position)
        assertEquals(com.vincitikus.emulationstore.data.db.ShelfSort.BySystem, after.getValue("Couch Games").sort)

        // Switched off in Settings: the mirrored shelves go, the user's own stay.
        container.settings.updatePrefs { it.copy(rommCollections = false) }
        awaitSettings { !it.prefs.rommCollections }
        sync()
        assertEquals(listOf(mine.id), container.shelves.all().map { it.id })
        container.settings.updatePrefs { it.copy(rommCollections = true) }
        awaitSettings { it.prefs.rommCollections }
        container.shelves.replaceAll(emptyList())
    }

    @Test fun theOrderOfTheSourcesDecidesAndAPickOverrulesIt() = runBlocking {
        // The web folder has the PlayStation game under a slightly different file name, and the SNES one alone.
        listing("/library/roms/psx/", "Game - (USA).chd")
        sync()
        suspend fun library() = container.library.library.first { it?.games?.any { game -> game.system == "psx" } == true }!!
        val groups = container.library.duplicates()
        assertEquals(listOf("Game"), groups.map { it.title })
        assertEquals(listOf("RomM", "Web"), groups.single().sources.map { it.name })
        assertEquals(2, library().games.count { it.system == "psx" })

        // Picking the web folder shows the game once, from there.
        container.library.setDuplicateWinner(groups.single().id, "web")
        awaitSettings { it.prefs.duplicateWinners.isNotEmpty() }
        val picked = withTimeout(10_000) { container.library.library.first { it?.games?.count { game -> game.system == "psx" } == 1 }!! }
        assertEquals("Game - (USA).chd", picked.games.single { it.system == "psx" }.fileName)
        assertEquals("web", container.library.duplicates().single().winner)

        // Back to the order: RomM is number one, and with the web folder moved up it would be the other way round.
        container.library.setDuplicateWinner(groups.single().id, null)
        awaitSettings { it.prefs.duplicateWinners.isEmpty() }
        withTimeout(10_000) { container.library.library.first { it?.games?.count { game -> game.system == "psx" } == 2 } }
        Unit
    }

    @Test fun aConsoleCanKeepItsGamesOutsideTheRomFolder() = runBlocking {
        val elsewhere = temp.newFolder("card", "PlayStation Games")
        container.settings.setSystemOptions("psx") { it.copy(gamesFolder = elsewhere.absolutePath) }
        awaitSettings { it.options("psx").gamesFolder != null }
        val current = container.settings.current
        assertEquals(File(elsewhere, "Game (USA).chd"), RomStorage.target(current, "psx", "Game (USA).chd"))
        assertEquals(File(temp.root, "ROMs/snes"), RomStorage.systemDir(current, "snes"))
        // A game that is already there counts as installed.
        File(elsewhere, "Game (USA).chd").writeText("disc")
        container.installed.refreshNow()
        assertTrue(container.installed.snapshot.value.has("psx", "Game (USA).chd"))
        assertFalse(container.installed.snapshot.value.has("snes", "Game (USA).chd"))
        assertEquals(File(elsewhere, "Game (USA).chd"), RomStorage.findInstalled(current, "psx", "Game (USA).iso"))
        container.settings.setSystemOptions("psx") { it.copy(gamesFolder = null) }
        awaitSettings { it.options("psx").gamesFolder == null }
    }

    @Test fun pauseAllAndResumeAllMoveTheWholeQueue() = runBlocking {
        val dao = container.database.downloads()
        fun entry(key: String, status: DownloadStatus) = DownloadEntity(
            gameKey = key, title = key, system = "psx", systemName = "PlayStation", cover = null, sourceId = "romm", remoteKey = "1",
            fileName = "$key.chd", targetPath = File(temp.root, "ROMs/psx/$key.chd").absolutePath, isFolder = false, extract = false, status = status,
        )
        dao.upsert(entry("psx:a", DownloadStatus.Queued))
        dao.upsert(entry("psx:b", DownloadStatus.Failed))
        container.downloads.pauseAll()
        assertEquals(DownloadStatus.Paused, dao.status("psx:a"))
        assertEquals(DownloadStatus.Failed, dao.status("psx:b"))
        // A restart of the app does not wake a paused download.
        dao.requeueInterrupted()
        assertEquals(DownloadStatus.Paused, dao.status("psx:a"))
        container.downloads.resumeAll()
        assertEquals(DownloadStatus.Queued, dao.status("psx:a"))
        assertEquals(DownloadStatus.Failed, dao.status("psx:b"))
        dao.delete("psx:a"); dao.delete("psx:b")
    }

    @Test fun aZipAloneInAGameFolderIsUnpackedWhenUnzipIsOn() = runBlocking {
        val name = "Arcade Origins (USA).zip"
        val iso = ByteArray(50_000) { (it * 3).toByte() }
        val zipped = java.io.ByteArrayOutputStream().also { bytes ->
            java.util.zip.ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("Arcade Origins (USA).iso"))
                zip.write(iso)
                zip.closeEntry()
            }
        }.toByteArray()
        detail(7, name, listOf(name to zipped))
        // The console's folder is there in other capitals, and the queued path was made before that was known.
        File(temp.root, "ROMs/Xbox360").mkdirs()
        fun queue(key: String) = DownloadEntity(
            gameKey = key, title = "Arcade Origins", system = "xbox360", systemName = "Xbox 360", cover = null,
            sourceId = "romm", remoteKey = "7", fileName = name, targetPath = File(temp.root, "ROMs/xbox360/$name").absolutePath,
            isFolder = true, extract = true, status = DownloadStatus.Queued, bytesTotal = zipped.size.toLong(),
        )
        val dao = container.database.downloads()
        container.settings.updatePrefs { it.copy(systems = mapOf("xbox360" to SystemOptions(autoExtract = true))) }
        awaitSettings { it.options("xbox360").autoExtract }
        dao.upsert(queue("xbox360:on"))
        runner.run(dao.claimNext()!!)
        var done = dao.get("xbox360:on")!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        val folder = File(temp.root, "ROMs/Xbox360")
        assertEquals(listOf("Arcade Origins (USA).iso"), folder.list()!!.toList())
        assertArrayEquals(iso, File(folder, "Arcade Origins (USA).iso").readBytes())
        assertFalse(File(temp.root, "ROMs/xbox360").exists())

        // With Unzip off the folder stays as the server has it.
        File(folder, "Arcade Origins (USA).iso").delete()
        container.settings.updatePrefs { it.copy(systems = mapOf("xbox360" to SystemOptions(autoExtract = false))) }
        awaitSettings { !it.options("xbox360").autoExtract }
        dao.upsert(queue("xbox360:off"))
        runner.run(dao.claimNext()!!)
        done = dao.get("xbox360:off")!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertEquals(File(folder, name).absolutePath, done.targetPath)
        assertArrayEquals(zipped, File(folder, "$name/$name").readBytes())
    }

    @Test fun updatesAndDlcStayOutOfTheGameAndGoBesideTheRomFolder() = runBlocking {
        val name = "Kart 8 [0100]"
        val files = listOf(
            "Kart 8.nsp" to ByteArray(50_000) { 1 }, "extra/readme.txt" to "hi".toByteArray(),
            "update/Kart 8 [v65536].nsp" to ByteArray(30_000) { 2 }, "dlc/Kart 8 Booster.nsp" to ByteArray(20_000) { 3 },
        )
        detail(9, name, files)
        val target = File(temp.root, "ROMs/switch/$name")
        val item = DownloadEntity(
            gameKey = "switch:$name", title = "Kart 8", system = "switch", systemName = "Switch", cover = null,
            sourceId = "romm", remoteKey = "9", fileName = name, targetPath = target.absolutePath, isFolder = true, extract = true,
            status = DownloadStatus.Queued, bytesTotal = 100_002,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        runner.run(dao.claimNext()!!)
        assertEquals(dao.get(item.gameKey)!!.error, DownloadStatus.Completed, dao.get(item.gameKey)!!.status)
        // The game arrives without its update and DLC.
        assertEquals(setOf("Kart 8.nsp", "extra"), target.list()!!.toSet())

        val source = container.settings.current.source("romm")!!
        val listed = com.vincitikus.emulationstore.data.extras.RommExtras.fetch(container.httpClient, container.gateway.rommConfig(source), "9")
        assertEquals(listOf("Update:Kart 8 [v65536].nsp", "Dlc:Kart 8 Booster.nsp"), listed.map { "${it.kind}:${it.name}" })

        val extras = listed.map { com.vincitikus.emulationstore.data.extras.ExtraFile(it.kind, "romm", it.id, it.name, it.size, "switch", name, "Kart 8", null) }
        container.extras.download(extras)
        while (true) runner.run(dao.claimNext() ?: break)
        val beside = File(temp.root, "updates and dlc/switch/$name")
        assertArrayEquals(files[2].second, File(beside, "updates/Kart 8 [v65536].nsp").readBytes())
        assertArrayEquals(files[3].second, File(beside, "dlc/Kart 8 Booster.nsp").readBytes())
        assertEquals(listOf("Installed", "Installed"), container.extras.observe(extras).first().map { it.state.name })
        // Nothing is left half done beside them.
        assertEquals(setOf("Kart 8 [v65536].nsp"), File(beside, "updates").list()!!.toSet())
    }

    @Test fun aGameOfSeveralDiscsComesFileByFileWithItsPlaylist() = runBlocking {
        val name = "Disc Game (USA)"
        val files = listOf(
            "Disc Game (USA) (Disc 2).cue" to "two".toByteArray(), "Disc Game (USA) (Disc 2).bin" to ByteArray(40_000) { 2 },
            "Disc Game (USA) (Disc 1).cue" to "one".toByteArray(), "Disc Game (USA) (Disc 1).bin" to ByteArray(40_000) { 1 },
            "manual/Manual.pdf" to "pdf".toByteArray(),
        )
        detail(8, name, files)
        val target = File(temp.root, "ROMs/psx/$name")
        val item = DownloadEntity(
            gameKey = "psx:$name", title = "Disc Game", system = "psx", systemName = "PlayStation", cover = null,
            sourceId = "romm", remoteKey = "8", fileName = name, targetPath = target.absolutePath, isFolder = true, extract = true,
            status = DownloadStatus.Queued, bytesTotal = 80_009,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        requests.clear()
        runner.run(dao.claimNext()!!)
        val done = dao.get(item.gameKey)!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertFalse(requests.any { it.endsWith(".zip") })
        for ((path, data) in files) assertArrayEquals(path, data, File(target, path).readBytes())
        assertEquals("Disc Game (USA) (Disc 1).cue\nDisc Game (USA) (Disc 2).cue\n", File(target, "$name.m3u").readText())
    }

    @Test fun aServerWithoutSingleFilesStillSendsItsZip() = runBlocking {
        val source = container.settings.current.source("romm")!!
        val name = "Old Server Game"
        val files = listOf("a.bin" to ByteArray(9_000) { 5 }, "b.bin" to "b".toByteArray())
        detail(9, name, files)
        pages.keys.filter { "/files/content/" in it }.forEach { pages.remove(it) }
        val url = container.api.contentUrl(container.gateway.rommConfig(source), "9", name, asZip = true)
        pages[url.encodedPath] = serverZip(files)
        val target = File(temp.root, "ROMs/psx/$name")
        val item = DownloadEntity(
            gameKey = "psx:$name", title = "Old", system = "psx", systemName = "PlayStation", cover = null,
            sourceId = "romm", remoteKey = "9", fileName = name, targetPath = target.absolutePath, isFolder = true, extract = true,
            status = DownloadStatus.Queued, bytesTotal = 9_001,
        )
        val dao = container.database.downloads()
        dao.upsert(item)
        runner.run(dao.claimNext()!!)
        val done = dao.get(item.gameKey)!!
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        for ((path, data) in files) assertArrayEquals(path, data, File(target, path).readBytes())
    }

    @Test fun rommFirmwareIsDownloadedFromItsOwnAddressAndVerified() {
        sync()
        requests.clear()
        val done = download(offered("psx").getValue("scph1001.bin"))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertEquals(listOf("/api/firmware/11/content/scph1001.bin"), requests.toList())
        // The console's BIOS folder is named like its folder of games, which RomM calls "ps1".
        val target = File(temp.root, "BIOS/ps1/scph1001.bin")
        assertEquals(target.absolutePath, done.targetPath)
        assertArrayEquals(bios, target.readBytes())
        assertFalse(DownloadRepository.partFile(done).exists())
    }

    @Test fun aBiosFileThatFailsItsChecksumIsDeletedAndNotRetried() {
        sync()
        pages["/api/firmware/11/content/scph1001.bin"] = bios.copyOf().also { it[100] = 0 }
        requests.clear()
        val done = download(offered("psx").getValue("scph1001.bin"))
        assertEquals(DownloadStatus.Failed, done.status)
        assertTrue(done.error, done.error!!.contains("scph1001.bin") && done.error!!.contains("checksum"))
        assertEquals("a damaged file is not worth asking for again", 1, requests.size)
        assertFalse(File(done.targetPath).exists())
        assertFalse(DownloadRepository.partFile(done).exists())
        val status = runBlocking { container.biosInstaller.observe("psx").first { list -> list.any { it.download?.status == DownloadStatus.Failed } } }
        assertEquals(BiosState.Missing, status.first { it.file.fileName == "scph1001.bin" }.state)
    }

    @Test fun folderSourceFilesKeepTheirSubFolderAndAreNotUnpacked() {
        sync()
        runBlocking {
            container.settings.setSystemOptions("dc") { SystemOptions(biosFolder = File(temp.root, "Flycast/bios").absolutePath) }
            awaitSettings { it.options("dc").biosFolder != null }
        }
        val done = download(offered("dc").getValue("data/naomi.zip"))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertFalse(done.extract)
        assertArrayEquals(bios, File(temp.root, "Flycast/bios/data/naomi.zip").readBytes())
    }

    @Test fun biosFilesAreNeverCountedAsGames() {
        sync()
        // A game named exactly like the BIOS file, to make a mix-up as easy as it can be.
        val game = runBlocking {
            container.database.games().replaceSystem(
                "web", "psx",
                listOf(GameEntity(0, "web", "roms/psx/scph5501.bin", "psx", "PlayStation", "scph5501.bin", "scph5501", GameEntity.keyOf("psx", "scph5501.bin"), 1, false, null, "", "", null, null)),
            )
            withTimeout(10_000) { container.library.library.first { it?.byKey?.containsKey("psx/scph5501.bin") == true }!!.byKey.getValue("psx/scph5501.bin") }
        }
        val done = download(offered("psx").getValue("scph5501.bin"))
        assertEquals(done.error, DownloadStatus.Completed, done.status)
        assertTrue(done.isBios)
        runBlocking {
            container.installed.refreshNow()
            val badges = withTimeout(10_000) { container.badges.first { it.downloads.containsKey(done.gameKey) } }
            assertFalse(badges.isInstalled(game))
            assertNull(badges.download(game))
            assertFalse(container.installed.snapshot.value.has("psx", "scph5501.bin"))
            assertNull(RomStorage.findInstalled(container.settings.current, "psx", "scph5501.bin"))
        }
    }

    @Test fun missingFilesAreOfferedOncePerConsole() = runBlocking {
        sync()
        val installer = container.biosInstaller
        assertEquals(setOf("scph1001.bin", "scph5501.bin"), installer.offer("psx").map { it.fileName }.toSet())
        assertTrue(installer.offer("snes").isEmpty())

        download(offered("psx").getValue("scph5501.bin"))
        withTimeout(10_000) { container.downloads.all.first { list -> list.any { it.status == DownloadStatus.Completed } } }
        assertEquals(listOf("scph1001.bin"), installer.offer("psx").map { it.fileName })
        val states = installer.observe("psx").first().associate { it.file.fileName to it.state }
        assertEquals(mapOf("scph1001.bin" to BiosState.Missing, "scph5501.bin" to BiosState.Installed), states)

        installer.declineOffer("psx")
        awaitSettings { "psx" in it.prefs.biosOfferDeclined }
        assertTrue(installer.offer("psx").isEmpty())
        assertEquals(listOf("scph1001.bin"), installer.missing("psx").map { it.fileName })
        assertEquals(setOf("dc_boot.bin", "data/naomi.zip"), installer.offer("dc").map { it.fileName }.toSet())
    }
}
