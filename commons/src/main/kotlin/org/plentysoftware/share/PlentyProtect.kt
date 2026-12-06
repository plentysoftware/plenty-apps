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
 *
 * Files bigger than [PlentyFiles.BIG] (a year of recordings) are locked a piece at a time instead, so they never
 * have to be in memory: "PLNTYLK2" | rounds (4) | salt (16) | nonce start (7) | pieces (see [PlentyChunks]).
 * Smaller files stay "PLNTYLK1", so apps from before 0.12 of the shared code can still open them.
 */
object PlentyProtect {
    private val MAGIC = "PLNTYLK1".toByteArray(Charsets.US_ASCII)
    private val MAGIC2 = "PLNTYLK2".toByteArray(Charsets.US_ASCII)
    private const val ROUNDS = 600_000
    private const val MAX_ROUNDS = 5_000_000
    const val SUFFIX = ".locked"
    const val MIN_LENGTH = 8

    class WrongPassword : Exception()

    fun isLocked(bytes: ByteArray) = bytes.size >= MAGIC.size + 4 + 16 + PlentyChunks.PREFIX + 16 &&
        bytes.copyOfRange(0, MAGIC.size).let { it.contentEquals(MAGIC) || it.contentEquals(MAGIC2) }

    fun isLocked(file: java.io.File) = file.length() >= MAGIC.size + 4 + 16 + PlentyChunks.PREFIX + 16 &&
        PlentyFiles.head(file, MAGIC.size).let { it.contentEquals(MAGIC) || it.contentEquals(MAGIC2) }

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

    /** Locks [input] a piece at a time into [out] ("PLNTYLK2"), for files of any size. */
    fun lockTo(input: java.io.InputStream, out: java.io.OutputStream, password: CharArray) {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val prefix = ByteArray(PlentyChunks.PREFIX).also { random.nextBytes(it) }
        val header = ByteBuffer.allocate(MAGIC2.size + 4 + 16 + PlentyChunks.PREFIX).put(MAGIC2).putInt(ROUNDS).put(salt).put(prefix).array()
        out.write(header)
        PlentyChunks.seal(key(password, salt, ROUNDS), prefix, header, input, out)
    }

    /**
     * Opens a locked file of either kind from [input] into [out]. Throws [WrongPassword] if the password is wrong,
     * or [PlentyChunks.Damaged] if the file was cut short or changed part way through.
     */
    fun unlockTo(input: java.io.InputStream, out: java.io.OutputStream, password: CharArray) {
        val magic = ByteArray(MAGIC.size)
        if (PlentyChunks.readFully(input, magic) < magic.size) throw WrongPassword()
        if (magic.contentEquals(MAGIC)) {
            // the older kind: all at once (these are at most BIG, when made by this code)
            return out.write(unlock(magic + PlentyFiles.readLimited(input), password))
        }
        if (!magic.contentEquals(MAGIC2)) throw WrongPassword()
        val rest = ByteArray(4 + 16 + PlentyChunks.PREFIX)
        if (PlentyChunks.readFully(input, rest) < rest.size) throw WrongPassword()
        val header = magic + rest
        val b = ByteBuffer.wrap(rest)
        val rounds = b.int
        if (rounds < 10_000 || rounds > MAX_ROUNDS) throw WrongPassword()
        val salt = ByteArray(16).also { b.get(it) }
        val prefix = ByteArray(PlentyChunks.PREFIX).also { b.get(it) }
        try {
            PlentyChunks.open(key(password, salt, rounds), prefix, header, input, out)
        } catch (e: PlentyChunks.Damaged) {
            if (e.first) throw WrongPassword() else throw e
        }
    }

