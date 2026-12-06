package org.plentysoftware.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where Other ways to sync keeps things on this phone. All of it is "this phone only": it's in Android's no-backup
 * folder (never in Android's own backups), and the settings files, Move files and Export everything never carry it
 * (the status settings file's name starts "plenty_connect", which they skip).
 *
 *  - The pairs (each with its root key) and the folder's password and keys: sealed with a key in Android's keystore,
 *    which never leaves the phone's secure hardware.
 *  - The ledger ([SyncLedger]): ids, hashes and times, no data.
 *  - Status (last synced, problems) and the folder's address: a small settings file.
 */
internal object SyncStore {
    private const val ALIAS = "plenty_sync_keys"
    private val json = Json { ignoreUnknownKeys = true }

    fun dir(c: Context) = File(c.applicationContext.noBackupFilesDir, "plenty_sync").apply { mkdirs() }

    /** The status settings: "plenty_connect..." so settings files and Move never take it (see PlentyEverything). */
    fun prefs(c: Context) = c.applicationContext.getSharedPreferences("plenty_connect_othersync", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ this phone

    /** This phone's sync id for this app: made once, never leaves with a backup. */
    @Synchronized
    fun me(c: Context): String {
        val f = File(dir(c), "me")
        try {
            f.readText().trim().takeIf { SyncWire.ID.matches(it) }?.let { return it }
        } catch (_: Exception) {
        }
        val id = SyncCrypto.b64u(SyncCrypto.random(12))
        f.writeText(id)
        return id
    }

    // ------------------------------------------------------------------ sealed with the keystore

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
        )
        return gen.generateKey()
    }

    private fun writeSealed(c: Context, name: String, plain: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain)
        atomicWrite(File(dir(c), name), sealed)
    }

    private fun readSealed(c: Context, name: String): ByteArray? {
        val f = File(dir(c), name)
        if (!f.exists()) return null
        val sealed = f.readBytes()
        if (sealed.size < 28) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)) }
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }

    private fun atomicWrite(f: File, bytes: ByteArray) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) {
            f.writeBytes(bytes)
            tmp.delete()
        }
    }

    // ------------------------------------------------------------------ pairs

    class Paired(
        /** The pair's id: the same on both phones, and in every Plenty app that uses the pairing. */
        val id: String,
        /** The other phone's sync id for this app, if known ("" for a pairing taken from another Plenty app). */
        val peer: String,
        val name: String,
        val root: ByteArray,
        val created: Long,
        val lastAddress: String? = null,
        /** Which end of the pairing this phone was: 0 showed the code, 1 scanned it (each listens under its own name). */
        val side: Int = 0,
        /** Unpaired here, and the other phone not told yet: kept (only) to tell it, at the next contact. */
        val goneAt: Long = 0,
    ) {
        val gone get() = goneAt > 0
    }

    /** How long an unpaired phone is looked for, to tell it. */
    const val TELL_MS = 14L * 24 * 60 * 60 * 1000

    private fun allPairs(c: Context): List<Paired> = try {
        val bytes = readSealed(c, "pairs") ?: return emptyList()
        (json.parseToJsonElement(String(bytes)).jsonObject["pairs"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            Paired(
                o.str("id") ?: return@mapNotNull null,
                o.str("peer").orEmpty(),
                o.str("name").orEmpty(),
                SyncCrypto.unb64u(o.str("root") ?: return@mapNotNull null)?.takeIf { it.size == 32 } ?: return@mapNotNull null,
                (o["created"] as? JsonPrimitive)?.longOrNull ?: 0,
                o.str("addr"),
                (o["side"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 0,
                (o["gone"] as? JsonPrimitive)?.longOrNull ?: 0,
            )
        }.filter { !it.gone || System.currentTimeMillis() - it.goneAt < TELL_MS }
    } catch (_: Exception) {
        emptyList()
    }

    /** The phones this app is paired with. */
    @Synchronized
    fun pairs(c: Context): List<Paired> = allPairs(c).filter { !it.gone }

    /** Phones unpaired here that haven't been told yet. */
    @Synchronized
    fun unpaired(c: Context): List<Paired> = allPairs(c).filter { it.gone }

    @Synchronized
    private fun savePairs(c: Context, list: List<Paired>) {
        val o = buildJsonObject {
            put("pairs", JsonArray(list.map { p ->
                buildJsonObject {
                    put("id", p.id)
                    put("peer", p.peer)
                    put("name", p.name)
                    put("root", SyncCrypto.b64u(p.root))
                    put("created", p.created)
                    p.lastAddress?.let { put("addr", it) }
                    put("side", p.side)
                    if (p.gone) put("gone", p.goneAt)
                }
            }))
        }
        writeSealed(c, "pairs", o.toString().toByteArray())
    }

    private fun Paired.with(address: String? = lastAddress, goneAt: Long = this.goneAt) = Paired(id, peer, name, root, created, address, side, goneAt)

    /** Adds a pair (or replaces the one with the same id or other phone: pairing again starts afresh). */
    @Synchronized
    fun addPair(c: Context, p: Paired) {
        savePairs(c, allPairs(c).filter { it.id != p.id && (p.peer.isEmpty() || it.peer != p.peer || it.gone) } + p)
    }

    /**
     * Unpairs. [tell]: keep a note to tell the other phone at the next contact (an unpair here); false when the other
     * phone is the one that said so.
     */
    @Synchronized
    fun removePair(c: Context, id: String, tell: Boolean = true): Paired? {
        val all = allPairs(c)
        val gone = all.firstOrNull { it.id == id && !it.gone } ?: return null
        savePairs(c, all.filter { it.id != id } + listOfNotNull(if (tell) gone.with(goneAt = System.currentTimeMillis()) else null))
        prefs(c).edit().remove("pair_sync_$id").remove("pair_problem_$id").remove("pair_try_$id").apply()
        return gone
    }

    /** The other phone has heard it was unpaired: the note goes. */
    @Synchronized
    fun told(c: Context, id: String) {
        val all = allPairs(c)
        if (all.any { it.id == id && it.gone }) savePairs(c, all.filter { !(it.id == id && it.gone) })
    }

    @Synchronized
    fun setAddress(c: Context, id: String, address: String) {
        val all = allPairs(c)
        if (all.none { it.id == id && it.lastAddress != address }) return
        savePairs(c, all.map { if (it.id == id) it.with(address = address) else it })
    }

    // ------------------------------------------------------------------ the folder's password and keys

    fun folderPassword(c: Context): CharArray? = try {
        readSealed(c, "folderpw")?.let { plain ->
            val chars = Charsets.UTF_8.decode(java.nio.ByteBuffer.wrap(plain))
            plain.fill(0)
            CharArray(chars.remaining()).also { chars.get(it) }
        }
    } catch (_: Exception) {
        null
    }

    fun setFolderPassword(c: Context, password: CharArray?) {
        clearFolderKeys(c)
        if (password == null) {
            File(dir(c), "folderpw").delete()
            return
        }
        val buffer = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(password))
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        if (buffer.hasArray()) buffer.array().fill(0)
        writeSealed(c, "folderpw", bytes)
        bytes.fill(0)
    }

    /** Keys already made from the password (making one takes a second or two): salt and rounds -> key. */
    @Synchronized
    fun folderKey(c: Context, salt: ByteArray, rounds: Int): ByteArray? = try {
        readSealed(c, "folderkeys")?.let { json.parseToJsonElement(String(it)).jsonObject.str(SyncCrypto.b64u(salt) + ":" + rounds) }?.let { SyncCrypto.unb64u(it) }
    } catch (_: Exception) {
        null
    }

    @Synchronized
    fun keepFolderKey(c: Context, salt: ByteArray, rounds: Int, key: ByteArray) {
        val old = try {
            readSealed(c, "folderkeys")?.let { json.parseToJsonElement(String(it)).jsonObject }
        } catch (_: Exception) {
            null
        } ?: JsonObject(emptyMap())
        // a few phones' files at most: keep the newest 16
        val kept = old.entries.toList().takeLast(15).associate { it.key to it.value } + (SyncCrypto.b64u(salt) + ":" + rounds to JsonPrimitive(SyncCrypto.b64u(key)))
        writeSealed(c, "folderkeys", JsonObject(kept).toString().toByteArray())
    }

    fun clearFolderKeys(c: Context) {
        File(dir(c), "folderkeys").delete()
        prefs(c).edit().remove("folder_salt").remove("folder_written").apply()
    }

    // ------------------------------------------------------------------ the ledger

    @Synchronized
    fun ledger(c: Context): SyncLedger {
        val f = File(dir(c), "ledger.json")
        val me = me(c)
        return try {
            if (!f.exists()) SyncLedger(me) else SyncLedger.fromJson(json.parseToJsonElement(f.readText()).jsonObject).takeIf { it.me == me } ?: SyncLedger(me)
        } catch (_: Exception) {
            SyncLedger(me)
        }
    }

    @Synchronized
    fun saveLedger(c: Context, ledger: SyncLedger) = atomicWrite(File(dir(c), "ledger.json"), ledger.toJson().toString().toByteArray())

    /** Everything forgotten (nothing paired and no folder any more): next time starts afresh. */
    @Synchronized
    fun forgetLedger(c: Context) {
        File(dir(c), "ledger.json").delete()
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
}
