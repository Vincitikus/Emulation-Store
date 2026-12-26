package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.updates.Release
import com.vincitikus.emulationstore.data.updates.ReleaseFeed
import com.vincitikus.emulationstore.data.updates.ReleaseFile
import com.vincitikus.emulationstore.data.updates.ReleaseSource
import com.vincitikus.emulationstore.data.updates.Versions
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val answer = """[
        {"tag_name":"v0.6.0-beta1","prerelease":true,"draft":false,"assets":[{"name":"App-0.6.0-beta1.apk","size":9,"browser_download_url":"https://example.invalid/b.apk"}]},
        {"tag_name":"v0.5.1","prerelease":false,"draft":true,"assets":[{"name":"App-0.5.1.apk","size":9,"browser_download_url":"https://example.invalid/d.apk"}]},
        {"tag_name":"v0.5.0-source","prerelease":false,"draft":false,"assets":[{"name":"source.zip","size":9,"browser_download_url":"https://example.invalid/s.zip"}]},
        {"tag_name":"v0.5.0","prerelease":false,"draft":false,"assets":[{"name":"notes.txt","size":1,"browser_download_url":"https://example.invalid/n"},{"name":"App-0.5.0.apk","size":7,"browser_download_url":"https://example.invalid/a.apk"}]}
    ]"""

    @Test fun laterVersionsAreToldFromEarlierOnes() {
        assertTrue(Versions.isNewer("v0.10.0", "0.9.4"))
        assertTrue(Versions.isNewer("0.5.1", "0.5"))
        assertFalse(Versions.isNewer("v0.5.0", "0.5.0"))
        assertFalse(Versions.isNewer("0.4.9", "0.5.0"))
        assertTrue(Versions.isNewer("nightly-b", "nightly-a"))
        assertFalse(Versions.isNewer("nightly", "nightly"))
    }

    @Test fun projectAddressesAreReadInTheFormsPeopleTypeThem() {
        assertEquals(ReleaseSource("owner", "project"), ReleaseSource.parse("owner/project"))
        assertEquals(ReleaseSource("owner", "project"), ReleaseSource.parse(" https://github.com/owner/project/releases/ "))
        assertEquals(ReleaseSource("owner", "project"), ReleaseSource.parse("github.com/owner/project.git"))
        assertEquals(ReleaseSource("team", "emu", "https://git.example.org"), ReleaseSource.parse("https://git.example.org/team/emu"))
        assertNull(ReleaseSource.parse("just words"))
        assertNull(ReleaseSource.parse("https://github.com/owner"))
        assertTrue(ReleaseSource("team", "emu", "https://git.example.org").address.startsWith("https://git.example.org/api/v1/repos/team/emu/releases"))
    }

    @Test fun testVersionsDraftsAndReleasesWithoutAnInstallerAreLeftOut() {
        val feed = ReleaseFeed(OkHttpClient())
        val stable = feed.parse(answer, betas = false)!!
        assertEquals("v0.5.0", stable.tag)
        assertEquals(listOf("App-0.5.0.apk"), stable.files.map { it.name })
        assertEquals("v0.6.0-beta1", feed.parse(answer, betas = true)!!.tag)
        assertNull(feed.parse("[]", betas = true))
        assertNull(feed.parse("""{"message":"Not Found"}""", betas = true))
    }

    @Test fun theSiteIsAskedAndAnErrorIsNotTakenForNoRelease() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body(answer).build())
            server.enqueue(MockResponse.Builder().code(403).build())
            server.start()
            val source = ReleaseSource("team", "emu", server.url("/").toString())
            val feed = ReleaseFeed(OkHttpClient())
            assertEquals("v0.5.0", feed.latest(source, betas = false)!!.tag)
            assertEquals("/api/v1/repos/team/emu/releases?limit=10", server.takeRequest().url.let { it.encodedPath + "?" + it.encodedQuery })
            assertTrue(runCatching { feed.latest(source, betas = false) }.isFailure)
        }
    }

    @Test fun theInstallerForAHandheldIsChosenAndADoubtIsLeftToThePerson() {
        fun release(vararg names: String) = Release("v1", false, names.map { ReleaseFile(it, "https://example.invalid/$it", 1) })
        assertEquals("only.apk", release("only.apk").installer()!!.name)
        assertEquals("emu-arm64-v8a.apk", release("emu-x86_64.apk", "emu-arm64-v8a.apk", "emu-armeabi-v7a.apk").installer()!!.name)
        // Three that would all run: the person picks, and the pick is found again in the next version.
        val eden = release("Eden-Android-v0.2.1-chromeos.apk", "Eden-Android-v0.2.1-legacy.apk", "Eden-Android-v0.2.1-optimized.apk", "Eden-Android-v0.2.1-standard.apk")
        assertNull(eden.installer())
        val kind = Release.kindOf("Eden-Android-v0.2.0-optimized.apk")
        assertEquals("Eden-Android-v0.2.1-optimized.apk", eden.installer(kind)!!.name)
    }
}
