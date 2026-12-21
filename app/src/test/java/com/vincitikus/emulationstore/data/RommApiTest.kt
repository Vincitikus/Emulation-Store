package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.romm.PairingException
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.ServerAuth
import com.vincitikus.emulationstore.data.romm.ServerAuthInterceptor
import com.vincitikus.emulationstore.data.romm.ServerConfig
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class RommApiTest {
    private val server = MockWebServer()
    private var saved: ServerConfig? = null
    private lateinit var api: RommApi
    private lateinit var config: ServerConfig

    @Before fun setUp() {
        server.start()
        config = ServerConfig(server.url("/"), ServerAuth.Token("secret"))
        saved = config
        api = RommApi(OkHttpClient.Builder().addInterceptor(ServerAuthInterceptor({ listOfNotNull(saved) })).build())
    }

    @After fun tearDown() = server.close()

    private fun json(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())

    @Test fun platformsAreFilteredSortedAndAuthenticated() = runBlocking {
        json(
            """[{"id":2,"slug":"snes","fs_slug":"snes","name":"Super Nintendo","rom_count":10,"extra":true},
               {"id":1,"slug":"gba","fs_slug":"gba","name":"Game Boy Advance","rom_count":5},
               {"id":3,"slug":"empty","fs_slug":"empty","name":"Empty","rom_count":0}]""",
        )
        val platforms = api.platforms(config)
        assertEquals(listOf("gba", "snes"), platforms.map { it.slug })
        val request = server.takeRequest()
        assertEquals("/api/platforms", request.url.encodedPath)
        assertEquals("Bearer secret", request.headers["Authorization"])
    }

    @Test fun platformsCarryTheirFirmwareFiles() = runBlocking {
        json(
            """[{"id":4,"slug":"psx","fs_slug":"psx","name":"PlayStation","rom_count":3,"firmware_count":2,"firmware":[
               {"id":11,"platform_id":4,"file_name":"scph1001.bin","file_name_no_ext":"scph1001","file_extension":"bin","file_path":"bios/psx",
                "file_size_bytes":524288,"full_path":"bios/psx/scph1001.bin","is_verified":true,"crc_hash":"37157331",
                "md5_hash":"924e392ed05558ffdb115408c263dccf","sha1_hash":"10155d8d6e6e832d6ea66db9bc098321fb5e8ebf","missing_from_fs":false},
               {"id":12,"platform_id":4,"file_name":"gone.bin","file_size_bytes":null,"md5_hash":"","missing_from_fs":true}]},
               {"id":5,"slug":"snes","fs_slug":"snes","name":"Super Nintendo","rom_count":1}]""",
        )
        val platforms = api.platforms(config).associateBy { it.slug }
        val firmware = platforms.getValue("psx").firmware
        assertEquals(listOf("scph1001.bin", "gone.bin"), firmware.map { it.fileName })
        assertEquals(524288L, firmware[0].sizeBytes)
        assertEquals("924e392ed05558ffdb115408c263dccf", firmware[0].md5)
        assertEquals(false, firmware[0].missingFromFs)
        assertEquals(0L, firmware[1].sizeBytes)
        assertTrue(firmware[1].missingFromFs)
        assertTrue(platforms.getValue("snes").firmware.isEmpty())
    }

    @Test fun firmwareContentUrlNamesTheFile() {
        val url = api.firmwareUrl(config, "11", "PSX - SCPH 1001 [!].bin")
        assertEquals("/api/firmware/11/content/PSX%20-%20SCPH%201001%20[!].bin", url.encodedPath)
        assertEquals(listOf("api", "firmware", "11", "content", "PSX - SCPH 1001 [!].bin"), url.pathSegments)
    }

    @Test fun romsAreFetchedPageByPage() = runBlocking {
        val page1 = (1..RommApi.PageSize).joinToString(",") { """{"id":$it,"fs_name":"g$it.sfc"}""" }
        json("""{"items":[$page1],"total":${RommApi.PageSize + 1},"limit":500,"offset":0}""")
        json("""{"items":[{"id":9999,"fs_name":"last.sfc","name":"Last"}],"total":${RommApi.PageSize + 1}}""")
        val roms = api.romsForPlatform(config, 7)
        assertEquals(RommApi.PageSize + 1, roms.size)
        assertEquals("Last", roms.last().title)
        val first = server.takeRequest().url
        assertEquals("7", first.queryParameter("platform_ids"))
        assertEquals("0", first.queryParameter("offset"))
        assertEquals("500", server.takeRequest().url.queryParameter("offset"))
    }

    @Test fun parsesRomMetadata() = runBlocking {
        json(
            """{"total":1,"items":[{"id":5,"platform_id":2,"platform_slug":"nds","platform_fs_slug":"nds","platform_display_name":"Nintendo DS",
               "fs_name":"Layton.nds","fs_name_no_ext":"Layton","fs_size_bytes":134217728,"name":"Professor Layton",
               "summary":"Puzzles.","regions":["Europe"],"merged_screenshots":["/assets/s1.png"],
               "has_multiple_files":false,"files":[{"id":1,"file_name":"Layton.nds","file_size_bytes":134217728}],
               "metadatum":{"genres":["Puzzle"],"developers":["Level-5"],"publishers":["Nintendo"],
               "first_release_date":1171497600000,"average_rating":84.7},"siblings":[{"id":6,"fs_name_no_ext":"Layton (USA)"}]}]}""",
        )
        val rom = api.romsForPlatform(config, 2).single()
        assertEquals("Professor Layton", rom.title)
        assertEquals("Level-5", rom.developer)
        assertEquals("Nintendo", rom.publisher)
        assertEquals(2007, rom.releaseYear)
        assertEquals(1, rom.siblings.size)
        assertEquals(false, rom.isServedAsZip)
    }

    @Test fun folderRomsDownloadAsZip() {
        val rom = com.vincitikus.emulationstore.data.romm.Rom(id = 3, fsName = "Final Fantasy VII", hasMultipleFiles = true)
        val url = api.contentUrl(config, rom.id.toString(), rom.fsName, rom.isServedAsZip)
        assertEquals("/api/roms/3/content/Final%20Fantasy%20VII.zip", url.encodedPath)
    }

    @Test fun pairCodeExchangeSendsNoCredentials() = runBlocking {
        saved = null
        json("""{"id":1,"name":"Handheld","raw_token":"rmm_abc"}""")
        val token = api.exchangePairCode(server.url("/"), "abcd1234")
        assertEquals("rmm_abc", token.rawToken)
        val request = server.takeRequest()
        assertEquals("/api/client-tokens/exchange", request.url.encodedPath)
        assertEquals("""{"code":"ABCD-1234"}""", request.body?.utf8())
        assertNull(request.headers["Authorization"])
    }

    @Test fun errorsCarryServerDetail() = runBlocking {
        json("""{"detail":"Platform not found"}""", code = 404)
        try {
            api.platforms(ServerConfig(server.url("/"), ServerAuth.None))
            fail("expected RommException")
        } catch (e: RommException) {
            assertEquals(404, e.httpCode)
            assertEquals("Platform not found", e.message)
        }
    }

    @Test fun aRejectedPairingCodeSaysSo() = runBlocking {
        json("""{"detail":"Pairing code expired"}""", code = 404)
        json("""{"SYSTEM":{"VERSION":"4.8.1"}}""")
        try {
            api.exchangePairCode(server.url("/"), "AAAA-BBBB")
            fail("expected PairingException")
        } catch (e: PairingException) {
            assertEquals(null, e.serverVersion)
        }
    }

    @Test fun pairingWithAnOldServerNamesItsVersion() = runBlocking {
        json("""{"detail":"Not Found"}""", code = 404)
        json("""{"SYSTEM":{"VERSION":"4.6.1"}}""")
        try {
            api.exchangePairCode(server.url("/"), "AAAA-BBBB")
            fail("expected PairingException")
        } catch (e: PairingException) {
            assertEquals("4.6.1", e.serverVersion)
        }
    }

    @Test fun htmlPagesAreRejected() = runBlocking {
        server.enqueue(MockResponse.Builder().body("<!doctype html><html></html>").build())
        try {
            api.heartbeat(server.url("/"))
            fail("expected a SerializationException")
        } catch (_: kotlinx.serialization.SerializationException) {
        }
    }

    @Test fun insecureRequestsAreRefusedWhenTurnedOff() = runBlocking {
        val strict = RommApi(OkHttpClient.Builder().addInterceptor(ServerAuthInterceptor({ emptyList() }) { false }).build())
        try {
            strict.heartbeat(server.url("/"))
            fail("expected an IOException")
        } catch (e: java.io.IOException) {
            assertTrue(e.message!!.contains("Insecure"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun basicAuthHeader() = runBlocking {
        val basic = config.copy(auth = ServerAuth.Basic("player", "pw"))
        saved = basic
        json("[]")
        api.platforms(basic)
        assertEquals("Basic cGxheWVyOnB3", server.takeRequest().headers["Authorization"])
    }
}
