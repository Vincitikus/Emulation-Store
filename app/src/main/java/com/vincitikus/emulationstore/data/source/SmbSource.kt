package com.vincitikus.emulationstore.data.source

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException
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

/** The server has no share with this name. */
class ShareNotFoundException(val share: String, cause: Throwable? = null) : IOException("Share not found: $share", cause)

/** A Windows / Samba share (SMB 2 and 3). One connection, opened on first use. */
class SmbSource(private val source: Source, endpoint: String, timeoutMillis: Int) : FileSource {
    private val host = endpoint.substringBefore(':')
    private val port = endpoint.substringAfter(':', "").toIntOrNull() ?: 445
    private val root = source.path.replace('\\', '/').trim('/')
    private val client = SMBClient(
        SmbConfig.builder()
            .withTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            .withSoTimeout(timeoutMillis.toLong(), TimeUnit.MILLISECONDS)
            // Lets servers that still start with an SMB1 handshake move up to SMB2/3.
            .withMultiProtocolNegotiate(true)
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
        val auth = if (user.isNullOrEmpty() || user.equals("guest", ignoreCase = true)) AuthenticationContext.guest()
        else AuthenticationContext(user, source.auth.password.orEmpty().toCharArray(), source.auth.domain?.takeIf { it.isNotEmpty() })
        val session = conn.authenticate(auth)
        val disk = try {
            session.connectShare(shareName) as? DiskShare ?: throw IOException("$shareName is not a file share.")
        } catch (e: SMBApiException) {
            // Servers word a missing share differently; at this point "not found" can only mean the share.
            if (e.status in ShareMissing) throw ShareNotFoundException(shareName, e) else throw e
        }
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

    private companion object {
        val ShareMissing = setOf(
            NtStatus.STATUS_BAD_NETWORK_NAME, NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
            NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NETWORK_NAME_DELETED,
        )
    }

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
