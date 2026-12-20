package com.vincitikus.emulationstore.data.util

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

/** Keeps the last crashes in a small text file the user can export from Settings. */
object CrashLog {
    private const val MaxBytes = 256 * 1024

    fun file(context: Context): File = File(context.filesDir, "error-log.txt")

    /** Records uncaught exceptions, then lets the system handle the crash as usual. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, "Crash on thread ${thread.name}", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun write(context: Context, what: String, error: Throwable) {
        val log = file(context)
        if (log.length() > MaxBytes) log.writeText(log.readText().takeLast(MaxBytes / 2))
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
        log.appendText(
            "==== ${Instant.now()} · $what\n" +
                "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                "$trace\n",
        )
    }
}
