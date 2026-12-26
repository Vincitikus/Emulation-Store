package com.vincitikus.emulationstore.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.db.GameDetail
import com.vincitikus.emulationstore.data.db.GameEntity
import com.vincitikus.emulationstore.data.db.ShelfRule
import com.vincitikus.emulationstore.data.library.LibraryRepository
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.data.settings.HomeLayout
import com.vincitikus.emulationstore.data.settings.SecretCodec
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.ui.components.LocalControllerConnected
import com.vincitikus.emulationstore.ui.components.LocalControllerStyle
import com.vincitikus.emulationstore.ui.detail.GameDetailScreen
import com.vincitikus.emulationstore.ui.downloads.DownloadsScreen
import com.vincitikus.emulationstore.ui.home.HomeScreen
import com.vincitikus.emulationstore.ui.library.LibraryScreen
import com.vincitikus.emulationstore.ui.onboarding.OnboardingScreen
import com.vincitikus.emulationstore.ui.onboarding.RetroSetupScreen
import com.vincitikus.emulationstore.ui.search.SearchScreen
import com.vincitikus.emulationstore.ui.settings.ConsolesScreen
import com.vincitikus.emulationstore.ui.settings.SettingsScreen
import com.vincitikus.emulationstore.ui.shelves.ShelfEditScreen
import com.vincitikus.emulationstore.ui.sources.SourceEditScreen
import com.vincitikus.emulationstore.ui.sources.SourcesScreen
import com.vincitikus.emulationstore.ui.theme.EmulationStoreTheme
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders every screen with a sample library, so layout problems show up without a device.
 * Set SCREENSHOT_DIR to keep the pictures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w832dp-h420dp-xhdpi", application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var container: AppContainer
    private val marioKey = GameEntity.keyOf("snes", "Super Mario World (USA).sfc")

    private val retroSite = mockwebserver3.MockWebServer()

    @org.junit.After fun stopRetroSite() = retroSite.close()

    /** A stand-in badge picture: a coloured tile with a lighter middle, grey while locked. */
    private fun badge(number: Int, locked: Boolean): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val hue = number * 47f % 360f
        val outer = if (locked) 0xFF3A3A44.toInt() else android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.75f, 0.85f))
        val inner = if (locked) 0xFF5A5A66.toInt() else android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.35f, 1f))
        for (x in 0 until 64) for (y in 0 until 64) bitmap.setPixel(x, y, if (x in 18..45 && y in 18..45) inner else outer)
        return java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private object PlainText : SecretCodec {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encoded: String): String? = encoded
    }

    @Before fun seed() = runBlocking {
        // The default size is a 1920x1080 handheld at 369 dpi without its system bars. SCREEN renders another one, like "w890dp-h376dp".
        System.getenv("SCREEN")?.let { org.robolectric.RuntimeEnvironment.setQualifiers("+$it") }
        // Pictures are decoded on the test's own thread: Robolectric's drawing code aborts the
        // process when a background thread decodes one.
        coil3.SingletonImageLoader.setUnsafe(
            coil3.ImageLoader.Builder(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>())
                .decoderCoroutineContext(kotlinx.coroutines.Dispatchers.Main.immediate)
                .build(),
        )
        // Drawn here and not on the server's thread: the first drawing call has to come from the test's own thread.
        val badges = (1..14).flatMap { n -> listOf(false, true).map { locked -> (n to locked) to badge(n, locked) } }.toMap()
        retroSite.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): mockwebserver3.MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path.startsWith("/Badge/") -> okio.Buffer().write(badges[path.substringAfterLast('/').take(2).toInt() to ("_lock" in path)] ?: ByteArray(0))
                    path.endsWith("API_GetUserProfile.php") -> okio.Buffer().writeUtf8("""{"User":"Player"}""")
                    else -> okio.Buffer().writeUtf8(
                        (1..14).joinToString(",", """{"Achievements":{""", "}}") { n ->
                            """"$n":{"ID":$n,"Title":"Achievement $n","Description":"Do the thing number $n","Points":${n * 5},"BadgeName":"${"%02d".format(n)}000","DisplayOrder":$n""" +
                                (if (n % 3 == 0 || n < 3) ""","DateEarned":"2026-01-02 10:00:00"""" else "") + "}"
                        },
                    )
                }
                return mockwebserver3.MockResponse.Builder().body(body).build()
            }
        }
        retroSite.start()
        container = AppContainer(
            ApplicationProvider.getApplicationContext(), PlainText,
            retroSite = retroSite.url("/").toString(), retroMedia = retroSite.url("/Badge/").toString(),
        )
        container.settings.updateSources {
            listOf(
                Source("romm", "Home RomM", SourceType.RomM, endpoints = listOf("http://192.168.1.20:8080", "https://romm.example.com"), auth = SourceAuth(token = "t")),
                Source("nas", "NAS", SourceType.Smb, endpoints = listOf("nas.local"), share = "roms", priority = 1),
            )
        }
        container.settings.updatePrefs { it.copy(onboarded = true, controllerStyle = ControllerStyle.Xbox, homeLayout = HomeLayout.Carousel, raUser = "", raKeySealed = "") }
        val files = mapOf(
            "snes" to listOf("Super Mario World (USA).sfc", "Super Mario World (Europe).sfc", "Chrono Trigger (USA).sfc", "Super Metroid (Japan, USA) (En,Ja).sfc", "Donkey Kong Country (USA) (Rev 2).sfc"),
            "n64" to listOf("Super Mario 64 (USA).z64", "Mario Kart 64 (Europe).z64"),
            "gba" to listOf("Metroid Fusion (USA).gba", "Golden Sun (Europe) (En,Fr,De,Es,It).gba", "Advance Wars (USA).gba"),
            "psx" to listOf("Final Fantasy VII (USA)", "Crash Bandicoot (Europe).chd"),
            "genesis" to listOf("Sonic the Hedgehog 2 (World).md", "Streets of Rage 2 (USA).md"),
            "dc" to listOf("Jet Set Radio (Europe).chd"),
        )
        files.forEach { (system, names) ->
            val name = SystemCatalog.get(system)!!.name
            val games = names.mapIndexed { index, file ->
                val tags = FileNameTags.parse(file)
                GameEntity(
                    sourceId = "romm", remoteKey = "$system-$index", system = system, systemName = name, fileName = file, title = tags.title,
                    gameKey = GameEntity.keyOf(system, file), sizeBytes = (index + 1) * 3_500_000L, isFolder = '.' !in file, cover = null,
                    regions = tags.regions.joinToString(","), languages = tags.languages.joinToString(","), releaseDate = 660_000_000_000L + index * 40_000_000_000L,
                    detailJson = LibraryRepository.encodeDetail(
                        GameDetail(
                            summary = "A sample description that says what this game is about, long enough to wrap over a couple of lines on the detail page.",
                            genres = listOf("Platform", "Adventure"), developer = "Nintendo EAD", publisher = "Nintendo", players = "1-2", rating = 92.0, raId = 228,
                        ),
                    ),
                )
            }
            container.database.games().replaceSystem("romm", system, games)
            // The NAS has some of the same games, so cards show both sources.
            container.database.games().replaceSystem("nas", system, games.take(2).map { it.copy(id = 0, sourceId = "nas", remoteKey = "$system/${it.fileName}", detailJson = null) })
        }
        container.library.toggleFavorite(marioKey)
        val shelf = container.shelves.create("Mario")
        container.shelves.save(shelf.copy(rules = listOf(ShelfRule("mario"), ShelfRule("kong", listOf("snes")))))
        container.database.downloads().upsert(
            DownloadEntity(marioKey, "Super Mario World", "snes", "Super Nintendo", null, "romm", "1", "Super Mario World (USA).sfc", "/tmp/x", false, false,
                DownloadStatus.Downloading, bytesDone = 1_400_000, bytesTotal = 3_500_000, bytesPerSecond = 820_000),
        )
        container.database.downloads().upsert(
            DownloadEntity("gba/advance wars (usa).gba", "Advance Wars", "gba", "Game Boy Advance", null, "romm", "2", "Advance Wars (USA).gba", "/tmp/y", false, false,
                DownloadStatus.Failed, error = "The server took too long to answer.", createdAt = 5),
        )
        withTimeout(10_000) {
            container.library.library.first { it != null && it.games.size >= 15 }
            container.badges.first { it.downloads.size == 2 && it.favorites.isNotEmpty() }
            container.shelves.shelves.first { it.firstOrNull()?.rules?.size == 2 }
        }
        Unit
    }

    private fun shoot(name: String, waitFor: String, content: @Composable () -> Unit) {
        compose.setContent {
            EmulationStoreTheme {
                CompositionLocalProvider(
                    LocalContainer provides container,
                    LocalControllerConnected provides true,
                    LocalControllerStyle provides container.settings.current.prefs.controllerStyle,
                ) {
                    Box(Modifier.fillMaxSize().background(Neon.Night)) { content() }
                }
            }
        }
        val shown = runCatching {
            compose.waitUntil(10_000) { compose.onAllNodesWithText(waitFor, substring = true).fetchSemanticsNodes().isNotEmpty() }
        }
        compose.waitForIdle()
        save(name)
        shown.getOrThrow()
    }

    private fun save(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun onboarding() = shoot("01-onboarding", "Allow File Access") { OnboardingScreen({ _, _ -> }, {}) }

    @Test fun onboardingController() = shoot("01-onboarding-2-controller", "Controller Buttons") { OnboardingScreen({ _, _ -> }, {}, startPage = 1) }

    @Test fun onboardingControllerConsoles() {
        shoot("01-onboarding-2-controller", "Controller Buttons") { OnboardingScreen({ _, _ -> }, {}, startPage = 1) }
        compose.onNodeWithText("Consoles Menu").performClick()
        compose.waitForIdle()
        save("01-onboarding-2-controller-consoles")
    }

    /** Tapping a layout picks and stores it, and the switch above the controller changes what the labels say. */
    @Test fun onboardingControllerPick() {
        shoot("01-onboarding-2-controller", "Controller Buttons") { OnboardingScreen({ _, _ -> }, {}, startPage = 1) }
        compose.onNodeWithText("PlayStation").performClick()
        compose.waitUntil(5_000) { container.settings.current.prefs.controllerStyle == ControllerStyle.PlayStation }
        compose.waitForIdle()
        compose.onNodeWithText("Back / Exit", useUnmergedTree = true).assertExists()
        save("01-onboarding-2-controller-picked")
        compose.onNodeWithText("Consoles Menu").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Zoom Out", useUnmergedTree = true).assertExists()
    }

    @Test fun onboardingNintendo() {
        runBlocking { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.Nintendo) } }
        shoot("01-onboarding-nintendo", "Controller Buttons") { OnboardingScreen({ _, _ -> }, {}, startPage = 1) }
        compose.onNodeWithText("Consoles Menu").performClick()
        compose.waitForIdle()
        save("01-onboarding-nintendo-consoles")
    }

    @Test fun onboardingPlayStation() {
        runBlocking { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.PlayStation) } }
        shoot("01-onboarding-playstation", "Controller Buttons") { OnboardingScreen({ _, _ -> }, {}, startPage = 1) }
        compose.onNodeWithText("Consoles Menu").performClick()
        compose.waitForIdle()
        save("01-onboarding-playstation-consoles")
    }

    /** The size of a 1080p handheld screen, in German to catch long labels. */
    @Config(qualifiers = "de-w830dp-h470dp-xhdpi")
    @Test fun onboardingControllerSmall() {
        shoot("01-onboarding-2-controller-small-de", "Controller-Tasten") { OnboardingScreen({ _, _ -> }, {}, startPage = 1) }
        compose.onNodeWithText("Konsolenmenü").performClick()
        compose.waitForIdle()
        save("01-onboarding-2-controller-small-de-consoles")
    }

    @Config(qualifiers = "w830dp-h470dp-xhdpi")
    @Test fun onboardingRomFolderSmall() = shoot("01-onboarding-3-roms-small", "Where Your Games Are Saved") { OnboardingScreen({ _, _ -> }, {}, startPage = 2) }

    @Test fun onboardingRomFolder() = shoot("01-onboarding-3-roms", "Where Your Games Are Saved") { OnboardingScreen({ _, _ -> }, {}, startPage = 2) }

    @Test fun onboardingBios() = shoot("01-onboarding-4-bios", "Where Your BIOS Files Are Saved") { OnboardingScreen({ _, _ -> }, {}, startPage = 3) }

    @Test fun onboardingSources() = shoot("01-onboarding-5-sources", "Where Your Games Come From") { OnboardingScreen({ _, _ -> }, {}, startPage = 4) }

    @Test fun homeCarousel() = shoot("02-home-carousel", "All Games") { HomeScreen({}, {}, {}, {}, {}, {}) }

    @Test fun homeGrid() {
        runBlocking { container.settings.updatePrefs { it.copy(homeLayout = HomeLayout.Grid) } }
        shoot("03-home-grid", "Super Nintendo") { HomeScreen({}, {}, {}, {}, {}, {}) }
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun homeCarouselTurned() {
        var opened: String? = null
        shoot("02-home-carousel", "All Games") { HomeScreen({ opened = it }, {}, {}, {}, {}, {}) }
        // The first press only gives the row the focus, as on a device that was last touched.
        repeat(3) {
            compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionRight) }
            compose.waitForIdle()
        }
        save("02-home-carousel-turned")
        compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionCenter) }
        compose.waitForIdle()
        org.junit.Assert.assertEquals("n64", opened)
        repeat(3) { compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionLeft) } }
        compose.waitForIdle()
        save("02-home-carousel-wrapped")
    }

    @Test fun homeQuickMenu() = shoot("03-home-quick-menu", "Quick Menu") {
        HomeScreen({}, {}, {}, {}, {}, {})
        Box(Modifier.fillMaxSize().background(Neon.Night.copy(alpha = 0.6f)), contentAlignment = androidx.compose.ui.Alignment.Center) {
            com.vincitikus.emulationstore.ui.QuickMenuPanel({}, {})
        }
    }

    @Test fun homeExitDialog() {
        compose.setContent {
            EmulationStoreTheme {
                CompositionLocalProvider(LocalContainer provides container) { com.vincitikus.emulationstore.ui.ExitDialog({}, {}) }
            }
        }
        compose.waitForIdle()
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "03-home-exit-dialog.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun library() = shoot("04-library", "Chrono Trigger") { LibraryScreen(null, null, {}, {}, {}, {}) }

    @Test fun libraryShelf() {
        val shelf = container.shelves.shelves.value.first()
        shoot("05-library-shelf", "Donkey Kong") { LibraryScreen(null, shelf.id, {}, {}, {}, {}) }
    }

    @Test fun collectionShelf() {
        val keys = runBlocking { container.library.library.first { it?.games?.isNotEmpty() == true }!!.games.take(6).map { it.key } }
        runBlocking { container.shelves.mirrorCollections("romm", mapOf("c7" to ("Couch Co-op" to keys))) }
        val shelf = runBlocking { container.shelves.all().first { it.name == "Couch Co-op" } }
        shoot("05-collection-shelf", "Couch Co-op") { LibraryScreen(null, shelf.id, {}, {}, {}, {}) }
    }

    @Test fun systemGames() = shoot("06-console-games", "Chrono Trigger") { LibraryScreen("snes", null, {}, {}, {}, {}) }

    @Test fun systemGamesPlayStation() {
        runBlocking { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.PlayStation) } }
        shoot("06-console-games-playstation", "Chrono Trigger") { LibraryScreen("snes", null, {}, {}, {}, {}) }
    }

    @Test fun systemGamesNintendo() {
        runBlocking { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.Nintendo) } }
        shoot("06-console-games-nintendo", "Chrono Trigger") { LibraryScreen("snes", null, {}, {}, {}, {}) }
    }

    /** Y opens the Shelves popup on a console's page. */
    @Test fun systemGamesShelves() {
        val pad = kotlinx.coroutines.flow.MutableSharedFlow<com.vincitikus.emulationstore.ui.components.PadButton>(extraBufferCapacity = 4)
        shoot("06-console-games-shelves-closed", "Chrono Trigger") {
            CompositionLocalProvider(com.vincitikus.emulationstore.ui.components.LocalPad provides pad) { LibraryScreen("snes", null, {}, {}, {}, {}) }
        }
        pad.tryEmit(com.vincitikus.emulationstore.ui.components.PadButton.X)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Create Shelf").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
        File(dir, "06-console-games-shelves.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The BIOS button on a console's page opens the list of its BIOS files, one in each state. */
    @Test fun systemGamesBios() {
        fun file(name: String, size: Long) = com.vincitikus.emulationstore.data.bios.BiosFile("romm", "psx", name, name, size)
        val files = listOf(file("scph1001.bin", 524_288), file("scph5501.bin", 524_288), file("scph7001.bin", 524_288), file("ps1_rom.bin", 4_089_584))
        runBlocking {
            container.bios.replace("romm", files)
            val onDevice = com.vincitikus.emulationstore.data.bios.BiosStorage.target(container.settings.current, "psx", files[0].fileName)
            onDevice.parentFile!!.mkdirs()
            onDevice.writeBytes(ByteArray(524_288))
            fun queued(file: com.vincitikus.emulationstore.data.bios.BiosFile, status: DownloadStatus, done: Long = 0, error: String? = null) =
                DownloadEntity(file.downloadKey, file.fileName, "psx", "PlayStation", null, "romm", file.remoteKey, file.fileName, "/tmp/b", false, false, status, done, file.sizeBytes, error = error)
            container.database.downloads().upsert(queued(files[1], DownloadStatus.Downloading, done = 200_000))
            container.database.downloads().upsert(queued(files[3], DownloadStatus.Failed, error = "The server took too long to answer."))
        }
        shoot("06-console-games-bios-closed", "Crash Bandicoot") { LibraryScreen("psx", null, {}, {}, {}, {}) }
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("BIOS Files")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("BIOS Files")).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Download All").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("2 missing files").assertExists()
        compose.onNodeWithText("512 KB · Installed").assertExists()
        compose.onNodeWithText("512 KB · Downloading 38%").assertExists()
        compose.onNodeWithText("512 KB · Missing").assertExists()
        compose.onNodeWithText("3.9 MB · The server took too long to answer.").assertExists()
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
        File(dir, "06-console-games-bios.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A console without BIOS files from any source has no BIOS button. */
    @Test fun systemGamesWithoutBiosHaveNoBiosButton() {
        shoot("06-console-games", "Chrono Trigger") { LibraryScreen("snes", null, {}, {}, {}, {}) }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("BIOS Files")).assertDoesNotExist()
    }

    @Test fun biosOffer() {
        val files = List(3) { com.vincitikus.emulationstore.data.bios.BiosFile("romm", "psx", "scph$it.bin", "$it") }
        compose.setContent {
            EmulationStoreTheme {
                com.vincitikus.emulationstore.ui.bios.BiosOfferDialog(com.vincitikus.emulationstore.ui.bios.BiosOffer("psx", "PlayStation", files), {}, {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Download BIOS Files Too?").assertExists()
        compose.onNodeWithText("PlayStation is missing 3 BIOS files on this device. Download them as well?").assertExists()
        compose.onNodeWithText("Not Now").assertExists()
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
        File(dir, "07-game-bios-offer.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun detail() = shoot("07-game", "OTHER VERSIONS") { GameDetailScreen(marioKey, {}, {}, {}) }

    @Test fun detailPlay() {
        val game = runBlocking { container.library.library.first { it?.games?.isNotEmpty() == true }!!.games.first { it.title == "Chrono Trigger" } }
        com.vincitikus.emulationstore.data.download.RomStorage.target(container.settings.current, game.system, game.fileName).apply { parentFile!!.mkdirs(); writeText("rom") }
        runBlocking { container.installed.refreshNow() }
        val hour = 3_600_000L
        container.playTimes.started(game.key, now = 1_798_250_000_000 - 3 * hour)
        container.playTimes.returned(now = 1_798_250_000_000 - hour / 3)
        listOf(2 to 1, 3 to 3, 9 to 1, 10 to 2, 16 to 1, 30 to 4, 31 to 1, 44 to 2).forEach { (daysAgo, hours) ->
            container.playTimes.started(game.key, now = System.currentTimeMillis() - daysAgo * 24 * hour)
            container.playTimes.returned(now = System.currentTimeMillis() - daysAgo * 24 * hour + hours * hour / 2)
        }
        shoot("07-game-play", "Play") { GameDetailScreen(game.key, {}, {}, {}) }
    }

    @Test fun playCalendar() {
        val hour = 3_600_000L
        val now = 1_798_200_000_000L
        val sittings = listOf(0 to 1, 1 to 3, 2 to 1, 6 to 5, 7 to 2, 9 to 1, 14 to 4, 15 to 1, 21 to 2, 30 to 6, 31 to 1, 37 to 3, 44 to 2, 58 to 1, 59 to 5, 72 to 2, 90 to 1)
            .map { (daysAgo, halves) -> com.vincitikus.emulationstore.data.library.PlaySession(now - daysAgo * 24 * hour, halves * hour / 2) }
        shoot("07-play-calendar", "Play Calendar") {
            androidx.compose.foundation.layout.Column(Modifier.padding(24.dp)) {
                androidx.compose.material3.Text("Play Calendar")
                com.vincitikus.emulationstore.ui.detail.PlayCalendar(sittings, Modifier.padding(top = 8.dp), now = now)
            }
        }
    }

    @Test fun downloads() = shoot("08-downloads", "Advance Wars") { DownloadsScreen({}, {}) }

    @Test fun downloadsPaused() {
        runBlocking {
            container.database.downloads().upsert(
                DownloadEntity("n64/mario kart 64 (europe).z64", "Mario Kart 64", "n64", "Nintendo 64", null, "romm", "3", "Mario Kart 64 (Europe).z64", "/tmp/z", false, false,
                    DownloadStatus.Paused, bytesDone = 4_100_000, bytesTotal = 7_000_000, createdAt = 3),
            )
        }
        shoot("08-downloads-paused", "Paused") { DownloadsScreen({}, {}) }
        compose.onNodeWithText("Pause All", useUnmergedTree = true).assertExists()
    }

    @Test fun retroSetup() = shoot("16-retro-setup", "Web API Key") { RetroSetupScreen {} }

    @Test fun detailAchievements() {
        runBlocking {
            container.retro.signIn("player", "key")
            withTimeout(10_000) { container.settings.settings.first { it.prefs.raUser == "Player" } }
        }
        shoot("07-game-achievements", "6 / 14") { GameDetailScreen(marioKey, {}, {}, {}) }
        // Give the badge pictures a moment to arrive.
        runCatching { compose.waitUntil(3_000) { false } }
        save("07-game-achievements")
    }

    @Test fun settingsCertificates() {
        shoot("10-settings-certificates", "ROM folder") { SettingsScreen({}, {}, {}, {}) }
        compose.onNodeWithText("Advanced").performClick()
        compose.waitForIdle()
        save("10-settings-advanced-new")
        compose.onNodeWithText("HTTPS Certificates").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add Server", useUnmergedTree = true).assertExists()
        save("10-settings-certificates")
    }

    @Test fun search() = shoot("09-search", "Type a game") { SearchScreen({}, {}) }

    @Test fun settings() = shoot("10-settings", "ROM folder") { SettingsScreen({}, {}, {}, {}) }

    @Test fun settingsAdvanced() {
        shoot("10-settings-advanced", "ROM folder") { SettingsScreen({}, {}, {}, {}) }
        compose.onNodeWithText("Advanced").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("View App Log").assertExists()
        compose.onNodeWithText("Export App Log").assertExists()
        compose.onNodeWithText("Clear App Log").assertExists()
        save("10-settings-advanced")
    }

    @Test fun appLogViewer() {
        val at = java.time.Instant.parse("2026-12-20T18:02:11.120Z")
        val log = com.vincitikus.emulationstore.data.util.AppLog
        val lines = (
            "==== 2026-12-20T18:02:10.901Z · App start · version 0.3.1-debug (4) · Android 15 (API 35) · Google Pixel 8\n" +
                log.format(com.vincitikus.emulationstore.data.util.LogLevel.Warning, "Exit", "An earlier run ended at 2026-12-20T17:52:40.310Z: CRASH (uncaught error in the app) · app was on screen · memory 212 MB", null, at) +
                log.format(com.vincitikus.emulationstore.data.util.LogLevel.Info, "App", "App ready", null, at) +
                log.format(com.vincitikus.emulationstore.data.util.LogLevel.Info, "Sync", "Sync started: 2 source(s)", null, at) +
                log.format(com.vincitikus.emulationstore.data.util.LogLevel.Warning, "Sync", "Source \"NAS\" (Smb) failed", java.io.IOException("Connection refused: smb://guest:pw@nas.local/roms"), at) +
                log.format(com.vincitikus.emulationstore.data.util.LogLevel.Error, "Download", "Download failed: \"Advance Wars (USA).gba\" (3.5 MB) after 5 retries", null, at)
            ).trimEnd().lines().take(16)
        compose.setContent {
            EmulationStoreTheme {
                CompositionLocalProvider(LocalContainer provides container) {
                    com.vincitikus.emulationstore.ui.settings.AppLogDialog(lines, {}, {}, {})
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("App Log").assertExists()
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "10-settings-app-log.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun sources() = shoot("11-sources", "Home RomM") { SourcesScreen({}, { _, _ -> }, {}) }

    @Test fun sourcesDuplicates() {
        shoot("11-sources-numbers", "Home RomM") { SourcesScreen({}, { _, _ -> }, {}) }
        compose.onNodeWithContentDescription("Find Duplicates").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("By order", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        save("11-sources-duplicates")
    }

    @Test fun selectGames() {
        shoot("06-console-select", "Chrono Trigger") { LibraryScreen("snes", null, {}, {}, {}, {}) }
        compose.onNodeWithContentDescription("Select Games").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Chrono Trigger").performClick()
        compose.onNodeWithText("Super Metroid").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 selected").assertExists()
        save("06-console-select")
    }

    @Test fun consoleFolder() {
        shoot("14-console-folder", "Super Nintendo") { ConsolesScreen {} }
        compose.onNodeWithText("Super Nintendo").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Games Folder").assertExists()
        compose.onNodeWithText("Updates And DLC Folder").assertExists()
        save("14-console-folder")
    }

    @Test fun biosPutInPlace() {
        val shared = java.io.File(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "shared")
        java.io.File(shared, "RetroArch/system").mkdirs()
        runBlocking {
            container.settings.updatePrefs { it.copy(biosRoot = "/storage/emulated/0/Emulation/bios") }
            container.settings.settings.first { it.prefs.biosRoot != null }
        }
        shootPopup("15-bios-install", "Install In RetroArch") {
            com.vincitikus.emulationstore.ui.bios.BiosPlaceDialog("ps2", shared) {}
        }
    }

    @Test fun gameUpdates() {
        fun file(id: Long, kind: com.vincitikus.emulationstore.data.extras.ExtraKind, name: String, size: Long) =
            com.vincitikus.emulationstore.data.extras.ExtraFile(kind, "romm", id, name, size, "switch", "Kart Racer [0100]", "Kart Racer", null)
        val update = com.vincitikus.emulationstore.data.extras.ExtraKind.Update
        val states = listOf(
            com.vincitikus.emulationstore.data.extras.ExtraStatus(file(1, update, "Kart Racer [v131072].nsp", 1_480_000_000), com.vincitikus.emulationstore.data.extras.ExtraState.Installed),
            com.vincitikus.emulationstore.data.extras.ExtraStatus(file(2, update, "Kart Racer [v196608].nsp", 1_520_000_000), com.vincitikus.emulationstore.data.extras.ExtraState.Missing),
            com.vincitikus.emulationstore.data.extras.ExtraStatus(file(3, update, "Kart Racer [v262144].nsp", 1_610_000_000), com.vincitikus.emulationstore.data.extras.ExtraState.Missing),
        )
        val settings = container.settings.current.let { it.copy(prefs = it.prefs.copy(romRoot = "/storage/emulated/0/Emulation/roms")) }
        shootPopup("07-game-updates", "Kart Racer [v196608]") {
            com.vincitikus.emulationstore.ui.detail.ExtrasDialog(update, states, settings, onDownload = {}) {}
        }
        compose.onNodeWithText("Kart Racer [v196608].nsp").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Download Selected", useUnmergedTree = true).assertExists()
        save("07-game-updates")
    }

    @Test fun emulatorsPage() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        fun installed(name: String, version: String) = org.robolectric.Shadows.shadowOf(context.packageManager)
            .installPackage(android.content.pm.PackageInfo().apply { packageName = name; versionName = version })
        installed("dev.eden.eden_emulator", "0.2.0")
        installed("me.magnum.melonds", "2.0.1")
        val latest = mapOf("Emulation-Store" to "v0.5.0", "eden" to "v0.2.1", "melonDS-android" to "2.0.1", "flycast" to "v2.6", "azahar" to "2125.1", "Cemu" to "0.4", "ARMSX3" to "1.9.10", "Vita3K-Android" to "v15")
        container.installer.feed = object : com.vincitikus.emulationstore.data.updates.ReleaseFeed(okhttp3.OkHttpClient()) {
            override suspend fun latest(source: com.vincitikus.emulationstore.data.updates.ReleaseSource, betas: Boolean) =
                com.vincitikus.emulationstore.data.updates.Release(latest.getValue(source.project), false, listOf(com.vincitikus.emulationstore.data.updates.ReleaseFile("app.apk", "https://example.invalid/app.apk", 1)))
        }
        shootPopup("16-emulators", "Latest v0.2.1") {
            com.vincitikus.emulationstore.ui.settings.EmulatorsDialog {}
        }
    }

    @Test fun unzipQuestion() {
        shootPopup("07-unzip-question", "Unpack PlayStation Games?") {
            com.vincitikus.emulationstore.ui.detail.UnzipQuestionDialog(
                "PlayStation",
                com.vincitikus.emulationstore.data.download.UnzipAdvice.Advice(true, com.vincitikus.emulationstore.data.download.UnzipAdvice.Reason.EmulatorNeedsFiles, "DuckStation"),
            ) {}
        }
    }

    @Test fun largeText() {
        compose.setContent {
            EmulationStoreTheme(textPercent = 130) {
                CompositionLocalProvider(LocalContainer provides container, LocalControllerConnected provides true, LocalControllerStyle provides ControllerStyle.Xbox) {
                    Box(Modifier.fillMaxSize().background(Neon.Night)) { SettingsScreen({}, {}, {}, {}) }
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Text Size").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        save("10-settings-large-text")
    }

    @Test fun sourceEdit() = shoot("12-add-smb", "Share name") { SourceEditScreen(null, SourceType.Smb, false, {}, {}) }

    @Test fun rommEdit() = shoot("13-edit-romm", "API Token") { SourceEditScreen("romm", SourceType.RomM, false, {}, {}) }

    @Test fun rommAdd() = shoot("13-add-romm", "Pairing Code") { SourceEditScreen(null, SourceType.RomM, false, {}, {}) }

    /** Each sign-in method shows only its own fields. */
    @Test fun rommSignInMethods() {
        fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
        shoot("13-add-romm", "Pairing Code") { SourceEditScreen(null, SourceType.RomM, false, {}, {}) }
        check(count("Pairing code") == 1 && count("Username") == 0 && count("Password") == 0 && count("API token") == 0)
        compose.onNodeWithText("Username & Password").performScrollTo().performClick()
        compose.waitForIdle()
        check(count("Pairing code") == 0 && count("Username") == 1 && count("Password") == 1 && count("API token") == 0)
        compose.onNodeWithText("Password").performScrollTo()
        save("13-add-romm-password")
        compose.onNodeWithText("API Token").performScrollTo().performClick()
        compose.waitForIdle()
        check(count("Pairing code") == 0 && count("Username") == 0 && count("Password") == 0 && count("API token") == 1)
        compose.onNodeWithText("API token").performScrollTo()
        save("13-add-romm-token")
    }

    /** The QR Code method: a scan button with a camera, a plain explanation without one. */
    @Test fun rommSignInQr() {
        fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
        val camera = androidx.compose.runtime.mutableStateOf(true)
        shoot("13-add-romm", "Pairing Code") {
            val has = camera.value
            androidx.compose.runtime.key(has) {
                CompositionLocalProvider(com.vincitikus.emulationstore.ui.setup.LocalCameraCheck provides { has }) {
                    SourceEditScreen(null, SourceType.RomM, false, {}, {})
                }
            }
        }
        compose.onNodeWithText("QR Code").performScrollTo().performClick()
        compose.waitForIdle()
        check(count("Scan QR Code") == 1 && count("This Device Has No Camera") == 0 && count("Pairing code") == 0)
        compose.onNodeWithText("Save").performScrollTo()
        save("13-add-romm-qr")
        camera.value = false
        compose.waitForIdle()
        compose.onNodeWithText("QR Code").performScrollTo().performClick()
        compose.waitForIdle()
        check(count("Scan QR Code") == 0 && count("This Device Has No Camera") == 1)
        compose.onNodeWithText("Save").performScrollTo()
        save("13-add-romm-qr-no-camera")
        camera.value = true
        compose.waitForIdle()
        // A pairing link (what the QR code holds) fills in the address and the code.
        compose.onNodeWithText("Address").performScrollTo().performTextInput("https://romm.example.com/pair?code=abcd1234")
        compose.waitForIdle()
        compose.onNodeWithText("QR Code").performScrollTo().performClick()
        compose.waitForIdle()
        check(count("Scan Again") == 1 && compose.onAllNodesWithText("ABCD-1234", substring = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Save").performScrollTo()
        save("13-add-romm-qr-scanned")
    }

    @Test fun consoles() = shoot("14-consoles", "Super Nintendo") { ConsolesScreen {} }

    @Test fun shelfEdit() {
        val shelf = container.shelves.shelves.value.first()
        shoot("15-shelf", "RULES") { ShelfEditScreen(shelf.id) {} }
    }

    /** A popup on its own, or the one a screen has just opened. */
    private fun shootPopup(name: String, waitFor: String, content: (@Composable () -> Unit)? = null) {
        // With a gamepad nothing is in touch mode, and the focused item shows its glow.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        if (content != null) compose.setContent {
            EmulationStoreTheme {
                CompositionLocalProvider(
                    LocalContainer provides container,
                    LocalControllerStyle provides container.settings.current.prefs.controllerStyle,
                    content = content,
                )
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText(waitFor, substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = compose.onAllNodes(androidx.compose.ui.test.isDialog()).onLast().captureToImage().asAndroidBitmap()
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A focused text field blinks its cursor for ever and the test would never see the screen settle. */
    @Composable private fun NoTextFocus(content: @Composable () -> Unit) =
        CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true, content = content)

    private fun inPopup(text: String) = androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())

    @Test fun popupConfirm() = shootPopup("20-popup-confirm", "Clear App Log") {
        com.vincitikus.emulationstore.ui.components.ConfirmDialog(
            "Clear App Log", "The app log and its crash reports will be removed.", "Clear", {}, {}, destructive = true,
        )
    }

    @Test fun popupChoice() = shootPopup("20-popup-choice", "Sort") {
        com.vincitikus.emulationstore.ui.components.ChoiceDialog(
            "Sort", listOf(1 to "Title", 2 to "Recently Added", 3 to "Release Date", 4 to "Size"), 2, {}, {},
        )
    }

    @Test fun popupTextInput() = shootPopup("20-popup-text-input", "New Shelf") {
        NoTextFocus {
            com.vincitikus.emulationstore.ui.components.TextInputDialog(
                "New Shelf", "Role-Playing Games", "Shelf Name", {}, {}, hint = "A shelf collects games by rules you set, or one by one from a game page.",
            )
        }
    }

    /** Reset App asks twice, the second time in stronger words; only then is anything erased. */
    @Test fun popupResetAsksTwice() {
        var reset = 0
        shoot("10-settings-advanced", "ROM folder") { SettingsScreen({}, {}, {}, { reset++ }) }
        compose.onNodeWithText("Advanced").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Reset App").performScrollTo().performClick()
        shootPopup("20-popup-reset-1", "setup starts again")
        compose.onAllNodes(inPopup("Reset App"))[1].performClick()
        shootPopup("20-popup-reset-2", "Are You Sure?")
        compose.onNodeWithText("Erase Everything").assertExists()
        check(reset == 0)
        check(container.settings.current.sources.isNotEmpty())
        // Back leaves everything as it was.
        compose.onNode(inPopup("Back")).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Are You Sure?").assertDoesNotExist()
        check(reset == 0 && container.settings.current.sources.isNotEmpty())
    }

    @Test fun popupConsole() {
        shoot("14-consoles", "Super Nintendo") { NoTextFocus { ConsolesScreen {} } }
        compose.onNodeWithText("Super Nintendo").performClick()
        shootPopup("20-popup-console", "Save")
    }

    @Test fun popupAddSource() {
        shoot("11-sources", "Home RomM") { SourcesScreen({}, { _, _ -> }, {}) }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Add Source")).performClick()
        shootPopup("20-popup-add-source", "Select")
    }

    @Test fun popupShelfRule() {
        val shelf = container.shelves.shelves.value.first()
        shoot("15-shelf", "RULES") { NoTextFocus { ShelfEditScreen(shelf.id) {} } }
        // The list is lazy, so on a small screen the row has to be scrolled into existence first.
        compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction()).performScrollToNode(androidx.compose.ui.test.hasText("Add Rule"))
        compose.onNodeWithText("Add Rule").performClick()
        shootPopup("20-popup-shelf-rule", "Save")
    }

    @Test fun popupFilter() {
        val pad = kotlinx.coroutines.flow.MutableSharedFlow<com.vincitikus.emulationstore.ui.components.PadButton>(extraBufferCapacity = 4)
        shoot("04-library", "Chrono Trigger") {
            CompositionLocalProvider(com.vincitikus.emulationstore.ui.components.LocalPad provides pad) { LibraryScreen(null, null, {}, {}, {}, {}) }
        }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Filter")).performClick()
        shootPopup("20-popup-filter", "Back")
    }
}