    /** Throws [WrongPassword] if the password is wrong or the file was changed. */
    fun unlock(bytes: ByteArray, password: CharArray): ByteArray {
        if (bytes.size >= MAGIC2.size && bytes.copyOfRange(0, MAGIC2.size).contentEquals(MAGIC2)) {
            val out = java.io.ByteArrayOutputStream()
            try {
                unlockTo(java.io.ByteArrayInputStream(bytes), out, password)
            } catch (_: PlentyChunks.Damaged) {
                throw WrongPassword()
            }
            return out.toByteArray()
        }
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
        PlentyUi.readableHint(this)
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
                    lockExport(activity, export, chars)
                } catch (_: Exception) {
                    null
                } finally {
                    chars.fill(' ')
                }
                activity.runOnUiThread { if (locked != null && !activity.isDestroyed) then(locked) }
            }
        }
    }

    /** [export] locked with [password]: in memory if it's small, otherwise a piece at a time into a work file. */
    fun lockExport(context: android.content.Context, export: PlentyExport, password: CharArray): PlentyExport {
        val name = export.fileName + SUFFIX
        if (export.file == null && export.size <= PlentyFiles.BIG) {
            return PlentyExport(name, "application/octet-stream", lock(export.bytes, password))
        }
        val out = PlentyFiles.temp(context, SUFFIX)
        try {
            export.open().use { i -> out.outputStream().buffered(256 * 1024).use { o -> lockTo(i, o, password) } }
        } catch (e: Exception) {
            out.delete()
            throw e
        }
        return PlentyExport(name, "application/octet-stream", out)
    }

    // ---- for exporters and importers that write to (or read from) a picked file themselves

    private val outgoing = java.util.concurrent.ConcurrentHashMap<String, CharArray>()
    private val incoming = java.util.concurrent.ConcurrentHashMap<String, java.io.File>()

    /** The file at [uri] (just picked) is to be locked with [password] when it's written. */
    fun expect(uri: android.net.Uri, password: CharArray?) {
        if (password != null) outgoing[uri.toString()] = password
    }

    /** Use instead of contentResolver.openOutputStream: locks what's written if a password was set for [uri]. */
    fun openOutput(context: android.content.Context, uri: android.net.Uri): java.io.OutputStream {
        val target = context.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("Can't write there.")
        val password = outgoing.remove(uri.toString()) ?: return target
        // written to a work file first, then locked into the picked file when it's closed (any size)
        val plain = PlentyFiles.temp(context)
        val stream = plain.outputStream()
        return object : java.io.FilterOutputStream(stream) {
            private var closed = false
            override fun write(b: ByteArray, off: Int, len: Int) = stream.write(b, off, len)
            override fun close() {
                if (closed) return
                closed = true
                try {
                    stream.close()
                    target.use { t ->
                        if (plain.length() <= PlentyFiles.BIG) {
                            t.write(lock(plain.readBytes(), password))
                        } else {
                            val buffered = t.buffered(256 * 1024)
                            plain.inputStream().use { i -> lockTo(i, buffered, password) }
                            buffered.flush()
                        }
                        t.flush()
                    }
                } finally {
                    password.fill(' ')
                    plain.delete()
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
            // only the start is read to see whether it's locked; a locked one is copied in to be opened
            val locked = try {
                val head = activity.contentResolver.openInputStream(uri)?.use { i -> ByteArray(MAGIC.size).let { it.copyOf(PlentyChunks.readFully(i, it)) } }
                if (head != null && (head.contentEquals(MAGIC) || head.contentEquals(MAGIC2))) PlentyFiles.copyIn(activity, uri) else null
            } catch (_: Exception) {
                null
            }
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                if (locked == null) return@runOnUiThread then()
                openImportFile(activity, locked, null) { plain, _ ->
                    locked.delete()
                    incoming.values.forEach { it.delete() }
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
        incoming[uri.toString()]?.takeIf { it.exists() }?.inputStream()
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

    /**
     * [openImport] for a file in storage (any size): [then] gets a work file with what's inside, or [file] itself if
     * it isn't locked. Call on the main thread.
     */
    fun openImportFile(activity: Activity, file: java.io.File, name: String?, then: (java.io.File, String?) -> Unit) {
        if (!isLocked(file)) return then(file, name)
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
                val out = PlentyFiles.temp(activity)
                val problem: String? = try {
                    file.inputStream().buffered(256 * 1024).use { i -> out.outputStream().buffered(256 * 1024).use { o -> unlockTo(i, o, chars) } }
                    null
                } catch (_: WrongPassword) {
                    activity.getString(R.string.plenty_protect_wrong)
                } catch (e: Exception) {
                    if (PlentyFiles.isFull(e)) "There isn't room on this phone for that file." else e.message ?: activity.getString(R.string.plenty_protect_wrong)
                } finally {
                    chars.fill(' ')
                }
                if (problem != null) out.delete()
                activity.runOnUiThread {
                    it.isEnabled = true
                    if (problem != null) {
                        pass.error = problem
                    } else {
                        dialog.dismiss()
                        then(out, name?.removeSuffix(SUFFIX))
                    }
                }
            }
        }
    }
}
