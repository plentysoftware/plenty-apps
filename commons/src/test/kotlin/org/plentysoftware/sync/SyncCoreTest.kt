package org.plentysoftware.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

/**
 * The merge, end to end between pretend phones: last change wins, deletes go to the recycle bin, nothing goes back
 * and forth for ever, a record that reached both phones through Plenty Connect too stays one record, and the round
 * protocol over a pretend connection.
 */
class SyncCoreTest {
    /** A pretend app: notes and folders by local id, with a recycle bin. */
    class Phone(val me: String, private val collections: List<String> = listOf("notes")) {
        val notes = LinkedHashMap<String, JsonObject>()
        val bin = ArrayList<String>()
        var next = 1
        var ledger = SyncLedger(me)
        /** Things the app keeps to this phone (Wallet's ID cards). */
        val onlyHere = HashSet<String>()
        var shared: (String) -> String? = { null }
        var writes = 0
        /** The app's files, by hash. */
        val files = HashMap<String, ByteArray>()
        /** Where parts of files on their way in are kept (null: records only). */
        var parts: java.io.File? = null

        fun core() = SyncCore(ledger, collections, SyncLedger.REFS, object : SyncCore.Store {
            override fun files(collection: String, data: JsonObject): List<FileRef> =
                listOfNotNull((data["file"] as? JsonPrimitive)?.content?.let { FileRef(it, (data["size"] as? JsonPrimitive)?.content?.toLongOrNull() ?: -1) })
            override fun openFile(collection: String, ref: FileRef): java.io.InputStream? = files[ref.hash]?.inputStream()
            override fun saveFile(collection: String, ref: FileRef, file: java.io.File): Boolean {
                files[ref.hash] = file.readBytes()
                return true
            }
            override fun records(collection: String) = notes.filterKeys { true }
            override fun include(collection: String, localId: String, data: JsonObject) = localId !in onlyHere
            override fun changedOf(collection: String, data: JsonObject): Long? = (data["changed"] as? JsonPrimitive)?.content?.toLongOrNull()
            override fun sharedIdOf(collection: String, localId: String, data: JsonObject) = shared(localId)
            override fun write(collection: String, localId: String?, data: JsonObject): String {
                writes++
                val id = localId ?: (next++).toString()
                notes[id] = data
                return id
            }
            override fun delete(collection: String, localId: String) {
                notes.remove(localId)?.let { bin.add(localId) }
            }
        }, parts)

        fun add(text: String, changed: Long, folder: String? = null): String {
            val id = (next++).toString()
            notes[id] = note(text, changed, folder)
            return id
        }

        fun texts() = notes.values.map { it["text"]!!.jsonPrimitive.content }.sorted()
    }

    companion object {
        fun note(text: String, changed: Long, folder: String? = null) = buildJsonObject {
            put("text", text)
            put("changed", changed)
            if (folder != null) put("folder", folder)
        }

        /** One round between two pretend phones (each scans, then they swap what changed both ways). */
        fun round(a: Phone, b: Phone, now: Long): Pair<Int, Int> {
            val ca = a.core()
            val cb = b.core()
            assertTrue(ca.scan(now))
            assertTrue(cb.scan(now))
            val (toB, markA) = ca.outgoing(b.me)
            assertTrue(cb.take(a.me, toB))
            ca.delivered(b.me, markA)
            val (toA, markB) = cb.outgoing(a.me)
            assertTrue(ca.take(b.me, toA))
            cb.delivered(a.me, markB)
            return toB.size to toA.size
        }
    }

