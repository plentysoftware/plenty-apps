package org.plentysoftware.connect

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement

/**
 * Plenty Core's test vectors (plenty-core `vectors/`, guide §13): the Kotlin side.
 *
 * Checks every vector the Node server's code wrote against this shared code, and writes vectors of its own
 * (`<folder>/kotlin.json`) for the Node side to check, so the two old code bases are shown to agree before Rust is
 * held to them. Only runs when PLENTY_CORE_VECTORS points at a plenty-core `vectors` folder, so the normal build is
 * unchanged:
 *
 *   PLENTY_CORE_VECTORS=../plenty-core/vectors ./gradlew :commons:testDebugUnitTest --tests '*CoreVectorsTest*'
 *
 * With PLENTY_CORE_VECTORS_WRITE=1 it also (re)writes the kotlin.json files. Keys are the vectors' made-up ones.
 */
class CoreVectorsTest {
    private val dir: File? = System.getenv("PLENTY_CORE_VECTORS")?.takeIf { it.isNotBlank() }?.let(::File)
    private val write = System.getenv("PLENTY_CORE_VECTORS_WRITE") == "1"

    private fun unb64u(s: String): ByteArray = Base64.getUrlDecoder().decode(s)
    private fun read(path: String): JsonObject = Json.parseToJsonElement(File(dir, path).readText()).jsonObject
    private fun JsonElement.str(key: String): String = jsonObject.getValue(key).jsonPrimitive.content
    private fun JsonElement.strOrNull(key: String): String? = (jsonObject[key] as? JsonPrimitive)?.contentOrNull

