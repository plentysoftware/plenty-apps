package org.plentysoftware.sync

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

/**
 * Files the records refer to (recordings, receipts, photos): sent a piece at a time over the round, checked against
 * their hashes, carried on after a cut, only ever files a synced record refers to; and the folder's locked file blobs.
 * Also: unpairing on one phone tells the other at the next contact.
 */
class SyncFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun bytes(n: Int, seed: Int) = ByteArray(n) { ((it * 31 + seed) % 251).toByte() }

    private fun hashOf(b: ByteArray) = FileRef.hashOf(ByteArrayInputStream(b))

    private fun phone(me: String) = SyncCoreTest.Phone(me).also { it.parts = tmp.newFolder() }

    private fun withFile(p: SyncCoreTest.Phone, text: String, data: ByteArray): String {
        val h = hashOf(data)
        p.files[h] = data
        val id = (p.next++).toString()
        p.notes[id] = buildJsonObject {
            put("text", text)
            put("changed", 100)
            put("file", h)
            put("size", data.size)
        }
        return h
    }

    private fun side(core: SyncCore, onUnpaired: (SyncWire.Link) -> Unit = {}) = object : SyncWire.Side {
        override fun outgoing(pair: SyncWire.Link) = core.outgoing(pair.peer)
        override fun delivered(pair: SyncWire.Link, mark: Long) = core.delivered(pair.peer, mark)
        override fun take(pair: SyncWire.Link, items: List<SyncLedger.Item>) = core.take(pair.peer, items)
        override fun unpaired(pair: SyncWire.Link) = onUnpaired(pair)
        override val files: SyncWire.Files? get() = core.takeIf { it.carriesFiles }
    }

    /** One round over a pretend connection; returns (initiator's result, responder's result). */
    private fun round(
        ca: SyncCore, cb: SyncCore, key: ByteArray = ByteArray(32) { 7 }, aGone: Boolean = false, bGone: Boolean = false,
        ua: (SyncWire.Link) -> Unit = {}, ub: (SyncWire.Link) -> Unit = {}, until: Long = Long.MAX_VALUE,
    ): Pair<SyncWire.Result, SyncWire.Result> {
        val w = SyncCryptoTest.Wire()
        var rb: SyncWire.Result? = null
        var err: Throwable? = null
        val t = thread {
            try {
                rb = SyncWire.respond(w.a.first, w.a.second, listOf(SyncWire.Link("pair1", key, bGone)), side(cb, ub), until)
            } catch (e: Throwable) {
                err = e
            }
        }
        val ra = SyncWire.initiate(w.b.first, w.b.second, SyncWire.Link("pair1", key, aGone), side(ca, ua), until)
        t.join(20_000)
        err?.let { throw it }
        return ra to rb!!
    }

    @Test
    fun filesComeWithTheirRecordsBothWays() {
        val a = phone("phoneAAAA1")
        val b = phone("phoneBBBB1")
        val big = bytes(2 * SyncWire.PIECE + 12345, 1) // three pieces
        val small = bytes(10, 2)
        val hBig = withFile(a, "recording", big)
        val hSmall = withFile(b, "receipt", small)
        val ca = a.core().also { it.scan(1000) }
        val cb = b.core().also { it.scan(1000) }
        val (ra, rb) = round(ca, cb)
        assertArrayEquals(big, b.files[hBig])
        assertArrayEquals(small, a.files[hSmall])
        assertEquals(1, ra.files)
        assertEquals(1, rb.files)
        // nothing left half done
        assertTrue(a.parts!!.listFiles()!!.isEmpty())
        assertTrue(b.parts!!.listFiles()!!.isEmpty())
        // next time nothing is wanted
        assertTrue(a.core().also { it.scan(2000) }.wanted().isEmpty())
    }

    @Test
    fun anEmptyFileComesToo() {
        val a = phone("phoneAAAA1")
        val b = phone("phoneBBBB1")
        val h = withFile(a, "empty", ByteArray(0))
        round(a.core().also { it.scan(1000) }, b.core().also { it.scan(1000) })
        assertArrayEquals(ByteArray(0), b.files[h])
    }

    @Test
    fun aFileCutShortCarriesOnFromWhereItStopped() {
        val a = phone("phoneAAAA1")
        val b = phone("phoneBBBB1")
        val data = bytes(SyncWire.PIECE + 500, 3)
        val h = withFile(a, "long", data)
        // the round ran out of time before any of the file went
        round(a.core().also { it.scan(1000) }, b.core().also { it.scan(1000) }, until = 0)
        assertNull(b.files[h])
        // part of it came in an earlier round
        val cb = b.core().also { it.scan(2000) }
        cb.begin(h, 0)
        cb.append(h, data, 0, 700)
        cb.begin(h, 700) // (closes the part file, as a dropped connection would)
        assertEquals(700L, cb.have(h))
        assertEquals(700L, cb.wanted().single().have)
        round(a.core().also { it.scan(2000) }, cb)
        assertArrayEquals(data, b.files[h])
    }

    @Test
    fun aDamagedPartIsThrownAwayNotKept() {
        val a = phone("phoneAAAA1")
        val b = phone("phoneBBBB1")
        val data = bytes(5000, 4)
        val h = withFile(a, "receipt", data)
        round(a.core().also { it.scan(1000) }, b.core().also { it.scan(1000) }, until = 0)
        val cb = b.core().also { it.scan(2000) }
        cb.begin(h, 0)
        cb.append(h, ByteArray(100) { 9 }, 0, 100) // not what the file starts with
        cb.begin(h, 100)
        round(a.core().also { it.scan(2000) }, cb)
        assertNull(b.files[h])
        assertEquals(0L, cb.have(h))
        // the next round brings it whole
        round(a.core().also { it.scan(3000) }, b.core().also { it.scan(3000) })
        assertArrayEquals(data, b.files[h])
    }

    @Test
    fun onlyFilesSyncedRecordsReferToAreSent() {
        val a = phone("phoneAAAA1")
        val secret = bytes(300, 5)
        a.files[hashOf(secret)] = secret // on the phone, but no synced record refers to it
        val kept = withFile(a, "passport", bytes(20, 6))
        a.onlyHere.add(a.notes.keys.single()) // a record kept to this phone: its file isn't sent either
        val ca = a.core().also { it.scan(1000) }
        assertNull(ca.sendable(hashOf(secret)))
        assertNull(ca.sendable(kept))
        assertTrue(ca.wanted().isEmpty())
    }

    @Test
    fun unpairingOnOnePhoneTellsTheOther() {
        val a = phone("phoneAAAA1")
        val b = phone("phoneBBBB1")
        a.add("note", 100)
        var toldA: SyncWire.Link? = null
        var toldB: SyncWire.Link? = null
        val (ra, rb) = round(a.core().also { it.scan(1000) }, b.core().also { it.scan(1000) }, aGone = true, ua = { toldA = it }, ub = { toldB = it })
        assertTrue(ra.unpaired)
        assertTrue(rb.unpaired)
        // a (which unpaired) learns b knows; b forgets the pair. Nothing was synced.
        assertTrue(toldA!!.gone)
        assertFalse(toldB!!.gone)
        assertTrue(b.notes.isEmpty())
    }

    @Test
    fun theListeningPhoneCanSayItUnpairedToo() {
        val a = phone("phoneAAAA1")
        val b = phone("phoneBBBB1")
        var toldA: SyncWire.Link? = null
        val (ra, _) = round(a.core().also { it.scan(1000) }, b.core().also { it.scan(1000) }, bGone = true, ua = { toldA = it })
        assertTrue(ra.unpaired)
        assertFalse(toldA!!.gone)
    }

    @Test
    fun folderBlobsAreLockedAndOpenWithTheSamePassword() {
        val data = bytes(SyncWire.PIECE + 77, 8)
        val h = hashOf(data)
        val salt = SyncCrypto.random(16)
        val key = SyncCrypto.passwordKey("folder pw".toCharArray(), salt, 1000)
        val out = ByteArrayOutputStream()
        SyncFolderFile.sealBlob(ByteArrayInputStream(data), out, h, key, salt, 1000)
        val sealed = out.toByteArray()
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains(String(data.copyOf(64), Charsets.ISO_8859_1)))
        val keys = SyncFolderFile.Keys { s, r -> SyncCrypto.passwordKey("folder pw".toCharArray(), s, r) }
        val back = ByteArrayOutputStream()
        SyncFolderFile.openBlob(ByteArrayInputStream(sealed), back, h, keys, allowPlain = false)
        assertArrayEquals(data, back.toByteArray())
        // the wrong password, or the blob passed off as another file: refused
        try {
            SyncFolderFile.openBlob(ByteArrayInputStream(sealed), ByteArrayOutputStream(), h, SyncFolderFile.Keys { s, r -> SyncCrypto.passwordKey("other".toCharArray(), s, r) }, false)
            fail("opened with the wrong password")
        } catch (_: SyncFolderFile.Locked) {
        }
        try {
            SyncFolderFile.openBlob(ByteArrayInputStream(sealed), ByteArrayOutputStream(), hashOf(bytes(5, 1)), keys, false)
            fail("opened as another file")
        } catch (_: SyncFolderFile.Locked) {
        }
        // too big for the limit: refused
        try {
            SyncFolderFile.openBlob(ByteArrayInputStream(sealed), ByteArrayOutputStream(), h, keys, false, max = 100)
            fail("took more than the limit")
        } catch (_: java.io.IOException) {
        }
    }

    @Test
    fun unlockedFolderBlobsOnlyWhenNothingIsLocked() {
        val data = bytes(50, 9)
        val h = hashOf(data)
        val out = ByteArrayOutputStream()
        SyncFolderFile.sealBlob(ByteArrayInputStream(data), out, h, null, null)
        val keys = SyncFolderFile.Keys { _, _ -> null }
        val back = ByteArrayOutputStream()
        SyncFolderFile.openBlob(ByteArrayInputStream(out.toByteArray()), back, h, keys, allowPlain = true)
        assertArrayEquals(data, back.toByteArray())
        try {
            SyncFolderFile.openBlob(ByteArrayInputStream(out.toByteArray()), ByteArrayOutputStream(), h, keys, allowPlain = false)
            fail("took an unlocked file where everything is locked")
        } catch (_: SyncFolderFile.Locked) {
        }
        assertEquals(h, SyncFolderFile.hashOf(SyncFolderFile.blobName(h)))
        assertNull(SyncFolderFile.hashOf("../x.plentyfile"))
    }
}
