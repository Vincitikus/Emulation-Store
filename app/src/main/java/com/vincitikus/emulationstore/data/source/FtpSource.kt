package com.vincitikus.emulationstore.data.source

import com.vincitikus.emulationstore.data.model.Source
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.IOException

/** An FTP or FTPS server. One connection, opened on first use. */
class FtpSource(private val source: Source, endpoint: String, private val timeoutMillis: Int) : FileSource {
    private val host = endpoint.substringBefore(':')
    private val port = endpoint.substringAfter(':', "").toIntOrNull() ?: 21
    private val root = source.path.trim('/')
    private var client: FTPClient? = null

    private fun connected(): FTPClient {
        client?.takeIf { it.isConnected }?.let { return it }
        val ftp = if (source.secure) FTPSClient() else FTPClient()
        ftp.connectTimeout = timeoutMillis
        ftp.defaultTimeout = timeoutMillis
        ftp.controlEncoding = "UTF-8"
        ftp.connect(host, port)
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) {
            ftp.disconnect()
            throw IOException("FTP server refused the connection")
        }
        ftp.soTimeout = timeoutMillis
        val user = source.auth.username?.takeIf { it.isNotEmpty() } ?: "anonymous"
        if (!ftp.login(user, source.auth.password.orEmpty())) {
            ftp.disconnect()
            throw IOException("FTP sign-in failed. Check the username and password.")
        }
        if (ftp is FTPSClient) {
            ftp.execPBSZ(0)
            ftp.execPROT("P")
        }
        ftp.enterLocalPassiveMode()
        ftp.setFileType(FTP.BINARY_FILE_TYPE)
        client = ftp
        return ftp
    }

    override fun list(path: String): List<RemoteEntry> {
        val ftp = connected()
        val files = ftp.listFiles(absolute(path)) ?: emptyArray()
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException("Can't list /${FileSource.join(root, path)}")
        return files.filter { it != null && it.name != "." && it.name != ".." }
            .map { RemoteEntry(it.name, FileSource.join(path, it.name), it.isDirectory, if (it.isFile) it.size.coerceAtLeast(0) else 0) }
    }

    override fun open(path: String, offset: Long): RemoteStream {
        val ftp = connected()
        val full = absolute(path)
        val size = ftp.mlistFile(full)?.size ?: -1
        ftp.restartOffset = offset
        val stream = ftp.retrieveFileStream(full) ?: throw IOException("Can't open $full: ${ftp.replyString?.trim()}")
        return RemoteStream(stream, size, resumed = true) { runCatching { ftp.completePendingCommand() } }
    }

    override fun close() {
        client?.let { ftp ->
            runCatching { if (ftp.isConnected) ftp.logout() }
            runCatching { ftp.disconnect() }
        }
        client = null
    }

    private fun absolute(path: String): String = "/" + FileSource.join(root, path)
}
