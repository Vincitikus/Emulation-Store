package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.data.util.LogLevel
import com.vincitikus.emulationstore.data.util.RotatingLog
import com.vincitikus.emulationstore.data.util.redact
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant

class AppLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun stop() = AppLog.close()

    @Test fun rotationKeepsTheLogBounded() {
        val max = 4096L
        val log = RotatingLog(File(tmp.root, "error-log.txt"), max)
        repeat(2000) { log.append("line number $it of the log, padded to a fair length\n") }
        assertTrue(log.current.length() in 1..max)
        assertTrue(log.previous.length() in 1..max)
        assertEquals(setOf("error-log.txt", "error-log.1.txt"), tmp.root.list()!!.toSet())
        val text = log.read()
        assertTrue(text.length <= 2 * max)
        assertTrue(text.trimEnd().endsWith("line number 1999 of the log, padded to a fair length"))
        assertFalse(text.contains("line number 0 of"))
        // Oldest first across both files, with nothing lost in between.
        val numbers = text.lines().filter { it.isNotBlank() }.map { it.removePrefix("line number ").substringBefore(' ').toInt() }
        assertEquals((numbers.first()..1999).toList(), numbers)
    }

    @Test fun anEntryBiggerThanAFileKeepsItsEnd() {
        val log = RotatingLog(File(tmp.root, "error-log.txt"), 100)
        log.append("old\n")
        log.append("x".repeat(500) + "END\n")
        assertEquals(100L, log.current.length())
        assertTrue(log.read().endsWith("END\n"))
    }

    @Test fun tailCopyAndClear() {
        val log = RotatingLog(File(tmp.root, "error-log.txt"), 64)
        assertTrue(log.isEmpty())
        assertEquals(emptyList<String>(), log.tail(10))
        (1..9).forEach { log.append("entry $it ................\n") }
        assertEquals(listOf("entry 8 ................", "entry 9 ................"), log.tail(2))
        val copy = File(tmp.root, "out/all.txt")
        log.copyTo(copy)
        assertEquals(log.read(), copy.readText())
        log.clear()
        assertTrue(log.isEmpty())
        assertEquals("", log.read())
    }

    @Test fun redactionRemovesSecrets() {
        assertEquals("GET https://romm.example.com:8443/api/roms failed", redact("GET https://user:p%40ss@romm.example.com:8443/api/roms?token=abc123&limit=5#top failed"))
        assertEquals("ftp://nas.local/roms/snes", redact("ftp://player:hunter2@nas.local/roms/snes"))
        assertEquals("smb://192.168.1.10/share", redact("smb://guest@192.168.1.10/share"))
        assertEquals("Authorization: <hidden>", redact("Authorization: Bearer eyJhbGciOi.abc.def"))
        assertEquals("sent Bearer <hidden> to server", redact("sent Bearer rmm_0123456789abcdef to server"))
        assertEquals("Basic <hidden>", redact("Basic dXNlcjpwYXNzd29yZA=="))
        assertEquals("password=<hidden>, user=player", redact("password=hunter2, user=player"))
        assertEquals("""{"api_key":"<hidden>","name":"x"}""", redact("""{"api_key":"sk-123","name":"x"}"""))
        assertEquals("access_token: <hidden>", redact("access_token: abc.def"))
        assertEquals("pairing code: <hidden>", redact("pairing code: 482913"))
        assertEquals("Cookie: <hidden>\nnext line", redact("Cookie: session=abcdef; other=1\nnext line"))
        // Ordinary text is left alone.
        assertEquals("Download failed: \"Zelda (USA).zip\" (1.2 GB) HTTP 404", redact("Download failed: \"Zelda (USA).zip\" (1.2 GB) HTTP 404"))
    }

    @Test fun nothingSecretReachesTheFile() {
        val log = AppLog.open(tmp.root)
        AppLog.error("Net", "Sign in failed for http://admin:s3cret@10.0.0.2/api?token=tok123", IOException("unexpected end of stream on http://admin:s3cret@10.0.0.2/api/roms?pairing_code=998877"))
        AppLog.flush()
        val text = log.read()
        assertTrue(text.contains("http://10.0.0.2/api"))
        for (secret in listOf("s3cret", "admin:", "tok123", "998877")) assertFalse("$secret leaked", text.contains(secret))
    }

    @Test fun linesCarryTimeLevelTagAndMessage() {
        val at = Instant.parse("2026-12-20T17:52:40.274596Z")
        assertEquals("2026-12-20T17:52:40.274Z I/Sync: Sync started: 2 source(s)\n", AppLog.format(LogLevel.Info, "Sync", "Sync started: 2 source(s)", null, at))
        assertTrue(AppLog.format(LogLevel.Warning, "Download", "retry", null, at).contains(" W/Download: retry"))
    }

    @Test fun errorsRecordTheStackTraceInOrder() {
        val log = AppLog.open(tmp.root)
        AppLog.info("App", "first")
        AppLog.warn("Sync", "second")
        AppLog.error("QR scanner", "third", IllegalStateException("camera gone", IOException("root cause")))
        AppLog.flush()
        val lines = log.read().lines()
        assertTrue(lines[0].endsWith(" I/App: first"))
        assertTrue(lines[1].endsWith(" W/Sync: second"))
        assertTrue(lines[2].endsWith(" E/QR scanner: third"))
        assertEquals("    java.lang.IllegalStateException: camera gone", lines[3])
        assertTrue(lines.any { it.contains("at com.vincitikus.emulationstore.data.AppLogTest.errorsRecordTheStackTraceInOrder") })
        assertTrue(lines.any { it.trim() == "Caused by: java.io.IOException: root cause" })
    }

    @Test fun crashesAreWrittenAtOnce() {
        val log = AppLog.open(tmp.root)
        AppLog.writeNow(LogLevel.Error, "Crash", "CRASH on thread main", RuntimeException("boom"))
        // No flush: the entry is already there when writeNow returns.
        assertTrue(log.read().contains("E/Crash: CRASH on thread main\n    java.lang.RuntimeException: boom"))
    }

    @Test fun loggingBeforeTheLogIsOpenDoesNothing() {
        AppLog.close()
        AppLog.info("App", "nobody is listening")
        AppLog.flush()
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun exitReasonsReadAsPlainWords() {
        assertTrue(AppLog.exitReason(3).contains("low on memory"))
        assertTrue(AppLog.exitReason(4).startsWith("CRASH"))
        assertTrue(AppLog.exitReason(6).startsWith("ANR"))
        assertEquals("on screen", AppLog.importance(100))
        assertEquals("in the background (cached)", AppLog.importance(400))
    }
}
