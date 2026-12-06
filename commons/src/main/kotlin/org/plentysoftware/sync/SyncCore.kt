package org.plentysoftware.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * One sync's work, the same for every way of syncing: reads what the app has now into the ledger ([scan]), then
 * takes what other phones send ([take]) and gives them what changed ([outgoing]). A record is one record whichever
 * way it came. Pure Kotlin (the app is behind [Store]), so the whole merge is tested on its own; [SyncRun] runs it on
 * the phone. Thread-safe: a round's listening and connecting sides use it at the same time.
 */
class SyncCore(
    val ledger: SyncLedger,
    private val collections: List<String>,
    private val refs: Set<String>,
    private val store: Store,
    /** Where files on their way in are kept until they're whole (null: records only, no files). */
    private val parts: File? = null,
) : SyncWire.Files {
    /** The app's records, as [PlentySyncSource] gives them (without the Context). */
    interface Store {
        fun records(collection: String): Map<String, JsonObject>
        fun include(collection: String, localId: String, data: JsonObject): Boolean = true
        fun changedOf(collection: String, data: JsonObject): Long? = null
        fun sharedIdOf(collection: String, localId: String, data: JsonObject): String? = null
        fun write(collection: String, localId: String?, data: JsonObject): String?
        fun delete(collection: String, localId: String)

        /** The files a record refers to (see [PlentySyncSource.files]). */
        fun files(collection: String, data: JsonObject): List<FileRef> = emptyList()

        /** A file that's on this phone, or null. */
        fun openFile(collection: String, ref: FileRef): InputStream? = null

        /** A file that came whole and checked: the app keeps it (moves or copies [file]). */
        fun saveFile(collection: String, ref: FileRef, file: File): Boolean = false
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
        refCache = null
        present.clear()
        tidyParts(now)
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
        refCache = null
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

    // ------------------------------------------------------------------ files

    /** Whether this run carries files at all. */
    val carriesFiles: Boolean get() = parts != null

    /** hash -> (collection, the file) for every file the synced records here refer to. */
    private var refCache: Map<String, Pair<String, FileRef>>? = null
    private val present = HashMap<String, Boolean>()
    private var writing: Pair<String, OutputStream>? = null

    @Synchronized
    fun referenced(): Map<String, Pair<String, FileRef>> {
        refCache?.let { return it }
        val out = LinkedHashMap<String, Pair<String, FileRef>>()
        for (c in collections) {
            current[c]?.values?.forEach { data ->
                val list = try {
                    store.files(c, data)
                } catch (_: Exception) {
                    emptyList()
                }
                list.forEach { f -> if (FileRef.HASH.matches(f.hash) && f.hash !in out) out[f.hash] = c to f }
            }
        }
        refCache = out
        return out
    }

    /** The files [items] (another phone's, from its folder file) refer to, by hash. */
    @Synchronized
    fun refsOf(items: List<SyncLedger.Item>): Set<String> = items.filter { it.collection in collections }.flatMap { i ->
        val d = i.data ?: return@flatMap emptyList<String>()
        try {
            store.files(i.collection, d).map { it.hash }
        } catch (_: Exception) {
            emptyList()
        }
    }.toSet()

    /** Whether a file the records refer to is on this phone. */
    @Synchronized
    fun has(hash: String): Boolean = isHere(hash)

    private fun isHere(hash: String): Boolean {
        present[hash]?.let { return it }
        val (c, ref) = referenced()[hash] ?: return false
        val here = try {
            store.openFile(c, ref)?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
        present[hash] = here
        return here
    }

    private fun part(hash: String) = File(parts, "$hash.part")

    @Synchronized
    override fun wanted(): List<SyncWire.Want> {
        if (parts == null) return emptyList()
        return referenced().values.filter { (_, f) -> f.size <= maxSize && !isHere(f.hash) }.map { (_, f) -> SyncWire.Want(f.hash, have(f.hash)) }
    }

    @Synchronized
    override fun sendable(hash: String): Long? {
        if (parts == null) return null
        val (c, ref) = referenced()[hash] ?: return null
        if (!isHere(hash)) return null
        if (ref.size >= 0) return ref.size.takeIf { it <= maxSize }
        // the app didn't say how big it is: count it
        val n = store.openFile(c, ref)?.use { input ->
            val buf = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                total += r
            }
            total
        } ?: return null
        return n.takeIf { it <= maxSize }
    }

    @Synchronized
    override fun open(hash: String, from: Long): InputStream? {
        val (c, ref) = referenced()[hash] ?: return null
        val input = store.openFile(c, ref) ?: return null
        var left = from
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped <= 0) {
                if (input.read() < 0) {
                    input.close()
                    return null
                }
                left--
            } else {
                left -= skipped
            }
        }
        return input
    }

    @Synchronized
    override fun have(hash: String): Long = if (parts == null) 0 else part(hash).length()

    @Synchronized
    override fun begin(hash: String, from: Long) {
        closeWriting()
        val dir = parts ?: throw java.io.IOException("no files here")
        dir.mkdirs()
        val f = part(hash)
        if (!f.exists() || from == 0L) {
            f.delete()
            f.createNewFile()
        } else if (f.length() != from) {
            java.io.RandomAccessFile(f, "rw").use { it.setLength(minOf(from, f.length())) }
        }
        writing = hash to FileOutputStream(f, true).buffered(256 * 1024)
    }

    @Synchronized
    override fun append(hash: String, bytes: ByteArray, off: Int, len: Int) {
        val w = writing?.takeIf { it.first == hash } ?: throw java.io.IOException("not started")
        w.second.write(bytes, off, len)
    }

    @Synchronized
    override fun finish(hash: String, size: Long): Boolean {
        closeWriting()
        val f = part(hash)
        val entry = referenced()[hash]
        val ok = entry != null && f.length() == size && (entry.second.size < 0 || entry.second.size == size) && FileRef.hashOf(f) == hash
        if (!ok) {
            f.delete()
            problem = "A file from the other phone came damaged. It's sent again next time."
            return false
        }
        val saved = try {
            store.saveFile(entry!!.first, entry.second, f)
        } catch (_: Exception) {
            false
        }
        f.delete()
        if (saved) present[hash] = true
        return saved
    }

    private fun closeWriting() {
        try {
            writing?.second?.close()
        } catch (_: Exception) {
        }
        writing = null
    }

    /** Part files nobody refers to any more, or left for a month, are removed. */
    private fun tidyParts(now: Long) {
        val dir = parts ?: return
        val wanted = referenced().keys
        dir.listFiles()?.forEach { f ->
            val h = f.name.removeSuffix(".part")
            if (h !in wanted && now - f.lastModified() > PART_DAYS * 24 * 60 * 60 * 1000L) f.delete()
            else if (now - f.lastModified() > 30L * 24 * 60 * 60 * 1000) f.delete()
        }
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
        /** A part file nobody refers to is kept this many days (the record may come back). */
        const val PART_DAYS = 2
    }
}
