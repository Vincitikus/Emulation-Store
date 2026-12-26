package com.vincitikus.emulationstore.data.net

import com.vincitikus.emulationstore.data.settings.SecretCodec
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.internal.tls.OkHostnameVerifier
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager

/** A certificate the user added, as the settings list shows it. */
data class AddedCertificate(val id: String, val name: String, val expires: Long)

data class Certificates(val servers: List<AddedCertificate> = emptyList(), val device: AddedCertificate? = null) {
    val count: Int get() = servers.size + if (device != null) 1 else 0
}

/**
 * The HTTPS certificates the user added in Settings, for servers that a public authority does
 * not vouch for.
 *
 * A server certificate (or the certificate of a private authority) is trusted in addition to the
 * ones Android trusts. A server that presents exactly an added certificate is also accepted under
 * any address, since self-made certificates rarely name the address they are reached by. The
 * device certificate is presented to servers that ask who is connecting.
 *
 * Everything stays in the app's private [folder]; the device certificate's password is kept
 * through [secrets].
 */
class CertificateStore(private val folder: File, private val secrets: SecretCodec) {
    private val serverFolder = File(folder, "servers")
    private val deviceFile = File(folder, "device.p12")
    private val devicePassword = File(folder, "device.key")

    private val system: X509TrustManager = trustManager(null)
    @Volatile private var added: List<X509Certificate> = emptyList()
    @Volatile private var addedTrust: X509TrustManager? = null
    @Volatile private var issuers: Array<X509Certificate> = system.acceptedIssuers
    @Volatile private var deviceKeys: X509KeyManager? = null

    private val _state = MutableStateFlow(Certificates())
    val state: StateFlow<Certificates> = _state.asStateFlow()

    init {
        reload()
    }

    /** Applies the certificates to [builder]; later changes reach clients built from it without a rebuild. */
    fun applyTo(builder: OkHttpClient.Builder): OkHttpClient.Builder {
        val trust = Trust()
        val context = SSLContext.getInstance("TLS")
        context.init(arrayOf(Keys()), arrayOf(trust), null)
        return builder.sslSocketFactory(context.socketFactory, trust).hostnameVerifier(verifier)
    }

