package org.plentysoftware.connect

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest

/** A file on the server comes down a piece at a time into a stream: in order, asked again when a piece fails, checked. */
class ConnectPiecesTest {
    private class Oops(val code: String) : IOException(code)

    private val file = ByteArray(10_000) { (it * 31 + 7).toByte() }
    private val hash = ConnectProtocol.b64u(MessageDigest.getInstance("SHA-256").digest(file))

    private fun piece(offset: Long, length: Long) = file.copyOfRange(offset.toInt(), minOf(file.size, (offset + length).toInt()))

    @Test
    fun comesDownInOrderAndChecked() {
        val out = ByteArrayOutputStream()
        val asked = ArrayList<Pair<Long, Long>>()
        val progress = ArrayList<Long>()
        val n = ConnectPieces.copy(file.size.toLong(), 4096, hash, out, { o, l -> asked.add(o to l); piece(o, l) },
            { false }, { c, _ -> Oops(c) }, onProgress = { got, _ -> progress.add(got) })
        assertEquals(file.size.toLong(), n)
        assertArrayEquals(file, out.toByteArray())
        assertEquals(listOf(0L to 4096L, 4096L to 4096L, 8192L to 1808L), asked)
        assertEquals(listOf(0L, 4096L, 8192L, 10_000L), progress)
    }

    @Test
    fun aPieceThatFailsIsAskedForAgain() {
        var fails = 2
        val out = ByteArrayOutputStream()
        val waits = ArrayList<Int>()
        ConnectPieces.copy(file.size.toLong(), 4096, hash, out, { o, l ->
            if (o == 4096L && fails-- > 0) throw Oops("unreachable")
            piece(o, l)
        }, { it is Oops && it.code == "unreachable" }, { c, _ -> Oops(c) }, wait = { waits.add(it) })
        assertArrayEquals(file, out.toByteArray())
        assertEquals(listOf(1, 2), waits)
    }

    @Test
    fun givesUpAfterTooManyOrOnAnotherError() {
        try {
            ConnectPieces.copy(file.size.toLong(), 4096, hash, ByteArrayOutputStream(), { _, _ -> throw Oops("unreachable") },
                { true }, { c, _ -> Oops(c) })
            fail()
        } catch (e: Oops) {
            assertEquals("unreachable", e.code)
        }
        var calls = 0
        try {
            ConnectPieces.copy(file.size.toLong(), 4096, hash, ByteArrayOutputStream(), { _, _ -> calls++; throw Oops("not-found") },
                { (it as Oops).code == "unreachable" }, { c, _ -> Oops(c) })
            fail()
        } catch (e: Oops) {
            assertEquals("not-found", e.code)
        }
        assertEquals(1, calls)
    }

    @Test
    fun damagedOrOddAnswersAreRefused() {
        fun code(fetch: (Long, Long) -> ByteArray, expected: String = hash): String = try {
            ConnectPieces.copy(file.size.toLong(), 4096, expected, ByteArrayOutputStream(), fetch, { false }, { c, _ -> Oops(c) })
            "ok"
        } catch (e: Oops) {
            e.code
        }
        assertEquals("checksum", code({ o, l -> piece(o, l).also { if (o == 0L) it[0] = (it[0] + 1).toByte() } }))
        assertEquals("server", code({ _, _ -> ByteArray(0) }))
        assertEquals("server", code({ _, _ -> ByteArray(5000) }))
        assertEquals("checksum", code({ o, l -> piece(o, l) }, expected = "x".repeat(43)))
        // a short piece is carried on from where it stopped
        assertEquals("ok", code({ o, l -> piece(o, minOf(l, 1000)) }))
    }

    @Test
    fun anEmptyFileIsFine() {
        val empty = ConnectProtocol.b64u(MessageDigest.getInstance("SHA-256").digest(ByteArray(0)))
        val out = ByteArrayOutputStream()
        assertEquals(0L, ConnectPieces.copy(0, 4096, empty, out, { _, _ -> fail(); ByteArray(0) }, { false }, { c, _ -> Oops(c) }))
        assertTrue(out.size() == 0)
    }
}
