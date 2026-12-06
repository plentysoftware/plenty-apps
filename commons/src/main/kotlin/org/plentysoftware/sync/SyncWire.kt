package org.plentysoftware.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * What two paired phones say to each other, over any pair of streams (a Wi-Fi socket on the phone, pipes in the
 * tests). Pure Kotlin. See sync-engine.md for the whole protocol.
 *
 * Frames are a 4-byte length then the bytes (at most [MAX_FRAME]). A round:
 *  1. The phone that connects (I): "PSY1" | nonce (32) | its fresh P-256 key | a hint (16) saying which pair, that
 *     only the paired phone can read.
 *  2. The listening phone (R) finds the pair, answers: nonce (32) | its fresh key | proof it has the pair key.
 *  3. I checks the proof and sends its own. From here everything is sealed ([SyncCrypto.Channel]).
 *  4. I sends what changed since R last had everything (in pages), R takes it and says ok; then the other way.
 */
object SyncWire {
    const val MAX_FRAME = 8 * 1024 * 1024
    private val MAGIC = "PSY1".toByteArray()
    /** Records per page. */
    const val PAGE = 400

    /**
     * Most bytes of records in one page, so a page always fits in a frame ([MAX_FRAME]) with room for the page's own
     * words and the seal: a few big notes (up to 5 MB each) go in pages of their own.
     */
    const val PAGE_BYTES = MAX_FRAME - 64 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    class Refused(message: String) : IOException(message)

    fun writeFrame(out: OutputStream, bytes: ByteArray) {
        require(bytes.size <= MAX_FRAME) { "frame too big" }
        val d = DataOutputStream(out)
        d.writeInt(bytes.size)
        d.write(bytes)
        d.flush()
    }

    fun readFrame(input: InputStream): ByteArray {
        val d = DataInputStream(input)
        val n = d.readInt()
        if (n < 0 || n > MAX_FRAME) throw Refused("frame too big")
        val b = ByteArray(n)
        d.readFully(b)
        return b
    }

    /**
     * One pair, as a round needs it: its id (the same on both phones), the app's key for it, and whether this phone
     * has unpaired it (then the round only tells the other phone so, and it stops looking).
     */
    class Link(val id: String, val appKey: ByteArray, val gone: Boolean = false) {
        /** The key for the other phone in the ledger (where things came from, how far it has everything). */
        val peer: String get() = "p:$id"
    }

    /** This phone's side of a round: what it sends, and what it does with what comes. */
    interface Side {
        /** What changed since [pair]'s phone last had everything, and the mark to remember once it has it. */
        fun outgoing(pair: Link): Pair<List<SyncLedger.Item>, Long>

        /** The other phone has everything up to [mark]. */
        fun delivered(pair: Link, mark: Long)

        /** Takes what came from [pair]'s phone. False if something couldn't be taken (it's sent again next time). */
        fun take(pair: Link, items: List<SyncLedger.Item>): Boolean

        /**
         * One of the two phones unpaired: if this one did ([Link.gone]), the other phone now knows (forget the note);
         * if the other did, forget the pair here.
         */
        fun unpaired(pair: Link) {}

        /** The files the records refer to (none: records only). */
        val files: Files? get() = null
    }

    /** A file one phone wants: by its hash (SHA-256, base64url, as Plenty Connect names files), and how much it has. */
    class Want(val hash: String, val have: Long)

    /** Files on this phone, for a round (see [SyncCore]): what's wanted, what can be sent, and the part files. */
    interface Files {
        /** Files the synced records refer to that aren't on this phone. */
        fun wanted(): List<Want>

        /** The size of a file this phone may send (one its synced records refer to, and that's here), or null. */
        fun sendable(hash: String): Long?

        /** The file from [from] bytes on. */
        fun open(hash: String, from: Long): InputStream?

        /** How much of a file has come so far (its part file). */
        fun have(hash: String): Long

        /** Starts (or carries on) a file at [from]: anything after that in its part file is dropped. */
        fun begin(hash: String, from: Long)

        fun append(hash: String, bytes: ByteArray, off: Int, len: Int)

        /** All of it came: check it against its hash and size, and hand it to the app. False if it didn't check out. */
        fun finish(hash: String, size: Long): Boolean