    /**
     * Adds every certificate in [bytes] (PEM text or one binary certificate) and returns how many.
     * Throws [IOException] when the file holds none.
     */
    fun addServer(bytes: ByteArray): Int {
        val found = try {
            CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(bytes)).filterIsInstance<X509Certificate>()
        } catch (e: CertificateException) {
            throw IOException("Not a certificate file", e)
        }
        if (found.isEmpty()) throw IOException("Not a certificate file")
        serverFolder.mkdirs()
        found.forEach { File(serverFolder, idOf(it) + ".cer").writeBytes(it.encoded) }
        reload()
        return found.size
    }

    /**
     * Sets the certificate this device presents, from a PKCS #12 file (.p12 or .pfx) and its
     * password. Throws [IOException] when the file or the password is wrong, and keeps the old one.
     */
    fun setDevice(bytes: ByteArray, password: String) {
        val keys = try {
            readDevice(bytes, password)
        } catch (e: Exception) {
            throw IOException("The file could not be opened with this password", e)
        }
        if (keys.second == null) throw IOException("The file holds no certificate with its key")
        folder.mkdirs()
        deviceFile.writeBytes(bytes)
        devicePassword.writeText(secrets.encrypt(password))
        reload()
    }

    fun remove(id: String) {
        if (_state.value.device?.id == id) {
            deviceFile.delete()
            devicePassword.delete()
        } else {
            File(serverFolder, "$id.cer").delete()
        }
        reload()
    }

    /** Forgets every added certificate. */
    fun clear() {
        folder.deleteRecursively()
        reload()
    }

    private fun reload() {
        val factory = CertificateFactory.getInstance("X.509")
        val servers = serverFolder.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { file ->
            runCatching { factory.generateCertificate(file.inputStream().buffered()) as X509Certificate }
                .onFailure { AppLog.warn(Tag, "An added certificate could not be read: ${file.name}") }.getOrNull()
        }
        added = servers
        addedTrust = if (servers.isEmpty()) null else trustManager(
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null)
                servers.forEach { setCertificateEntry(idOf(it), it) }
            },
        )
        issuers = system.acceptedIssuers + servers

        var device: AddedCertificate? = null
        deviceKeys = null
        if (deviceFile.exists()) {
            runCatching {
                val password = secrets.decrypt(devicePassword.readText()) ?: throw IOException("The password can no longer be read")
                val (manager, certificate) = readDevice(deviceFile.readBytes(), password)
                deviceKeys = manager
                device = certificate?.let(::describe)
            }.onFailure { AppLog.warn(Tag, "The device certificate could not be loaded", it) }
        }
        _state.value = Certificates(servers.map(::describe), device)
        AppLog.info(Tag, "Certificates in use: ${servers.size} for servers" + if (deviceKeys != null) ", one for this device" else "")
    }

    private fun readDevice(bytes: ByteArray, password: String): Pair<X509KeyManager, X509Certificate?> {
        val store = KeyStore.getInstance("PKCS12")
        store.load(ByteArrayInputStream(bytes), password.toCharArray())
        val alias = store.aliases().asSequence().firstOrNull { store.isKeyEntry(it) }
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        factory.init(store, password.toCharArray())
        val manager = factory.keyManagers.filterIsInstance<X509KeyManager>().first()
        return manager to alias?.let { store.getCertificate(it) as? X509Certificate }
    }

    private fun describe(certificate: X509Certificate) = AddedCertificate(idOf(certificate), nameOf(certificate), certificate.notAfter.time)

    private fun isAdded(certificate: X509Certificate): Boolean = added.any { it == certificate }

    /** Android's own judgement first, then the added certificates. */
    private inner class Trust : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                system.checkServerTrusted(chain, authType)
            } catch (e: CertificateException) {
                val leaf = chain.firstOrNull() ?: throw e
                if (isAdded(leaf)) {
                    leaf.checkValidity()
                    return
                }
                (addedTrust ?: throw e).checkServerTrusted(chain, authType)
            }
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
        override fun getAcceptedIssuers(): Array<X509Certificate> = issuers
    }

    /** Presents the device certificate, when there is one, to a server that asks. */
    private inner class Keys : X509KeyManager {
        override fun chooseClientAlias(keyType: Array<String>?, issuers: Array<Principal>?, socket: Socket?): String? =
            deviceKeys?.let { keys -> keys.chooseClientAlias(keyType, issuers, socket) ?: keys.chooseClientAlias(keyType, null, socket) }

        override fun getClientAliases(keyType: String?, issuers: Array<Principal>?): Array<String>? = deviceKeys?.getClientAliases(keyType, issuers)
        override fun getCertificateChain(alias: String?): Array<X509Certificate>? = deviceKeys?.getCertificateChain(alias)
        override fun getPrivateKey(alias: String?): PrivateKey? = deviceKeys?.getPrivateKey(alias)
        override fun chooseServerAlias(keyType: String?, issuers: Array<Principal>?, socket: Socket?): String? = null
        override fun getServerAliases(keyType: String?, issuers: Array<Principal>?): Array<String>? = null
    }

    private val verifier = HostnameVerifier { host, session ->
        OkHostnameVerifier.verify(host, session) ||
            runCatching { (session.peerCertificates.firstOrNull() as? X509Certificate)?.let(::isAdded) == true }.getOrDefault(false)
    }

    companion object {
        private const val Tag = "Certificates"

        private fun trustManager(store: KeyStore?): X509TrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
                .trustManagers.filterIsInstance<X509TrustManager>().first()

        fun idOf(certificate: X509Certificate): String =
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }

        /** The certificate's common name, or its whole subject when it has none. */
        fun nameOf(certificate: X509Certificate): String {
            val subject = certificate.subjectX500Principal.name
            return Regex("""(?:^|,)CN=((?:\\.|[^,])+)""").find(subject)?.groupValues?.get(1)?.replace("\\,", ",") ?: subject
        }
    }
}
