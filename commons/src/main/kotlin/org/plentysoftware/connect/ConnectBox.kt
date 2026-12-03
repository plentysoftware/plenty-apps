package org.plentysoftware.connect

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encrypted link with a Plenty Connect server (plenty-connect/docs/protocol.md, "The encrypted link"). For each
 * request: a new P-256 key, ECDH with the server's key, HKDF-SHA256, then AES-256-GCM for the request and for the
 * answer. Plain Java, so it's tested on its own.
 */
class ConnectBox private constructor(val header: String, private val reqKey: ByteArray, private val resKey: ByteArray) {
    /** The request body to send: iv | tag | ciphertext (empty stays empty). */
    fun seal(plain: ByteArray?): ByteArray? = if (plain == null || plain.isEmpty()) plain else sealWith(reqKey, plain)

    /** Opens the answer. Throws if it was changed or wasn't for us. */
    fun open(blob: ByteArray): ByteArray = openWith(resKey, blob)

    companion object {
        const val HEADER = "X-Plenty-Box"
        private const val INFO_REQ = "plenty-connect-box-v1 request"
        private const val INFO_RES = "plenty-connect-box-v1 answer"
        private val random = SecureRandom()

        /** A box for one request to the server whose key (SPKI, base64url) is [serverKey]. */
        fun forServer(serverKey: String): ConnectBox {
            val serverSpki = Base64.getUrlDecoder().decode(serverKey)
            val server: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(serverSpki))
            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()
            val secret = KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(server, true)
                generateSecret()
            }
            val mine = pair.public.encoded
            val salt = mine + serverSpki
            return ConnectBox("v1 " + ConnectProtocol.b64u(mine), hkdf(secret, salt, INFO_REQ), hkdf(secret, salt, INFO_RES))
        }

        /** base64url(sha256(key)): what a QR code carries as `k`. */
        fun fingerprint(serverKey: String): String = ConnectProtocol.b64u(ConnectProtocol.sha256(Base64.getUrlDecoder().decode(serverKey)))

        /** HKDF-SHA256 (RFC 5869), 32 bytes. */
        fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray = hkdf(ikm, salt, info.toByteArray())

        fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
            val prk = Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(salt, "HmacSHA256"))
                doFinal(ikm)
            }
            return Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(prk, "HmacSHA256"))
                update(info)
                update(1)
                doFinal()
            }
        }

        fun sealWith(key: ByteArray, plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also { random.nextBytes(it) }
            val out = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                doFinal(plain)
            }
            // Java puts the tag at the end; the wire has it after the iv.
            val tag = out.copyOfRange(out.size - 16, out.size)
            return iv + tag + out.copyOfRange(0, out.size - 16)
        }

        fun openWith(key: ByteArray, blob: ByteArray): ByteArray {
            require(blob.size >= 28) { "too short" }
            val iv = blob.copyOfRange(0, 12)
            val tag = blob.copyOfRange(12, 28)
            val ct = blob.copyOfRange(28, blob.size)
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                doFinal(ct + tag)
            }
        }
    }
}
