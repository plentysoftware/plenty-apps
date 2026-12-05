package org.plentysoftware.share

import org.plentysoftware.connect.ConnectBox
import org.plentysoftware.connect.ConnectProtocol
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom
import java.util.Base64
import kotlin.concurrent.thread

/**
 * Sends a file straight to another phone on the same Wi-Fi. This phone shows a QR code holding its address,
 * a one-time token and a one-time key; the other phone scans it and fetches the file, encrypted with that key
 * (AES-256-GCM, the same as Plenty Connect's link). Nothing goes through any server or the internet. The
 * sender stops after the file has been fetched (or after 10 minutes).
 *
 * Small files go as one sealed box. Files bigger than [PlentyFiles.BIG] go a piece at a time (see [PlentyChunks]):
 * "PLNTYLN2" | nonce start (7) | pieces, so neither phone holds all of it in memory.
 */
object PlentyLan {
    const val SCHEME = "plentysend"
    private const val WAIT = 10 * 60 * 1000L
    private const val MAX_RECEIVE = 512 * 1024 * 1024
    private val random = SecureRandom()
    private val MAGIC2 = "PLNTYLN2".toByteArray(Charsets.US_ASCII)

    data class Offer(val host: String, val port: Int, val token: String, val key: ByteArray, val app: String, val name: String) {
        fun link(): String = "$SCHEME://v1?h=$host:$port&t=$token&k=${ConnectProtocol.b64u(key)}&a=${enc(app)}&n=${enc(name)}"
    }

    /** A sender: [stop] it when the QR code is closed. */
    class Sender internal constructor(val offer: Offer, private val socket: ServerSocket) {
        @Volatile var fetched = false
            internal set

        /** The address of the phone that fetched it (shown to the person: "Sent to 192.168.1.23"), once [fetched]. */
        @Volatile var fetchedBy: String? = null
            internal set

        /** How much was sent (bytes on the wire). */
        @Volatile var sentBytes: Long = 0
            internal set

        fun stop() = try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    /** This phone's address on the Wi-Fi (or hotspot), or null if it isn't on one. */
    fun localAddress(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) {
        null
    }

    /** Starts offering [bytes]. [onFetched] runs (off the main thread) once the other phone has them. */
    fun send(app: String, name: String, bytes: ByteArray, onFetched: () -> Unit): Sender? =
        send(app, name, PlentyExport("", "application/octet-stream", bytes), onFetched)

    /** Starts offering [export] (any size). [onFetched] runs (off the main thread) once the other phone has it. */
    fun send(app: String, name: String, export: PlentyExport, onFetched: () -> Unit): Sender? {
        val host = localAddress() ?: return null
        val token = ConnectProtocol.b64u(ByteArray(16).also { random.nextBytes(it) })
        val key = ByteArray(32).also { random.nextBytes(it) }
        val big = export.file != null && export.size > PlentyFiles.BIG
        val sealed = if (big) null else ConnectBox.sealWith(key, export.bytes)
        val prefix = ByteArray(PlentyChunks.PREFIX).also { random.nextBytes(it) }
        val length = sealed?.size?.toLong() ?: run {
            val pieces = maxOf(1L, (export.size + PlentyChunks.PIECE - 1) / PlentyChunks.PIECE)
            MAGIC2.size + PlentyChunks.PREFIX + export.size + pieces * 16
        }
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(host, 0))
        socket.soTimeout = 1000
        val sender = Sender(Offer(host, socket.localPort, token, key, app, name), socket)
        thread(name = "plenty-lan-send", isDaemon = true) {
            val until = System.currentTimeMillis() + WAIT
            while (!socket.isClosed && System.currentTimeMillis() < until) {
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                try {
                    client.soTimeout = 10_000
                    // Read the request with a size limit, so another device on the Wi-Fi can't fill this phone's memory.
                    val input = client.getInputStream()
                    val request = readLimitedLine(input)
                    var headers = 0
                    while (headers++ < 64 && readLimitedLine(input).isNotEmpty()) {
                        // skip the headers, up to the blank line that ends them
                    }
                    // Compared in constant time, so the token can't be guessed a letter at a time.
                    val asked = request.removePrefix("GET /").substringBefore(' ')
                    val ok = request.startsWith("GET /") && java.security.MessageDigest.isEqual(asked.toByteArray(), token.toByteArray())
                    val out = client.getOutputStream()
                    if (ok) {
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: $length\r\nConnection: close\r\n\r\n".toByteArray())
                        if (sealed != null) {
                            out.write(sealed)
                        } else {
                            client.soTimeout = 60_000
                            val header = MAGIC2 + prefix
                            val buffered = out.buffered(256 * 1024)
                            buffered.write(header)
                            export.open().use { i -> PlentyChunks.seal(javax.crypto.spec.SecretKeySpec(key, "AES"), prefix, header, i, buffered) }
                            buffered.flush()
                        }
                    } else {
                        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                    out.flush()
                    if (ok) {
                        sender.fetchedBy = client.inetAddress?.hostAddress
                        sender.sentBytes = length
                        sender.fetched = true
                        onFetched()
                        break
                    }
                } catch (_: IOException) {
                } finally {
                    try {
                        client.close()
                    } catch (_: IOException) {
                    }
                }
            }
            sender.stop()
        }
        return sender
    }