    @Test
    fun newThingsGoBothWays() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        a.add("shopping", 100)
        b.add("ideas", 200)
        round(a, b, 1000)
        assertEquals(listOf("ideas", "shopping"), a.texts())
        assertEquals(listOf("ideas", "shopping"), b.texts())
    }

    @Test
    fun nothingGoesBackAndForthForEver() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        a.add("one", 100)
        b.add("two", 100)
        round(a, b, 1000)
        // the next rounds have nothing to send either way, and nothing is written again
        val writes = a.writes + b.writes
        val second = round(a, b, 2000)
        val third = round(a, b, 3000)
        assertEquals(0 to 0, third)
        assertTrue(second.first + second.second <= 2) // at most the echo of what each just took, which changes nothing
        assertEquals(writes, a.writes + b.writes)
    }

    @Test
    fun theLastChangeWins() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        val id = a.add("draft", 100)
        round(a, b, 1000)
        val bId = b.notes.keys.single()
        // both change it: b's change is later
        a.notes[id] = note("from a", 5000)
        b.notes[bId] = note("from b", 6000)
        round(a, b, 7000)
        assertEquals(listOf("from b"), a.texts())
        assertEquals(listOf("from b"), b.texts())
        // and a's later change wins next time
        a.notes[id] = note("a again", 9000)
        round(a, b, 10000)
        assertEquals(listOf("a again"), b.texts())
    }

    @Test
    fun aClashOnTheSameMillisecondEndsTheSameOnBothPhones() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        val id = a.add("draft", 100)
        round(a, b, 1000)
        a.notes[id] = note("left", 5000)
        b.notes[b.notes.keys.single()] = note("right", 5000)
        round(a, b, 7000)
        round(a, b, 8000)
        assertEquals(a.texts(), b.texts())
    }

    @Test
    fun aDeleteGoesToTheOtherPhonesRecycleBin() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        val id = a.add("old", 100)
        a.add("keep", 100)
        round(a, b, 1000)
        a.notes.remove(id)
        round(a, b, 2000)
        assertEquals(listOf("keep"), b.texts())
        assertEquals(1, b.bin.size)
        // and it isn't brought back by the other phone
        round(a, b, 3000)
        assertEquals(listOf("keep"), a.texts())
    }

    @Test
    fun aNewerEditBringsADeletedThingBack() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        val id = a.add("note", 100)
        a.add("other", 100)
        round(a, b, 1000)
        a.notes.remove(id)
        // b edits it after a deleted it, before they sync
        b.notes[b.notes.entries.first { it.value["text"]!!.jsonPrimitive.content == "note" }.key] = note("edited", 3000)
        round(a, b, 2500)
        assertEquals(listOf("edited", "other"), a.texts())
        assertEquals(listOf("edited", "other"), b.texts())
    }

    @Test
    fun aBigDeleteWaits() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        repeat(30) { a.add("n$it", 100) }
        round(a, b, 1000)
        a.notes.clear() // an empty read: more often a hiccup than the person deleting everything
        round(a, b, 2000)
        assertEquals(30, b.notes.size)
        round(a, b, 2000 + org.plentysoftware.connect.ConnectPush.CONFIRM_MS)
        assertEquals(0, b.notes.size)
    }

    @Test
    fun aRecordFromPlentyConnectTooIsOneRecord() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        // the same note reached both phones through the server, as local ids 1 (a) and 7 (b)
        a.notes["1"] = note("synced by the server", 100)
        b.notes["7"] = note("synced by the server", 100)
        a.shared = { if (it == "1") "dev_abc.1" else null }
        b.shared = { if (it == "7") "dev_abc.1" else null }
        round(a, b, 1000)
        assertEquals(1, a.notes.size)
        assertEquals(1, b.notes.size)
    }

    @Test
    fun thingsKeptToThisPhoneStayHere() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        val id = a.add("passport", 100)
        a.add("library card", 100)
        a.onlyHere.add(id)
        round(a, b, 1000)
        assertEquals(listOf("library card"), b.texts())
        // turning "this phone only" on later doesn't delete it on the other phone either
        val card = a.notes.keys.first { it != id }
        a.onlyHere.add(card)
        round(a, b, 2000)
        assertEquals(listOf("library card"), b.texts())
    }

    @Test
    fun referencesAreRenamedBetweenPhones() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        b.next = 50 // b's ids are different numbers
        val folder = a.add("Work", 100)
        a.notes[folder] = buildJsonObject {
            put("text", "Work")
            put("kind", "folder")
            put("changed", 100)
        }
        a.add("in the folder", 100, folder = folder)
        round(a, b, 1000)
        val bFolder = b.notes.entries.first { it.value["text"]!!.jsonPrimitive.content == "Work" }.key
        val bNote = b.notes.values.first { it["text"]!!.jsonPrimitive.content == "in the folder" }
        assertEquals(bFolder, bNote["folder"]!!.jsonPrimitive.content)
        // and reading it back on b isn't a change
        assertEquals(0 to 0, round(a, b, 2000).let { round(a, b, 3000) })
    }

    @Test
    fun onlyTheAppsCollectionsAreTaken() {
        val b = Phone("phoneBBBB1")
        val core = b.core()
        core.scan(1000)
        assertTrue(core.take("phoneAAAA1", listOf(SyncLedger.Item("wallet", "x.1", 5, false, note("card", 5)))))
        assertTrue(b.notes.isEmpty())
    }

    @Test
    fun threePhonesEndUpTheSame() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        val c = Phone("phoneCCCC1")
        a.add("from a", 100)
        c.add("from c", 100)
        round(a, b, 1000)
        round(b, c, 2000)
        round(a, b, 3000)
        assertEquals(listOf("from a", "from c"), a.texts())
        assertEquals(a.texts(), b.texts())
        assertEquals(a.texts(), c.texts())
    }

    @Test
    fun theLedgerIsSavedAndReadBack() {
        val a = Phone("phoneAAAA1")
        a.add("one", 100)
        a.core().scan(1000)
        a.ledger.sentTo["peer"] = 4
        val back = SyncLedger.fromJson(a.ledger.toJson())
        assertEquals(a.ledger.seq, back.seq)
        assertEquals(4L, back.sentTo["peer"])
        assertEquals(a.ledger.all().single().id, back.all().single().id)
        assertEquals("1", back.byLocal("notes", "1")!!.local)
    }

    @Test
    fun theHashIgnoresKeyOrder() {
        val x = buildJsonObject {
            put("a", 1)
            put("b", "two")
        }
        val y = buildJsonObject {
            put("b", "two")
            put("a", 1)
        }
        assertEquals(SyncLedger.hashOf(x), SyncLedger.hashOf(y))
        assertFalse(SyncLedger.hashOf(x) == SyncLedger.hashOf(buildJsonObject { put("a", 2); put("b", "two") }))
    }

    @Test
    fun theClashRule() {
        val e = SyncLedger.Entry("notes", "x.1", "1", "h1", 100, false, 1, "")
        assertEquals(SyncLedger.Decision.CREATE, SyncLedger.decide(null, SyncLedger.Item("notes", "x.1", 5, false, note("a", 5))))
        assertEquals(SyncLedger.Decision.TOMBSTONE, SyncLedger.decide(null, SyncLedger.Item("notes", "x.1", 5, true, null)))
        assertEquals(SyncLedger.Decision.KEEP, SyncLedger.decide(e, SyncLedger.Item("notes", "x.1", 99, false, note("older", 99))))
        assertEquals(SyncLedger.Decision.UPDATE, SyncLedger.decide(e, SyncLedger.Item("notes", "x.1", 101, false, note("newer", 101))))
        assertEquals(SyncLedger.Decision.DELETE, SyncLedger.decide(e, SyncLedger.Item("notes", "x.1", 101, true, null)))
        assertEquals(SyncLedger.Decision.KEEP, SyncLedger.decide(e, SyncLedger.Item("notes", "x.1", 99, true, null)))
        val gone = SyncLedger.Entry("notes", "x.1", null, "", 100, true, 1, "")
        assertEquals(SyncLedger.Decision.SAME, SyncLedger.decide(gone, SyncLedger.Item("notes", "x.1", 120, true, null)))
        assertEquals(SyncLedger.Decision.CREATE, SyncLedger.decide(gone, SyncLedger.Item("notes", "x.1", 120, false, note("back", 120))))
    }

    @Test
    fun aRoundOverAConnection() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        a.add("from a", 100)
        b.add("from b", 100)
        val ca = a.core().also { it.scan(1000) }
        val cb = b.core().also { it.scan(1000) }
        fun side(core: SyncCore) = object : SyncWire.Side {
            override fun outgoing(pair: SyncWire.Link) = core.outgoing(pair.peer)
            override fun delivered(pair: SyncWire.Link, mark: Long) = core.delivered(pair.peer, mark)
            override fun take(pair: SyncWire.Link, items: List<SyncLedger.Item>) = core.take(pair.peer, items)
        }
        val key = SyncCrypto.random(32)
        val w = SyncCryptoTest.Wire()
        var result: SyncWire.Result? = null
        val t = thread {
            result = SyncWire.respond(w.a.first, w.a.second, listOf(SyncWire.Link("other", SyncCrypto.random(32)), SyncWire.Link("pair1", key)), side(cb))
        }
        val r = SyncWire.initiate(w.b.first, w.b.second, SyncWire.Link("pair1", key), side(ca))
        t.join(10_000)
        assertEquals("pair1", result!!.pair.id)
        assertEquals(1, r.sent)
        assertEquals(1, r.received)
        assertEquals(listOf("from a", "from b"), a.texts())
        assertEquals(listOf("from a", "from b"), b.texts())
    }

    @Test
    fun aPhoneWithoutThePairKeyGetsNothing() {
        val b = Phone("phoneBBBB1")
        b.add("secret", 100)
        val cb = b.core().also { it.scan(1000) }
        val side = object : SyncWire.Side {
            override fun outgoing(pair: SyncWire.Link) = cb.outgoing(pair.peer)
            override fun delivered(pair: SyncWire.Link, mark: Long) = cb.delivered(pair.peer, mark)
            override fun take(pair: SyncWire.Link, items: List<SyncLedger.Item>) = cb.take(pair.peer, items)
        }
        val w = SyncCryptoTest.Wire()
        var refused = false
        val t = thread {
            try {
                SyncWire.respond(w.a.first, w.a.second, listOf(SyncWire.Link("pair1", SyncCrypto.random(32))), side)
            } catch (_: SyncWire.Refused) {
                refused = true
                w.a.second.close()
            }
        }
        var got: SyncWire.Result? = null
        try {
            got = SyncWire.initiate(w.b.first, w.b.second, SyncWire.Link("pair1", SyncCrypto.random(32)), side)
        } catch (_: Exception) {
        }
        t.join(10_000)
        assertTrue(refused)
        assertNull(got)
    }

    @Test
    fun pagesKeepUnderTheFrameSize() {
        fun item(i: Int, size: Int) = SyncLedger.Item("notes", "n$i", 100L + i, false, note("x".repeat(size), 100L + i))
        // many small records: by count
        val small = SyncWire.pagesOf((1..1000).map { item(it, 10) })
        assertEquals(listOf(400, 400, 200), small.pages.map { it.size })
        assertEquals(1000, small.sent)
        // big records (Notes can be 5 MB each): by size, one big note to a page, small ones fill in after
        val big = SyncWire.pagesOf(listOf(item(1, 5_000_000), item(2, 5_000_000), item(3, 10), item(4, 2_000_000)))
        assertEquals(listOf(1, 3), big.pages.map { it.size })
        big.pages.forEach { page -> assertTrue(page.sumOf { it.toString().toByteArray().size + 1 } <= SyncWire.PAGE_BYTES) }
        // a record too big even alone is left out, and said so; the rest still go
        val tooBig = SyncWire.pagesOf(listOf(item(1, 9_000_000), item(2, 10)))
        assertEquals(1, tooBig.tooBig)
        assertEquals(1, tooBig.sent)
        assertEquals(listOf(1), tooBig.pages.map { it.size })
        // nothing: one empty page, which says so
        assertEquals(listOf(0), SyncWire.pagesOf(emptyList()).pages.map { it.size })
    }

    @Test
    fun bigNotesGoOverAConnection() {
        val a = Phone("phoneAAAA1")
        val b = Phone("phoneBBBB1")
        // three notes of 5 MB: 400 of these in one page would be far over the frame size
        val texts = (1..3).map { n -> ('a' + n).toString().repeat(5_000_000) }
        texts.forEachIndexed { i, t -> a.add(t, 100L + i) }
        val ca = a.core().also { it.scan(1000) }
        val cb = b.core().also { it.scan(1000) }
        fun side(core: SyncCore) = object : SyncWire.Side {
            override fun outgoing(pair: SyncWire.Link) = core.outgoing(pair.peer)
            override fun delivered(pair: SyncWire.Link, mark: Long) = core.delivered(pair.peer, mark)
            override fun take(pair: SyncWire.Link, items: List<SyncLedger.Item>) = core.take(pair.peer, items)
        }
        val key = SyncCrypto.random(32)
        val w = SyncCryptoTest.Wire()
        var result: SyncWire.Result? = null
        val t = thread { result = SyncWire.respond(w.a.first, w.a.second, listOf(SyncWire.Link("pair1", key)), side(cb)) }
        val r = SyncWire.initiate(w.b.first, w.b.second, SyncWire.Link("pair1", key), side(ca))
        t.join(60_000)
        assertEquals(3, r.sent)
        assertEquals(0, r.tooBig)
        assertEquals(3, result!!.received)
        assertEquals(texts.sorted(), b.texts())
    }
}
