package org.plentysoftware.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.concurrent.thread

/** Pairing (key agreement and the short code), each round's keys, and frames that can't be replayed. */
class SyncCryptoTest {
    /**
     * Two ends of a connection, in memory. (Java's piped streams refuse to read once the thread that last wrote has
     * ended, which a conversation between two threads that come and go runs into.)
     */
    class Wire {
        class Pipe {
            private val queue = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
            private var current = ByteArray(0)
            private var pos = 0
            @Volatile private var closed = false
            private val end = ByteArray(0)

            val input = object : java.io.InputStream() {
                override fun read(): Int {
                    val b = ByteArray(1)
                    return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    while (pos >= current.size) {
                        val next = queue.poll(10, java.util.concurrent.TimeUnit.SECONDS) ?: throw java.io.IOException("nothing came")
                        if (next === end) {
                            queue.put(end)
                            return -1
                        }
                        current = next
                        pos = 0
                    }
                    val n = minOf(len, current.size - pos)
                    System.arraycopy(current, pos, b, off, n)
                    pos += n
                    return n
                }
            }
            val output = object : java.io.OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (closed) throw java.io.IOException("closed")
                    if (len > 0) queue.put(b.copyOfRange(off, off + len))
                }

                override fun close() {
                    if (!closed) {
                        closed = true
                        queue.put(end)
                    }
                }
            }
        }

        private val ab = Pipe()
        private val ba = Pipe()
        val a: Pair<java.io.InputStream, java.io.OutputStream> = ba.input to ab.output
        val b: Pair<java.io.InputStream, java.io.OutputStream> = ab.input to ba.output
    }

    private fun offer(secret: ByteArray = SyncCrypto.random(16)): Pair<SyncWire.PairOffer, java.security.KeyPair> {
        val keys = SyncCrypto.newKeyPair()
        return SyncWire.PairOffer("192.168.1.20", 41234, secret, keys.public.encoded, "notes", "Pixel 8") to keys
    }

    @Test
    fun bothPhonesAgreeTheKeyAndShowTheSameCode() {
        val (offer, keys) = offer()
        val w = Wire()
        var shower: SyncWire.Pairing? = null
        val t = thread { shower = SyncWire.pairAnswer(w.a.first, w.a.second, offer, keys.private, "showerPhone01", "Pixel 8") }
        val scanner = SyncWire.pairAsk(w.b.first, w.b.second, offer, "scannerPhone1", "Galaxy S24")
        t.join(5000)
        val s = shower!!
        assertArrayEquals(s.root, scanner.root)
        assertEquals(s.code, scanner.code)
        assertTrue(Regex("^[0-9]{6}$").matches(s.code))
        assertEquals("scannerPhone1", s.peer)
        assertEquals("Galaxy S24", s.peerName)
        assertEquals("showerPhone01", scanner.peer)
        assertEquals("Pixel 8", scanner.peerName)
        assertEquals(SyncCrypto.pairId(s.root), SyncCrypto.pairId(scanner.root))

        // both say the codes match: both keep the pair
        var showerOk = false
        val t2 = thread { showerOk = s.confirm(true) }
        assertTrue(scanner.confirm(true))
        t2.join(5000)
        assertTrue(showerOk)
    }

    @Test
    fun aPersonSayingNoMeansNoPairOnEitherPhone() {
        val (offer, keys) = offer()
        val w = Wire()
        var shower: SyncWire.Pairing? = null
        val t = thread { shower = SyncWire.pairAnswer(w.a.first, w.a.second, offer, keys.private, "showerPhone01", "A") }
        val scanner = SyncWire.pairAsk(w.b.first, w.b.second, offer, "scannerPhone1", "B")
        t.join(5000)
        var showerOk = true
        val t2 = thread { showerOk = shower!!.confirm(true) }
        assertFalse(scanner.confirm(false))
        t2.join(5000)
        assertFalse(showerOk)
    }

    @Test
    fun aPhoneThatDidntSeeTheCodeCantPair() {
        val (offer, keys) = offer()
        // the same address and key (they're on the Wi-Fi), but not the secret that's only in the QR code
        val guess = SyncWire.PairOffer(offer.host, offer.port, SyncCrypto.random(16), offer.pub, offer.app, "")
        val w = Wire()
        var refused = false
        val t = thread {
            try {
                SyncWire.pairAnswer(w.a.first, w.a.second, offer, keys.private, "showerPhone01", "A")
            } catch (_: SyncWire.Refused) {
                refused = true
                w.a.second.close()
            }
        }
        try {
            SyncWire.pairAsk(w.b.first, w.b.second, guess, "attacker0001", "Evil")
            fail("paired without the secret")
        } catch (_: Exception) {
        }
        t.join(5000)
        assertTrue(refused)
    }

    @Test
    fun anotherAppsCodeIsRefused() {
        val (offer, keys) = offer()
        val wallet = SyncWire.PairOffer(offer.host, offer.port, offer.secret, offer.pub, "wallet", "")
        val w = Wire()
        var refused = false
        val t = thread {
            try {
                SyncWire.pairAnswer(w.a.first, w.a.second, offer, keys.private, "showerPhone01", "A")
            } catch (_: SyncWire.Refused) {
                refused = true
                w.a.second.close()
            }
        }
        try {
            SyncWire.pairAsk(w.b.first, w.b.second, wallet, "scannerPhone1", "B")
        } catch (_: Exception) {
        }
        t.join(5000)
        assertTrue(refused)
    }

    @Test
    fun theCodeDependsOnBothKeys() {
        val secret = SyncCrypto.random(16)
        val a = SyncCrypto.newKeyPair()
        val b = SyncCrypto.newKeyPair()
        val m = SyncCrypto.newKeyPair() // someone in the middle
        val th1 = SyncCrypto.pairTranscript(secret, "notes", a.public.encoded, b.public.encoded)
        val th2 = SyncCrypto.pairTranscript(secret, "notes", a.public.encoded, m.public.encoded)
        val r1 = SyncCrypto.pairRoot(SyncCrypto.ecdh(a.private, b.public), th1)
        val r2 = SyncCrypto.pairRoot(SyncCrypto.ecdh(a.private, m.public), th2)
        assertNotEquals(SyncCrypto.shortCode(r1, th1) + SyncCrypto.b64u(r1), SyncCrypto.shortCode(r2, th2) + SyncCrypto.b64u(r2))
        // the same inputs always give the same code
        assertEquals(SyncCrypto.shortCode(r1, th1), SyncCrypto.shortCode(r1.copyOf(), th1.copyOf()))
    }

    @Test
    fun eachAppHasItsOwnKeyAndTheDiscoveryNameChangesDaily() {
        val root = SyncCrypto.random(32)
        val notes = SyncCrypto.appKey(root, "notes")
        assertFalse(notes.contentEquals(SyncCrypto.appKey(root, "wallet")))
        assertArrayEquals(notes, SyncCrypto.appKey(root.copyOf(), "notes"))
        val today = SyncCrypto.discoveryName(notes, 20_000, "phoneAAAA1")
        assertEquals(today, SyncCrypto.discoveryName(notes, 20_000, "phoneAAAA1"))
        assertNotEquals(today, SyncCrypto.discoveryName(notes, 20_001, "phoneAAAA1"))
        // each phone of the pair has its own name, so the two never clash on the network
        assertNotEquals(today, SyncCrypto.discoveryName(notes, 20_000, "phoneBBBB1"))
        assertNotEquals(today, SyncCrypto.discoveryName(SyncCrypto.appKey(root, "wallet"), 20_000, "phoneAAAA1"))
        assertTrue(Regex("^p[0-9a-f]{12}$").matches(today))
    }

    @Test
    fun framesOpenOnlyOnceAndInOrder() {
        val key = SyncCrypto.random(32)
        val send = SyncCrypto.Channel(key, "i2r")
        val receive = SyncCrypto.Channel(key, "i2r")
        val f1 = send.seal("one".toByteArray())
        val f2 = send.seal("two".toByteArray())
        // out of order: refused
        try {
            receive.open(f2)
            fail("opened out of order")
        } catch (_: Exception) {
        }
        assertEquals("one", String(receive.open(f1)))
        // replayed: refused
        try {
            receive.open(f1)
            fail("opened a replayed frame")
        } catch (_: Exception) {
        }
        assertEquals("two", String(receive.open(f2)))
        // the other direction's key and label can't open it
        val back = SyncCrypto.Channel(key, "r2i")
        try {
            back.open(SyncCrypto.Channel(key, "i2r").seal("x".toByteArray()))
            fail("opened with the wrong label")
        } catch (_: Exception) {
        }
        // a changed byte: refused
        val s2 = SyncCrypto.Channel(key, "a")
        val r2 = SyncCrypto.Channel(key, "a")
        val f = s2.seal("hello".toByteArray())
        f[0] = (f[0].toInt() xor 1).toByte()
        try {
            r2.open(f)
            fail("opened a changed frame")
        } catch (_: Exception) {
        }
    }

    @Test
    fun aPairingCodeIsReadBackAndOnlyForThisWifi() {
        val (offer, _) = offer()
        val back = SyncWire.parseOffer(offer.link()) { it.startsWith("192.168.") }!!
        assertEquals(offer.host, back.host)
        assertEquals(offer.port, back.port)
        assertArrayEquals(offer.secret, back.secret)
        assertArrayEquals(offer.pub, back.pub)
        assertEquals("notes", back.app)
        assertEquals("Pixel 8", back.name)
        // an address on the internet: refused
        assertNull(SyncWire.parseOffer(offer.link().replace("192.168.1.20", "8.8.8.8")) { it.startsWith("192.168.") })
        assertNull(SyncWire.parseOffer("plentysend://v1?h=192.168.1.2:80") { true })
        assertNull(SyncWire.parseOffer("https://example.com") { true })
    }

    @Test
    fun folderPasswordsMakeTheSameKeyForTheSameSalt() {
        val salt = SyncCrypto.random(16)
        val k1 = SyncCrypto.passwordKey("correct horse".toCharArray(), salt, 1000)
        val k2 = SyncCrypto.passwordKey("correct horse".toCharArray(), salt.copyOf(), 1000)
        assertArrayEquals(k1, k2)
        assertFalse(k1.contentEquals(SyncCrypto.passwordKey("correct horse".toCharArray(), SyncCrypto.random(16), 1000)))
        val sealed = SyncCrypto.seal(k1, "hi".toByteArray(), "aad".toByteArray())
        assertEquals("hi", String(SyncCrypto.open(k2, sealed, "aad".toByteArray())))
        try {
            SyncCrypto.open(k2, sealed, "other".toByteArray())
            fail("opened with other aad")
        } catch (_: Exception) {
        }
    }
}
