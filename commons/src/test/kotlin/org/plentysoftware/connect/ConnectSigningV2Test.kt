package org.plentysoftware.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** Signing version 2 (review F-01: the box header is signed too), against the server's worked example. */
class ConnectSigningV2Test {
    @Test
    fun theWorkedExample() {
        val text = ConnectProtocol.signingStringV2("get", "/api/v1/sync?c=notes&since=0", 1767225600000, "AAAAAAAAAAAAAAAAAAAAAAAA", ByteArray(0), "v1 MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE")
        assertEquals(
            "plenty-connect-v2\nGET\n/api/v1/sync?c=notes&since=0\n1767225600000\nAAAAAAAAAAAAAAAAAAAAAAAA\n47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU\nv1 MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
            text,
        )
    }

    @Test
    fun noBoxIsADash() {
        val text = ConnectProtocol.signingStringV2("GET", "/x", 1, "n", null, null)
        assertTrue(text.endsWith("\n-"))
        assertTrue(ConnectProtocol.signingStringV2("GET", "/x", 1, "n", null, "  ").endsWith("\n-"))
        // a streamed upload signs the file's hash instead of the body's
        assertEquals("plenty-connect-v2\nPUT\n/api/v1/maps/a\n1\nn\nHASH\n-", ConnectProtocol.signingStringV2("PUT", "/api/v1/maps/a", 1, "n", null, null, "HASH"))
    }

    @Test
    fun theHeaderSaysVersion2() {
        assertTrue(ConnectProtocol.authorizationV2("dev_x", 1, "n", ByteArray(2)).endsWith(", v=2"))
        assertFalse(ConnectProtocol.authorization("dev_x", 1, "n", ByteArray(2)).contains("v=2"))
    }

    @Test
    fun version2OnlyWhenTheServerSaysSo() {
        assertTrue(ConnectProtocol.signsV2(listOf(1, 2)))
        assertTrue(ConnectProtocol.signsV2(listOf(2)))
        assertFalse(ConnectProtocol.signsV2(listOf(1)))
        assertFalse(ConnectProtocol.signsV2(null))
    }

    @Test
    fun plainHttpOnlyToNamesThatReallyAreAtHome() {
        val home = { _: String -> listOf(InetAddress.getByAddress("nas.lan", byteArrayOf(192.toByte(), 168.toByte(), 1, 5))) }
        val away = { _: String -> listOf(InetAddress.getByAddress("nas.lan", byteArrayOf(8, 8, 8, 8))) }
        val mixed = { _: String -> home("") + away("") }
        assertTrue(org.plentysoftware.PlentyNet.safeToConnect("http://nas.lan:8787/api", home))
        assertFalse(org.plentysoftware.PlentyNet.safeToConnect("http://nas.lan:8787/api", away))
        assertFalse(org.plentysoftware.PlentyNet.safeToConnect("http://nas.lan:8787/api", mixed))
        assertFalse(org.plentysoftware.PlentyNet.safeToConnect("http://nas.lan:8787/api") { throw java.net.UnknownHostException() })
        // numbers and https need no lookup
        assertTrue(org.plentysoftware.PlentyNet.safeToConnect("http://192.168.1.10:8787/") { error("no lookup") })
        assertTrue(org.plentysoftware.PlentyNet.safeToConnect("https://example.org/") { error("no lookup") })
        assertFalse(org.plentysoftware.PlentyNet.safeToConnect("http://example.org/") { error("no lookup") })
    }
}
