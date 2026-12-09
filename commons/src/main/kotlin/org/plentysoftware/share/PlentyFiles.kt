package org.plentysoftware.share

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Reading files people pick, without letting a huge (or endless) one run the phone out of memory. */
object PlentyFiles {
    /** 200 MB: far more than any Plenty backup, far less than a phone's memory. For things read whole. */
    const val MAX_BYTES = 200L * 1024 * 1024

    /**
     * Bigger than this, a file is worked on from storage, not in memory (and locked or sent a piece at a time).
     * 8 MB: locking or sealing holds the file about three times over, and a phone's app memory can be under 200 MB
     * (a 43 MB Voice Recorder export ran out). Phones that read the older all-at-once kind still read both kinds.
     */
    const val BIG = 8L * 1024 * 1024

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

    @Volatile private var swept = false

    /**
     * Where files being moved in and out are made (in the app's cache: never backed up, and Android can clear it).
     * Anything left from a day ago is removed the first time it's used.
     */
    fun workDir(context: Context): File {
        val dir = File(context.cacheDir, "plenty-move")
        dir.mkdirs()
        if (!swept) {
            swept = true
            val old = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            dir.listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
        }
        return dir
    }

    /** A new empty file to work in. */
    fun temp(context: Context, suffix: String = ".tmp"): File = File.createTempFile("move", suffix, workDir(context))

    /** Copies a picked file into a work file, a piece at a time (any size, as long as there's room). */
    fun copyIn(context: Context, uri: Uri): File {
        val file = temp(context)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Can't read that file.")
            input.use { i -> file.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
            return file
        } catch (e: IOException) {
            file.delete()
            throw if (isFull(e)) IOException("There isn't room on this phone for that file.") else e
        }
    }

    /** The first [n] bytes of [file] (fewer if it's shorter). */
    fun head(file: File, n: Int = 8): ByteArray = file.inputStream().use { input ->
        val b = ByteArray(n)
        val got = PlentyChunks.readFully(input, b)
        b.copyOf(got)
    }

    fun isFull(e: Exception) = (e.message ?: "").contains("ENOSPC") || (e.message ?: "").contains("No space", ignoreCase = true)
}
