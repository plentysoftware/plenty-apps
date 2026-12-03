package org.plentysoftware.share

import android.app.Activity
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.plentysoftware.ui.PlentyUi
import org.plentysoftware.ui.showPlenty
import org.fossify.commons.R
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.ensureBackgroundThread
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected files: every Plenty export can be locked with a password, and every import of a locked file
 * asks for it. The file is AES-256-GCM, with the key made from the password by PBKDF2-HMAC-SHA256 (600,000 rounds,
 * a random 16-byte salt). Nothing about the password is kept anywhere: forget it and the file can't be opened.
 *
 * Layout: "PLNTYLK1" | rounds (4 bytes) | salt (16) | iv (12) | ciphertext with its 16-byte tag. The header is
 * also the AES-GCM "associated data", so changing any of it makes the file fail to open.
 */
object PlentyProtect {
    private val MAGIC = "PLNTYLK1".toByteArray(Charsets.US_ASCII)
    private const val ROUNDS = 600_000
    private const val MAX_ROUNDS = 5_000_000
    const val SUFFIX = ".locked"
    const val MIN_LENGTH = 8

    class WrongPassword : Exception()

    fun isLocked(bytes: ByteArray) = bytes.size > MAGIC.size + 4 + 16 + 12 + 16 && bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    private fun key(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun lock(bytes: ByteArray, password: CharArray): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val header = ByteBuffer.allocate(MAGIC.size + 4 + 16 + 12).put(MAGIC).putInt(ROUNDS).put(salt).put(iv).array()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt, ROUNDS), GCMParameterSpec(128, iv))
        c.updateAAD(header)
        return header + c.doFinal(bytes)
    }

    /** Throws [WrongPassword] if the password is wrong or the file was changed. */
    fun unlock(bytes: ByteArray, password: CharArray): ByteArray {
        val b = ByteBuffer.wrap(bytes)
        b.position(MAGIC.size)
        val rounds = b.int
        if (rounds < 10_000 || rounds > MAX_ROUNDS) throw WrongPassword()
        val salt = ByteArray(16).also { b.get(it) }
        val iv = ByteArray(12).also { b.get(it) }
        val headerLength = b.position()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(128, iv))
        c.updateAAD(bytes, 0, headerLength)
        return try {
            c.doFinal(bytes, headerLength, bytes.size - headerLength)
        } catch (_: AEADBadTagException) {
            throw WrongPassword()
        }
    }

    // ------------------------------------------------------------------ asking

    private fun field(activity: Activity, hint: String) = EditText(activity).apply {
        this.hint = hint
        contentDescription = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSingleLine = true
        setTextColor(activity.getProperTextColor())
        minHeight = PlentyUi.dp(activity, 52)
    }

    private fun box(activity: Activity, note: String, vararg fields: EditText) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(PlentyUi.dp(activity, 24), PlentyUi.dp(activity, 4), PlentyUi.dp(activity, 24), 0)
        addView(TextView(activity).apply {
            text = note
            textSize = 14f
            alpha = 0.85f
            setTextColor(activity.getProperTextColor())
            setPadding(0, 0, 0, PlentyUi.dp(activity, 8))
        })
        fields.forEach { addView(it) }
    }

    private fun clear(vararg fields: EditText) = fields.forEach { it.text?.clear() }

    /**
     * Asks whether to protect a file with a password (the usual answer is yes). [then] gets the password, or null
     * if they chose not to (and nothing if they backed out). The caller must clear the password when done.
     */
    fun askPassword(activity: Activity, then: (CharArray?) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val pass = field(activity, activity.getString(R.string.plenty_protect_password))
        val again = field(activity, activity.getString(R.string.plenty_protect_again))
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.plenty_protect_title)
            .setView(box(activity, activity.getString(R.string.plenty_protect_body), pass, again))
            .setPositiveButton(R.string.plenty_protect_lock, null)
            .setNegativeButton(R.string.plenty_protect_skip) { _, _ -> clear(pass, again); then(null) }
            .showPlenty(activity)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val p = pass.text.toString()
            when {
                p.length < MIN_LENGTH -> pass.error = activity.getString(R.string.plenty_protect_too_short, MIN_LENGTH)
                p != again.text.toString() -> again.error = activity.getString(R.string.plenty_protect_mismatch)
                else -> {
                    clear(pass, again)
                    dialog.dismiss()
                    then(p.toCharArray())
                }
            }
        }
    }

    /**
     * Before a file leaves the app: asks whether to lock it with a password. [then] gets the file to save or send:
     * locked (named "….locked") or as it was.
     */
    fun askExport(activity: Activity, export: PlentyExport, then: (PlentyExport) -> Unit) {
        askPassword(activity) { chars ->
            if (chars == null) return@askPassword then(export)
            ensureBackgroundThread {
                val locked = try {
                    PlentyExport(export.fileName + SUFFIX, "application/octet-stream", lock(export.bytes, chars))
                } catch (_: Exception) {
                    null
                } finally {
                    chars.fill(' ')
                }
                activity.runOnUiThread { if (locked != null && !activity.isDestroyed) then(locked) }
            }
        }
    }

    // ---- for exporters and importers that write to (or read from) a picked file themselves

    private val outgoing = java.util.concurrent.ConcurrentHashMap<String, CharArray>()
    private val incoming = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** The file at [uri] (just picked) is to be locked with [password] when it's written. */
    fun expect(uri: android.net.Uri, password: CharArray?) {
        if (password != null) outgoing[uri.toString()] = password
    }

    /** Use instead of contentResolver.openOutputStream: locks what's written if a password was set for [uri]. */
    fun openOutput(context: android.content.Context, uri: android.net.Uri): java.io.OutputStream {
        val target = context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("Can't write there.")
        val password = outgoing.remove(uri.toString()) ?: return target
        return object : java.io.ByteArrayOutputStream() {
            private var closed = false
            override fun close() {
                if (closed) return
                closed = true
                try {
                    target.use { it.write(lock(toByteArray(), password)) }
                } finally {
                    password.fill(' ')
                    reset()
                }
            }
        }
    }

    /**
     * Before an importer reads [uri]: if the file is locked, asks for its password and keeps what's inside for
     * [openInput]. [then] runs (on the main thread) once the file is ready to read; not at all if they back out.
     */
    fun prepareImport(activity: Activity, uri: android.net.Uri, then: () -> Unit) {
        ensureBackgroundThread {
            val bytes = try {
                activity.contentResolver.openInputStream(uri)?.use { PlentyFiles.readLimited(it) }
            } catch (_: Exception) {
                null
            }
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                if (bytes == null || !isLocked(bytes)) return@runOnUiThread then()
                openImport(activity, bytes, null) { plain, _ ->
                    incoming.clear()
                    incoming[uri.toString()] = plain
                    then()
                }
            }
        }
    }

    /** Use instead of contentResolver.openInputStream: what's inside a locked file once its password was given. */
    fun openInput(context: android.content.Context, uri: android.net.Uri): java.io.InputStream =
        // (kept until the next file is opened: some importers read the file twice)
        incoming[uri.toString()]?.let { java.io.ByteArrayInputStream(it) }
            ?: context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Can't read that file.")

    /**
     * Before a file comes in: if it's locked, asks for its password (again after a wrong one) and gives [then] what's
     * inside, named without ".locked". Files that aren't locked go straight through. Call on the main thread.
     */
    fun openImport(activity: Activity, bytes: ByteArray, name: String?, then: (ByteArray, String?) -> Unit) {
        if (!isLocked(bytes)) return then(bytes, name)
        if (activity.isFinishing || activity.isDestroyed) return
        val pass = field(activity, activity.getString(R.string.plenty_protect_password))
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.plenty_protect_open_title)
            .setView(box(activity, activity.getString(R.string.plenty_protect_open_body, name ?: ""), pass))
            .setPositiveButton(R.string.plenty_protect_open, null)
            .setNegativeButton(R.string.cancel) { _, _ -> clear(pass) }
            .showPlenty(activity)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val chars = pass.text.toString().toCharArray()
            clear(pass)
            it.isEnabled = false
            ensureBackgroundThread {
                val out = try {
                    unlock(bytes, chars)
                } catch (_: Exception) {
                    null
                } finally {
                    chars.fill(' ')
                }
                activity.runOnUiThread {
                    it.isEnabled = true
                    if (out == null) {
                        pass.error = activity.getString(R.string.plenty_protect_wrong)
                    } else {
                        dialog.dismiss()
                        then(out, name?.removeSuffix(SUFFIX))
                    }
                }
            }
        }
    }
}
