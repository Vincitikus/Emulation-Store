package com.vincitikus.emulationstore.data.source

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import com.vincitikus.emulationstore.data.model.Source
import java.io.IOException
import java.io.InputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** A Windows / Samba share (SMB 2 and 3). One connection, opened on first use. */
class SmbSource(private val source: Source, endpoint: String, timeoutMillis: Int) : FileSource {
    private val host = endpoint.substringBefore(':')
    private val port = endpoint.substringAfter(':', "").toIntOrNull() ?: 445
    private val root = source.path.replace('\\', '/').trim('/')
    private val client = SMBClient(
        SmbConfig.builder()
            .withTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            .withSoTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            .build(),
    )
    private var connection: Connection? = null
    private var share: DiskShare? = null

    private fun connected(): DiskShare {
        share?.takeIf { it.isConnected }?.let { return it }
        val shareName = source.share?.trim('/', '\\')?.takeIf { it.isNotEmpty() } ?: throw IOException("Enter the share name.")
        val conn = client.connect(host, port)
        connection = conn
        val user = source.auth.username
        val auth = if (user.isNullOrEmpty()) AuthenticationContext.guest()
        else AuthenticationContext(user, source.auth.password.orEmpty().toCharArray(), source.auth.domain?.takeIf { it.isNotEmpty() })
        val disk = conn.authenticate(auth).connectShare(shareName) as? DiskShare ?: throw IOException("$shareName is not a file share.")
        share = disk
        return disk
    }

    override fun list(path: String): List<RemoteEntry> =
        connected().list(windowsPath(path))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map {
                val directory = EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY)
                RemoteEntry(it.fileName, FileSource.join(path, it.fileName), directory, if (directory) 0 else it.endOfFile)
            }

    override fun open(path: String, offset: Long): RemoteStream {
        val file = connected().openFile(
            windowsPath(path), EnumSet.of(AccessMask.GENERIC_READ), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
        )
        val size = file.fileInformation.standardInformation.endOfFile
        return RemoteStream(OffsetStream(file, offset), size, resumed = true) { runCatching { file.close() } }
    }

    override fun close() {
        runCatching { share?.close() }
        runCatching { connection?.close() }
        runCatching { client.close() }
        share = null
        connection = null
    }

    private fun windowsPath(path: String): String = FileSource.join(root, path).replace('/', '\\')

    /** Reads an SMB file from a position, which smbj's own stream can't start from. */
    private class OffsetStream(private val file: File, private var position: Long) : InputStream() {
        private val single = ByteArray(1)

        override fun read(): Int = if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 0xFF

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val read = file.read(buffer, position, offset, length)
            if (read > 0) position += read
            return if (read <= 0) -1 else read
        }
    }
}
