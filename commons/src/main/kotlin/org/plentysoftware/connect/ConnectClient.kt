package org.plentysoftware.connect

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.SecureRandom

/**
 * Talks to a Plenty Connect server: joins with a QR code, then signs every request. Tries the home address
 * first (2 second wait) and then the away address, and remembers which worked so the next call starts there.
 * Same rules and wording as Restock. Call from a background thread.
 */
class ConnectClient(context: Context, private val app: String, private val appVersion: String) {
    private val group = Connect.group(context)
    private val appContext = context.applicationContext
    private val install by lazy { Connect.install(appContext) }
    private val prefs = context.applicationContext.getSharedPreferences("plenty_connect", Context.MODE_PRIVATE)
    private val keys = ConnectKeys("plenty-connect-$app")
    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    /** A problem to show the person, in plain words. */
    class ConnectException(val code: String, message: String, val status: Int = 0) : IOException(message)

    val isJoined: Boolean get() = prefs.getString(DEVICE, null) != null
    val serverName: String? get() = prefs.getString(HOUSE, null)
    val personName: String? get() = prefs.getString(PERSON_NAME, null)
    val personId: String? get() = prefs.getString(PERSON, null)

    /** Everyone on the server (id and name), as last heard in [hello]: who things can be shared with. */
    val people: List<Pair<String, String>>
        get() = try {
            kotlinx.serialization.json.Json.parseToJsonElement(prefs.getString(PEOPLE, null) ?: "[]").let { it as kotlinx.serialization.json.JsonArray }.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                id to (o["name"]?.jsonPrimitive?.contentOrNull ?: "Someone")
            }
        } catch (_: Exception) {
            emptyList()
        }
    val home: String? get() = prefs.getString(HOME, null)
    val away: String? get() = prefs.getString(AWAY, null)
    val lastWorked: String? get() = prefs.getString(LAST, null)
    val deviceId: String? get() = prefs.getString(DEVICE, null)
    val serverId: String? get() = prefs.getString(SERVER, null)
    /** What the server calls this phone (the same for every Plenty app on it). */
    val deviceName: String? get() = prefs.getString(DEVICE_NAME, null)
    /** The Plenty apps on this phone that are joined, as the server last said ("talk", "calendar"...). */
    val appsHere: List<String> get() = prefs.getString(APPS_HERE, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
    /** When this app last heard from the server (any answer), or 0. */
    val lastHeard: Long get() = prefs.getLong(HEARD, 0)

    /** The server's key for the encrypted link (SPKI, base64url), once known. */
    val boxKey: String? get() = prefs.getString(BOX, null)

    /**
     * Fetches the server's key for the encrypted link and checks it: against the fingerprint from the QR code
     * when there is one, and that it's the same server. Null for an older server that has no key. The second value:
     * whether the key can be trusted as the server's (its fingerprint matched the QR code, or it came over https).
     */
    private class BoxInfo(val key: String, val checked: Boolean, val signing: List<Int>?)

    private fun fetchBoxKey(addresses: List<String>, serverId: String?, fingerprint: String?): BoxInfo? {
        val raw = try {
            sendRaw("GET", "/api/v1/box", null, addresses, signed = false, box = null)
        } catch (e: ConnectException) {
            if (e.status == 404 && fingerprint == null) return null
            throw e
        }
        // sendRaw notes the address that answered
        val viaHttps = prefs.getString(LAST, null)?.startsWith("https://", ignoreCase = true) == true
        val o = json.parseToJsonElement(String(raw)).jsonObject
        val key = o["key"]?.jsonPrimitive?.contentOrNull ?: return null
        val id = o["serverId"]?.jsonPrimitive?.contentOrNull
        if (serverId != null && id != serverId) throw ConnectException("box", "That isn't your Plenty Connect server. Check the address on its web page.")
        if (fingerprint != null && ConnectBox.fingerprint(key) != fingerprint) {
            throw ConnectException("box", "The server's key doesn't match the QR code, so this phone didn't send anything. Show a new QR code and try again.")
        }
        // which ways of signing the server takes (0.20.0: [1, 2] or [2]; older servers don't say)
        val signing = (o["signing"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.toIntOrNull() }
        return BoxInfo(key, fingerprint != null || viaHttps, signing)
    }

    /**
     * Whether this phone signs with version 2 (the encrypted link's header signed too, Plenty Connect 0.20.0). Turned
     * on when the server says it takes it (its key's answer at joining, or the signed and encrypted hello) and never
     * turned off by an answer: once a phone has signed version 2, the server refuses version 1 from it.
     */
    val signsV2: Boolean get() = prefs.getBoolean(SIGNS_V2, false)

    private fun learnSigning(versions: List<Int>?) {
        if (ConnectProtocol.signsV2(versions) && !signsV2) prefs.edit().putBoolean(SIGNS_V2, true).apply()
    }

    /** The Authorization header for a request: version 2 when the server takes it, else version 1. */
    private fun authorize(method: String, path: String, body: ByteArray?, boxHeader: String?, bodyHash: String? = null): String {
        val t = System.currentTimeMillis()
        val nonce = ConnectProtocol.b64u(ByteArray(18).also { random.nextBytes(it) })
        val device = prefs.getString(DEVICE, "")!!
        return if (signsV2) {
            val sig = keys.sign(ConnectProtocol.signingStringV2(method, path, t, nonce, body, boxHeader, bodyHash).toByteArray())
            ConnectProtocol.authorizationV2(device, t, nonce, sig)
        } else {
            val sig = keys.sign(ConnectProtocol.signingString(method, path, t, nonce, body, bodyHash).toByteArray())
            ConnectProtocol.authorization(device, t, nonce, sig)
        }
    }

    /**
     * Whether this phone must join the server again: it joined before encryption (Plenty Connect 0.2.0), and the
     * server's key couldn't be checked (it came over plain http, so anyone on the way could have put in their own).
     * Encryption is required from 0.20.0, so such a phone can't sync until it scans a new QR code.
     */
    val needsRejoin: Boolean
        get() = isJoined && (prefs.getBoolean(REJOIN, false) || learnedUnchecked())

    /** A key this phone learned on first use, before 0.20.0 (no record that it was checked). */
    private fun learnedUnchecked() = prefs.getString(BOX, null) != null && !prefs.contains(BOX_CHECKED) && prefs.getLong(BOX_TRIED, 0) > 0

    private fun rejoin() = ConnectException(
        "rejoin",
        "This phone joined ${serverName ?: "your Plenty Connect server"} before its link was encrypted. To keep syncing, join again: " +
            "on the server's web page, make a QR code for this phone, then scan it in Settings, Plenty Connect.",
    )

    /**
     * A box for the next request. The server's key comes from joining (checked against the QR code). A phone that
     * joined before 0.2.0 has none: it's learned here only over https (the certificate vouches for it); over http it
     * can't be checked, so the phone is asked to join again ([needsRejoin]). Null only for a server too old to have a
     * key at all (then plain requests go to your own network or https only, see [once]).
     */
    private fun boxFor(addresses: List<String>): ConnectBox? {
        if (needsRejoin) {
            if (!prefs.getBoolean(REJOIN, false)) prefs.edit().putBoolean(REJOIN, true).apply()
            throw rejoin()
        }
        boxKey?.let { return ConnectBox.forServer(it) }
        val now = System.currentTimeMillis()
        if (prefs.getBoolean(NO_BOX, false) && now - prefs.getLong(BOX_TRIED, 0) < BOX_RETRY) return null
        prefs.edit().putLong(BOX_TRIED, now).apply()
        val found = fetchBoxKey(addresses, prefs.getString(SERVER, null), null)
        if (found == null) {
            // a server older than 0.2.0: no key to learn (asked again in a day, in case it's been updated)
            prefs.edit().putBoolean(NO_BOX, true).apply()
            return null
        }
        if (!found.checked) {
            prefs.edit().putBoolean(REJOIN, true).apply()
            throw rejoin()
        }
        prefs.edit().putString(BOX, found.key).putBoolean(BOX_CHECKED, true).remove(NO_BOX).apply()
        learnSigning(found.signing)
        return ConnectBox.forServer(found.key)
    }

    /** Join with what a QR code held. `name` is used if the code wasn't made for a particular person. */
    fun join(link: ConnectProtocol.JoinLink, deviceName: String, name: String?): JsonObject {
        val body = buildJsonObject {
            put("code", link.code)
            if (name != null) put("name", name)
            put("device", buildJsonObject {
                put("name", deviceName)
                put("pub", keys.publicKey())
                put("app", app)
                put("version", appVersion)
                if (group != null) put("group", group)
                // which install of the app this is: a reinstall is a new one, and takes the old one's things back
                put("install", install)
            })
        }
        val order = ConnectProtocol.addressOrder(link.home, link.away, null)
        val found = fetchBoxKey(order, link.serverId, link.keyFingerprint)
        val key = found?.key
        val out = send("POST", "/api/v1/join", json.encodeToString(JsonObject.serializer(), body).toByteArray(), order, signed = false, box = key?.let { ConnectBox.forServer(it) })
        val o = out.jsonObject
        val addresses = o["addresses"]?.jsonObject
        // joining again (a phone that joined before encryption): start afresh
        prefs.edit().clear().apply()
        prefs.edit()
            .putString(SERVER, o["serverId"]?.jsonPrimitive?.contentOrNull)
            .putString(DEVICE, o["deviceId"]?.jsonPrimitive?.contentOrNull)
            .putString(HOUSE, o["house"]?.jsonPrimitive?.contentOrNull)
            .putString(PERSON, o["person"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull)
            .putString(PERSON_NAME, o["person"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull)
            .putString(HOME, addresses?.get("home")?.jsonPrimitive?.contentOrNull ?: link.home)
            .putString(AWAY, addresses?.get("away")?.jsonPrimitive?.contentOrNull ?: link.away)
            .putString(BOX, key)
            // the key came at joining: checked against the QR code (or https), or the code had none (an old server)
            .putBoolean(BOX_CHECKED, found?.checked ?: false)
            // the server's key answer says whether it takes signing version 2
            .putBoolean(SIGNS_V2, ConnectProtocol.signsV2(found?.signing))
            .putBoolean(NO_BOX, key == null)
            .putString(DEVICE_NAME, o["deviceName"]?.jsonPrimitive?.contentOrNull ?: deviceName)
            .putString(RESTORE, (o["restore"] as? kotlinx.serialization.json.JsonArray)?.toString())
            .putLong(HEARD, System.currentTimeMillis())
            .apply()
        return o
    }

    /** The start of the ids of the records this app sends ("dev_abcdefgh."): see [ConnectPush]. */
    val prefix: String? get() = deviceId?.take(12)?.let { "$it." }

    /**
     * Where this app can take its things back from, as the server last said (0.11): its old installs on this phone
     * (reinstalled, or the new app ID) and your old phones that are off the server. See [ConnectRestore].
     */
    val restoreSources: List<RestoreSource>
        get() = try {
            (json.parseToJsonElement(prefs.getString(RESTORE, null) ?: "[]") as kotlinx.serialization.json.JsonArray).mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                RestoreSource(
                    prefix = o["prefix"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    samePhone = (o["samePhone"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull == "true",
                    records = o["records"]?.jsonPrimitive?.longOrNull ?: 0,
                )
            }
        } catch (_: Exception) {
            emptyList()
        }

    class RestoreSource(val prefix: String, val name: String, val samePhone: Boolean, val records: Long)

    /**
     * Before joining: who the code is for and the household's name, so the join screen can show the name filled
     * in (and locked). Doesn't use the code up. Null from a server older than 0.6.
     */
    fun preview(link: ConnectProtocol.JoinLink): Preview? {
        val order = ConnectProtocol.addressOrder(link.home, link.away, null)
        val key = fetchBoxKey(order, link.serverId, link.keyFingerprint)?.key
        val body = buildJsonObject { put("code", link.code) }
        val o = try {
            send("POST", "/api/v1/join/preview", json.encodeToString(JsonObject.serializer(), body).toByteArray(), order, signed = false, box = key?.let { ConnectBox.forServer(it) }).jsonObject
        } catch (e: ConnectException) {
            if (e.status == 404) return null
            throw e
        }
        val a = o["addresses"] as? JsonObject
        return Preview(
            house = o["house"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            person = (o["person"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull,
            home = a?.get("home")?.jsonPrimitive?.contentOrNull ?: link.home,
            away = a?.get("away")?.jsonPrimitive?.contentOrNull ?: link.away,
        )
    }

    class Preview(val house: String, val person: String?, val home: String?, val away: String?)

    /**
     * Says hello: which app and version this is, and which phone (so the server shows every Plenty app on it as
     * one device). Learns the household's name, yours, this phone's name and the other apps joined on it.
     */
    fun hello(): JsonObject {
        val q = "app=$app&version=${java.net.URLEncoder.encode(appVersion, "UTF-8")}" + (group?.let { "&group=$it" } ?: "") + "&install=$install"
        val o = call("GET", "/api/v1/hello?$q").jsonObject
        // signed and encrypted, so trusted: the server takes signing version 2 (from then on, always version 2)
        learnSigning(((o["signing"] as? JsonObject)?.get("versions") as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.toIntOrNull() })
        val you = o["you"] as? JsonObject
        val person = you?.get("person") as? JsonObject
        prefs.edit()
            .putString(HOUSE, o["house"]?.jsonPrimitive?.contentOrNull ?: serverName)
            .putString(PERSON_NAME, person?.get("name")?.jsonPrimitive?.contentOrNull ?: personName)
            .putString(DEVICE_NAME, you?.get("deviceName")?.jsonPrimitive?.contentOrNull ?: deviceName)
            .putString(APPS_HERE, (you?.get("apps") as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonObject)?.get("app")?.jsonPrimitive?.contentOrNull }?.joinToString(","))
            .putString(PEOPLE, (o["people"] as? kotlinx.serialization.json.JsonArray)?.toString() ?: prefs.getString(PEOPLE, null))
            .putString(RESTORE, (o["restore"] as? kotlinx.serialization.json.JsonArray)?.toString() ?: prefs.getString(RESTORE, null))
            .apply()
        return o
    }

    /** Join-once codes for other Plenty apps on this phone (by package id), each joining as you. */
    fun joinCodes(apps: List<String>): Map<String, String> {
        val body = buildJsonObject { put("apps", kotlinx.serialization.json.JsonArray(apps.map { kotlinx.serialization.json.JsonPrimitive(it) })) }
        val codes = call("POST", "/api/v1/join-codes", body).jsonObject["codes"] as? JsonObject ?: return emptyMap()
        return codes.mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.let { k to it } }.toMap()
    }

    /**
     * Leaves the server (tells it, if it can) and forgets everything about it on this phone. [all]: every Plenty
     * app on this phone leaves (the server takes them all off; tell the other apps with ConnectFamily.leaveAll).
     */
    fun leave(all: Boolean = false) {
        try {
            if (isJoined) call("POST", "/api/v1/leave", if (all) buildJsonObject { put("all", true) } else null)
        } catch (e: IOException) {
            // Still leave on this phone; the server can remove it from the web page.
        }
        prefs.edit().clear().apply()
        keys.forget()
    }

    /**
     * Leaves the server altogether: every phone of yours comes off it and you're off the household. Your data is
     * kept there (an admin can bring you back), or with [deleteData] it's deleted in 30 days (until then an admin
     * can download it). Throws if the server can't be told (offline, or you're its only admin): nothing changes then.
     * Returns when the data will be deleted (ms), or null when it's kept.
     */
    fun leaveServer(deleteData: Boolean): Long? {
        val out = call("POST", "/api/v1/leave", buildJsonObject {
            put("everywhere", true)
            put("deleteData", deleteData)
        }).jsonObject
        prefs.edit().clear().apply()
        keys.forget()
        return out["deleteAt"]?.jsonPrimitive?.longOrNull
    }

    /** A signed call. `body` is JSON. Returns the answer's JSON. */
    fun call(method: String, path: String, body: JsonElement? = null): JsonElement {
        if (!isJoined) throw ConnectException("not-joined", "This phone isn't connected to a Plenty Connect server.")
        val bytes = body?.let { json.encodeToString(JsonElement.serializer(), it).toByteArray() }
        val order = ConnectProtocol.addressOrder(home, away, lastWorked)
        val answer = send(method, path, bytes, order, signed = true, box = boxFor(order))
        // The server may have new addresses for itself.
        (answer as? JsonObject)?.get("addresses")?.let { a ->
            val o = a.jsonObject
            prefs.edit().putString(HOME, o["home"]?.jsonPrimitive?.contentOrNull ?: home).putString(AWAY, o["away"]?.jsonPrimitive?.contentOrNull ?: away).apply()
        }
        return answer
    }

    /** Raw bytes up (pictures, backup files): returns the answer's JSON. */
    fun upload(path: String, bytes: ByteArray, type: String): JsonElement {
        val order = ConnectProtocol.addressOrder(home, away, lastWorked)
        return send("PUT", path, bytes, order, signed = true, contentType = type, box = boxFor(order))
    }

    /**
     * A big file up (a map region), streamed instead of held in memory. It goes without the encrypted link, so
     * the signature covers its [sha256] (base64url) and the server checks the file against it as it arrives.
     * [open] is called again for each address tried. Only to addresses that are safe to send to in the open
     * (https, or your own network).
     */
    fun uploadStream(path: String, size: Long, sha256: String, type: String = "application/octet-stream", open: () -> java.io.InputStream): JsonElement {
        if (!isJoined) throw ConnectException("not-joined", "This phone isn't connected to a Plenty Connect server.")
        val order = ConnectProtocol.addressOrder(home, away, lastWorked).filter { org.plentysoftware.PlentyNet.safeToConnect(it.trimEnd('/') + path) }
        if (order.isEmpty()) throw ConnectException("insecure", "Big files are only sent at home or over https. Try again at home.")
        var lastError: IOException? = null
        for (base in order) {
            val c = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "PUT"
                c.connectTimeout = AWAY_TIMEOUT
                c.readTimeout = READ_TIMEOUT
                c.instanceFollowRedirects = false
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("X-Plenty-App", "$app/$appVersion")
                // no box: the signature covers the file's hash (and, version 2, says there's no box)
                c.setRequestProperty("Authorization", authorize("PUT", path, null, null, sha256))
                c.setRequestProperty("X-Content-SHA256", sha256)
                c.setRequestProperty("Content-Type", type)
                c.doOutput = true
                c.setFixedLengthStreamingMode(size)
                open().use { input -> c.outputStream.use { input.copyTo(it, 64 * 1024) } }
                val status = c.responseCode
                val bytes = (if (status in 200..299) c.inputStream else c.errorStream)?.use { readLimited(it) } ?: ByteArray(0)
                val answer = try {
                    json.parseToJsonElement(String(bytes))
                } catch (_: Exception) {
                    JsonObject(emptyMap())
                }
                if (status !in 200..299) {
                    val o = answer as? JsonObject
                    throw ConnectException(o?.get("error")?.jsonPrimitive?.contentOrNull ?: "server", o?.get("message")?.jsonPrimitive?.contentOrNull ?: "The server answered $status.", status)
                }
                prefs.edit().putString(LAST, base).apply()
                return answer
            } catch (e: ConnectException) {
                throw e
            } catch (e: IOException) {
                lastError = e
            } finally {
                c.disconnect()
            }
        }
        throw ConnectException("unreachable", "Can't reach the server. Check the server is running, and try again at home.").also { it.initCause(lastError) }
    }

    /**
     * A big answer down, streamed into [out] instead of held in memory, so it can be any size. Which way it comes:
     *  - A file on the server (`/api/v1/files/<hash>`, a photo, a recording, an attachment): through the encrypted
     *    link, a piece of 4 MiB at a time ([downloadFilePieces]); a piece that doesn't come is asked for again, and
     *    the whole is checked against its hash. A 0.20 server sends these files only through the encrypted link, so
     *    this is the way for them (or [downloadFile] into a file, which also carries on after the app was closed).
     *  - A "phone-out" route the server sends as it is (a parcel's body, already sealed on the phone, up to 2 GB; a
     *    map region): without the encrypted link, so only to addresses that are safe to fetch from in the open
     *    (https, or your own network). Don't use this way for personal data that isn't already sealed end to end.
     * [sha256] (base64url): checked once everything has arrived; a mismatch throws ConnectException "checksum" (the
     * caller throws away what was written). Returns the byte count. [onProgress] gets (bytes so far, total or -1).
     * Call from a background thread.
     */
    fun downloadStream(path: String, out: java.io.OutputStream, sha256: String? = null, onProgress: ((got: Long, size: Long) -> Unit)? = null): Long {
        if (!isJoined) throw ConnectException("not-joined", "This phone isn't connected to a Plenty Connect server.")
        if (sha256 != null) checkHash(sha256)
        FILE_PATH.matchEntire(path)?.let { return downloadFilePieces(it.groupValues[1], out, sha256, onProgress) }
        val order = ConnectProtocol.addressOrder(home, away, lastWorked).filter { org.plentysoftware.PlentyNet.safeToConnect(it.trimEnd('/') + path) }
        if (order.isEmpty()) throw ConnectException("insecure", "Big files are only fetched at home or over https. Try again at home.")
        var lastError: IOException? = null
        for (base in order) {
            val c = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
            var started = false
            try {
                c.requestMethod = "GET"
                c.connectTimeout = AWAY_TIMEOUT
                c.readTimeout = READ_TIMEOUT
                c.instanceFollowRedirects = false
                c.setRequestProperty("Accept", "application/octet-stream")
                c.setRequestProperty("X-Plenty-App", "$app/$appVersion")
                c.setRequestProperty("Authorization", authorize("GET", path, null, null))
                val status = c.responseCode
                if (status !in 200..299) {
                    val bytes = c.errorStream?.use { readLimited(it) } ?: ByteArray(0)
                    val o = try {
                        json.parseToJsonElement(String(bytes)) as? JsonObject
                    } catch (_: Exception) {
                        null
                    }
                    throw ConnectException(o?.get("error")?.jsonPrimitive?.contentOrNull ?: "server", o?.get("message")?.jsonPrimitive?.contentOrNull ?: "The server answered $status.", status)
                }
                val size = c.contentLengthLong
                val md = java.security.MessageDigest.getInstance("SHA-256")
                var got = 0L
                started = true
                c.inputStream.use { input ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        got += n
                        if (size >= 0 && got > size) throw ConnectException("too-big", "The server sent more than it said, so it was ignored.")
                        onProgress?.invoke(got, size)
                    }
                }
                out.flush()
                if (size >= 0 && got != size) throw ConnectException("server", "The download stopped part of the way. Try again.")
                if (sha256 != null && ConnectProtocol.b64u(md.digest()) != sha256) throw ConnectException("checksum", "The file came down damaged. Try again.")
                prefs.edit().putString(LAST, base).putLong(HEARD, System.currentTimeMillis()).apply()
                return got
            } catch (e: ConnectException) {
                throw e
            } catch (e: IOException) {
                // once some of it went into [out], another address would add to it: stop here
                if (started) throw ConnectException("unreachable", "The download stopped part of the way. Try again.").also { it.initCause(e) }
                lastError = e
            } finally {
                c.disconnect()
            }
        }
        throw ConnectException("unreachable", "Can't reach the server. Check the server is running, and try again at home.").also { it.initCause(lastError) }
    }

    /**
     * A file up, of any size (a long recording, a big attachment), through the encrypted link: up to 8 MiB in one go,
     * bigger in pieces of 4 MiB (Plenty Connect 0.12), each its own request. A dropped connection loses at most one
     * piece: calling this again with the same file carries on where it stopped (the server remembers for a week).
     * Returns the file's hash (its SHA-256, base64url), for the record that uses it. Call from a background thread.
     * Throws ConnectException "old-server" when the server is older than 0.12 and the file is over 8 MiB.
     */
    fun uploadFile(file: java.io.File, type: String, onProgress: ((sent: Long, size: Long) -> Unit)? = null): String {
        if (!isJoined) throw ConnectException("not-joined", "This phone isn't connected to a Plenty Connect server.")
        val size = file.length()
        if (size <= SMALL_FILE) {
            val o = upload("/api/v1/files", file.readBytes(), type).jsonObject
            onProgress?.invoke(size, size)
            return o["hash"]?.jsonPrimitive?.contentOrNull ?: throw ConnectException("server", "The server didn't say it got the file.")
        }
        val sha = sha256Of(file)
        val start = buildJsonObject {
            put("size", size)
            put("sha", sha)
            put("type", type)
        }
        fun begin(): JsonObject = try {
            call("POST", "/api/v1/uploads", start).jsonObject
        } catch (e: ConnectException) {
            if (e.status == 404 || e.status == 405) throw ConnectException("old-server", "This file is too big for your Plenty Connect server. Update it to 0.12 or later to send it.", e.status)
            throw e
        }
        var st = begin()
        if (st["done"]?.jsonPrimitive?.booleanOrNull == true) {
            onProgress?.invoke(size, size)
            return sha
        }
        var id = st["id"]!!.jsonPrimitive.content
        var offset = st["offset"]?.jsonPrimitive?.longOrNull ?: 0L
        val piece = st["piece"]?.jsonPrimitive?.longOrNull ?: (4L * 1024 * 1024)
        var failures = 0
        java.io.RandomAccessFile(file, "r").use { raf ->
            while (offset < size) {
                onProgress?.invoke(offset, size)
                val len = minOf(piece, size - offset).toInt()
                val buf = ByteArray(len)
                raf.seek(offset)
                raf.readFully(buf)
                try {
                    val a = upload("/api/v1/uploads/$id?offset=$offset", buf, "application/octet-stream").jsonObject
                    failures = 0
                    if (a["done"]?.jsonPrimitive?.booleanOrNull == true) {
                        onProgress?.invoke(size, size)
                        return a["hash"]?.jsonPrimitive?.contentOrNull ?: sha
                    }
                    offset = a["offset"]?.jsonPrimitive?.longOrNull ?: (offset + len)
                } catch (e: ConnectException) {
                    if (++failures > 5) throw e
                    when {
                        // the server has a different amount: ask it, carry on from there
                        e.status == 409 -> offset = call("GET", "/api/v1/uploads/$id").jsonObject["offset"]?.jsonPrimitive?.longOrNull ?: 0L
                        // the upload went (a week without a piece, or the file arrived damaged): start again
                        e.status == 404 || e.code == "checksum" -> {
                            st = begin()
                            if (st["done"]?.jsonPrimitive?.booleanOrNull == true) return sha
                            id = st["id"]!!.jsonPrimitive.content
                            offset = st["offset"]?.jsonPrimitive?.longOrNull ?: 0L
                        }
                        // couldn't reach the server for a moment: wait a little, ask where it got to, carry on
                        e.code == "unreachable" || e.status >= 500 -> {
                            Thread.sleep(2_000L * failures)
                            offset = call("GET", "/api/v1/uploads/$id").jsonObject["offset"]?.jsonPrimitive?.longOrNull ?: offset
                        }
                        else -> throw e
                    }
                }
            }
        }
        return sha
    }

    /**
     * A file down, of any size, into [dest]: in parts of 4 MiB from Plenty Connect 0.12 (whole from older servers).
     * A part file (dest + ".part") left by a dropped connection is carried on from. The file is checked against
     * [hash] before it becomes [dest]. Call from a background thread.
     */
    fun downloadFile(hash: String, dest: java.io.File, onProgress: ((got: Long, size: Long) -> Unit)? = null) {
        // the hash comes from a record (which others in the household can write): it goes in the address, so only a hash
        checkHash(hash)
        val part = java.io.File(dest.path + ".part")
        val info = try {
            call("GET", "/api/v1/files/$hash/info").jsonObject
        } catch (e: ConnectException) {
            if (e.status != 404 && e.status != 405) throw e
            // 0.11 and older: no parts. (404 from a newer server: not there, or not yours: the whole download says so.)
            null
        }
        if (info == null) {
            val bytes = download("/api/v1/files/$hash")
            part.writeBytes(bytes)
        } else {
            val size = info["size"]?.jsonPrimitive?.longOrNull ?: 0L
            val piece = info["piece"]?.jsonPrimitive?.longOrNull ?: (4L * 1024 * 1024)
            if (part.length() > size) part.delete()
            java.io.FileOutputStream(part, true).use { out ->
                var got = part.length()
                while (got < size) {
                    onProgress?.invoke(got, size)
                    val bytes = download("/api/v1/files/$hash?offset=$got&length=${minOf(piece, size - got)}")
                    if (bytes.isEmpty()) throw ConnectException("server", "The server sent nothing for part of the file.")
                    out.write(bytes)
                    got += bytes.size
                }
            }
            onProgress?.invoke(size, size)
        }
        if (sha256Of(part) != hash) {
            part.delete()
            throw ConnectException("checksum", "The file came down damaged. Try again.")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true)
            part.delete()
        }
    }

    /**
     * A file on the server ([hash]) into [out], through the encrypted link, a piece at a time (Plenty Connect 0.12 and
     * later; whole from older servers). Checked against [hash] (and [sha256], if given). See [downloadStream].
     */
    private fun downloadFilePieces(hash: String, out: java.io.OutputStream, sha256: String?, onProgress: ((got: Long, size: Long) -> Unit)?): Long {
        checkHash(hash)
        if (sha256 != null && sha256 != hash) throw ConnectException("checksum", "That file's details don't match, so it wasn't fetched.")
        val info = try {
            call("GET", "/api/v1/files/$hash/info").jsonObject
        } catch (e: ConnectException) {
            if (e.status != 404 && e.status != 405) throw e
            null
        }
        if (info == null) {
            // 0.11 and older: no parts (a 404 from a newer server: the whole download says it isn't there)
            val bytes = download("/api/v1/files/$hash")
            if (ConnectProtocol.b64u(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)) != hash) {
                throw ConnectException("checksum", "The file came down damaged. Try again.")
            }
            out.write(bytes)
            out.flush()
            onProgress?.invoke(bytes.size.toLong(), bytes.size.toLong())
            return bytes.size.toLong()
        }
        val size = info["size"]?.jsonPrimitive?.longOrNull ?: 0L
        val piece = (info["piece"]?.jsonPrimitive?.longOrNull ?: (4L * 1024 * 1024)).coerceIn(64L * 1024, SMALL_FILE)
        return ConnectPieces.copy(
            size, piece, hash, out,
            fetch = { offset, length -> download("/api/v1/files/$hash?offset=$offset&length=$length") },
            retryable = { e -> e is ConnectException && (e.code == "unreachable" || e.status >= 500) },
            fail = { code, message -> ConnectException(code, message) },
            wait = { attempt -> Thread.sleep(2_000L * attempt) },
            onProgress = onProgress,
        )
    }

    private fun checkHash(hash: String) {
        if (!HASH.matches(hash)) throw ConnectException("hash", "That file's details are damaged, so it wasn't fetched.")
    }

    private fun sha256Of(file: java.io.File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return ConnectProtocol.b64u(md.digest())
    }

    /** Raw bytes down (pictures, backup files). */
    fun download(path: String): ByteArray {
        val order = ConnectProtocol.addressOrder(home, away, lastWorked)
        return sendRaw("GET", path, null, order, signed = true, box = boxFor(order))
    }

    /** Whether this phone's requests are encrypted (the server's key is known). */
    val isEncrypted: Boolean get() = boxKey != null

    /**
     * Whether the server's key was checked: against the QR code's fingerprint, or over https. Keys from joining
     * before this was noted count as checked unless they were learned on first use (see [needsRejoin]).
     */
    val isKeyChecked: Boolean get() = boxKey != null && prefs.getBoolean(BOX_CHECKED, prefs.getLong(BOX_TRIED, 0) == 0L)

    private fun send(method: String, path: String, body: ByteArray?, addresses: List<String>, signed: Boolean, contentType: String = "application/json", box: ConnectBox? = null): JsonElement {
        val raw = sendRaw(method, path, body, addresses, signed, contentType, box)
        return if (raw.isEmpty()) JsonObject(emptyMap()) else json.parseToJsonElement(String(raw))
    }

    private fun sendRaw(method: String, path: String, body: ByteArray?, addresses: List<String>, signed: Boolean, contentType: String = "application/json", box: ConnectBox? = null): ByteArray {
        if (addresses.isEmpty()) throw ConnectException("address", "This server has no address set. Add one on its web page under Settings.")
        var lastError: IOException? = null
        for ((i, base) in addresses.withIndex()) {
            val isHome = base == home && addresses.size > 1 && i == 0
            try {
                val out = once(method, base, path, body, signed, contentType, if (isHome) HOME_TIMEOUT else AWAY_TIMEOUT, box)
                prefs.edit().putString(LAST, base).putLong(HEARD, System.currentTimeMillis()).apply()
                return out
            } catch (e: ConnectException) {
                throw e // the server answered: no point trying the other address
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw ConnectException(
            "unreachable",
            if (away == null) "Can't reach the server. Plenty Connect only works at home until an away-from-home address is set on its web page."
            else "Can't reach the server at home or away. Check you have signal, and that the server is running.",
        ).also { it.initCause(lastError) }
    }

    private fun once(method: String, base: String, path: String, body: ByteArray?, signed: Boolean, contentType: String, timeout: Int, box: ConnectBox?): ByteArray {
        val url = base.trimEnd('/') + path
        // Plain http is only for your own network, unless the link itself is encrypted (the server's key is
        // known, so what's sent and what comes back can't be read or changed on the way).
        // (a name is looked up: "nas.lan" must really be on your network, not just sound like it)
        if (box == null && !org.plentysoftware.PlentyNet.safeToConnect(url)) {
            throw ConnectException("insecure", "This server's away-from-home address isn't encrypted (http). Use an https address, or update the server, so nothing is sent in the open.")
        }
        if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) throw ConnectException("address", "That isn't a web address.")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeout
            c.readTimeout = READ_TIMEOUT
            c.instanceFollowRedirects = false
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("X-Plenty-App", "$app/$appVersion")
            // version 2 signs the box header too (exactly the string sent below), so it can't be swapped on the way
            if (signed) c.setRequestProperty("Authorization", authorize(method, path, body, box?.header))
            // The signature (above) covers the plain body; what goes on the wire is encrypted.
            val wire = if (box != null) box.seal(body) else body
            if (box != null) {
                c.setRequestProperty(ConnectBox.HEADER, box.header)
                c.setRequestProperty("X-Plenty-Type", contentType)
            }
            if (wire != null && wire.isNotEmpty()) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", if (box != null) "application/octet-stream" else contentType)
                c.setFixedLengthStreamingMode(wire.size)
                c.outputStream.use { it.write(wire) }
            }
            val status = c.responseCode
            val received = (if (status in 200..299) c.inputStream else c.errorStream)?.use { readLimited(it) } ?: ByteArray(0)
            val bytes = when {
                box == null -> received
                c.getHeaderField(ConnectBox.HEADER) == "v1" -> try {
                    box.open(received)
                } catch (e: Exception) {
                    throw ConnectException("box", "The server's answer couldn't be opened, so it was ignored. Join the server again if this keeps happening.", status)
                }
                // An encrypted request answered in the open: something in between isn't the server.
                else -> throw ConnectException("box", "Something other than your server answered, so nothing was used. Check the server's address.", status)
            }
            if (status !in 200..299) {
                val err = try {
                    json.parseToJsonElement(String(bytes)).jsonObject
                } catch (e: Exception) {
                    null
                }
                val code = err?.get("error")?.jsonPrimitive?.contentOrNull ?: "server"
                val message = err?.get("message")?.jsonPrimitive?.contentOrNull ?: "The server answered $status."
                // taken off the server, or a newer install of this app on this phone took over: not joined any more
                // (only when the answer is surely the server's: encrypted, or over https. On plain http anything on the
                // network could say "removed" and make the phone forget its join.)
                if ((code == "removed" || code == "replaced") && (box != null || url.startsWith("https://", ignoreCase = true))) prefs.edit().clear().apply()
                // the server only takes encrypted requests (0.20.0) and this phone has no key for it: join again
                if (code == "box" && status == 400 && box == null && isJoined && boxKey == null) prefs.edit().putBoolean(REJOIN, true).apply()
                throw ConnectException(code, message, status)
            }
            return bytes
        } catch (e: SocketTimeoutException) {
            throw IOException("timed out", e)
        } finally {
            c.disconnect()
        }
    }

    /** Reads an answer, refusing anything bigger than [MAX_ANSWER] so a bad answer can't fill the phone's memory. */
    private fun readLimited(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_ANSWER) throw ConnectException("too-big", "The server's answer was too big, so it was ignored.")
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_ANSWER = 256 * 1024 * 1024
        const val HOME_TIMEOUT = 2_000
        const val AWAY_TIMEOUT = 10_000
        const val READ_TIMEOUT = 60_000
        const val SERVER = "server"
        const val DEVICE = "device"
        const val HOUSE = "house"
        const val PERSON = "person"
        const val PERSON_NAME = "person_name"
        const val HOME = "home"
        const val AWAY = "away"
        const val LAST = "last_worked"
        const val BOX = "box_key"
        const val BOX_TRIED = "box_tried"
        const val DEVICE_NAME = "device_name"
        const val APPS_HERE = "apps_here"
        const val HEARD = "heard"
        const val PEOPLE = "people"
        const val RESTORE = "restore"
        /** Files up to this size go in one request; bigger ones in pieces ([uploadFile]). */
        const val SMALL_FILE = 8L * 1024 * 1024
        const val BOX_RETRY = 24 * 60 * 60 * 1000L
        /** The server's key was checked (QR fingerprint or https). Missing on keys learned on first use before 0.20.0. */
        const val BOX_CHECKED = "box_checked"
        /** This phone must join again (its key couldn't be checked). */
        const val REJOIN = "rejoin"
        /** The server is older than 0.2.0 and has no key. */
        const val NO_BOX = "no_box"
        /** This phone signs with version 2 (never turned off). */
        const val SIGNS_V2 = "signs_v2"
        val HASH = Regex("^[A-Za-z0-9_-]{43}$")

        /** A whole file on the server, which [downloadStream] fetches through the encrypted link. */
        val FILE_PATH = Regex("^/api/v1/files/([A-Za-z0-9_-]{43})$")
    }
}
