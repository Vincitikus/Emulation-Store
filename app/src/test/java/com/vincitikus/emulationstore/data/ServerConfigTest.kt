package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.romm.ServerAuth
import com.vincitikus.emulationstore.data.romm.ServerConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerConfigTest {
    @Test fun lanAddressesDefaultToHttp() {
        assertEquals("http://192.168.1.10:8080/", ServerConfig.normalizeUrl("192.168.1.10:8080/")!!.toString())
        assertEquals("http://romm.local/", ServerConfig.normalizeUrl("romm.local")!!.toString())
    }

    @Test fun publicHostsDefaultToHttps() {
        assertEquals("https://romm.example.com/", ServerConfig.normalizeUrl("romm.example.com")!!.toString())
    }

    @Test fun explicitSchemeIsKeptAndQueryDropped() {
        assertEquals("http://host:3000/romm", ServerConfig.normalizeUrl(" http://host:3000/romm/?x=1 ")!!.toString())
    }

    @Test fun rejectsEmbeddedCredentialsAndGarbage() {
        assertNull(ServerConfig.normalizeUrl("http://user:pass@host"))
        assertNull(ServerConfig.normalizeUrl(""))
    }

    @Test fun credentialsOnlyGoToTheServer() {
        val config = ServerConfig("http://10.0.0.2:8080/romm".toHttpUrl(), ServerAuth.Token("t"))
        assertTrue(config.owns("http://10.0.0.2:8080/romm/api/roms".toHttpUrl()))
        assertFalse(config.owns("http://10.0.0.2:9090/romm/api/roms".toHttpUrl()))
        assertFalse(config.owns("https://10.0.0.2:8080/romm/api".toHttpUrl()))
        assertFalse(config.owns("https://images.igdb.com/cover.jpg".toHttpUrl()))
    }

    @Test fun resolvesServerPathsAndKeepsAbsoluteUrls() {
        val config = ServerConfig("http://host:8080/".toHttpUrl(), ServerAuth.None)
        assertEquals("http://host:8080/assets/cover.png", config.resolve("/assets/cover.png"))
        assertEquals("https://cdn.example/x.jpg", config.resolve("https://cdn.example/x.jpg"))
        assertNull(config.resolve(""))
    }
}
