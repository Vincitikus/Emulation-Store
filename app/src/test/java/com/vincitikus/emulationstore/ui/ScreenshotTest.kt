package com.vincitikus.emulationstore.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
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
@Config(sdk = [35], qualifiers = "w960dp-h540dp-xhdpi", application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var container: AppContainer
    private val marioKey = GameEntity.keyOf("snes", "Super Mario World (USA).sfc")

    private object PlainText : SecretCodec {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encoded: String): String? = encoded
    }

    @Before fun seed() = runBlocking {
        container = AppContainer(ApplicationProvider.getApplicationContext(), PlainText)
        container.settings.updateSources {
            listOf(
                Source("romm", "Home RomM", SourceType.RomM, endpoints = listOf("http://192.168.1.20:8080", "https://romm.example.com"), auth = SourceAuth(token = "t")),
                Source("nas", "NAS", SourceType.Smb, endpoints = listOf("nas.local"), share = "roms", priority = 1),
            )
        }
        container.settings.updatePrefs { it.copy(onboarded = true, controllerStyle = ControllerStyle.Xbox, homeLayout = HomeLayout.Carousel) }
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
                            genres = listOf("Platform", "Adventure"), developer = "Nintendo EAD", publisher = "Nintendo", players = "1-2", rating = 92.0,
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

    @Test fun onboarding() = shoot("01-onboarding", "Welcome") { OnboardingScreen({ _, _ -> }, {}) }

    @Test fun onboardingNintendo() {
        runBlocking { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.Nintendo) } }
        shoot("01-onboarding-nintendo", "Welcome") { OnboardingScreen({ _, _ -> }, {}) }
    }

    @Test fun onboardingPlayStation() {
        runBlocking { container.settings.updatePrefs { it.copy(controllerStyle = ControllerStyle.PlayStation) } }
        shoot("01-onboarding-playstation", "Welcome") { OnboardingScreen({ _, _ -> }, {}) }
    }

    @Test fun homeCarousel() = shoot("02-home-carousel", "LIBRARY") { HomeScreen({}, {}, {}, {}, {}, {}) }

    @Test fun homeGrid() {
        runBlocking { container.settings.updatePrefs { it.copy(homeLayout = HomeLayout.Grid) } }
        shoot("03-home-grid", "Super Nintendo") { HomeScreen({}, {}, {}, {}, {}, {}) }
    }

    @Test fun library() = shoot("04-library", "Chrono Trigger") { LibraryScreen(null, null, {}, {}, {}, {}) }

    @Test fun libraryShelf() {
        val shelf = container.shelves.shelves.value.first()
        shoot("05-library-shelf", "Donkey Kong") { LibraryScreen(null, shelf.id, {}, {}, {}, {}) }
    }

    @Test fun systemGames() = shoot("06-console-games", "Chrono Trigger") { LibraryScreen("snes", null, {}, {}, {}, {}) }

    @Test fun detail() = shoot("07-game", "OTHER VERSIONS") { GameDetailScreen(marioKey, {}, {}, {}) }

    @Test fun downloads() = shoot("08-downloads", "Advance Wars") { DownloadsScreen({}, {}) }

    @Test fun search() = shoot("09-search", "Type a game") { SearchScreen({}, {}) }

    @Test fun settings() = shoot("10-settings", "ROM folder") { SettingsScreen({}, {}, {}, {}) }

    @Test fun sources() = shoot("11-sources", "Home RomM") { SourcesScreen({}, { _, _ -> }, {}) }

    @Test fun sourceEdit() = shoot("12-add-smb", "Share name") { SourceEditScreen(null, SourceType.Smb, false, {}, {}) }

    @Test fun rommEdit() = shoot("13-edit-romm", "Pairing code") { SourceEditScreen("romm", SourceType.RomM, false, {}, {}) }

    @Test fun consoles() = shoot("14-consoles", "Super Nintendo") { ConsolesScreen {} }

    @Test fun shelfEdit() {
        val shelf = container.shelves.shelves.value.first()
        shoot("15-shelf", "RULES") { ShelfEditScreen(shelf.id) {} }
    }
}
