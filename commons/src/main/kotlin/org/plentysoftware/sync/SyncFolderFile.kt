package org.plentysoftware.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * One phone's sync file in a shared folder: "<app>-<phone>.plentysync". Each phone writes only its own and reads
 * the others'. Pure Kotlin, so the format is tested on its own.
 *
 * Locked (the default): "PLSF" | 1 | 1 | rounds (4) | salt (16) | nonce (12) | AES-256-GCM(gzip(JSON)) + tag, the
 * header checked as AAD, the key from the password by PBKDF2-HMAC-SHA256. Not locked (only if the person turns
 * locking off, after a warning): "PLSF" | 1 | 0 | gzip(JSON).
 *
 * The JSON: {"v":1, "app", "phone", "name", "at", "items": [ {c, id, ch, d?, data?} ]}.
 */
object SyncFolderFile {
    private val MAGIC = "PLSF".toByteArray()
    const val VERSION: Byte = 1
    const val SUFFIX = ".plentysync"
    const val MAX_BYTES = 64L * 1024 * 1024
    private const val MAX_PLAIN = 256L * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    class Content(val app: String, val phone: String, val name: String, val at: Long, val items: List<SyncLedger.Item>)

    class Locked : IOException("This sync file is locked with a different password.")
    class NotOurs : IOException("This isn't a Plenty sync file.")

    /** A locked file's key: made from the password with the file's own salt and rounds (see [salt]). */
    fun interface Keys {
        fun key(salt: ByteArray, rounds: Int): ByteArray?
    }

    fun fileName(app: String, phone: String) = "$app-$phone$SUFFIX"

    /** The phone a file name is for, if it's this app's: null otherwise. */
    fun phoneOf(app: String, fileName: String): String? {
        if (!fileName.startsWith("$app-") || !fileName.endsWith(SUFFIX)) return null
        return fileName.removePrefix("$app-").removeSuffix(SUFFIX).takeIf { SyncWire.ID.matches(it) }
    }

