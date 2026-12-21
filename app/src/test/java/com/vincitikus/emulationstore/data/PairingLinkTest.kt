package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.romm.PairingLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingLinkTest {
    @Test fun parsesPlainServerLink() {
        val link = PairingLink.parse("https://romm.example.com/pair?code=ab12-cd34")!!
        assertEquals("https://romm.example.com/", link.serverUrl.toString())
        assertEquals("AB12-CD34", link.code)
    }

    @Test fun keepsPortAndReverseProxyPrefix() {
        val link = PairingLink.parse("http://192.168.1.5:8080/romm/pair?code=AB12CD34")!!
        assertEquals("http://192.168.1.5:8080/romm", link.serverUrl.toString())
        assertEquals("AB12-CD34", link.code)
    }

    @Test fun rejectsOtherQrCodes() {
        assertNull(PairingLink.parse("https://example.com/some/page"))
        assertNull(PairingLink.parse("https://example.com/pair"))
        assertNull(PairingLink.parse("WIFI:S:home;T:WPA;P:secret;;"))
    }

    @Test fun normalizesCodes() {
        assertEquals("ABCD-1234", PairingLink.normalizeCode(" abcd 1234 "))
        assertEquals("ABCD-1234", PairingLink.normalizeCode("ab-cd-12-34"))
        assertEquals("XYZ", PairingLink.normalizeCode("xyz"))
    }
}
