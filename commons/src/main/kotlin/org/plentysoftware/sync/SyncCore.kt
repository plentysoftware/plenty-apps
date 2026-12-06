package org.plentysoftware.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * One sync's work, the same for every way of syncing: reads what the app has now into the ledger ([scan]), then
 * takes what other phones send ([take]) and gives them what changed ([outgoing]). A record is one record whichever
 * way it came. Pure Kotlin (the app is behind [Store]), so the whole merge is tested on its own; [SyncRun] runs it on
 * the phone. Thread-safe: a round's listening and connecting sides use it at the same time.
 */
class SyncCore(val ledger: SyncLedger, private val collections: List<String>, private val refs: Set<String>, private val store: Store) {
    /** The app's records, as [PlentySyncSource] gives them (without the Context). */
    interface Store {
        fun records(collection: String): Map<String, JsonObject>
        fun include(collection: String, localId: String, data: JsonObject): Boolean = true
        fun changedOf(collection: String, data: JsonObject): Long? = null
        fun sharedIdOf(collection: String, localId: String, data: JsonObject): String? = null
        fun write(collection: String, localId: String?, data: JsonObject): String?
        fun delete(collection: String, localId: String)
    }

    /** collection -> sync id -> data in sync form, for the records on this phone (and what came in this run). */
    private val current = HashMap<String, HashMap<String, JsonObject>>()

    /** How many things on this phone this run changed. */
    var changed = 0
        private set
    var problem: String? = null
        private set

    /** Reads the app's records into the ledger. False if the app couldn't be read ([problem] says why). */
    @Synchronized
    fun scan(now: Long): Boolean {
        for (c in collections) {
            val all = try {
                store.records(c)
            } catch (e: Exception) {
                problem = e.message ?: "The app's things couldn't be read."
                return false
            }
            val included = LinkedHashMap<String, SyncLedger.Local>()
            val left = HashSet<String>()
            // containers first, so a new folder has its sync id before the notes in it name it
            all.entries.sortedBy { if (isContainer(it.value)) 0 else 1 }.forEach { (id, data) ->
                val take = try {
                    store.include(c, id, data)
                } catch (_: Exception) {
                    false
                }
                if (!take) {
                    left.add(id)
                    return@forEach
                }
                val shared = try {
                    store.sharedIdOf(c, id, data)
                } catch (_: Exception) {
                    null
                }
                included[id] = SyncLedger.Local(data, store.changedOf(c, data), shared)
            }
            current[c] = HashMap(ledger.scan(c, included, now, left) { toSync(c, it) })
        }
        // deletes everyone has had half a year to hear about
        ledger.prune(now - PRUNE_MS)
        return true
    }

    @Synchronized
    fun data(collection: String, id: String): JsonObject? = current[collection]?.get(id)

    @Synchronized
    fun outgoing(peer: String): Pair<List<SyncLedger.Item>, Long> = ledger.outgoing(peer, collections) { c, id -> current[c]?.get(id) }

    @Synchronized
    fun delivered(peer: String, mark: Long) {
        if (mark > (ledger.sentTo[peer] ?: 0)) ledger.sentTo[peer] = mark
    }

    @Synchronized
    fun snapshot(): List<SyncLedger.Item> = ledger.snapshot(collections) { c, id -> current[c]?.get(id) }

    /** Takes what came from [origin] (another phone's id). False if something couldn't be taken (it comes again). */
    @Synchronized
    fun take(origin: String, items: List<SyncLedger.Item>): Boolean {
        var ok = true
        // only the collections this app syncs: a paired phone can't write anything else here
        val mine = items.filter { it.collection in collections }
            .sortedWith(compareBy({ collections.indexOf(it.collection) }, { val d = it.data; if (d != null && isContainer(d)) 0 else 1 }))
        for (item in mine) {
            val e = ledger.entry(item.collection, item.id)
            try {
                when (ledger.decide(item)) {
                    SyncLedger.Decision.CREATE, SyncLedger.Decision.UPDATE -> {
                        val data = item.data ?: continue
                        val here = if (e != null && !e.deleted) e.local else null
                        val id = store.write(item.collection, here, toLocal(item.collection, data))
                        ledger.record(item, id, origin)
                        if (id != null) current.getOrPut(item.collection) { HashMap() }[item.id] = data
                        changed++
                    }
                    SyncLedger.Decision.DELETE -> {
                        e?.local?.let { store.delete(item.collection, it) }
                        ledger.record(item, null, origin)
                        current[item.collection]?.remove(item.id)
                        changed++
                    }
                    SyncLedger.Decision.TOMBSTONE -> ledger.record(item, null, origin)
                    SyncLedger.Decision.SAME -> ledger.touch(item)
                    SyncLedger.Decision.KEEP -> {}
                }
            } catch (ex: Exception) {
                ok = false
                problem = ex.message ?: "Something from the other phone couldn't be saved."
            }
        }
        return ok
    }

    /** The app's references (its own ids) as sync ids. */
    private fun toSync(collection: String, data: JsonObject): JsonObject = SyncLedger.renameRefs(data, refs) { v ->
        ledger.byLocal(collection, v)?.id ?: collections.firstNotNullOfOrNull { c -> if (c == collection) null else ledger.byLocal(c, v)?.id }
    }

    /** Sync ids in references as the app's own ids (a parent this phone doesn't have keeps the sync id). */
    private fun toLocal(collection: String, data: JsonObject): JsonObject = SyncLedger.renameRefs(data, refs) { v ->
        ledger.entry(collection, v)?.local ?: collections.firstNotNullOfOrNull { c -> if (c == collection) null else ledger.entry(c, v)?.local }
    }

    private fun isContainer(data: JsonObject): Boolean {
        val k = (data["kind"] as? JsonPrimitive)?.contentOrNull
        return k == "list" || k == "folder" || k == "group" || k == "calendar" || k == "home"
    }

    companion object {
        const val PRUNE_MS = 180L * 24 * 60 * 60 * 1000
    }
}
