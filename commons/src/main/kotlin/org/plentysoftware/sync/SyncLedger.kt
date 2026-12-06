package org.plentysoftware.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.plentysoftware.connect.ConnectPush

/**
 * What this app has synced, the same for every way of syncing (your other phone, a folder): one entry per record,
 * with the record's sync id (the same on every phone), its id on this phone, a hash of what it holds, when it last
 * changed, and whether it was deleted. Pure Kotlin, so the rules are tested on their own.
 *
 * The rules (sync-engine.md):
 *  - A record's sync id is made once, by the phone it was first seen on ("<that phone's id>.<its own id>"), or is
 *    the id the app says other phones know it by already (its Plenty Connect record id), so a record that reached
 *    both phones through the server too is one record, never two.
 *  - What a record holds is compared by hash, so writing what came from another phone and reading it back is not a
 *    change of this phone's own: nothing is sent back and forth for ever.
 *  - Clashes: the last change wins (the later `changed`; on the same millisecond, the larger hash, so every phone
 *    picks the same one). A delete is a change like any other, and a newer edit brings a deleted record back.
 *  - A big delete (most things gone at once, more than 20) waits an hour, like Plenty Connect's.
 */
class SyncLedger(
    /** This phone's id for this app (random, made once, never moved to another phone). */
    val me: String,
) {
    class Entry(
        val collection: String,
        val id: String,
        /** The record's id on this phone; null when it isn't here (deleted, or the app left it out). */
        var local: String?,
        /** Base64url SHA-256 of the record's data (in its sync form), or "" for a delete. */
        var hash: String,
        var changed: Long,
        var deleted: Boolean,
        /** The ledger's count when this entry last changed here: what's sent to a phone is what changed since last time. */
        var seq: Long,
        /** Where the entry's current state came from: "" for this phone, else the other phone's (or folder file's) id. */
        var origin: String,
    )

    /** A record on its way between phones. [data] is in its sync form (references name sync ids); null for a delete. */
    class Item(val collection: String, val id: String, val changed: Long, val deleted: Boolean, val data: JsonObject?) {
        val hash: String by lazy { if (deleted || data == null) "" else hashOf(data) }
    }

    /** What applying an incoming item means for the app. */
    enum class Decision { CREATE, UPDATE, DELETE, TOMBSTONE, SAME, KEEP }

    var seq = 0L
        private set
    private val entries = LinkedHashMap<String, Entry>()
    private val byLocal = HashMap<String, Entry>()
    /** Collection -> when a big delete was first seen there (see [ConnectPush.deletes]). */
    val held = HashMap<String, Long>()
    /** Other phone (or folder file) id -> the ledger count it has everything up to. */
    val sentTo = HashMap<String, Long>()

    private fun key(c: String, id: String) = c + "\u0000" + id
    private fun localKey(c: String, local: String) = c + "\u0000" + local

    fun entry(collection: String, id: String): Entry? = entries[key(collection, id)]
    fun byLocal(collection: String, local: String): Entry? = byLocal[localKey(collection, local)]
    fun all(): Collection<Entry> = entries.values

    private fun put(e: Entry) {
        entries[key(e.collection, e.id)]?.local?.let { byLocal.remove(localKey(e.collection, it)) }
        entries[key(e.collection, e.id)] = e
        e.local?.let { byLocal[localKey(e.collection, it)] = e }
    }

    private fun setLocal(e: Entry, local: String?) {
        e.local?.let { if (byLocal[localKey(e.collection, it)] === e) byLocal.remove(localKey(e.collection, it)) }
        e.local = local
        local?.let { byLocal[localKey(e.collection, it)]?.takeIf { o -> o !== e }?.local = null; byLocal[localKey(e.collection, it)] = e }
    }

    private fun bump(e: Entry, origin: String) {
        e.seq = ++seq
        e.origin = origin
    }

    /** One record as the app reads it. */
    class Local(val data: JsonObject, val changed: Long? = null, val sharedId: String? = null)

    /**
     * Brings the ledger up to date with what's on the phone now for [collection]: new records, changed ones (by hash),
     * and deleted ones (in the ledger before, not on the phone now and not in [stillThere]). Returns the records'
     * current data in sync form by sync id (what's sent). [toSync] turns the app's data into sync form (references
     * to other records named by their sync ids).
     */
    fun scan(
        collection: String,
        records: Map<String, Local>,
        now: Long,
        stillThere: Set<String> = emptySet(),
        toSync: (JsonObject) -> JsonObject = { it },
    ): Map<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        records.forEach { (local, r) ->
            val data = toSync(r.data)
            val hash = hashOf(data)
            val e: Entry = byLocal(collection, local) ?: run {
                // the same record known by the id other phones use for it (it came here through Plenty Connect too)
                val shared = r.sharedId?.takeIf { it.isNotEmpty() }
                val known = shared?.let { entry(collection, it) }
                if (known != null && known.local == null) {
                    setLocal(known, local)
                    known
                } else {
                    val id = shared?.takeIf { entry(collection, it) == null } ?: newId(collection, local)
                    val fresh = Entry(collection, id, local, hash, r.changed ?: now, false, 0, "")
                    put(fresh)
                    bump(fresh, "")
                    out[id] = data
                    return@forEach
                }
            }
            if (e.hash != hash || e.deleted) {
                // a change made on this phone: later than what it replaced, so it wins over it everywhere
                e.changed = maxOf(r.changed ?: now, e.changed + 1)
                e.hash = hash
                e.deleted = false
                bump(e, "")
            }
            out[e.id] = data
        }
        // gone from the phone: deleted here (a big delete waits, see the class notes)
        val gone = entries.values.filter { e ->
            val l = e.local
            e.collection == collection && !e.deleted && l != null && l !in records && l !in stillThere
        }
        val known = entries.values.count { it.collection == collection && !it.deleted && it.local != null }
        when (ConnectPush.deletes(known, gone.size, held[collection], now)) {
            ConnectPush.Deletes.SEND -> {
                held.remove(collection)
                gone.forEach { e ->
                    setLocal(e, null)
                    e.deleted = true
                    e.hash = ""
                    e.changed = maxOf(now, e.changed + 1)
                    bump(e, "")
                }
            }
            ConnectPush.Deletes.HOLD -> if (held[collection] == null) held[collection] = now
        }
        return out
    }

    private fun newId(collection: String, local: String): String {
        val base = "$me.${local.take(110)}"
        if (entry(collection, base) == null) return base
        var n = 2
        while (entry(collection, "$base~$n") != null) n++
        return "$base~$n"
    }

    /** What [item] means here (see the class notes). Doesn't change anything: see [record]. */
    fun decide(item: Item): Decision = Companion.decide(entry(item.collection, item.id), item)

    /** Notes that [item] was taken (or decided on): the entry now says what the item says. [local] is its id here. */
    fun record(item: Item, local: String?, origin: String) {
        val e = entry(item.collection, item.id)
        if (e == null) {
            val fresh = Entry(item.collection, item.id, null, item.hash, item.changed, item.deleted, 0, origin)
            put(fresh)
            setLocal(fresh, if (item.deleted) null else local)
            bump(fresh, origin)
            return
        }
        e.hash = item.hash
        e.changed = item.changed
        e.deleted = item.deleted
        setLocal(e, if (item.deleted) null else local)
        bump(e, origin)
    }

    /** The same data, a later time: keep the later time so every phone ends up agreeing (no app change). */
    fun touch(item: Item) {
        val e = entry(item.collection, item.id) ?: return
        if (item.changed > e.changed) e.changed = item.changed
    }

    /**
     * What changed since [peer] last had everything, other than what came from it: the entries and the ledger count
     * to remember once it says it has them ([sentTo]). [current] holds the data of records that are here.
     */
    fun outgoing(peer: String, collections: Collection<String>, current: (String, String) -> JsonObject?): Pair<List<Item>, Long> {
        val since = sentTo[peer] ?: 0L
        val items = entries.values.filter { it.seq > since && it.origin != peer && it.collection in collections }.mapNotNull { e ->
            if (e.deleted) Item(e.collection, e.id, e.changed, true, null)
            else current(e.collection, e.id)?.let { Item(e.collection, e.id, e.changed, false, it) }
        }
        return items to seq
    }

    /** Everything here (for this phone's folder file): records with their data, and deletes. */
    fun snapshot(collections: Collection<String>, current: (String, String) -> JsonObject?): List<Item> =
        entries.values.filter { it.collection in collections }.mapNotNull { e ->
            if (e.deleted) Item(e.collection, e.id, e.changed, true, null)
            else current(e.collection, e.id)?.let { Item(e.collection, e.id, e.changed, false, it) }
        }

    /** Forgets deletes older than [before] (they've had plenty of time to reach every phone). */
    fun prune(before: Long) {
        val old = entries.values.filter { it.deleted && it.changed < before }
        old.forEach { entries.remove(key(it.collection, it.id)) }
    }

    /** Forgets a phone or folder file (after unpairing): next time it's paired again it gets everything. */
    fun forget(peer: String) {
        sentTo.remove(peer)
    }

    // ------------------------------------------------------------------ saving

    fun toJson(): JsonObject = buildJsonObject {
        put("v", 1)
        put("me", me)
        put("seq", seq)
        put("held", JsonObject(held.mapValues { JsonPrimitive(it.value) }))
        put("sent", JsonObject(sentTo.mapValues { JsonPrimitive(it.value) }))
        put("e", JsonArray(entries.values.map { e ->
            buildJsonObject {
                put("c", e.collection)
                put("i", e.id)
                e.local?.let { put("l", it) }
                put("h", e.hash)
                put("t", e.changed)
                if (e.deleted) put("d", true)
                put("s", e.seq)
                if (e.origin.isNotEmpty()) put("o", e.origin)
            }
        }))
    }

    companion object {
        /** References to other records, by the server's names for them (see ConnectRestore and the server's REFERS). */
        val REFS = setOf("calendar", "listId", "folder", "group", "recipe", "homeId", "parentId")

        fun fromJson(o: JsonObject): SyncLedger {
            val l = SyncLedger(o["me"]!!.jsonPrimitive.content)
            l.seq = o["seq"]?.jsonPrimitive?.longOrNull ?: 0
            (o["held"] as? JsonObject)?.forEach { (k, v) -> v.jsonPrimitive.longOrNull?.let { l.held[k] = it } }
            (o["sent"] as? JsonObject)?.forEach { (k, v) -> v.jsonPrimitive.longOrNull?.let { l.sentTo[k] = it } }
            (o["e"] as? JsonArray)?.forEach { el ->
                val e = el.jsonObject
                val entry = Entry(
                    e["c"]!!.jsonPrimitive.content, e["i"]!!.jsonPrimitive.content, e["l"]?.jsonPrimitive?.contentOrNull,
                    e["h"]?.jsonPrimitive?.contentOrNull.orEmpty(), e["t"]?.jsonPrimitive?.longOrNull ?: 0,
                    e["d"]?.jsonPrimitive?.booleanOrNull == true, e["s"]?.jsonPrimitive?.longOrNull ?: 0,
                    e["o"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                l.put(entry)
            }
            return l
        }

        /** The clash rule (see the class notes). */
        fun decide(local: Entry?, item: Item): Decision {
            if (local == null) return if (item.deleted) Decision.TOMBSTONE else Decision.CREATE
            if (item.deleted == local.deleted && item.hash == local.hash) return Decision.SAME
            val newer = item.changed > local.changed || (item.changed == local.changed && item.hash > local.hash)
            if (!newer) return Decision.KEEP
            return when {
                item.deleted -> if (local.local != null && !local.deleted) Decision.DELETE else Decision.TOMBSTONE
                local.local == null || local.deleted -> Decision.CREATE
                else -> Decision.UPDATE
            }
        }

        /** The same data always gives the same hash, whatever order its keys are in. */
        fun hashOf(data: JsonObject): String = SyncCrypto.b64u(java.security.MessageDigest.getInstance("SHA-256").digest(canonical(data).toByteArray()))

        fun canonical(e: JsonElement): String = when (e) {
            is JsonObject -> e.keys.sorted().joinToString(",", "{", "}") { k -> JsonPrimitive(k).toString() + ":" + canonical(e[k]!!) }
            is JsonArray -> e.joinToString(",", "[", "]") { canonical(it) }
            JsonNull -> "null"
            is JsonPrimitive -> e.toString()
        }

        /**
         * The data with its references ([refs]) renamed by [rename] (a record's id on this phone to its sync id on the
         * way out, and back on the way in). A reference [rename] doesn't know is left as it is.
         */
        fun renameRefs(data: JsonObject, refs: Set<String>, rename: (String) -> String?): JsonObject {
            if (refs.none { data.containsKey(it) }) return data
            return JsonObject(data.mapValues { (k, v) ->
                val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (k in refs && s != null) rename(s)?.let { JsonPrimitive(it) } ?: v else v
            })
        }

        fun itemToJson(i: Item): JsonObject = buildJsonObject {
            put("c", i.collection)
            put("id", i.id)
            put("ch", i.changed)
            if (i.deleted) put("d", true)
            i.data?.let { put("data", it) }
        }

        /** An item from another phone or a folder file, checked: null if it isn't one. */
        fun itemFromJson(e: JsonElement): Item? {
            val o = e as? JsonObject ?: return null
            val c = (o["c"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() && it.length <= 64 } ?: return null
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() && it.length <= 200 } ?: return null
            val ch = (o["ch"] as? JsonPrimitive)?.longOrNull ?: return null
            val d = (o["d"] as? JsonPrimitive)?.booleanOrNull == true
            val data = o["data"] as? JsonObject
            if (!d && data == null) return null
            return Item(c, id, ch, d, if (d) null else data)
        }
    }
}
