package com.vincitikus.emulationstore.data.source

import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import java.nio.channels.Channels

/** A folder on this device. */
class LocalSource(private val root: File) : FileSource {
    override fun list(path: String): List<RemoteEntry> {
        val dir = resolve(path)
        val children = dir.listFiles() ?: throw FileNotFoundException("Can't read ${dir.path}")
        return children.map { RemoteEntry(it.name, FileSource.join(path, it.name), it.isDirectory, if (it.isFile) it.length() else 0) }
    }

    override fun open(path: String, offset: Long): RemoteStream {
        val file = resolve(path)
        val access = RandomAccessFile(file, "r")
        access.seek(offset)
        return RemoteStream(Channels.newInputStream(access.channel), file.length(), resumed = true) { access.close() }
    }

    override fun close() = Unit

    private fun resolve(path: String): File = if (path.isBlank()) root else File(root, path)
}
