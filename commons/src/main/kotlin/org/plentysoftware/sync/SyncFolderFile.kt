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
}
