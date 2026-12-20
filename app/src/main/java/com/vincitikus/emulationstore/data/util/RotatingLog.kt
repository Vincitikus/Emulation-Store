package com.vincitikus.emulationstore.data.util

import java.io.File
import java.io.FileOutputStream

/**
 * A text log that cannot grow forever: when [current] would pass [maxBytes] it becomes
 * [previous] (replacing the older one) and a new file is started. At most two files exist, so
 * the log never takes more than twice [maxBytes].
 */
class RotatingLog(val current: File, private val maxBytes: Long = DefaultMaxBytes) {
    val previous: File = File(current.parentFile, current.nameWithoutExtension + ".1." + current.extension.ifEmpty { "txt" })

    @Synchronized
    fun append(text: String) {
        var bytes = text.toByteArray()
        // One entry bigger than a whole file keeps its end, which holds the newest lines.
        if (bytes.size > maxBytes) bytes = bytes.copyOfRange((bytes.size - maxBytes).toInt(), bytes.size)
        if (current.length() + bytes.size > maxBytes) rotate()
        current.parentFile?.mkdirs()
        FileOutputStream(current, true).use { it.write(bytes) }
    }

    private fun rotate() {
        previous.delete()
        if (!current.renameTo(previous)) current.delete()
    }

    /** Everything that is kept, oldest first. */
    @Synchronized
    fun read(): String = readOrEmpty(previous) + readOrEmpty(current)

    /** The newest [maxLines] lines, oldest first. */
    fun tail(maxLines: Int): List<String> = read().trimEnd('\n').lines().takeLast(maxLines).let { if (it == listOf("")) emptyList() else it }

    @Synchronized
    fun isEmpty(): Boolean = current.length() == 0L && previous.length() == 0L

    /** Writes both files into [target] as one, oldest first. */
    @Synchronized
    fun copyTo(target: File) {
        target.parentFile?.mkdirs()
        target.outputStream().use { out ->
            for (file in listOf(previous, current)) if (file.isFile) file.inputStream().use { it.copyTo(out) }
        }
    }

    @Synchronized
    fun clear() {
        previous.delete()
        current.delete()
    }

    private fun readOrEmpty(file: File): String = runCatching { if (file.isFile) file.readText() else "" }.getOrDefault("")

    companion object {
        const val DefaultMaxBytes = 512L * 1024
    }
}