        /** The largest file taken (bigger ones aren't asked for or taken). */
        val maxSize: Long get() = MAX_FILE
    }

    /** [tooBig]: records left out because even alone they don't fit in a frame (they stay on this phone). */
    class Result(val pair: Link, val sent: Int, val received: Int, val problem: String? = null, val unpaired: Boolean = false, val files: Int = 0, val tooBig: Int = 0)

    internal class Conversation(val out: OutputStream, val input: InputStream, val send: SyncCrypto.Channel, val receive: SyncCrypto.Channel) {
        fun write(o: JsonObject) = writeBytes(o.toString().toByteArray())
        fun writeBytes(b: ByteArray) = writeFrame(out, send.seal(b))
        fun readBytes(): ByteArray = try {
            receive.open(readFrame(input))
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            throw Refused("a frame didn't open")
        }

        fun read(): JsonObject = try {
            json.parseToJsonElement(String(readBytes())).jsonObject
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            throw Refused("a frame didn't open")
        }
    }

    // ------------------------------------------------------------------ the phone that connects

    /** [until]: when to stop sending files (what's left carries on next time). */
    fun initiate(input: InputStream, out: OutputStream, pair: Link, side: Side, until: Long = Long.MAX_VALUE): Result {
        val eph = SyncCrypto.newKeyPair()
        val ephPub = eph.public.encoded
        val nonce = SyncCrypto.random(SyncCrypto.NONCE_SIZE)
        val hello1 = MAGIC + nonce + ephPub + SyncCrypto.hint(pair.appKey, nonce)
        writeFrame(out, hello1)
        val hello2 = readFrame(input)
        if (hello2.size != SyncCrypto.NONCE_SIZE + SyncCrypto.SPKI_SIZE + 32) throw Refused("the other phone didn't know this pair")
        val nonceR = hello2.copyOfRange(0, SyncCrypto.NONCE_SIZE)
        val ephR = hello2.copyOfRange(SyncCrypto.NONCE_SIZE, SyncCrypto.NONCE_SIZE + SyncCrypto.SPKI_SIZE)
        val macR = hello2.copyOfRange(SyncCrypto.NONCE_SIZE + SyncCrypto.SPKI_SIZE, hello2.size)
        val dh = try {
            SyncCrypto.ecdh(eph.private, SyncCrypto.publicKey(ephR))
        } catch (_: Exception) {
            throw Refused("bad key")
        }
        val keys = SyncCrypto.session(pair.appKey, dh, hello1, nonceR, ephR)
        if (!SyncCrypto.same(macR, SyncCrypto.hmac(keys.macR, keys.transcript))) throw Refused("the other phone couldn't prove it's the paired phone")
        writeFrame(out, SyncCrypto.hmac(keys.macI, keys.transcript))
        val c = Conversation(out, input, SyncCrypto.Channel(keys.i2r, "i2r"), SyncCrypto.Channel(keys.r2i, "r2i"))
        // first, whether either phone has unpaired (sealed with the pair's key, so only the paired phone can say so)
        c.write(buildJsonObject {
            put("t", "hello")
            put("gone", pair.gone)
        })
        val theirs = c.read()
        if ((theirs["t"] as? JsonPrimitive)?.contentOrNull != "hello") throw Refused("unexpected answer")
        if (pair.gone || (theirs["gone"] as? JsonPrimitive)?.booleanOrNull == true) {
            side.unpaired(pair)
            return Result(pair, 0, 0, unpaired = true)
        }
        val (sent, tooBig) = sendAll(c, pair, side)
        val received = receiveAll(c, pair, side)
        val got = fetchFiles(c, side.files)
        serveFiles(c, side.files, until)
        return Result(pair, sent, received, files = got, tooBig = tooBig)
    }

    // ------------------------------------------------------------------ the listening phone

