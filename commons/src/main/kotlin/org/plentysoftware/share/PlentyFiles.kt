package org.plentysoftware.share

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** Reading files people pick, without letting a huge (or endless) one run the phone out of memory. */
object PlentyFiles {
    /** 200 MB: far more than any Plenty backup, far less than a phone's memory. */
    const val MAX_BYTES = 200L * 1024 * 1024

    fun readLimited(input: InputStream, max: Long = MAX_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw IOException("That file is too big to bring in.")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
