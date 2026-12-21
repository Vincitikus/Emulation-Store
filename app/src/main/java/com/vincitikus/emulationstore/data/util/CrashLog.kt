package com.vincitikus.emulationstore.data.util

import android.content.Context
import java.io.File

/** Records crashes and caught failures in the app log ([AppLog]), which Settings shows and exports. */
object CrashLog {
    /** The newest log file. The one before it sits next to it; see [RotatingLog]. */
    fun file(context: Context): File = AppLog.files(context).current

    /** Records uncaught exceptions, then lets the system handle the crash as usual. */
    fun install(context: Context) {
        val app = context.applicationContext
        AppLog.files(app)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Written on this thread: the process ends as soon as the handlers return.
            runCatching { AppLog.writeNow(LogLevel.Error, "Crash", "CRASH on thread ${thread.name}", error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Records a failure that was caught at [where], with its stack trace. Returns at once. */
    fun write(context: Context, where: String, error: Throwable) {
        AppLog.files(context)
        AppLog.error(where, error.javaClass.simpleName + (error.message?.let { ": $it" } ?: ""), error)
    }
}