    /**
     * Answers a phone that connected: [pairs] are this app's pairs (and pairs unpaired here that the other phone
     * hasn't heard about yet). Throws [Refused] for a phone that isn't paired (nothing is said back to it but the
     * closed connection).
     */
    fun respond(input: InputStream, out: OutputStream, pairs: List<Link>, side: Side, until: Long = Long.MAX_VALUE): Result {
        val hello1 = readFrame(input)
        val want = MAGIC.size + SyncCrypto.NONCE_SIZE + SyncCrypto.SPKI_SIZE + 16
        if (hello1.size != want || !hello1.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw Refused("not a Plenty sync")
        val nonce = hello1.copyOfRange(MAGIC.size, MAGIC.size + SyncCrypto.NONCE_SIZE)
        val ephI = hello1.copyOfRange(MAGIC.size + SyncCrypto.NONCE_SIZE, MAGIC.size + SyncCrypto.NONCE_SIZE + SyncCrypto.SPKI_SIZE)
        val hint = hello1.copyOfRange(want - 16, want)
        // every pair is checked, so how long this takes doesn't say which one matched
        var pair: Link? = null
        pairs.forEach { p -> if (SyncCrypto.same(SyncCrypto.hint(p.appKey, nonce), hint) && pair == null) pair = p }
        val p = pair ?: throw Refused("not a paired phone")
        val eph = SyncCrypto.newKeyPair()
        val ephPub = eph.public.encoded
        val nonceR = SyncCrypto.random(SyncCrypto.NONCE_SIZE)
        val dh = try {
            SyncCrypto.ecdh(eph.private, SyncCrypto.publicKey(ephI))
        } catch (_: Exception) {
            throw Refused("bad key")
        }
        val keys = SyncCrypto.session(p.appKey, dh, hello1, nonceR, ephPub)
        writeFrame(out, nonceR + ephPub + SyncCrypto.hmac(keys.macR, keys.transcript))
        val macI = readFrame(input)
        if (!SyncCrypto.same(macI, SyncCrypto.hmac(keys.macI, keys.transcript))) throw Refused("not the paired phone")
        val c = Conversation(out, input, SyncCrypto.Channel(keys.r2i, "r2i"), SyncCrypto.Channel(keys.i2r, "i2r"))
        val theirs = c.read()
        if ((theirs["t"] as? JsonPrimitive)?.contentOrNull != "hello") throw Refused("unexpected message")
        c.write(buildJsonObject {
            put("t", "hello")
            put("gone", p.gone)
        })
        if (p.gone || (theirs["gone"] as? JsonPrimitive)?.booleanOrNull == true) {
            side.unpaired(p)
            return Result(p, 0, 0, unpaired = true)
        }
        val received = receiveAll(c, p, side)
        val (sent, tooBig) = sendAll(c, p, side)
        serveFiles(c, side.files, until)
        val got = fetchFiles(c, side.files)
        return Result(p, sent, received, files = got, tooBig = tooBig)
    }

    // ------------------------------------------------------------------ files

    /** The largest file sent between phones (a long WAV recording fits). */
    const val MAX_FILE = 4L * 1024 * 1024 * 1024
    /** Files asked for in one round at most. */
    const val MAX_WANTS = 500
    /** The size of a piece of a file: each piece is one sealed frame. */
    const val PIECE = 1 shl 20
    private const val PIECE_HEAD = 6
    private val HASH = Regex("^[A-Za-z0-9_-]{43}$")

    /**
     * Asks for the files this phone is missing and takes them, a piece at a time. Each piece is a sealed frame (the
     * round's AES-GCM with its counter) holding 'P' | piece number (4) | last (1) | bytes, so pieces can't be
     * dropped, swapped, repeated or cut off; the whole file is checked against its hash before the app gets it. A
     * file cut short (the round ran out of time, the Wi-Fi dropped) stays as a part file and carries on next time.
     * Returns how many files came whole.
     */
    private fun fetchFiles(c: Conversation, files: Files?): Int {
        val wants = try {
            files?.wanted().orEmpty().filter { HASH.matches(it.hash) }.take(MAX_WANTS)
        } catch (_: Exception) {
            emptyList()
        }
        c.write(buildJsonObject {
            put("t", "want")
            put("files", JsonArray(wants.map { w ->
                buildJsonObject {
                    put("h", w.hash)
                    put("from", w.have)
                }
            }))
        })
        val asked = wants.map { it.hash }.toSet()
        var done = 0
        while (true) {
            val m = c.read()
            when ((m["t"] as? JsonPrimitive)?.contentOrNull) {
                "end" -> return done
                "file" -> {
                    val f = files ?: throw Refused("a file nobody asked for")
                    val h = (m["h"] as? JsonPrimitive)?.contentOrNull ?: throw Refused("no hash")
                    val size = (m["size"] as? JsonPrimitive)?.longOrNull ?: throw Refused("no size")
                    val from = (m["from"] as? JsonPrimitive)?.longOrNull ?: 0L
                    if (h !in asked || size < 0 || size > f.maxSize || from < 0 || from > size) throw Refused("a file nobody asked for")
                    f.begin(h, from)
                    var got = from
                    var piece = 0
                    while (true) {
                        val b = c.readBytes()
                        if (b.isEmpty()) throw Refused("empty piece")
                        if (b[0] == 'S'.code.toByte()) break // the other phone ran out of time: carry on next time
                        if (b[0] != 'P'.code.toByte() || b.size < PIECE_HEAD) throw Refused("not a piece")
                        val n = java.nio.ByteBuffer.wrap(b, 1, 4).int
                        val last = b[5].toInt() == 1
                        if (n != piece++) throw Refused("a piece out of order")
                        val len = b.size - PIECE_HEAD
                        if (got + len > size) throw Refused("more than the file's size")
                        f.append(h, b, PIECE_HEAD, len)
                        got += len
                        if (last) {
                            if (got != size) throw Refused("the file was cut short")
                            if (f.finish(h, size)) done++
                            break
                        }
                    }
                }
                else -> throw Refused("unexpected message")
            }
        }
    }

    /** Sends the files the other phone asked for that this phone may send, until [until]. */
    private fun serveFiles(c: Conversation, files: Files?, until: Long) {
        val m = c.read()
        if ((m["t"] as? JsonPrimitive)?.contentOrNull != "want") throw Refused("unexpected message")
        val wants = (m["files"] as? JsonArray).orEmpty().take(MAX_WANTS).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val h = (o["h"] as? JsonPrimitive)?.contentOrNull?.takeIf { HASH.matches(it) } ?: return@mapNotNull null
            Want(h, (o["from"] as? JsonPrimitive)?.longOrNull ?: 0L)
        }
        val buf = ByteArray(PIECE_HEAD + PIECE)
        for (w in wants) {
            if (files == null || System.currentTimeMillis() > until) break
            // only files the synced records refer to, and only if they're here
            val size = try {
                files.sendable(w.hash)
            } catch (_: Exception) {
                null
            } ?: continue
            val from = if (w.have in 0..size) w.have else 0L
            val input = try {
                files.open(w.hash, from)
            } catch (_: Exception) {
                null
            } ?: continue
            input.use { ins ->
                c.write(buildJsonObject {
                    put("t", "file")
                    put("h", w.hash)
                    put("size", size)
                    put("from", from)
                })
                var left = size - from
                var piece = 0
                while (true) {
                    if (System.currentTimeMillis() > until) {
                        c.writeBytes(byteArrayOf('S'.code.toByte()))
                        break
                    }
                    val want = minOf(PIECE.toLong(), left).toInt()
                    val read = readInto(ins, buf, PIECE_HEAD, want)
                    if (read < want) throw IOException("the file got shorter while it was being sent")
                    left -= read
                    val last = left == 0L
                    java.nio.ByteBuffer.wrap(buf, 0, PIECE_HEAD).put('P'.code.toByte()).putInt(piece++).put((if (last) 1 else 0).toByte())
                    c.writeBytes(buf.copyOf(PIECE_HEAD + read))
                    if (last) break
                }
            }
        }
        c.write(buildJsonObject { put("t", "end") })
    }

