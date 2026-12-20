package com.vincitikus.emulationstore.data

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
import com.vincitikus.emulationstore.data.library.FolderScanner
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.RommException
import com.vincitikus.emulationstore.data.romm.ServerAuthInterceptor
import com.vincitikus.emulationstore.data.source.EndpointSelector
import com.vincitikus.emulationstore.data.source.FileSource
import com.vincitikus.emulationstore.data.source.ShareNotFoundException
import com.vincitikus.emulationstore.data.source.SourceGateway
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Runs the folder sources against real servers. Skipped unless these are set:
 *
 * - `LIVE_ROOT`: a local copy of what the servers share, to compare against
 * - `LIVE_WEB`: base URL of a directory-listing web server serving it
 * - `LIVE_WEB_LOGIN`: base URL of one that asks for `LIVE_USER` / `LIVE_PASSWORD` and has it under `roms/`
 * - `LIVE_FTP`: `host:port` of an FTP server (user `LIVE_USER` / `LIVE_PASSWORD`, also anonymous) whose `roms` folder is it
 * - `LIVE_SMB`: `host:port` of an SMB server sharing it as `LIVE_SMB_SHARE` (default `roms`) for the same user
 * - `LIVE_SMB_GUEST`: `host:port` of an SMB server sharing it as `roms` without a login
 */
class SourcesLiveTest {
    private val root = System.getenv("LIVE_ROOT")?.let(::File)
    private val user = System.getenv("LIVE_USER").orEmpty()
    private val password = System.getenv("LIVE_PASSWORD").orEmpty()
    private val gateway = OkHttpClient.Builder().addInterceptor(ServerAuthInterceptor({ emptyList() })).build().let { SourceGateway(it, EndpointSelector(it)) { 10 } }

    private fun source(type: SourceType, env: String, auth: SourceAuth = SourceAuth(), path: String = "", share: String? = null): Source {
        val endpoint = System.getenv(env)
        assumeTrue("$env not set", endpoint != null && root != null)
        return Source(id = env, name = env, type = type, endpoints = listOf(endpoint!!), share = share, path = path, auth = auth)
    }

    private fun web() = source(SourceType.Web, "LIVE_WEB")
    private fun webLogin(auth: SourceAuth) = source(SourceType.Web, "LIVE_WEB_LOGIN", auth, path = "roms")
    private fun ftp(auth: SourceAuth = SourceAuth(username = user, password = password)) = source(SourceType.Ftp, "LIVE_FTP", auth, path = "roms")
    private fun smb(auth: SourceAuth = SourceAuth(username = user, password = password), share: String = System.getenv("LIVE_SMB_SHARE") ?: "roms", path: String = "") =
        source(SourceType.Smb, "LIVE_SMB", auth, path, share)
    private fun smbGuest(auth: SourceAuth) = source(SourceType.Smb, "LIVE_SMB_GUEST", auth, share = "roms")

    private fun <T> open(source: Source, block: (FileSource) -> T): T = runBlocking { gateway.withFiles(source, block) }

    private fun FileSource.read(path: String, offset: Long = 0): ByteArray = open(path, offset).use { stream ->
        assertTrue("resume not honoured for $path", stream.resumed)
        stream.input.readBytes()
    }

