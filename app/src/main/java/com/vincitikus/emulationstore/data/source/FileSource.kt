package com.vincitikus.emulationstore.data.source

import java.io.Closeable
import java.io.InputStream

data class RemoteEntry(
    val name: String,
    /** Path from the source's root, with `/` separators. */
    val path: String,
    val isDirectory: Boolean,
    /** Size in bytes, or 0 when the source doesn't say. */
    val size: Long,
)

/** An open download. [totalBytes] is the size of the whole file, or -1 when unknown. */
class RemoteStream(
    val input: InputStream,
    val totalBytes: Long,
    /** True when the stream starts at the requested offset; false when it restarts from zero. */
    val resumed: Boolean,
    /** The name the server gave the file, when it says one (HTTP Content-Disposition). */
    val fileName: String? = null,
    private val onClose: () -> Unit = {},
) : Closeable {
    override fun close() {
        runCatching { input.close() }
        onClose()
    }
}

/**
 * A source that is a tree of folders and files: a share, an FTP or web server, or local storage.
 * Calls block, so use them from an IO dispatcher. Close it when done.
 */
interface FileSource : Closeable {
    /** Lists the folder at [path] (empty for the source's root). */
    fun list(path: String): List<RemoteEntry>

    /** Opens the file at [path], starting at [offset] when the source can. */
    fun open(path: String, offset: Long = 0): RemoteStream

    companion object {
        fun join(parent: String, child: String): String =
            if (parent.isBlank()) child.trim('/') else parent.trim('/') + "/" + child.trim('/')
    }
}
