package org.plentysoftware.connect

import java.io.OutputStream
import java.security.MessageDigest

/**
 * A file down a piece at a time, straight into a stream: each piece its own (encrypted) request, a piece that
 * didn't come is asked for again, and the whole is checked against its hash at the end. Used by
 * [ConnectClient.downloadStream] for files on the server (/api/v1/files/<hash>), which a 0.20 server only sends
 * through the encrypted link.
 *
 * Plain Kotlin (no Android), so it's tested on its own (ConnectPiecesTest).
 */
internal object ConnectPieces {
    /** How many times one piece is asked for again before giving up. */
    const val RETRIES = 5

    /**
     * Fetches [size] bytes in pieces of [piece] with [fetch] (offset, length), writes them to [out] in order and
     * checks the SHA-256 (base64url) against [expected]. [retryable] says whether a failed piece is worth asking for
     * again (the server couldn't be reached for a moment); [wait] is called before each retry with its number.
     * [fail] makes the error thrown ("server" when a piece is empty or too long, "checksum" when the whole doesn't
     * match). Returns the byte count.
     */
    fun copy(
        size: Long,
        piece: Long,
        expected: String,
        out: OutputStream,
        fetch: (offset: Long, length: Long) -> ByteArray,
        retryable: (Exception) -> Boolean,
        fail: (code: String, message: String) -> Exception,
        wait: (attempt: Int) -> Unit = {},
        onProgress: ((got: Long, size: Long) -> Unit)? = null,
    ): Long {
        require(size >= 0 && piece > 0)
        val md = MessageDigest.getInstance("SHA-256")
        var got = 0L
        while (got < size) {
            onProgress?.invoke(got, size)
            val want = minOf(piece, size - got)
            var attempt = 0
            var bytes: ByteArray? = null
            while (bytes == null) {
                try {
                    bytes = fetch(got, want)
                } catch (e: Exception) {
                    if (++attempt > RETRIES || !retryable(e)) throw e
                    wait(attempt)
                }
            }
            if (bytes.isEmpty()) throw fail("server", "The server sent nothing for part of the file.")
            if (bytes.size > want) throw fail("server", "The server sent more than it said, so it was ignored.")
            out.write(bytes)
            md.update(bytes)
            got += bytes.size
        }
        out.flush()
        onProgress?.invoke(size, size)
        if (ConnectProtocol.b64u(md.digest()) != expected) throw fail("checksum", "The file came down damaged. Try again.")
        return got
    }
}
