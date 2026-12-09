package org.plentysoftware.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlentyProtectTest {
    private val data = "Tom Reid, 0423 118 902".toByteArray()

    @Test
    fun locksAndUnlocks() {
        val locked = PlentyProtect.lock(data, "correct horse".toCharArray())
        assertTrue(PlentyProtect.isLocked(locked))
        assertFalse(String(locked, Charsets.ISO_8859_1).contains("Tom Reid"))
        assertArrayEquals(data, PlentyProtect.unlock(locked, "correct horse".toCharArray()))
    }

    @Test
    fun wrongPasswordIsRefused() {
        val locked = PlentyProtect.lock(data, "correct horse".toCharArray())
        try {
            PlentyProtect.unlock(locked, "wrong horse".toCharArray())
            fail("opened with the wrong password")
        } catch (_: PlentyProtect.WrongPassword) {
        }
    }

    @Test
    fun anyChangeIsRefused() {
        val locked = PlentyProtect.lock(data, "correct horse".toCharArray())
        for (i in listOf(9, 20, 40, locked.size - 1)) {
            val bad = locked.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            try {
                PlentyProtect.unlock(bad, "correct horse".toCharArray())
                fail("a changed file opened (byte $i)")
            } catch (_: PlentyProtect.WrongPassword) {
            }
        }
    }

    @Test
    fun plainFilesArentLocked() {
        assertFalse(PlentyProtect.isLocked(data))
        assertFalse(PlentyProtect.isLocked("PLNTYLK1".toByteArray()))
    }

    @Test
    fun eachLockIsDifferent() {
        val a = PlentyProtect.lock(data, "correct horse".toCharArray())
        val b = PlentyProtect.lock(data, "correct horse".toCharArray())
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun aFileJustOverTheLimitLocksAPieceAtATimeAndOpensAgain() {
        // 8 MB and a bit: big enough to go the streamed way, which older phones read too (unlock reads both kinds)
        val big = ByteArray((PlentyFiles.BIG + 12_345).toInt()) { (it * 31 + 7).toByte() }
        val locked = java.io.ByteArrayOutputStream()
        PlentyProtect.lockTo(java.io.ByteArrayInputStream(big), locked, "correct horse".toCharArray())
        assertTrue(PlentyProtect.isLocked(locked.toByteArray()))
        val back = java.io.ByteArrayOutputStream()
        PlentyProtect.unlockTo(java.io.ByteArrayInputStream(locked.toByteArray()), back, "correct horse".toCharArray())
        assertArrayEquals(big, back.toByteArray())
        assertArrayEquals(big, PlentyProtect.unlock(locked.toByteArray(), "correct horse".toCharArray()))
    }

    @Test
    fun theLimitKeepsLockingSmallOnAPhone() {
        // locking in memory holds about three copies: the limit must stay small next to a phone's app memory
        assertTrue(PlentyFiles.BIG <= 16L * 1024 * 1024)
    }
}
