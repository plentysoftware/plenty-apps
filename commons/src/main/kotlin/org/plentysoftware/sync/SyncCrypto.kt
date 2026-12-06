package org.plentysoftware.sync

import org.plentysoftware.connect.ConnectBox
import org.plentysoftware.connect.ConnectProtocol
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The cryptography of Other ways to sync, in plain Java so it's tested on its own (see sync-engine.md).
 *
 *  - Pairing: P-256 ECDH between the phone showing the QR code (its key is in the code) and the phone scanning it,
 *    HKDF-SHA256 over a transcript that binds both keys, the app and the one-time pairing secret from the code.
 *    The result is the pair's root key, and a six-digit code both screens show so the two people can check they
 *    paired with each other.
 *  - Each sync round: fresh P-256 keys on both sides, mixed with the pair's key (so only the two paired phones can
 *    talk, and a recording of one round can't be opened later even with the pair key), then AES-256-GCM in each
 *    direction with a counter in the nonce: a frame that's replayed, dropped or reordered is refused.
 *  - Folder files: AES-256-GCM with a key made from the password by PBKDF2-HMAC-SHA256.
 */
object SyncCrypto {
    private val random = SecureRandom()

    const val PAIR_INFO = "plenty-pair-v1"
    const val SESSION_INFO = "plenty-sync-v1"
    /** The size of a P-256 public key in X.509 (SPKI) form. */
    const val SPKI_SIZE = 91
    const val NONCE_SIZE = 32
    const val SECRET_SIZE = 16

