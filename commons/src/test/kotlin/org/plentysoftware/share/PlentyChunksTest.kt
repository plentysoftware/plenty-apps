package org.plentysoftware.share

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Random

class PlentyChunksTest {
    private val password = "correct horse".toCharArray()

    private fun data(size: Int) = ByteArray(size).also { Random(size.toLong()).nextBytes(it) }

    private fun lock(plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        PlentyProtect.lockTo(ByteArrayInputStream(plain), out, password)
        return out.toByteArray()
    }

    private fun unlock(locked: ByteArray, pass: CharArray = password): ByteArray {
        val out = ByteArrayOutputStream()
        PlentyProtect.unlockTo(ByteArrayInputStream(locked), out, pass)
        return out.toByteArray()
    }

    @Test
    fun locksAndUnlocksAnySize() {
        for (size in listOf(0, 1, PlentyChunks.PIECE - 1, PlentyChunks.PIECE, PlentyChunks.PIECE + 1, 2 * PlentyChunks.PIECE, 2 * PlentyChunks.PIECE + 12345)) {
            val plain = data(size)
            val locked = lock(plain)
            assertTrue(PlentyProtect.isLocked(locked))
            assertArrayEquals("size $size", plain, unlock(locked))
            // and through the all-in-memory way too
            assertArrayEquals("size $size", plain, PlentyProtect.unlock(locked, password))
        }
    }

    @Test
    fun theOlderKindStillOpens() {
        val plain = data(5000)
        assertArrayEquals(plain, unlock(PlentyProtect.lock(plain, password)))
    }

    @Test
    fun wrongPasswordIsRefused() {
        val locked = lock(data(3 * PlentyChunks.PIECE))
        try {
            unlock(locked, "wrong horse".toCharArray())
            fail("opened with the wrong password")
        } catch (_: PlentyProtect.WrongPassword) {
        }
    }

    @Test
    fun cutShortIsRefused() {
        val locked = lock(data(2 * PlentyChunks.PIECE + 100))
        // without the last piece: the piece before it wasn't sealed as the last one
        val cut = locked.copyOf(locked.size - (100 + 16))
        try {
            unlock(cut)
            fail("opened a file with its end cut off")
        } catch (_: PlentyChunks.Damaged) {
        }
    }

    @Test
    fun aChangedPieceIsRefused() {
        val locked = lock(data(2 * PlentyChunks.PIECE + 100))
        locked[locked.size - 50] = (locked[locked.size - 50].toInt() xor 1).toByte()
        try {
            unlock(locked)
            fail("opened a changed file")
        } catch (_: PlentyChunks.Damaged) {
        }
    }

    @Test
    fun swappedPiecesAreRefused() {
        val plain = data(3 * PlentyChunks.PIECE)
        val locked = lock(plain)
        val head = 8 + 4 + 16 + PlentyChunks.PREFIX
        val p = PlentyChunks.PIECE + 16
        val swapped = locked.copyOf()
        System.arraycopy(locked, head, swapped, head + p, p)
        System.arraycopy(locked, head + p, swapped, head, p)
        try {
            unlock(swapped)
            fail("opened a file with its pieces swapped")
        } catch (_: PlentyProtect.WrongPassword) {
        }
    }
}
