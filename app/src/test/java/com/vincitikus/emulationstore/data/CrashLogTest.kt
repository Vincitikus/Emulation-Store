package com.vincitikus.emulationstore.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.data.util.CrashLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CrashLogTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @After fun stop() {
        AppLog.clear(context)
        AppLog.close()
    }

    @Test fun writeRecordsWhereAndTheStackTrace() {
        CrashLog.write(context, "QR scanner", IllegalStateException("Available cameras: 0", IOException("no camera")))
        AppLog.flush()
        val file = CrashLog.file(context)
        assertEquals(context.getExternalFilesDir(null)!!.resolve("error-log.txt"), file)
        val text = file.readText()
        assertTrue(text, text.lines().first().endsWith(" E/QR scanner: IllegalStateException: Available cameras: 0"))
        assertTrue(text.contains("    java.lang.IllegalStateException: Available cameras: 0"))
        assertTrue(text.contains("CrashLogTest.writeRecordsWhereAndTheStackTrace"))
        assertTrue(text.contains("Caused by: java.io.IOException: no camera"))
    }

    @Test fun startWritesAHeaderAfterWhatOlderVersionsLeft() {
        context.filesDir.resolve("error-log.txt").writeText("==== 2026-12-20T17:52:40.274596Z · Crash on thread main\nold crash\n")
        AppLog.start(context)
        AppLog.info("App", "App ready")
        AppLog.flush()
        val lines = CrashLog.file(context).readLines()
        assertEquals("old crash", lines[1])
        assertTrue(lines[2], lines[2].startsWith("==== ") && lines[2].contains("· App start · version ") && lines[2].contains("Android ") && lines[2].contains("(API 35)"))
        assertTrue(lines.last().endsWith(" I/App: App ready"))
    }

    @Test fun exportJoinsBothFilesAndClearRemovesThem() {
        assertNull(AppLog.export(context))
        val log = AppLog.files(context)
        log.previous.writeText("older\n")
        log.current.writeText("newer\n")
        val out = AppLog.export(context)
        assertNotNull(out)
        assertEquals("older\nnewer\n", out!!.readText())
        AppLog.clear(context)
        assertFalse(log.current.exists() || log.previous.exists() || out.exists())
    }
}