    private fun readInto(input: InputStream, buf: ByteArray, off: Int, len: Int): Int {
        var n = 0
        while (n < len) {
            val r = input.read(buf, off + n, len - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    // ------------------------------------------------------------------ the exchange

    /**
     * The records in pages: at most [count] records and [bytes] bytes of records in each (a record bigger than that
     * alone is left out: [Pages.tooBig]). Always at least one page (an empty one says there's nothing).
     */
    internal class Pages(val pages: List<List<JsonObject>>, val sent: Int, val tooBig: Int)

    internal fun pagesOf(items: List<SyncLedger.Item>, count: Int = PAGE, bytes: Int = PAGE_BYTES): Pages {
        val pages = ArrayList<List<JsonObject>>()
        var page = ArrayList<JsonObject>()
        var size = 0L
        var sent = 0
        var tooBig = 0
        for (item in items) {
            val o = SyncLedger.itemToJson(item)
            // as it goes in the frame (UTF-8), plus the comma between records
            val n = o.toString().toByteArray().size + 1L
            if (n > bytes) {
                tooBig++
                continue
            }
            if (page.isNotEmpty() && (page.size >= count || size + n > bytes)) {
                pages.add(page)
                page = ArrayList()
                size = 0
            }
            page.add(o)
            size += n
            sent++
        }
        if (page.isNotEmpty() || pages.isEmpty()) pages.add(page)
        return Pages(pages, sent, tooBig)
    }

    private fun sendAll(c: Conversation, pair: Link, side: Side): Pair<Int, Int> {
        val (items, mark) = side.outgoing(pair)
        val paged = pagesOf(items)
        paged.pages.forEachIndexed { i, page ->
            c.write(buildJsonObject {
                put("t", "changes")
                put("items", JsonArray(page))
                put("last", i == paged.pages.size - 1)
            })
        }
        val ack = c.read()
        if ((ack["t"] as? JsonPrimitive)?.contentOrNull != "ack") throw Refused("unexpected answer")
        if ((ack["ok"] as? JsonPrimitive)?.booleanOrNull == true) side.delivered(pair, mark)
        return paged.sent to paged.tooBig
    }

    private fun receiveAll(c: Conversation, pair: Link, side: Side): Int {
        val all = ArrayList<SyncLedger.Item>()
        var bad = 0
        var pages = 0
        while (true) {
            val m = c.read()
            if ((m["t"] as? JsonPrimitive)?.contentOrNull != "changes") throw Refused("unexpected message")
            (m["items"] as? JsonArray).orEmpty().forEach { e -> SyncLedger.itemFromJson(e)?.let { all.add(it) } ?: bad++ }
            if ((m["last"] as? JsonPrimitive)?.booleanOrNull == true) break
            if (++pages > MAX_PAGES) throw Refused("too much at once")
        }
        val ok = side.take(pair, all)
        c.write(buildJsonObject {
            put("t", "ack")
            put("ok", ok)
        })
        return all.size
    }

    private const val MAX_PAGES = 5_000

    // ------------------------------------------------------------------ pairing

    /** What a pairing QR code holds. */
    class PairOffer(val host: String, val port: Int, val secret: ByteArray, val pub: ByteArray, val app: String, val name: String) {
        fun link(): String = "$PAIR_SCHEME://v1?h=$host:$port&s=${SyncCrypto.b64u(secret)}&k=${SyncCrypto.b64u(pub)}&a=${enc(app)}&n=${enc(name)}"
    }

    const val PAIR_SCHEME = "plentypair"

    private fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    /** Reads a scanned pairing code, or null if it isn't one (or points anywhere but this Wi-Fi). */
    fun parseOffer(text: String, isLocal: (String) -> Boolean): PairOffer? {
        val uri = try {
            java.net.URI(text.trim())
        } catch (_: Exception) {
            return null
        }
        if (uri.scheme != PAIR_SCHEME || uri.host != "v1") return null
        val q = (uri.rawQuery ?: return null).split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
        val hostPort = q["h"] ?: return null
        val host = hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        if (!Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$").matches(host) || !isLocal(host)) return null
        val secret = SyncCrypto.unb64u(q["s"] ?: return null)?.takeIf { it.size == SyncCrypto.SECRET_SIZE } ?: return null
        val pub = SyncCrypto.unb64u(q["k"] ?: return null)?.takeIf { it.size == SyncCrypto.SPKI_SIZE } ?: return null
        val app = q["a"]?.takeIf { Regex("^[a-z0-9._-]{1,64}$").matches(it) } ?: return null
        return PairOffer(host, port, secret, pub, app, q["n"].orEmpty().take(60))
    }

    /** A pairing in progress, the same on both phones once the keys are agreed: the code to show, then confirm. */
    class Pairing internal constructor(
        val root: ByteArray,
        val code: String,
        val peer: String,
        val peerName: String,
        private val c: Conversation,
        private val shower: Boolean,
    ) {
        /** Which end this phone was: 0 showed the code, 1 scanned it. */
        val side: Int get() = if (shower) 0 else 1

        /**
         * The person said the codes match ([ok] true) or not. Returns true once both people have said they match:
         * only then is the pair kept. Blocks until the other phone answers.
         */
        fun confirm(ok: Boolean): Boolean {
            if (shower) {
                // the scanning phone's answer, then ours
                val theirs = c.read()
                val theyOk = (theirs["ok"] as? JsonPrimitive)?.booleanOrNull == true
                c.write(buildJsonObject { put("ok", ok && theyOk) })
                return ok && theyOk
            }
            c.write(buildJsonObject { put("ok", ok) })
            if (!ok) return false
            val final = c.read()
            return (final["ok"] as? JsonPrimitive)?.booleanOrNull == true
        }
    }

    /** The phone that showed the code: answers the phone that scanned it. Throws [Refused] for anyone else. */
    fun pairAnswer(
        input: InputStream, out: OutputStream, offer: PairOffer, priv: java.security.PrivateKey, me: String, myName: String,
    ): Pairing {
        val hello = try {
            json.parseToJsonElement(String(readFrame(input))).jsonObject
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            throw Refused("not a pairing")
        }
        val pub = (hello["pub"] as? JsonPrimitive)?.contentOrNull?.let { SyncCrypto.unb64u(it) }?.takeIf { it.size == SyncCrypto.SPKI_SIZE } ?: throw Refused("no key")
        val id = (hello["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { ID.matches(it) } ?: throw Refused("no id")
        val name = (hello["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(60)
        val app = (hello["app"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val mac = (hello["mac"] as? JsonPrimitive)?.contentOrNull?.let { SyncCrypto.unb64u(it) } ?: throw Refused("no proof")
        if (app != offer.app) throw Refused("another app")
        if (!SyncCrypto.same(mac, SyncCrypto.pairProof(offer.secret, app, offer.pub, pub, id, name))) throw Refused("didn't see the code")
        val dh = try {
            SyncCrypto.ecdh(priv, SyncCrypto.publicKey(pub))
        } catch (_: Exception) {
            throw Refused("bad key")
        }
        val th = SyncCrypto.pairTranscript(offer.secret, app, offer.pub, pub)
        val root = SyncCrypto.pairRoot(dh, th)
        val c = Conversation(out, input, SyncCrypto.Channel(SyncCrypto.pairMessageKey(root, th, true), "pair-s"), SyncCrypto.Channel(SyncCrypto.pairMessageKey(root, th, false), "pair-c"))
        c.write(buildJsonObject {
            put("id", me)
            put("name", myName)
        })
        return Pairing(root, SyncCrypto.shortCode(root, th), id, name, c, shower = true)
    }

    /** The phone that scanned the code: introduces itself to the phone that showed it. */
    fun pairAsk(input: InputStream, out: OutputStream, offer: PairOffer, me: String, myName: String): Pairing {
        val eph = SyncCrypto.newKeyPair()
        val pub = eph.public.encoded
        val name = myName.take(60)
        writeFrame(out, buildJsonObject {
            put("v", 1)
            put("pub", SyncCrypto.b64u(pub))
            put("id", me)
            put("name", name)
            put("app", offer.app)
            put("mac", SyncCrypto.b64u(SyncCrypto.pairProof(offer.secret, offer.app, offer.pub, pub, me, name)))
        }.toString().toByteArray())
        val dh = SyncCrypto.ecdh(eph.private, SyncCrypto.publicKey(offer.pub))
        val th = SyncCrypto.pairTranscript(offer.secret, offer.app, offer.pub, pub)
        val root = SyncCrypto.pairRoot(dh, th)
        val c = Conversation(out, input, SyncCrypto.Channel(SyncCrypto.pairMessageKey(root, th, false), "pair-c"), SyncCrypto.Channel(SyncCrypto.pairMessageKey(root, th, true), "pair-s"))
        val them = c.read()
        val id = (them["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { ID.matches(it) } ?: throw Refused("no id")
        val theirName = (them["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(60).ifEmpty { offer.name }
        return Pairing(root, SyncCrypto.shortCode(root, th), id, theirName, c, shower = false)
    }

    /** A phone's sync id: letters, digits, - and _. */
    val ID = Regex("^[A-Za-z0-9_-]{8,40}$")
}
