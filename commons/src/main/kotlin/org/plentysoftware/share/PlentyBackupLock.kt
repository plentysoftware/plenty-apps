package org.plentysoftware.share

import android.app.Activity
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.plentysoftware.settings.SettingsRow
import org.fossify.commons.R
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A password for automatic backups (they're made on their own, so there's nobody to ask each time). It's kept
 * sealed with a key in the phone's keystore, which never leaves the phone's secure hardware, and every backup
 * made while it's set is a locked file ([PlentyProtect]) needing that password to open, on any phone.
 */
object PlentyBackupLock {
    private const val ALIAS = "plenty_backup_password"
    private const val PREF = "plenty_backup_password"

    private fun prefs(c: Context) = c.getSharedPreferences("plenty_backup_lock", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return gen.generateKey()
    }

    fun isSet(c: Context) = prefs(c).contains(PREF)

    fun set(c: Context, password: CharArray?) {
        if (password == null) {
            prefs(c).edit().remove(PREF).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        // straight from the characters to bytes (no String copy left behind in memory)
        val buffer = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(password))
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        if (buffer.hasArray()) buffer.array().fill(0)
        val sealed = cipher.iv + cipher.doFinal(bytes)
        bytes.fill(0)
        prefs(c).edit().putString(PREF, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    /** The backup password (the caller clears it when done), or null. Also locks Other ways to sync's folder files. */
    internal fun password(c: Context): CharArray? {
        val sealed = prefs(c).getString(PREF, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
            val plain = cipher.doFinal(sealed, 12, sealed.size - 12)
            val chars = Charsets.UTF_8.decode(java.nio.ByteBuffer.wrap(plain))
            CharArray(chars.remaining()).also { chars.get(it) }.also {
                plain.fill(0)
                if (chars.hasArray()) chars.array().fill(' ')
            }
        } catch (_: Exception) {
            null
        }
    }

    /** A backup about to be written: locked with the backup password if there is one. Returns the bytes and name. */
    fun apply(c: Context, bytes: ByteArray, name: String): Pair<ByteArray, String> {
        val pw = password(c) ?: return bytes to name
        return try {
            PlentyProtect.lock(bytes, pw) to name + PlentyProtect.SUFFIX
        } finally {
            pw.fill(' ')
        }
    }

    /** The row for an app's Backups page. */
    fun row(context: Context, redraw: () -> Unit) = SettingsRow.Toggle(
        title = context.getString(R.string.plenty_backup_password),
        info = context.getString(R.string.plenty_backup_password_info),
        get = { isSet(context) },
        set = { on ->
            if (!on) {
                set(context, null)
                redraw()
            } else if (context is Activity) {
                PlentyProtect.askPassword(context) { pw ->
                    if (pw != null) {
                        set(context, pw)
                        pw.fill(' ')
                    }
                    redraw()
                }
            }
        },
    )
}
