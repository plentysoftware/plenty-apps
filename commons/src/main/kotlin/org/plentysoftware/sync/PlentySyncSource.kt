package org.plentysoftware.sync

import android.content.Context
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * What an app gives Other ways to sync (your other phone, a folder): which collections, and how to read and write
 * their records. The records are the same as the app sends to Plenty Connect: one JSON object per thing, by the
 * app's own id for it (the map [org.plentysoftware.connect.ConnectPush.push] takes). Register it once when the app
 * starts, with [PlentySync.register]. Everything here is called away from the main thread.
 *
 * The smallest opt-in (Notes):
 * ```
 * PlentySync.register(this, object : PlentySyncSource {
 *     override val collections = listOf("notes")
 *     override fun records(context: Context, collection: String) = NotesSync.records(context)   // what ConnectPush gets
 *     override fun write(context: Context, collection: String, localId: String?, data: JsonObject) = NotesSync.save(context, localId, data)
 *     override fun delete(context: Context, collection: String, localId: String) = NotesSync.toRecycleBin(context, localId)
 * })
 * ```
 */
interface PlentySyncSource {
    /** The collections synced, parents first ("calendars", then "events"). The same names as Plenty Connect's. */
    val collections: List<String>

    /**
     * Every record in [collection] that's on this phone now: the app's own id -> the record's data. References to
     * other records (a note's folder, a task's list: the fields in [refs]) name the other record's own id on this
     * phone; they're renamed on the way between phones.
     */
    fun records(context: Context, collection: String): Map<String, JsonObject>

    /**
     * Saves a record that came from another phone: [localId] is the app's own id for it, or null for a new one
     * (make it, and return its new id). Return the id, or null if the app won't keep it here (it's left out, and
     * never asked about again until it changes). References in [data] already name the records' ids on this phone
     * (or, for a parent this phone doesn't have, the id the other phone uses).
     */
    fun write(context: Context, collection: String, localId: String?, data: JsonObject): String?

    /**
     * Another phone deleted this record and that's the latest change: move it to the app's recycle bin (Recently
     * deleted), the same as when Plenty Connect deletes something.
     */
    fun delete(context: Context, collection: String, localId: String)

    /**
     * Whether a record goes to other phones at all (Wallet: ID cards only when "this phone only" is off). A record
     * left out is neither sent nor deleted on the other phone; it's just not kept in step. Default: everything.
     */
    fun include(context: Context, collection: String, localId: String, data: JsonObject): Boolean = true

    /** When the record last changed (ms), if the data says. Default: its "changed", "updated" or "modified" field. */
    fun changedOf(collection: String, data: JsonObject): Long? =
        CHANGED_FIELDS.firstNotNullOfOrNull { (data[it] as? JsonPrimitive)?.takeIf { p -> !p.isString }?.longOrNull }?.takeIf { it > 0 }

    /**
     * The id other phones already know this record by, if any: its Plenty Connect record id when the app has one for
     * it (the server's "<device>.<id>"). A record that reached both phones through Plenty Connect too is then one
     * record, not two. Default: none.
     */
    fun sharedIdOf(context: Context, collection: String, localId: String, data: JsonObject): String? = null

    /**
     * The files a record refers to: its recording, receipt, attachments, photos. The same files the app sends to Plenty
     * Connect with [org.plentysoftware.connect.ConnectClient.uploadFile] and names by the hash it returns, so usually
     * the hashes already in the record's data. A paired phone only ever gets files that a synced record refers to.
     * Default: none (records only).
     */
    fun files(context: Context, collection: String, data: JsonObject): List<FileRef> = emptyList()

    /** A file on this phone, to send: the app's own copy (the one whose SHA-256 is [ref]'s hash), or null if it isn't here. */
    fun openFile(context: Context, collection: String, ref: FileRef): java.io.InputStream? = null

    /**
     * A file came from another phone, whole and checked against its hash: keep it where the app keeps its files (move
     * or copy [file]; it's deleted afterwards). The record that refers to it has already been saved. Return true once
     * it's kept. The same place [org.plentysoftware.connect.ConnectClient.downloadFile] would have put it.
     */
    fun saveFile(context: Context, collection: String, ref: FileRef, file: java.io.File): Boolean = false

    /** The fields that name another record ([SyncLedger.REFS] by default, the same as Plenty Connect's). */
    val refs: Set<String> get() = SyncLedger.REFS

    /** Whether the app's data can be read yet (see [org.plentysoftware.connect.ConnectSync.ready]). */
    fun ready(context: Context): Boolean = true

    /** A round changed things on this phone ([changed] > 0): refresh lists and widgets. */
    fun synced(context: Context, changed: Int) {}

    /** Which ways the app offers: your other phone, a folder, or both (the default). */
    val ways: Set<PlentySync.Way> get() = setOf(PlentySync.Way.PHONE, PlentySync.Way.FOLDER)

    companion object {
        val CHANGED_FIELDS = listOf("changed", "updated", "modified")
    }
}