    fun random(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    fun publicKey(spki: ByteArray): PublicKey {
        require(spki.size == SPKI_SIZE) { "not a P-256 key" }
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
    }

    fun ecdh(mine: PrivateKey, theirs: PublicKey): ByteArray = KeyAgreement.getInstance("ECDH").run {
        init(mine)
        doPhase(theirs, true)
        generateSecret()
    }

    fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        parts.forEach { update(lengthOf(it)); update(it) }
        digest()
    }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { update(lengthOf(it)); update(it) }
        doFinal()
    }

    /** HKDF-SHA256, 32 bytes. No salt means 32 zero bytes (RFC 5869); Java won't take an empty HMAC key. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray = ConnectBox.hkdf(ikm, if (salt.isEmpty()) ByteArray(32) else salt, info)

    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    private fun lengthOf(b: ByteArray) = ByteBuffer.allocate(4).putInt(b.size).array()

    fun b64u(b: ByteArray) = ConnectProtocol.b64u(b)

    fun unb64u(s: String): ByteArray? = try {
        java.util.Base64.getUrlDecoder().decode(s)
    } catch (_: Exception) {
        null
    }

    // ------------------------------------------------------------------ pairing

    /**
     * What the scanning phone sends first: proof that it saw the QR code (an HMAC with the code's secret over
     * everything that matters), so another phone on the Wi-Fi that didn't see the code can't pair.
     */
    fun pairProof(secret: ByteArray, app: String, showerPub: ByteArray, scannerPub: ByteArray, scannerId: String, scannerName: String): ByteArray =
        hmac(secret, PAIR_INFO.toByteArray(), app.toByteArray(), showerPub, scannerPub, scannerId.toByteArray(), scannerName.toByteArray())

    /** The transcript both phones agree on: the app, both keys and the pairing secret. */
    fun pairTranscript(secret: ByteArray, app: String, showerPub: ByteArray, scannerPub: ByteArray): ByteArray =
        sha256(PAIR_INFO.toByteArray(), app.toByteArray(), showerPub, scannerPub, secret)

    /** The pair's root key: what both phones keep. Each app's own key comes from it ([appKey]). */
    fun pairRoot(sharedSecret: ByteArray, transcript: ByteArray): ByteArray = hkdf(sharedSecret, transcript, "$PAIR_INFO root")

    /** The six-digit code both screens show while pairing. */
    fun shortCode(root: ByteArray, transcript: ByteArray): String {
        val b = hkdf(root, transcript, "$PAIR_INFO code")
        val n = ((b[0].toLong() and 0xFF) shl 24) or ((b[1].toLong() and 0xFF) shl 16) or ((b[2].toLong() and 0xFF) shl 8) or (b[3].toLong() and 0xFF)
        return (n % 1_000_000L).toString().padStart(6, '0')
    }

    /** The key the pairing's last messages are sealed with. */
    fun pairMessageKey(root: ByteArray, transcript: ByteArray, fromShower: Boolean): ByteArray =
        hkdf(root, transcript, if (fromShower) "$PAIR_INFO shower" else "$PAIR_INFO scanner")

    /** An app's own key for a pair: a pair made in Notes is no use to Wallet unless it's offered there on purpose. */
    fun appKey(root: ByteArray, app: String): ByteArray = hkdf(root, ByteArray(0), "$SESSION_INFO app:$app")

    /** The pair's id: the same on both phones, never sent anywhere. */
    fun pairId(root: ByteArray): String = b64u(hkdf(root, ByteArray(0), "$PAIR_INFO id")).take(16)

    /**
     * The name [phone] gives itself on the Wi-Fi for one pair while it listens (NSD): changes every day, so it can't
     * be used to follow the phone around, and only the paired phone can work it out. Each phone of the pair has its
     * own (two services with one name would clash).
     */
    fun discoveryName(appKey: ByteArray, day: Long, phone: String): String =
        "p" + hmac(appKey, "nsd".toByteArray(), day.toString().toByteArray(), phone.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /** Which pair a round is for, without saying it to anyone else: an HMAC over the round's fresh nonce. */
    fun hint(appKey: ByteArray, nonce: ByteArray): ByteArray = hmac(appKey, "hint".toByteArray(), nonce).copyOf(16)

    // ------------------------------------------------------------------ a round

    /** The keys for one round: what each side seals with, and what each proves it has the pair key with. */
    class SessionKeys(val i2r: ByteArray, val r2i: ByteArray, val macI: ByteArray, val macR: ByteArray, val transcript: ByteArray)

    fun session(appKey: ByteArray, dh: ByteArray, hello1: ByteArray, nonceR: ByteArray, ephR: ByteArray): SessionKeys {
        val th = sha256(SESSION_INFO.toByteArray(), hello1, nonceR, ephR)
        val ikm = appKey + dh
        return SessionKeys(
            hkdf(ikm, th, "$SESSION_INFO i2r"),
            hkdf(ikm, th, "$SESSION_INFO r2i"),
            hkdf(ikm, th, "$SESSION_INFO mac i"),
            hkdf(ikm, th, "$SESSION_INFO mac r"),
            th,
        )
    }

    /**
     * One direction of a conversation: AES-256-GCM with a counter as the nonce. The other side must open frames in
     * exactly the order they were sealed: a frame replayed, dropped or reordered doesn't open.
     */
    class Channel(key: ByteArray, private val label: String) {
        private val spec = SecretKeySpec(key.copyOf(), "AES")
        private var counter = 0L

        private fun iv(n: Long) = ByteBuffer.allocate(12).putInt(0).putLong(n).array()
        private fun aad(n: Long) = (label + "|" + n).toByteArray()

        @Synchronized
        fun seal(plain: ByteArray): ByteArray {
            check(counter < Long.MAX_VALUE) { "too many frames" }
            val n = counter++
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, spec, GCMParameterSpec(128, iv(n)))
                updateAAD(aad(n))
                doFinal(plain)
            }
        }

        /** Throws if the frame was changed, replayed, reordered or isn't from the other side. */
        @Synchronized
        fun open(sealed: ByteArray): ByteArray {
            val n = counter
            val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, spec, GCMParameterSpec(128, iv(n)))
                updateAAD(aad(n))
                doFinal(sealed)
            }
            counter++
            return plain
        }
    }

    // ------------------------------------------------------------------ folder files

    const val FOLDER_ROUNDS = 600_000
    const val MAX_FOLDER_ROUNDS = 5_000_000

    fun passwordKey(password: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        require(rounds in 1..MAX_FOLDER_ROUNDS) { "bad rounds" }
        val spec = PBEKeySpec(password, salt, rounds, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** AES-256-GCM with a random nonce: nonce (12) | ciphertext | tag. [aad] is checked but not stored. */
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val iv = random(12)
        return iv + Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(aad)
            doFinal(plain)
        }
    }

    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray {
        require(sealed.size >= 28) { "too short" }
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
            updateAAD(aad)
            doFinal(sealed, 12, sealed.size - 12)
        }
    }
}