    /** One line of an HTTP request, at most 4 KB. */
    private fun readLimitedLine(input: java.io.InputStream): String {
        val out = StringBuilder()
        while (out.length < 4096) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) out.append(c.toChar())
        }
        return out.toString()
    }

    private fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    /** Reads a scanned `plentysend://` link, or null if it isn't one. */
    fun parse(text: String): Offer? {
        val uri = try {
            java.net.URI(text.trim())
        } catch (_: Exception) {
            return null
        }
        if (uri.scheme != SCHEME || uri.host != "v1") return null
        val q = (uri.rawQuery ?: return null).split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
        val hostPort = q["h"] ?: return null
        val host = hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val token = q["t"]?.takeIf { Regex("^[A-Za-z0-9_-]{16,40}$").matches(it) } ?: return null
        val key = try {
            Base64.getUrlDecoder().decode(q["k"] ?: return null)
        } catch (_: Exception) {
            return null
        }
        if (key.size != 32 || !Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$").matches(host)) return null
        // Only phones on the same Wi-Fi: a code can't send this phone off to an address on the internet.
        if (!org.plentysoftware.PlentyNet.isLocal(host)) return null
        return Offer(host, port, token, key, q["a"].orEmpty(), q["n"].orEmpty())
    }

    /**
     * Fetches and opens what another phone is offering, into a work file (any size). Call off the main thread.
     * The caller deletes the file when done.
     */
    fun receive(context: android.content.Context, offer: Offer): java.io.File {
        val c = URL("http://${offer.host}:${offer.port}/${offer.token}").openConnection() as HttpURLConnection
        val file = PlentyFiles.temp(context)
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 60_000
            if (c.responseCode != 200) throw IOException("The other phone has stopped sending. Ask them to show the code again.")
            // the sender always says how much is coming: never take more than that (or more than there's room for)
            val announced = c.contentLengthLong
            if (announced <= 0) throw IOException("What the other phone is sending didn't say its size, so it wasn't used.")
            if (announced > (file.parentFile?.usableSpace ?: Long.MAX_VALUE)) throw IOException("There isn't room on this phone for that file.")
            Bounded(c.inputStream, announced).buffered(256 * 1024).use { input ->
                val magic = ByteArray(MAGIC2.size)
                val got = PlentyChunks.readFully(input, magic)
                if (got == magic.size && magic.contentEquals(MAGIC2)) {
                    val prefix = ByteArray(PlentyChunks.PREFIX)
                    if (PlentyChunks.readFully(input, prefix) < prefix.size) throw IOException("What arrived was damaged, so it wasn't used. Try again.")
                    try {
                        file.outputStream().buffered(256 * 1024).use { o ->
                            PlentyChunks.open(javax.crypto.spec.SecretKeySpec(offer.key, "AES"), prefix, magic + prefix, input, o)
                        }
                    } catch (_: PlentyChunks.Damaged) {
                        throw IOException("What arrived was damaged, so it wasn't used. Try again.")
                    }
                } else {
                    // one sealed box (small files, and phones with shared code from before 0.12)
                    val blob = magic.copyOf(got) + PlentyFiles.readLimited(input, MAX_RECEIVE.toLong())
                    val plain = try {
                        ConnectBox.openWith(offer.key, blob)
                    } catch (_: Exception) {
                        throw IOException("What arrived was damaged, so it wasn't used. Try again.")
                    }
                    file.writeBytes(plain)
                }
            }
            return file
        } catch (e: Exception) {
            file.delete()
            if (PlentyFiles.isFull(e)) throw IOException("There isn't room on this phone for that file.")
            throw e
        } finally {
            c.disconnect()
        }
    }

    /** Reads at most [limit] bytes from [input]: anything past it is refused, so a sender can't fill the phone. */
    private class Bounded(private val input: java.io.InputStream, private val limit: Long) : java.io.FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0 && ++count > limit) throw IOException("The other phone sent more than it said, so it wasn't used.")
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                count += n
                if (count > limit) throw IOException("The other phone sent more than it said, so it wasn't used.")
            }
            return n
        }
    }

    /** Fetches and opens what another phone is offering, all in memory (small things only). Call off the main thread. */
    fun receive(offer: Offer): ByteArray {
        val c = URL("http://${offer.host}:${offer.port}/${offer.token}").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 60_000
            if (c.responseCode != 200) throw IOException("The other phone has stopped sending. Ask them to show the code again.")
            val blob = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_RECEIVE) throw IOException("What the other phone is sending is too big.")
                }
                out.toByteArray()
            }
            return try {
                ConnectBox.openWith(offer.key, blob)
            } catch (_: Exception) {
                throw IOException("What arrived was damaged, so it wasn't used. Try again.")
            }
        } finally {
            c.disconnect()
        }
    }
}
