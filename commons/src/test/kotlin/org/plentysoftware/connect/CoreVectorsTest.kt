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

    private fun writeJson(path: String, value: JsonObject) {
        val pretty = Json { prettyPrint = true }
        File(dir, path).writeText(pretty.encodeToString(JsonObject.serializer(), value) + "\n")
        println("wrote $path")
    }
}