    private fun privateKey(pkcs8: String) = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(unb64u(pkcs8)))
    private fun publicKey(spki: String) = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64u(spki)))

    /** The two box keys as the phone works them out: its own new key's private half, and the server's public key. */
    private fun phoneKeys(phonePkcs8: String, phoneSpki: String, serverSpki: String): Pair<ByteArray, ByteArray> {
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(privateKey(phonePkcs8))
            doPhase(publicKey(serverSpki), true)
            generateSecret()
        }
        val salt = unb64u(phoneSpki) + unb64u(serverSpki)
        return ConnectBox.hkdf(secret, salt, "plenty-connect-box-v1 request") to ConnectBox.hkdf(secret, salt, "plenty-connect-box-v1 answer")
    }

    private fun source() = buildJsonObject {
        put("writer", "plenty-apps commons/src/test/kotlin/org/plentysoftware/connect/CoreVectorsTest.kt")
        put("plenty_apps", gitCommit())
        put("java", System.getProperty("java.version"))
    }

    private fun gitCommit(): String = try {
        ProcessBuilder("git", "rev-parse", "HEAD").redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
    } catch (e: Exception) {
        "unknown"
    }

    @Test
    fun box() {
        assumeTrue("PLENTY_CORE_VECTORS isn't set", dir != null)
        val v = read("box/node.json")
        val serverSpki = v.str("server_box_spki")
        assertEquals("fingerprint", v.str("fingerprint"), ConnectBox.fingerprint(serverSpki))
        var checks = 1
        for (c in v.getValue("cases").jsonArray) {
            val name = c.str("name")
            assertEquals("header for $name", c.str("header"), "v1 " + c.str("phone_box_spki"))
            val (req, res) = phoneKeys(c.str("phone_box_pkcs8"), c.str("phone_box_spki"), serverSpki)
            assertEquals("request key for $name", c.str("request_key"), ConnectProtocol.b64u(req))
            assertEquals("answer key for $name", c.str("answer_key"), ConnectProtocol.b64u(res))
            checks += 2
            for (m in c.jsonObject.getValue("messages").jsonArray) {
                val plain = m.str("plain").toByteArray()
                assertArrayEquals("request ${m.str("name")}", plain, ConnectBox.openWith(req, unb64u(m.str("request_blob"))))
                assertArrayEquals("answer ${m.str("name")}", plain, ConnectBox.openWith(res, unb64u(m.str("answer_blob"))))
                checks += 2
            }
        }
        val first = v.getValue("cases").jsonArray.first()
        val (req, res) = phoneKeys(first.str("phone_box_pkcs8"), first.str("phone_box_spki"), serverSpki)
        for (b in v.getValue("bad_blobs").jsonArray) {
            if (b.jsonObject["opens"]?.jsonPrimitive?.booleanOrNull != false) continue
            val key = if (b.strOrNull("key") == "answer") res else req
            try {
                ConnectBox.openWith(key, unb64u(b.str("blob")))
                fail("opened a bad blob: ${b.str("name")}")
            } catch (e: Exception) {
                checks++
            }
        }
        println("box/node.json: $checks checks agree with Kotlin")
        if (write) writeBox(v)
    }

    private fun writeBox(node: JsonObject) {
        val serverSpki = node.str("server_box_spki")
        val out = buildJsonObject {
            put("about", "The encrypted link as the Kotlin shared code makes it (ConnectBox). Same shape as node.json.")
            put("source", source())
            put("server_box_pkcs8", node.str("server_box_pkcs8"))
            put("server_box_spki", serverSpki)
            put("fingerprint", ConnectBox.fingerprint(serverSpki))
            put(
                "cases",
                buildJsonArray {
                    for (c in node.getValue("cases").jsonArray) {
                        val (req, res) = phoneKeys(c.str("phone_box_pkcs8"), c.str("phone_box_spki"), serverSpki)
                        add(
                            buildJsonObject {
                                put("name", c.str("name"))
                                put("phone_box_pkcs8", c.str("phone_box_pkcs8"))
                                put("phone_box_spki", c.str("phone_box_spki"))
                                put("header", "v1 " + c.str("phone_box_spki"))
                                put("request_key", ConnectProtocol.b64u(req))
                                put("answer_key", ConnectProtocol.b64u(res))
                                put(
                                    "messages",
                                    buildJsonArray {
                                        for (m in c.jsonObject.getValue("messages").jsonArray) {
                                            val plain = m.str("plain").toByteArray()
                                            add(
                                                buildJsonObject {
                                                    put("name", m.str("name"))
                                                    put("plain", m.str("plain"))
                                                    put("request_blob", ConnectProtocol.b64u(ConnectBox.sealWith(req, plain)))
                                                    put("answer_blob", ConnectProtocol.b64u(ConnectBox.sealWith(res, plain)))
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }
        writeJson("box/kotlin.json", out)
    }

    @Test
    fun signing() {
        assumeTrue("PLENTY_CORE_VECTORS isn't set", dir != null)
        val v = read("signing/node.json")
        val pub = publicKey(v.str("device_spki"))
        var checks = 0
        for (c in v.getValue("cases").jsonArray) {
            val name = c.str("name")
            val body = c.str("body").toByteArray()
            val t = c.str("t").toLong()
            val bodyHash = c.strOrNull("body_hash")
            val box = c.strOrNull("box_header")
            assertEquals("v1 for $name", c.str("signing_v1"), ConnectProtocol.signingString(c.str("method"), c.str("path"), t, c.str("n"), body, bodyHash))
            assertEquals("v2 for $name", c.str("signing_v2"), ConnectProtocol.signingStringV2(c.str("method"), c.str("path"), t, c.str("n"), body, box, bodyHash))
            val sig = unb64u(c.str("signature_v2"))
            assertEquals("header for $name", c.str("authorization_v2"), ConnectProtocol.authorizationV2(v.str("device_id"), t, c.str("n"), sig))
            val ok = Signature.getInstance("SHA256withECDSA").run {
                initVerify(pub)
                update(c.str("signing_v2").toByteArray())
                verify(sig)
            }
            assertTrue("signature for $name", ok)
            checks += 4
        }
        println("signing/node.json: $checks checks agree with Kotlin")
        if (write) writeSigning(v)
    }

    private fun writeSigning(node: JsonObject) {
        val priv = privateKey(node.str("device_pkcs8"))
        val out = buildJsonObject {
            put("about", "How the Kotlin shared code signs requests (ConnectProtocol). Same shape as node.json; signatures are random.")
            put("source", source())
            put("device_id", node.str("device_id"))
            put("device_pkcs8", node.str("device_pkcs8"))
            put("device_spki", node.str("device_spki"))
            put(
                "cases",
                buildJsonArray {
                    for (c in node.getValue("cases").jsonArray) {
                        val body = c.str("body").toByteArray()
                        val t = c.str("t").toLong()
                        val bodyHash = c.strOrNull("body_hash")
                        val box = c.strOrNull("box_header")
                        val v2 = ConnectProtocol.signingStringV2(c.str("method"), c.str("path"), t, c.str("n"), body, box, bodyHash)
                        val sig = Signature.getInstance("SHA256withECDSA").run {
                            initSign(priv)
                            update(v2.toByteArray())
                            sign()
                        }
                        add(
                            buildJsonObject {
                                put("name", c.str("name"))
                                put("method", c.str("method"))
                                put("path", c.str("path"))
                                put("t", c.str("t"))
                                put("n", c.str("n"))
                                put("body", c.str("body"))
                                put("body_hash", bodyHash?.let(::JsonPrimitive) ?: JsonNull)
                                put("box_header", box?.let(::JsonPrimitive) ?: JsonNull)
                                put("signing_v1", ConnectProtocol.signingString(c.str("method"), c.str("path"), t, c.str("n"), body, bodyHash))
                                put("signing_v2", v2)
                                put("signature_v2", ConnectProtocol.b64u(sig))
                                put("authorization_v2", ConnectProtocol.authorizationV2(node.str("device_id"), t, c.str("n"), sig))
                            },
                        )
                    }
                },
            )
        }
        writeJson("signing/kotlin.json", out)
    }

    /** What a phone shows for each problem code the server writes: plain words, never the bare code (ConnectProblem). */
    @Test
    fun errors() {
        assumeTrue("PLENTY_CORE_VECTORS isn't set", dir != null)
        val v = read("errors/node.json")
        val codes = v.getValue("written_codes").jsonArray.map { it.jsonPrimitive.content }
        var checks = 0
        for (code in codes) {
            val words = ConnectProblem.wordsFor(code)
            assertTrue("plain words for $code", words.isNotBlank() && words != code && words.contains(' '))
            checks++
        }
        // How one per-record result of POST /api/v1/sync is read (the same inputs are written to kotlin.json)
        for ((name, result) in OF_CASES) {
            val p = ConnectProblem.of(Json.parseToJsonElement(result).jsonObject, "dev_TestPhone001.n_1", "notes", "dev_TestPhone001.")
            when (name) {
                "kept", "conflict" -> assertEquals(name, null, p)
                else -> assertTrue(name, p != null && p.words.isNotBlank())
            }
            checks++
        }
        println("errors/node.json: $checks checks agree with Kotlin")
        if (write) writeErrors(codes)
    }

    private fun writeErrors(serverCodes: List<String>) {
        val known = listOf("private-only", "too-big", "full", "taken", "view-only", "not-owner", "name-taken", "too-long", "note-too-long", "app-off", "bad", "no-data")
        val out = buildJsonObject {
            put("about", "What the Kotlin shared code shows people for a server problem (ConnectProblem). The server's own words win when it sends some; otherwise these. A code it doesn't know gets the fallback, never the code itself. Rust apps must show the same.")
            put("source", source())
            put(
                "words",
                buildJsonObject { for (code in (known + serverCodes).distinct().sorted()) put(code, ConnectProblem.wordsFor(code)) },
            )
            put("fallback", ConnectProblem.wordsFor("a-code-from-a-newer-server"))
            put("server_words_win", true)
            put(
                "of_cases",
                buildJsonArray {
                    for ((name, result) in OF_CASES) {
                        val p = ConnectProblem.of(Json.parseToJsonElement(result).jsonObject, "dev_TestPhone001.n_1", "notes", "dev_TestPhone001.")
                        add(
                            buildJsonObject {
                                put("name", name)
                                put("sent_id", "dev_TestPhone001.n_1")
                                put("collection", "notes")
                                put("prefix", "dev_TestPhone001.")
                                put("result", Json.parseToJsonElement(result))
                                put(
                                    "problem",
                                    if (p == null) {
                                        JsonNull
                                    } else {
                                        buildJsonObject {
                                            put("collection", p.collection)
                                            put("id", p.id)
                                            put("local_id", p.localId)
                                            put("code", p.code)
                                            put("message", p.message?.let(::JsonPrimitive) ?: JsonNull)
                                            put("words", p.words)
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }
        writeJson("errors/kotlin.json", out)
    }

    /** Share strings, as the phone reads and writes them (org.plentysoftware.share.Sharing). */
    @Test
    fun share() {
        assumeTrue("PLENTY_CORE_VECTORS isn't set", dir != null)
        val v = read("share/node.json")
        val persons = v.getValue("people").jsonObject.values.map { it.jsonPrimitive.content }
        val differ = mutableListOf<String>()
        var checks = 0
        val mine = buildJsonArray {
            for (c in v.getValue("cases").jsonArray) {
                val share = (c.jsonObject["share"] as? JsonPrimitive)?.contentOrNull
                val spec = org.plentysoftware.share.Sharing.parse(share)
                val formatted = org.plentysoftware.share.Sharing.format(spec)
                if (formatted != c.str("formatted")) differ += "format ${Json.encodeToString(JsonElement.serializer(), JsonPrimitive(share))}: Kotlin ${'"'}$formatted${'"'}, Node ${'"'}${c.str("formatted")}${'"'}"
                checks++
                val rights = c.jsonObject.getValue("right_of").jsonObject
                for (who in persons) {
                    val node = (rights[who] as? JsonPrimitive)?.contentOrNull
                    val kt = spec.rightOf(who)
                    if (node != kt) differ += "right of $who in ${Json.encodeToString(JsonElement.serializer(), JsonPrimitive(share))}: Kotlin $kt, Node $node"
                    checks++
                }
                add(
                    buildJsonObject {
                        put("share", share?.let(::JsonPrimitive) ?: JsonNull)
                        put("formatted", formatted)
                        put("is_shared", spec.isShared)
                        put("right_of", buildJsonObject { for (who in persons) put(who, spec.rightOf(who)?.let(::JsonPrimitive) ?: JsonNull) })
                    },
                )
            }
        }
        if (write) {
            writeJson(
                "share/kotlin.json",
                buildJsonObject {
                    put("about", "Share strings as the Kotlin shared code reads and writes them (Sharing.parse, format, rightOf). Same cases and people as node.json.")
                    put("source", source())
                    put("people", v.getValue("people"))
                    put("cases", mine)
                },
            )
        }
        println("share/node.json: ${checks - differ.size} of $checks checks agree with Kotlin")
        assertTrue("Kotlin and Node disagree on share strings:\n" + differ.joinToString("\n"), differ.isEmpty())
    }

    private fun writeJson(path: String, value: JsonObject) {
        val pretty = Json { prettyPrint = true }
        File(dir, path).writeText(pretty.encodeToString(JsonObject.serializer(), value) + "\n")
        println("wrote $path")
    }

    private companion object {
        /** Per-record results of POST /api/v1/sync, as the server writes them. */
        val OF_CASES = listOf(
            "kept" to """{"id":"dev_TestPhone001.n_1","ok":true,"rev":3}""",
            "conflict" to """{"id":"dev_TestPhone001.n_1","conflict":true,"rev":4}""",
            "with the server's words" to """{"c":"notes","id":"dev_TestPhone001.n_1","error":"too-big","message":"That note is too big to keep."}""",
            "code only" to """{"c":"notes","id":"dev_TestPhone001.n_1","error":"view-only"}""",
            "blank words" to """{"c":"notes","id":"dev_TestPhone001.n_1","error":"full","message":"  "}""",
            "a code this phone doesn't know" to """{"c":"notes","id":"dev_TestPhone001.n_1","error":"a-code-from-a-newer-server"}""",
            "no code at all" to """{"id":"dev_TestPhone001.n_1"}""",
            "no id or collection" to """{"error":"taken"}""",
        )
    }
}