    /** The whole walk the app does: match folders to consoles, find the games, download each one. */
    private fun exercise(source: Source) = open(source) { files ->
        val local = root!!
        val mappings = gateway.mappings(source, files)
        assertEquals(mapOf("snes" to "snes", "psx" to "psx", "genesis" to "Mega Drive", "gba" to "gba"), mappings)

        val snes = FolderScanner.scan(files, "snes")
        assertEquals(
            setOf("Super Mario World (USA).sfc", "Pokémon & Friends #1 100% [!].sfc", "Chrono Trigger (USA).zip", "Big Game (USA).sfc"),
            snes.map { it.name }.toSet(),
        )
        val psx = FolderScanner.scan(files, "psx").associateBy { it.name }
        assertEquals(setOf("Final Fantasy VII (USA)", "Crash Bandicoot (Europe).chd"), psx.keys)
        assertTrue(psx.getValue("Final Fantasy VII (USA)").isDirectory)
        assertEquals("psx/Crash Bandicoot (Europe)/Crash Bandicoot (Europe).chd", psx.getValue("Crash Bandicoot (Europe).chd").path)
        assertEquals(listOf("Sonic the Hedgehog 2 (World).md"), FolderScanner.scan(files, "Mega Drive").map { it.name })

        // Every single-file game arrives byte for byte, whatever is in its name.
        for (game in snes + psx.values.filter { !it.isDirectory }) {
            val expected = File(local, game.path).readBytes()
            assertArrayEquals(game.path, expected, files.read(game.path))
            if (source.type != SourceType.Web) assertEquals(game.path, expected.size.toLong(), game.size)
        }

        // A multi-file game is listed and copied file by file.
        val disc = files.list(psx.getValue("Final Fantasy VII (USA)").path)
        assertEquals(3, disc.size)
        disc.forEach { assertArrayEquals(it.path, File(local, it.path).readBytes(), files.read(it.path)) }

        // An interrupted download carries on from where it stopped, and the size is known up front.
        val big = "snes/Big Game (USA).sfc"
        val expected = File(local, big).readBytes()
        val half = expected.size / 2L
        files.open(big, half).use { stream ->
            assertTrue(stream.resumed)
            assertEquals(expected.size.toLong(), stream.totalBytes)
            assertArrayEquals(expected.copyOfRange(half.toInt(), expected.size), stream.input.readBytes())
        }
        // Stopping part-way must not break the next transfer on the same connection.
        files.open(big, 0).use { it.input.read(ByteArray(1000)) }
        assertArrayEquals(expected, files.read(big))

        try {
            files.open("snes/Nope.sfc", 0).close()
            fail("A missing file opened")
        } catch (expectedError: Exception) {
            // Any clear failure will do; each source words it differently.
        }
        assertEquals(source.type.name, 4, runBlocking { gateway.test(source) }.coerceAtMost(4))
    }

    @Test fun webFolders() = exercise(web())

    @Test fun webFoldersWithLogin() = exercise(webLogin(SourceAuth(username = user, password = password)))

    @Test fun webWrongPasswordIsRefused() {
        val source = webLogin(SourceAuth(username = user, password = "wrong"))
        val error = runCatching { open(source) { it.list("") } }.exceptionOrNull()
        assertEquals(401, (error as? RommException)?.httpCode)
    }

    @Test fun ftpWithLogin() = exercise(ftp())

    @Test fun ftpAnonymous() = exercise(ftp(SourceAuth()))

    @Test fun ftpWrongPasswordIsRefused() {
        val source = ftp(SourceAuth(username = user, password = "wrong"))
        val error = runCatching { open(source) { it.list("") } }.exceptionOrNull()
        assertTrue(error.toString(), error is IOException && error.message!!.contains("sign-in", ignoreCase = true))
    }

    @Test fun ftpMissingFolderIsReported() {
        val source = ftp().copy(path = "nowhere")
        val error = runCatching { open(source) { it.list("") } }.exceptionOrNull()
        assertTrue(error.toString(), error is FileNotFoundException)
    }

    @Test fun smbWithLogin() = exercise(smb())

    @Test fun smbSubfolderAsRoot() = open(smb(path = "psx")) { files ->
        assertEquals(setOf("Final Fantasy VII (USA)", "Crash Bandicoot (Europe)"), files.list("").filter { !it.name.startsWith(".") }.map { it.name }.toSet())
    }

    @Test fun smbGuestWithNoUser() = exercise(smbGuest(SourceAuth()))

    @Test fun smbGuestByName() = exercise(smbGuest(SourceAuth(username = "Guest")))

    private fun smbStatus(source: Source): NtStatus? =
        (runCatching { open(source) { it.list("") } }.exceptionOrNull() as? SMBApiException)?.status

    @Test fun smbWrongPasswordIsRefused() =
        assertEquals(NtStatus.STATUS_LOGON_FAILURE, smbStatus(smb(SourceAuth(username = user, password = "wrong"))))

    @Test fun smbMissingShareIsReported() {
        val source = smb(share = "nothere")
        val error = runCatching { open(source) { it.list("") } }.exceptionOrNull()
        assertTrue(error.toString(), error is ShareNotFoundException)
    }

    @Test fun smbMissingFolderIsReported() {
        val status = smbStatus(smb(path = "nowhere"))
        assertTrue("$status", status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND || status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND || status == NtStatus.STATUS_NO_SUCH_FILE)
    }

    @Test fun nothingListensIsReportedQuickly() {
        val started = System.currentTimeMillis()
        val dead = smb().copy(endpoints = listOf("127.0.0.1:9"))
        assertFalse(runCatching { open(dead) { it.list("") } }.isSuccess)
        assertTrue(System.currentTimeMillis() - started < 15_000)
    }
}
