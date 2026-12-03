package org.plentysoftware.connect

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * This phone's own key for Plenty Connect: P-256, made in the Android Keystore, so the private half never
 * leaves the phone (it can't even be read by the app). One key per app, so removing one app from the server
 * doesn't affect the others.
 */
class ConnectKeys(private val alias: String) {
    private val store: KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    /** The public key (SPKI, base64url) to send when joining. Makes the key pair if there isn't one. */
    fun publicKey(): String {
        if (!store.containsAlias(alias)) make()
        return ConnectProtocol.b64u(store.getCertificate(alias).publicKey.encoded)
    }

    /** Signs with the private key (ECDSA, SHA-256, DER). */
    fun sign(data: ByteArray): ByteArray {
        val key = store.getKey(alias, null) as? PrivateKey ?: error("No Plenty Connect key on this phone")
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(data)
            sign()
        }
    }

    /** Forgets the key (leaving a server). A new one is made if the phone joins again. */
    fun forget() {
        if (store.containsAlias(alias)) store.deleteEntry(alias)
    }

    private fun make() {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
            initialize(spec)
            generateKeyPair()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
    }
}