    fun encode(content: Content, key: ByteArray?, salt: ByteArray?, rounds: Int = SyncCrypto.FOLDER_ROUNDS): ByteArray {
        val body = buildJsonObject {
            put("v", 1)
            put("app", content.app)
            put("phone", content.phone)
            put("name", content.name)
            put("at", content.at)
            put("items", JsonArray(content.items.map { SyncLedger.itemToJson(it) }))
        }.toString().toByteArray()
        val packed = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(body) } }.toByteArray()
        if (key == null) return MAGIC + byteArrayOf(VERSION, 0) + packed
        require(salt != null && salt.size == 16) { "salt" }
        val header = MAGIC + byteArrayOf(VERSION, 1) + ByteBuffer.allocate(4).putInt(rounds).array() + salt
        return header + SyncCrypto.seal(key, packed, header)
    }

    /** Whether a file is locked, and its salt and rounds (to make its key). Null if it isn't a sync file. */
    fun header(bytes: ByteArray): Triple<Boolean, ByteArray?, Int>? {
        if (bytes.size < MAGIC.size + 2 || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) || bytes[MAGIC.size] != VERSION) return null
        return when (bytes[MAGIC.size + 1].toInt()) {
            0 -> Triple(false, null, 0)
            1 -> {
                if (bytes.size < MAGIC.size + 2 + 4 + 16 + 28) return null
                val rounds = ByteBuffer.wrap(bytes, MAGIC.size + 2, 4).int
                if (rounds !in 1..SyncCrypto.MAX_FOLDER_ROUNDS) return null
                Triple(true, bytes.copyOfRange(MAGIC.size + 6, MAGIC.size + 22), rounds)
            }
            else -> null
        }
    }

    /**
     * Opens a file. [keys] gives the key for a locked one ([Locked] if it doesn't open). [allowPlain]: a file that
     * isn't locked is only read when this phone doesn't lock its own either, so a file someone dropped in the folder
     * can't slip things in where everything is meant to be locked.
     */
    fun decode(bytes: ByteArray, keys: Keys, allowPlain: Boolean): Content {
        val (locked, salt, rounds) = header(bytes) ?: throw NotOurs()
        val packed = if (locked) {
            val key = keys.key(salt!!, rounds) ?: throw Locked()
            val headerSize = MAGIC.size + 22
            try {
                SyncCrypto.open(key, bytes.copyOfRange(headerSize, bytes.size), bytes.copyOfRange(0, headerSize))
            } catch (_: Exception) {
                throw Locked()
            }
        } else {
            if (!allowPlain) throw Locked()
            bytes.copyOfRange(MAGIC.size + 2, bytes.size)
        }
        val body = GZIPInputStream(ByteArrayInputStream(packed)).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_PLAIN) throw IOException("This sync file is too big.")
            }
            out.toByteArray()
        }
        val o = try {
            json.parseToJsonElement(String(body)).jsonObject
        } catch (_: Exception) {
            throw NotOurs()
        }
        val app = (o["app"] as? JsonPrimitive)?.contentOrNull ?: throw NotOurs()
        val phone = (o["phone"] as? JsonPrimitive)?.contentOrNull?.takeIf { SyncWire.ID.matches(it) } ?: throw NotOurs()
        val items = (o["items"] as? JsonArray).orEmpty().mapNotNull { SyncLedger.itemFromJson(it) }
        return Content(app, phone, (o["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(60), (o["at"] as? JsonPrimitive)?.longOrNull ?: 0, items)
    }

    // ------------------------------------------------------------------ files the records refer to

    /** The folder files go in, next to the sync files: "<app>-files". */
    fun filesFolder(app: String) = "$app-files"

    const val FILE_SUFFIX = ".plentyfile"

    fun blobName(hash: String) = hash + FILE_SUFFIX

    /** The hash a file in the files folder is for, or null if it isn't one of ours. */
    fun hashOf(name: String): String? = name.removeSuffix(FILE_SUFFIX).takeIf { name.endsWith(FILE_SUFFIX) && FileRef.HASH.matches(it) }

    /**
     * One file (a recording, a receipt, a photo) into the files folder, a piece at a time (any size, never all in
     * memory): "PLSF" | 1 | 2 | rounds (4) | salt (16) | nonce start (7) | pieces of 1 MiB, each AES-256-GCM with its
     * number and whether it's the last in the nonce, and the header and the file's hash as associated data (see
     * [org.plentysoftware.share.PlentyChunks]). Not locked: "PLSF" | 1 | 3 | the file as it is.
     */
    fun sealBlob(input: java.io.InputStream, out: java.io.OutputStream, hash: String, key: ByteArray?, salt: ByteArray?, rounds: Int = SyncCrypto.FOLDER_ROUNDS) {
        if (key == null) {
            out.write(MAGIC + byteArrayOf(VERSION, 3))
            input.copyTo(out, 256 * 1024)
            return
        }
        require(salt != null && salt.size == 16) { "salt" }
        val prefix = SyncCrypto.random(org.plentysoftware.share.PlentyChunks.PREFIX)
        val header = MAGIC + byteArrayOf(VERSION, 2) + ByteBuffer.allocate(4).putInt(rounds).array() + salt + prefix
        out.write(header)
        org.plentysoftware.share.PlentyChunks.seal(javax.crypto.spec.SecretKeySpec(key, "AES"), prefix, header + hash.toByteArray(), input, out)
    }

    /**
     * Opens a file from the files folder into [out], at most [max] bytes. [Locked] if it doesn't open with the
     * password (or is damaged); an unlocked one only when [allowPlain]. The caller checks the result against its hash.
     */
    fun openBlob(input: java.io.InputStream, out: java.io.OutputStream, hash: String, keys: Keys, allowPlain: Boolean, max: Long = SyncWire.MAX_FILE) {
        val head = ByteArray(MAGIC.size + 2)
        if (org.plentysoftware.share.PlentyChunks.readFully(input, head) < head.size || !head.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) || head[MAGIC.size] != VERSION) throw NotOurs()
        val limited = Limited(out, max)
        when (head[MAGIC.size + 1].toInt()) {
            3 -> {
                if (!allowPlain) throw Locked()
                input.copyTo(limited, 256 * 1024)
            }
            2 -> {
                val rest = ByteArray(4 + 16 + org.plentysoftware.share.PlentyChunks.PREFIX)
                if (org.plentysoftware.share.PlentyChunks.readFully(input, rest) < rest.size) throw NotOurs()
                val rounds = ByteBuffer.wrap(rest, 0, 4).int
                if (rounds !in 1..SyncCrypto.MAX_FOLDER_ROUNDS) throw NotOurs()
                val salt = rest.copyOfRange(4, 20)
                val prefix = rest.copyOfRange(20, rest.size)
                val key = keys.key(salt, rounds) ?: throw Locked()
                try {
                    org.plentysoftware.share.PlentyChunks.open(javax.crypto.spec.SecretKeySpec(key, "AES"), prefix, head + rest + hash.toByteArray(), input, limited)
                } catch (_: org.plentysoftware.share.PlentyChunks.Damaged) {
                    throw Locked()
                }
            }
            else -> throw NotOurs()
        }
    }

    private class Limited(private val out: java.io.OutputStream, private val max: Long) : java.io.OutputStream() {
        private var n = 0L
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            n += len
            if (n > max) throw IOException("That file is too big.")
            out.write(b, off, len)
        }

        override fun flush() = out.flush()
    }
}
