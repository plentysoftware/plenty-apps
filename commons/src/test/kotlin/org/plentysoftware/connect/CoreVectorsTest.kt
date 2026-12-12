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
        // Differences Declan has decided (Rust follows Node, 12 December 2026) are recorded, not fixed: no app changes.
        val known = File(dir, "share/known-differences.json").takeIf { it.exists() }?.let { f ->
            Json.parseToJsonElement(f.readText()).jsonObject.getValue("cases").jsonArray.map { (it.jsonObject["share"] as? JsonPrimitive)?.contentOrNull }.toSet()
        } ?: emptySet()
        val unknown = differ.filter { d -> known.none { s -> d.startsWith("format ${Json.encodeToString(JsonElement.serializer(), JsonPrimitive(s))}:") } }
        println("share/node.json: ${checks - differ.size} of $checks checks agree with Kotlin; ${differ.size - unknown.size} known differences (decided)")
        assertTrue("Kotlin and Node disagree on share strings:\n" + unknown.joinToString("\n"), unknown.isEmpty())
    }

    /** Fixed, made-up bytes: 0, 1, 2, … (mod 251) from [start]. */
    private fun bytes(n: Int, start: Int = 0) = ByteArray(n) { ((it + start) % 251).toByte() }

    /**
     * Phone-only formats (the server never opens them): password-locked files (PlentyProtect "PLNTYLK1" and, a piece
     * at a time, "PLNTYLK2") and folder-sync files (SyncFolderFile "PLSF", locked and not). Kotlin is the only old code
     * that writes them, so its files are the vectors; each is opened again here as a check.
     */
    @Test
    fun sealing() {
        assumeTrue("PLENTY_CORE_VECTORS isn't set", dir != null && write)
        val password = "bin night kettle reef"
        val b64 = ConnectProtocol::b64u
        val locked = buildJsonArray {
            for ((name, plain) in listOf(
                "a short note" to "Pick up the bread on the way home.".toByteArray(),
                "words and emoji" to "Arvo footy at the oval 🏉 — bring the esky".toByteArray(),
                "one byte" to byteArrayOf(42),
                "64 kB of bytes" to bytes(65_536),
            )) {
                val file = org.plentysoftware.share.PlentyProtect.lock(plain, password.toCharArray())
                assertArrayEquals(name, plain, org.plentysoftware.share.PlentyProtect.unlock(file, password.toCharArray()))
                add(buildJsonObject { put("name", name); put("format", "PLNTYLK1"); put("password", password); put("plain", b64(plain)); put("file", b64(file)) })
            }
            // a piece at a time (what big files use): 1.2 MB, so two pieces
            val big = bytes(1_200_000, 7)
            val out = java.io.ByteArrayOutputStream()
            org.plentysoftware.share.PlentyProtect.lockTo(java.io.ByteArrayInputStream(big), out, password.toCharArray())
            val back = java.io.ByteArrayOutputStream()
            org.plentysoftware.share.PlentyProtect.unlockTo(java.io.ByteArrayInputStream(out.toByteArray()), back, password.toCharArray())
            assertArrayEquals("pieces", big, back.toByteArray())
            // kept as its own binary file: 1.6 MB of base64 trips secret scanners by chance
            File(dir, "sealing/kotlin-pieces.locked").writeBytes(out.toByteArray())
            add(buildJsonObject { put("name", "1.2 MB, a piece at a time"); put("format", "PLNTYLK2"); put("password", password); put("plain_is", "bytes(1200000, start 7): byte i is (i + 7) mod 251"); put("file_path", "kotlin-pieces.locked") })
        }
        val wrong = org.plentysoftware.share.PlentyProtect.lock("x".toByteArray(), password.toCharArray())
        val wrongFails = try {
            org.plentysoftware.share.PlentyProtect.unlock(wrong, "not the password".toCharArray())
            false
        } catch (e: Exception) {
            true
        }
        assertTrue("a wrong password must not open it", wrongFails)

        val keys = buildJsonArray {
            for ((pw, salt, rounds) in listOf(Triple(password, bytes(16), 1), Triple(password, bytes(16), 1000), Triple("correct horse", bytes(16, 3), 600_000), Triple("", bytes(16, 9), 1000))) {
                add(buildJsonObject { put("password", pw); put("salt", b64(salt)); put("rounds", rounds); put("key", b64(org.plentysoftware.sync.SyncCrypto.passwordKey(pw.toCharArray(), salt, rounds))) })
            }
        }
        val items = listOf(
            org.plentysoftware.sync.SyncLedger.Item("notes", "n_1", 1797052555000, false, Json.parseToJsonElement("""{"title":"Shopping","body":"Bread, milk"}""").jsonObject),
            org.plentysoftware.sync.SyncLedger.Item("notes", "n_2", 1797052556000, true, null),
            org.plentysoftware.sync.SyncLedger.Item("todo", "t_1", 1797052557000, false, Json.parseToJsonElement("""{"title":"Zoë’s café ☕","done":false}""").jsonObject),
        )
        val content = org.plentysoftware.sync.SyncFolderFile.Content("notes", "TestPhone001", "Alice's phone", 1797052558000, items)
        val salt = bytes(16, 5)
        val rounds = org.plentysoftware.sync.SyncCrypto.FOLDER_ROUNDS
        val folderKey = org.plentysoftware.sync.SyncCrypto.passwordKey(password.toCharArray(), salt, rounds)
        val lockedFile = org.plentysoftware.sync.SyncFolderFile.encode(content, folderKey, salt, rounds)
        val plainFile = org.plentysoftware.sync.SyncFolderFile.encode(content, null, null)
        val opened = org.plentysoftware.sync.SyncFolderFile.decode(lockedFile, { s, r -> org.plentysoftware.sync.SyncCrypto.passwordKey(password.toCharArray(), s, r) }, false)
        assertEquals("folder file opens", 3, opened.items.size)
        val folder = buildJsonObject {
            put("about", "A folder-sync file. The JSON inside is gzipped: open it and compare the JSON, don't expect the same gzip bytes.")
            put("password", password)
            put("salt", b64(salt))
            put("rounds", rounds)
            put("key", b64(folderKey))
            put("file_name", org.plentysoftware.sync.SyncFolderFile.fileName("notes", "TestPhone001"))
            put("locked_file", b64(lockedFile))
            put("plain_file", b64(plainFile))
            put("json", Json.parseToJsonElement(java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(plainFile.copyOfRange(6, plainFile.size))).readBytes().decodeToString()))
            put(
                "file_names",
                buildJsonArray {
                    for (n in listOf("notes-TestPhone001.plentysync", "notes-short.plentysync", "todo-TestPhone001.plentysync", "notes-TestPhone001.plentysync.tmp", "notes-Test Phone 01.plentysync", "notes-${"x".repeat(41)}.plentysync")) {
                        add(buildJsonObject { put("name", n); put("phone_for_notes", org.plentysoftware.sync.SyncFolderFile.phoneOf("notes", n)?.let(::JsonPrimitive) ?: JsonNull) })
                    }
                },
            )
        }
        writeJson(
            "sealing/kotlin.json",
            buildJsonObject {
                put("about", "Phone-only formats from the Kotlin shared code: password-locked files (PlentyProtect: PLNTYLK1, and PLNTYLK2 a piece at a time; PBKDF2-HMAC-SHA256 then AES-256-GCM) and folder-sync files (SyncFolderFile: PLSF). Rust must open every file, and with the same salt, IV and rounds produce the same PLNTYLK bytes. Parcels (Plenty Files) and the Mail settings box (Plenty Mail) are sealed in those apps, not here.")
                put("source", source())
                put("locked_files", locked)
                put("wrong_password_opens", false)
                put("password_keys", keys)
                put("folder_file", folder)
            },
        )
    }

    /** Phone-to-phone sync (SyncCrypto): pairing, the six-digit check code, each round's keys, and sealed frames. */
    @Test
    fun phoneSync() {
        assumeTrue("PLENTY_CORE_VECTORS isn't set", dir != null && write)
        val k = read("keys.json")
        val sc = org.plentysoftware.sync.SyncCrypto
        val b64 = ConnectProtocol::b64u
        val shower = k.getValue("phone_box").jsonObject
        val scanner = k.getValue("phone_box_2").jsonObject
        val showerPub = unb64u(shower.str("spki"))
        val scannerPub = unb64u(scanner.str("spki"))
        val secret = bytes(16, 1)
        val app = "notes"
        val shared = sc.ecdh(privateKey(scanner.str("pkcs8")), publicKey(shower.str("spki")))
        assertArrayEquals("both sides get the same secret", shared, sc.ecdh(privateKey(shower.str("pkcs8")), publicKey(scanner.str("spki"))))
        val th = sc.pairTranscript(secret, app, showerPub, scannerPub)
        val root = sc.pairRoot(shared, th)
        val appKey = sc.appKey(root, app)
        val hello1 = bytes(64, 11)
        val nonceR = bytes(32, 13)
        val ephR = unb64u(k.getValue("device").jsonObject.str("spki"))
        val dh = sc.ecdh(privateKey(k.getValue("device").jsonObject.str("pkcs8")), publicKey(k.getValue("other_device").jsonObject.str("spki")))
        val s = sc.session(appKey, dh, hello1, nonceR, ephR)
        fun frames(key: ByteArray, label: String) = buildJsonArray {
            val ch = org.plentysoftware.sync.SyncCrypto.Channel(key, label)
            for (msg in listOf("""{"hello":1}""", "", "third frame")) add(buildJsonObject { put("plain", msg); put("sealed", b64(ch.seal(msg.toByteArray()))) })
        }
        writeJson(
            "phone-sync/kotlin.json",
            buildJsonObject {
                put("about", "Phone-to-phone sync from the Kotlin shared code (SyncCrypto; sync-engine.md). Pairing: transcript, root key, the six-digit check code, message keys, app key, pair id. Each round: session keys from the app key, a fresh ECDH secret and the hello. Frames: AES-256-GCM, IV = 4 zero bytes then the frame number (8 bytes), AAD = label|number. Keys are vectors/keys.json's.")
                put("source", source())
                put("app", app)
                put("shower_spki", shower.str("spki"))
                put("shower_pkcs8", shower.str("pkcs8"))
                put("scanner_spki", scanner.str("spki"))
                put("scanner_pkcs8", scanner.str("pkcs8"))
                put("pairing_secret", b64(secret))
                put("ecdh_secret", b64(shared))
                put("transcript", b64(th))
                put("proof", b64(sc.pairProof(secret, app, showerPub, scannerPub, "TestPhone002", "Bob's phone")))
                put("proof_scanner_id", "TestPhone002")
                put("proof_scanner_name", "Bob's phone")
                put("root", b64(root))
                put("short_code", sc.shortCode(root, th))
                put("pair_key_shower", b64(sc.pairMessageKey(root, th, true)))
                put("pair_key_scanner", b64(sc.pairMessageKey(root, th, false)))
                put("app_key", b64(appKey))
                put("pair_id", sc.pairId(root))
                put("discovery_day", 20434)
                put("discovery_phone", "TestPhone001")
                put("discovery_name", sc.discoveryName(appKey, 20434, "TestPhone001"))
                put("hint_nonce", b64(nonceR))
                put("hint", b64(sc.hint(appKey, nonceR)))
                put(
                    "session",
                    buildJsonObject {
                        put("dh_device_pkcs8", k.getValue("device").jsonObject.str("pkcs8"))
                        put("dh_other_spki", k.getValue("other_device").jsonObject.str("spki"))
                        put("dh", b64(dh))
                        put("hello1", b64(hello1))
                        put("nonce_r", b64(nonceR))
                        put("eph_r", b64(ephR))
                        put("transcript", b64(s.transcript))
                        put("i2r", b64(s.i2r))
                        put("r2i", b64(s.r2i))
                        put("mac_i", b64(s.macI))
                        put("mac_r", b64(s.macR))
                    },
                )
                put(
                    "frames",
                    buildJsonObject {
                        put("i2r", frames(s.i2r, "i2r"))
                        put("r2i", frames(s.r2i, "r2i"))
                        put("pair-s", frames(sc.pairMessageKey(root, th, true), "pair-s"))
                        put("pair-c", frames(sc.pairMessageKey(root, th, false), "pair-c"))
                    },
                )
            },
        )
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
