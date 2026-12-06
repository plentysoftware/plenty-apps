package org.plentysoftware.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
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

    /** One pair, as a round needs it. */
    class Link(val id: String, val peer: String, val appKey: ByteArray)

    /** This phone's side of a round: what it sends, and what it does with what comes. */
    interface Side {
        /** What changed since [pair]'s phone last had everything, and the mark to remember once it has it. */
        fun outgoing(pair: Link): Pair<List<SyncLedger.Item>, Long>

        /** The other phone has everything up to [mark]. */
        fun delivered(pair: Link, mark: Long)

        /** Takes what came from [pair]'s phone. False if something couldn't be taken (it's sent again next time). */
        fun take(pair: Link, items: List<SyncLedger.Item>): Boolean
    }

    class Result(val pair: Link, val sent: Int, val received: Int, val problem: String? = null)

    internal class Conversation(val out: OutputStream, val input: InputStream, val send: SyncCrypto.Channel, val receive: SyncCrypto.Channel) {
        fun write(o: JsonObject) = writeFrame(out, send.seal(o.toString().toByteArray()))
        fun read(): JsonObject = try {
            json.parseToJsonElement(String(receive.open(readFrame(input)))).jsonObject
        } catch (e: IOException) {
            throw e
        } catch (_: Exception) {
            throw Refused("a frame didn't open")
        }
    }

    // ------------------------------------------------------------------ the phone that connects

    fun initiate(input: InputStream, out: OutputStream, pair: Link, side: Side): Result {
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
        val sent = sendAll(c, pair, side)
        val received = receiveAll(c, pair, side)
        return Result(pair, sent, received)
    }

    // ------------------------------------------------------------------ the listening phone

    /**
     * Answers a phone that connected: [pairs] are this app's pairs. Throws [Refused] for a phone that isn't paired
     * (nothing is said back to it but the closed connection).
     */
    fun respond(input: InputStream, out: OutputStream, pairs: List<Link>, side: Side): Result {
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
        val received = receiveAll(c, p, side)
        val sent = sendAll(c, p, side)
        return Result(p, sent, received)
    }

    // ------------------------------------------------------------------ the exchange

    private fun sendAll(c: Conversation, pair: Link, side: Side): Int {
        val (items, mark) = side.outgoing(pair)
        val pages = items.chunked(PAGE).ifEmpty { listOf(emptyList()) }
        pages.forEachIndexed { i, page ->
            c.write(buildJsonObject {
                put("t", "changes")
                put("items", JsonArray(page.map { SyncLedger.itemToJson(it) }))
                put("last", i == pages.size - 1)
            })
        }
        val ack = c.read()
        if ((ack["t"] as? JsonPrimitive)?.contentOrNull != "ack") throw Refused("unexpected answer")
        if ((ack["ok"] as? JsonPrimitive)?.booleanOrNull == true) side.delivered(pair, mark)
        return items.size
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
