package org.plentysoftware.sync

import java.io.File

/**
 * A file a record refers to: by its hash (SHA-256 of what's in it, base64url without padding: the same name Plenty
 * Connect gives a file, the "hash" [org.plentysoftware.connect.ConnectClient.uploadFile] returns and records store),
 * its size in bytes if known (-1 if not), and its type.
 */
class FileRef(val hash: String, val size: Long = -1, val type: String = "application/octet-stream") {
    companion object {
        val HASH = Regex("^[A-Za-z0-9_-]{43}$")

        /** A file's hash, as Plenty Connect makes it. */
        fun hashOf(file: File): String = file.inputStream().use { hashOf(it) }

        fun hashOf(input: java.io.InputStream): String {
            val md = java.security.MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
            return SyncCrypto.b64u(md.digest())
        }
    }
}
