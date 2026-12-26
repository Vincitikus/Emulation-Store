package com.vincitikus.emulationstore.data

import androidx.test.core.app.ApplicationProvider
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.ra.RetroAccountException
import com.vincitikus.emulationstore.data.settings.SecretCodec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** RetroAchievements, played by a local server that answers in the shapes the site documents. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class RetroAchievementsTest {
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private lateinit var container: AppContainer

    private object Reversed : SecretCodec {
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(encoded: String): String? = encoded.reversed()
    }

    private val game = """{"ID":228,"Title":"Super Mario World","NumAchievements":3,"NumAwardedToUser":1,"UserCompletion":"33.33%",
        "Achievements":{
          "9":{"ID":9,"Title":"Later","Description":"Finish the game","Points":25,"BadgeName":"00009","DisplayOrder":3},
          "4":{"ID":4,"Title":"First Steps","Description":"Clear the first level","Points":"5","BadgeName":"00004","DisplayOrder":1},
          "7":{"ID":7,"Title":"Secret","Description":"Find a secret exit","Points":10,"BadgeName":"00007","DisplayOrder":2,
               "DateEarned":"2026-01-02 10:00:00"}}}"""

    @Before fun setUp() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.url
                asked += url.encodedPath + "?" + url.query
                // The site's key travels in the address; nothing else of the app's may.
                if (request.headers["Authorization"] != null) return MockResponse.Builder().code(500).build()
                if (url.queryParameter("y") != "key123") return MockResponse.Builder().code(401).body("""{"message":"Unauthenticated."}""").build()
                return when {
                    url.encodedPath == "/API/API_GetUserProfile.php" -> MockResponse.Builder().body("""{"User":"Player","ULID":"0","TotalPoints":10}""").build()
                    url.queryParameter("g") == "228" -> MockResponse.Builder().body(game).build()
                    url.queryParameter("g") == "5" -> MockResponse.Builder().body("""{"ID":5,"Title":"Bare","NumAchievements":0,"Achievements":[]}""").build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        container = AppContainer(ApplicationProvider.getApplicationContext(), Reversed, retroSite = server.url("/").toString(), retroMedia = "https://media.example/Badge/")
        container.settings.updatePrefs { it.copy(raUser = "", raKeySealed = "", raAsked = false) }
        withTimeout(10_000) { container.settings.settings.first { it.prefs.raUser.isEmpty() && !it.prefs.raAsked } }
        Unit
    }

    @After fun tearDown() = server.close()

    private suspend fun awaitUser(user: String) = withTimeout(10_000) { container.settings.settings.first { it.prefs.raUser == user } }

    @Test fun aWrongKeyIsRefusedAndNothingIsSaved() = runBlocking {
        assertThrows(RetroAccountException::class.java) { runBlocking { container.retro.signIn("player", "nope") } }
        assertFalse(container.retro.signedIn)
        // Without an account nothing is asked of the site.
        asked.clear()
        assertNull(container.retro.achievements(228))
        assertTrue(asked.isEmpty())
    }

    @Test fun anAccountShowsAGamesBadgesEarnedOnesFirst() = runBlocking {
        container.retro.signIn(" player ", "key123")
        awaitUser("Player")
        assertTrue(container.retro.signedIn && container.settings.current.prefs.raAsked)
        // The key is sealed where it is stored.
        assertEquals("321yek", container.settings.current.prefs.raKeySealed)

        val found = container.retro.achievements(228)!!
        assertEquals(listOf("Secret", "First Steps", "Later"), found.achievements.map { it.title })
        assertEquals(1, found.earned)
        assertEquals(3, found.total)
        assertEquals(5, found.achievements[1].points)
        assertEquals("https://media.example/Badge/00007.png", found.achievements[0].badgeUrl)
        assertEquals("https://media.example/Badge/00004_lock.png", found.achievements[1].lockedBadgeUrl)

        // A second look within a few minutes does not ask the site again.
        asked.clear()
        container.retro.achievements(228)
        assertTrue(asked.isEmpty())
        // A game without achievements sends a list instead of a map.
        assertEquals(0, container.retro.achievements(5)!!.total)

        // The key never leaves in an exported config, with or without passwords.
        assertFalse("321yek" in container.backup.export(withSecrets = true))

        container.retro.signOut()
        awaitUser("")
        assertFalse(container.retro.signedIn)
        assertNull(container.retro.achievements(228))
    }
}
