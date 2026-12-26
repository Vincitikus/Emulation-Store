package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.net.CertificateStore
import com.vincitikus.emulationstore.data.settings.SecretCodec
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.KeyStore

/** Private HTTPS: a real TLS server on this machine, with certificates no public authority knows. */
class CertificatesTest {
    @get:Rule val temp = TemporaryFolder()
    private val server = MockWebServer()

    private object Reversed : SecretCodec {
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(encoded: String): String? = encoded.reversed()
    }

    @After fun tearDown() = server.close()

    private fun store() = CertificateStore(File(temp.root, "certificates"), Reversed)

    private fun get(store: CertificateStore): String {
        val client = store.applyTo(OkHttpClient.Builder()).build()
        return client.newCall(Request.Builder().url(server.url("/api/heartbeat")).build()).execute().use { it.body.string() }
    }

    private fun p12(held: HeldCertificate, password: String): ByteArray {
        val keys = KeyStore.getInstance("PKCS12")
        keys.load(null)
        keys.setKeyEntry("device", held.keyPair.private, password.toCharArray(), arrayOf(held.certificate))
        return ByteArrayOutputStream().also { keys.store(it, password.toCharArray()) }.toByteArray()
    }

    @Test fun aSelfMadeServerCertificateWorksOnceAdded() {
        // Made for another name than the address it is reached by, as home servers often are.
        val own = HeldCertificate.Builder().commonName("romm.home").addSubjectAlternativeName("romm.home").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(own).build().sslSocketFactory())
        server.start()
        repeat(2) { server.enqueue(MockResponse.Builder().body("ok").build()) }

        val store = store()
        assertThrows(IOException::class.java) { get(store) }
        assertEquals(1, store.addServer(own.certificatePem().toByteArray()))
        assertEquals("ok", get(store))
        assertEquals(listOf("romm.home"), store.state.value.servers.map { it.name })

        // It is still there after a restart, and gone once removed.
        val again = store()
        assertEquals("ok", get(again))
        again.remove(again.state.value.servers.single().id)
        assertEquals(0, again.state.value.count)
        assertThrows(IOException::class.java) { get(again) }
    }

    @Test fun aPrivateAuthorityVouchesForItsServers() {
        val authority = HeldCertificate.Builder().certificateAuthority(0).commonName("Home Authority").build()
        val host = HeldCertificate.Builder().signedBy(authority).addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(host).build().sslSocketFactory())
        server.start()
        server.enqueue(MockResponse.Builder().body("ok").build())
        val store = store()
        // The binary form of the file works like the text form.
        store.addServer(authority.certificate.encoded)
        assertEquals("ok", get(store))
    }

    @Test fun anAuthorityDoesNotExcuseAWrongAddress() {
        val authority = HeldCertificate.Builder().certificateAuthority(0).commonName("Home Authority").build()
        val host = HeldCertificate.Builder().signedBy(authority).addSubjectAlternativeName("elsewhere.example").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(host).build().sslSocketFactory())
        server.start()
        val store = store()
        store.addServer(authority.certificate.encoded)
        assertThrows(IOException::class.java) { get(store) }
    }

    @Test fun theDeviceCertificateIdentifiesThisDevice() {
        val authority = HeldCertificate.Builder().certificateAuthority(0).commonName("Home Authority").build()
        val host = HeldCertificate.Builder().signedBy(authority).addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val device = HeldCertificate.Builder().signedBy(authority).commonName("handheld").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(host).addTrustedCertificate(authority.certificate).build().sslSocketFactory())
        server.requireClientAuth()
        server.start()
        server.enqueue(MockResponse.Builder().body("ok").build())

        val store = store()
        store.addServer(authority.certificate.encoded)
        assertThrows(IOException::class.java) { get(store) }

        assertThrows(IOException::class.java) { store.setDevice(p12(device, "secret"), "wrong") }
        assertNull(store.state.value.device)
        store.setDevice(p12(device, "secret"), "secret")
        assertEquals("handheld", store.state.value.device?.name)
        assertEquals("ok", get(store))
        assertEquals("CN=handheld", server.takeRequest().handshake?.peerPrincipal?.name)
        // The password is not kept as written.
        assertTrue(File(temp.root, "certificates/device.key").readText() == "terces")

        store.clear()
        assertEquals(0, store.state.value.count)
    }

    @Test fun aFileThatIsNoCertificateIsRefused() {
        val store = store()
        assertThrows(IOException::class.java) { store.addServer("hello".toByteArray()) }
        assertEquals(0, store.state.value.count)
    }
}
