package org.plentysoftware.sync

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** One phone's sync file in a shared folder: locked unless the person chose otherwise, and checked when read. */
class SyncFolderFileTest {
    private val items = listOf(
        SyncLedger.Item("notes", "phoneAAAA1.1", 100, false, buildJsonObject { put("text", "hello") }),
        SyncLedger.Item("notes", "phoneAAAA1.2", 200, true, null),
    )
    private val content = SyncFolderFile.Content("notes", "phoneAAAA1", "Pixel 8", 1234, items)
    private val rounds = 1000

    private fun keysFor(password: String) = SyncFolderFile.Keys { salt, r -> SyncCrypto.passwordKey(password.toCharArray(), salt, r) }

    @Test
    fun aLockedFileOpensWithTheSamePassword() {
        val salt = SyncCrypto.random(16)
        val key = SyncCrypto.passwordKey("same password".toCharArray(), salt, rounds)
        val bytes = SyncFolderFile.encode(content, key, salt, rounds)
        // nothing readable in it
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("hello"))
        val back = SyncFolderFile.decode(bytes, keysFor("same password"), allowPlain = false)
        assertEquals("notes", back.app)
        assertEquals("phoneAAAA1", back.phone)
        assertEquals("Pixel 8", back.name)
        assertEquals(2, back.items.size)
        assertEquals("hello", back.items[0].data!!["text"]!!.jsonPrimitive.content)
        assertTrue(back.items[1].deleted)
        assertEquals(200L, back.items[1].changed)
    }

    @Test
    fun anotherPasswordDoesntOpenIt() {
        val salt = SyncCrypto.random(16)
        val bytes = SyncFolderFile.encode(content, SyncCrypto.passwordKey("right one".toCharArray(), salt, rounds), salt, rounds)
        try {
            SyncFolderFile.decode(bytes, keysFor("wrong one"), allowPlain = false)
            fail("opened with the wrong password")
        } catch (_: SyncFolderFile.Locked) {
        }
    }

    @Test
    fun aChangedFileDoesntOpen() {
        val salt = SyncCrypto.random(16)
        val key = SyncCrypto.passwordKey("pw pw pw pw".toCharArray(), salt, rounds)
        val bytes = SyncFolderFile.encode(content, key, salt, rounds)
        bytes[bytes.size - 5] = (bytes[bytes.size - 5].toInt() xor 1).toByte()
        try {
            SyncFolderFile.decode(bytes, keysFor("pw pw pw pw"), allowPlain = false)
            fail("opened a changed file")
        } catch (_: SyncFolderFile.Locked) {
        }
    }

    @Test
    fun anUnlockedFileIsOnlyReadWhenThisPhoneDoesntLockEither() {
        val bytes = SyncFolderFile.encode(content, null, null)
        assertEquals(2, SyncFolderFile.decode(bytes, keysFor("x"), allowPlain = true).items.size)
        try {
            SyncFolderFile.decode(bytes, keysFor("x"), allowPlain = false)
            fail("took an unlocked file where everything is locked")
        } catch (_: SyncFolderFile.Locked) {
        }
    }

    @Test
    fun somethingElseIsntTaken() {
        try {
            SyncFolderFile.decode("not a sync file".toByteArray(), keysFor("x"), allowPlain = true)
            fail("read something else")
        } catch (_: SyncFolderFile.NotOurs) {
        }
        assertNull(SyncFolderFile.header(ByteArray(3)))
    }

    @Test
    fun fileNamesSayTheAppAndThePhone() {
        val name = SyncFolderFile.fileName("notes", "phoneAAAA1")
        assertEquals("notes-phoneAAAA1.plentysync", name)
        assertEquals("phoneAAAA1", SyncFolderFile.phoneOf("notes", name))
        assertNull(SyncFolderFile.phoneOf("todo", name))
        assertNull(SyncFolderFile.phoneOf("notes", "notes-../evil.plentysync"))
        assertNull(SyncFolderFile.phoneOf("notes", "notes-phoneAAAA1.plentysync.tmp"))
    }

    @Test
    fun twoPhonesSyncThroughTheirFiles() {
        val a = SyncCoreTest.Phone("phoneAAAA1")
        val b = SyncCoreTest.Phone("phoneBBBB1")
        a.add("from a", 100)
        b.add("from b", 100)
        val salt = SyncCrypto.random(16)
        val key = SyncCrypto.passwordKey("shared pw".toCharArray(), salt, rounds)
        val ca = a.core().also { it.scan(1000) }
        val cb = b.core().also { it.scan(1000) }
        val fileA = SyncFolderFile.encode(SyncFolderFile.Content("notes", a.me, "A", 1, ca.snapshot()), key, salt, rounds)
        val fileB = SyncFolderFile.encode(SyncFolderFile.Content("notes", b.me, "B", 1, cb.snapshot()), key, salt, rounds)
        assertTrue(cb.take(a.me, SyncFolderFile.decode(fileA, keysFor("shared pw"), false).items))
        assertTrue(ca.take(b.me, SyncFolderFile.decode(fileB, keysFor("shared pw"), false).items))
        assertEquals(listOf("from a", "from b"), a.texts())
        assertEquals(listOf("from a", "from b"), b.texts())
    }
}
