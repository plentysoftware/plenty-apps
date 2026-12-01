package family.plenty.connect

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement

class ConnectBoxTest {
    /** Plays the server's part, the same way plenty-connect/src/box.mjs does. */
    private class Server {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val key: String = ConnectProtocol.b64u(pair.public.encoded)

        fun keys(header: String): Pair<ByteArray, ByteArray> {
            val phone = Base64.getUrlDecoder().decode(header.removePrefix("v1 "))
            val secret = KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(phone)), true)
                generateSecret()
            }
            val salt = phone + pair.public.encoded
            return ConnectBox.hkdf(secret, salt, "plenty-connect-box-v1 request") to ConnectBox.hkdf(secret, salt, "plenty-connect-box-v1 answer")
        }
    }

    @Test
    fun requestAndAnswerRoundTrip() {
        val server = Server()
        val box = ConnectBox.forServer(server.key)
        val sent = box.seal("""{"title":"Buy a ring"}""".toByteArray())!!
        assertNotEquals(-1, box.header.indexOf("v1 "))
        val (req, res) = server.keys(box.header)
        assertEquals("""{"title":"Buy a ring"}""", String(ConnectBox.openWith(req, sent)))
        val answer = ConnectBox.sealWith(res, """{"ok":true}""".toByteArray())
        assertEquals("""{"ok":true}""", String(box.open(answer)))
    }

    @Test
    fun eachRequestHasItsOwnKey() {
        val server = Server()
        assertNotEquals(ConnectBox.forServer(server.key).header, ConnectBox.forServer(server.key).header)
    }

    @Test
    fun emptyBodiesStayEmpty() {
        val box = ConnectBox.forServer(Server().key)
        assertNull(box.seal(null))
        assertEquals(0, box.seal(ByteArray(0))!!.size)
    }

    @Test
    fun changedAnswersAreRefused() {
        val server = Server()
        val box = ConnectBox.forServer(server.key)
        val (_, res) = server.keys(box.header)
        val answer = ConnectBox.sealWith(res, "hello".toByteArray())
        answer[answer.size - 1] = (answer[answer.size - 1].toInt() xor 1).toByte()
        try {
            box.open(answer)
            fail("a changed answer was opened")
        } catch (_: Exception) {
        }
        // and one sealed for a different request
        val other = ConnectBox.forServer(server.key)
        try {
            other.open(ConnectBox.sealWith(res, "hello".toByteArray()))
            fail("another request's answer was opened")
        } catch (_: Exception) {
        }
    }

    @Test
    fun hkdfMatchesRfc5869() {
        // RFC 5869 test case 1, first 32 bytes of OKM
        fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val okm = ConnectBox.hkdf(hex("0b".repeat(22)), hex("000102030405060708090a0b0c"), String(hex("f0f1f2f3f4f5f6f7f8f9"), Charsets.ISO_8859_1))
        assertArrayEquals(hex("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf"), okm)
    }

    @Test
    fun joinLinkCarriesTheFingerprint() {
        val server = Server()
        val k = ConnectBox.fingerprint(server.key)
        val link = ConnectProtocol.parseJoinLink("plentyconnect://join?s=srv_abcdefghijklmnop&c=abcdefghijklmnopqrstuvwx&k=$k&h=http%3A%2F%2F192.168.1.2%3A8787")!!
        assertEquals(k, link.keyFingerprint)
        val old = ConnectProtocol.parseJoinLink("plentyconnect://join?s=srv_abcdefghijklmnop&c=abcdefghijklmnopqrstuvwx&h=http%3A%2F%2F192.168.1.2%3A8787")!!
        assertNull(old.keyFingerprint)
    }
}
