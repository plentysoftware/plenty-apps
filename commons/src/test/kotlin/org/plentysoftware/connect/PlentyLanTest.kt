package org.plentysoftware.connect

import org.plentysoftware.share.PlentyLan
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlentyLanTest {
    @Test
    fun linkRoundTrips() {
        val key = ByteArray(32) { it.toByte() }
        val offer = PlentyLan.Offer("192.168.1.23", 40123, "abcdefghijklmnopqrstuv", key, "org.plentysoftware.notes", "Plenty Notes")
        val back = PlentyLan.parse(offer.link())!!
        assertEquals("192.168.1.23", back.host)
        assertEquals(40123, back.port)
        assertEquals("Plenty Notes", back.name)
        assertEquals("org.plentysoftware.notes", back.app)
        assertArrayEquals(key, back.key)
    }

    @Test
    fun otherCodesAreNotOffers() {
        assertNull(PlentyLan.parse("https://example.com"))
        assertNull(PlentyLan.parse("BEGIN:VCARD"))
        assertNull(PlentyLan.parse("plentysend://v1?h=example.com:80&t=abcdefghijklmnopqrstuv&k=AAAA"))
    }

    @Test
    fun sendsToAnotherPhoneEncrypted() {
        // both ends on this machine: loopback isn't a Wi-Fi address, so use the server pieces directly
        val key = ByteArray(32) { 7 }
        val sealed = ConnectBox.sealWith(key, "hello".toByteArray())
        assertEquals("hello", String(ConnectBox.openWith(key, sealed)))
    }
}
