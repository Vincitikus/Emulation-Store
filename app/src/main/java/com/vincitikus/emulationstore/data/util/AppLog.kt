package com.vincitikus.emulationstore.data.util

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class LogLevel(val letter: Char) { Info('I'), Warning('W'), Error('E') }

/**
 * The app's own log: what it did and what went wrong, kept in a small file the user can read and
 * share from Settings. Lines are written on a background thread, so logging never holds up the
 * screen; only a crash is written at once, because the process is about to end.
 *
 * Everything passes through [redact] first, so sign-in details never reach the file.
 */
object AppLog {
    const val FileName = "error-log.txt"
    private const val ExportName = "emulation-store-log.txt"
    private const val Prefs = "app-log"
    private const val LastExitKey = "last_exit_at"
    private const val MaxExitsShown = 5

    @Volatile private var log: RotatingLog? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "app-log").apply { isDaemon = true }
    }

    /** Sends the log to the files in [dir]. Called once per process; tests call it with their own folder. */
    fun open(dir: File, maxBytes: Long = RotatingLog.DefaultMaxBytes): RotatingLog =
        RotatingLog(File(dir, FileName), maxBytes).also { log = it }

    fun files(context: Context): RotatingLog = log ?: synchronized(this) { log ?: open(folder(context.applicationContext)) }

    /**
     * The log lives in the app's own folder on shared storage (Android/data), where a file
     * manager or a computer can read it without the app's help; inside the app when that
     * storage is missing.
     */
    private fun folder(app: Context): File {
        val shared = runCatching { app.getExternalFilesDir(null)?.takeIf { it.isDirectory || it.mkdirs() } }.getOrNull()
            ?: return app.filesDir
        // Carry over what an earlier version wrote inside the app.
        val old = File(app.filesDir, FileName)
        val new = File(shared, FileName)
        if (old.isFile && !new.exists()) runCatching { old.copyTo(new); old.delete() }
        return shared
    }

    /** Stops logging until [open] is called again. For tests. */
    fun close() {
        flush()
        log = null
    }

    fun info(tag: String, message: String) = post(LogLevel.Info, tag, message, null)

    fun warn(tag: String, message: String, error: Throwable? = null) = post(LogLevel.Warning, tag, message, error)

    fun error(tag: String, message: String, error: Throwable? = null) = post(LogLevel.Error, tag, message, error)

    /** Writes on the calling thread. Only for the moment before the process dies. */
    fun writeNow(level: LogLevel, tag: String, message: String, error: Throwable?) {
        val target = log ?: return
        runCatching { target.append(format(level, tag, message, error, Instant.now())) }
    }

    /** Waits until everything logged so far is in the file. */
    fun flush() {
        runCatching { worker.submit {}.get(5, TimeUnit.SECONDS) }
    }

    private fun post(level: LogLevel, tag: String, message: String, error: Throwable?) {
        val target = log ?: return
        val at = Instant.now()
        runCatching {
            worker.execute {
                runCatching {
                    val text = format(level, tag, message, error, at)
                    target.append(text)
                    echo(level, tag, text)
                }
            }
        }
    }

    /** One entry: `time level/tag: message`, then the stack trace when there is an error. */
    fun format(level: LogLevel, tag: String, message: String, error: Throwable?, at: Instant): String {
        val line = "${at.truncatedTo(ChronoUnit.MILLIS)} ${level.letter}/$tag: ${redact(message)}\n"
        if (error == null) return line
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        return line + redact(trace).trimEnd('\n').prependIndent("    ") + "\n"
    }

    private fun echo(level: LogLevel, tag: String, text: String) {
        runCatching {
            val priority = when (level) { LogLevel.Info -> Log.INFO; LogLevel.Warning -> Log.WARN; LogLevel.Error -> Log.ERROR }
            Log.println(priority, "EmuStore/$tag", text.trimEnd('\n'))
        }
    }

    /**
     * Starts the log for this run: a header with the app and device, then why the app's earlier
     * runs ended (closed by the system for memory, not responding, swiped away…), which is the
     * only place those endings can be seen, since nothing in the app runs when they happen.
     */
    fun start(context: Context) {
        val app = context.applicationContext
        val target = files(app)
        val at = Instant.now()
        worker.execute {
            runCatching { target.append(header(app, at)) }
            runCatching { logEarlierExits(app) }
        }
    }

    private fun header(context: Context, at: Instant): String {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val code = info?.let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() }
        return "==== ${at.truncatedTo(ChronoUnit.MILLIS)} · App start · version ${info?.versionName ?: "?"} (${code ?: "?"}) · " +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n"
    }

    private fun logEarlierExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val manager = context.getSystemService(ActivityManager::class.java) ?: return
        val prefs = context.getSharedPreferences(Prefs, Context.MODE_PRIVATE)
        val since = prefs.getLong(LastExitKey, 0L)
        val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, 16)
            .filter { it.timestamp > since }
            .sortedBy { it.timestamp }
            .takeLast(MaxExitsShown)
        if (exits.isEmpty()) return
        val target = log ?: return
        for (exit in exits) {
            val level = if (exit.reason in AbnormalExits) LogLevel.Warning else LogLevel.Info
            target.append(format(level, "Exit", describeExit(exit), null, Instant.now()))
        }
        prefs.edit().putLong(LastExitKey, exits.last().timestamp).apply()
    }

    private val AbnormalExits = setOf(
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_SIGNALED,
    )

    private fun describeExit(exit: ApplicationExitInfo): String = buildString {
        append("An earlier run ended at ").append(Instant.ofEpochMilli(exit.timestamp)).append(": ")
        append(exitReason(exit.reason, exit.status))
        exit.description?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        append(" · app was ").append(importance(exit.importance))
        if (exit.rss > 0) append(" · memory ").append(exit.rss / 1024).append(" MB")
    }

    /** Plain words for [ApplicationExitInfo.getReason]. */
    fun exitReason(reason: Int, status: Int = 0): String = when (reason) {
        1 -> "the app closed itself (exit code $status)"
        2 -> "killed by signal $status"
        3 -> "closed by the system: the device was low on memory"
        4 -> "CRASH (uncaught error in the app)"
        5 -> "CRASH in native code"
        6 -> "ANR: the app stopped responding and was closed"
        7 -> "failed to start"
        8 -> "closed because a permission changed"
        9 -> "closed by the system for using too many resources"
        10 -> "closed by the user or on request (swiped away from recents, or force-stopped)"
        11 -> "closed because the device user was stopped"
        12 -> "closed because something it depended on died"
        13 -> "closed by the system (other reason)"
        14 -> "closed by the system while frozen in the background"
        15 -> "closed because the app's package state changed"
        16 -> "closed because the app was updated"
        else -> "unknown reason $reason"
    }

    /** Plain words for [ActivityManager.RunningAppProcessInfo.importance]. */
    fun importance(value: Int): String = when {
        value <= 100 -> "on screen"
        value <= 125 -> "running a foreground service (e.g. downloading)"
        value <= 230 -> "visible"
        value <= 300 -> "running a background service"
        value <= 350 -> "in the background (recently used)"
        value <= 400 -> "in the background (cached)"
        else -> "not running"
    }

    /** One file holding the whole log, for sharing. */
    fun export(context: Context): File? {
        flush()
        val target = files(context)
        if (target.isEmpty()) return null
        return File(context.applicationContext.filesDir, ExportName).also { target.copyTo(it) }
    }

    fun clear(context: Context) {
        flush()
        files(context).clear()
        File(context.applicationContext.filesDir, ExportName).delete()
    }
}
