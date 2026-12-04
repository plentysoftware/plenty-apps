package org.plentysoftware.share

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM over a file of any size, a piece at a time, so a long recording can be locked or sent without
 * holding all of it in memory. Each 1 MiB piece is sealed on its own with a nonce made of a 7-byte random start,
 * the piece's number (4 bytes) and whether it's the last one (1 byte), and the file's header as associated data.
 * Pieces can't be dropped, swapped, repeated or cut off at the end without the file failing to open.
 */
internal object PlentyChunks {
    const val PIECE = 1 shl 20
    const val PREFIX = 7
    private const val TAG = 16

    class Damaged(val first: Boolean) : IOException("That file is damaged, so it wasn't used.")

    private fun nonce(prefix: ByteArray, i: Long, last: Boolean): ByteArray {
        if (i > 0xFFFFFFFFL) throw IOException("That file is too big.")
        val n = ByteArray(12)
        System.arraycopy(prefix, 0, n, 0, PREFIX)
        n[7] = (i ushr 24).toByte()
        n[8] = (i ushr 16).toByte()
        n[9] = (i ushr 8).toByte()
        n[10] = i.toByte()
        n[11] = if (last) 1 else 0
        return n
    }

    /** Reads until [buf] is full or the file ends; how much it read. */
    fun readFully(input: InputStream, buf: ByteArray): Int {
        var n = 0
        while (n < buf.size) {
            val r = input.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    fun seal(key: SecretKey, prefix: ByteArray, aad: ByteArray, input: InputStream, out: OutputStream) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        var buf = ByteArray(PIECE)
        var next = ByteArray(PIECE)
        var n = readFully(input, buf)
        var i = 0L
        while (true) {
            // read the next piece first: that's how the last one is known
            val m = if (n < PIECE) 0 else readFully(input, next)
            val last = m == 0
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, i, last)))
            c.updateAAD(aad)
            out.write(c.doFinal(buf, 0, n))
            if (last) break
            val t = buf
            buf = next
            next = t
            n = m
            i++
        }
    }

    /** Throws [Damaged] (first = true if the very first piece didn't open: usually the wrong key or password). */
    fun open(key: SecretKey, prefix: ByteArray, aad: ByteArray, input: InputStream, out: OutputStream) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        var buf = ByteArray(PIECE + TAG)
        var next = ByteArray(PIECE + TAG)
        var n = readFully(input, buf)
        var i = 0L
        while (true) {
            if (n < TAG) throw Damaged(i == 0L)
            val m = if (n < PIECE + TAG) 0 else readFully(input, next)
            val last = m == 0
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, i, last)))
            c.updateAAD(aad)
            val plain = try {
                c.doFinal(buf, 0, n)
            } catch (_: AEADBadTagException) {
                throw Damaged(i == 0L)
            }
            out.write(plain)
            if (last) break
            val t = buf
            buf = next
            next = t
            n = m
            i++
        }
    }
}
