package family.plenty.connect

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    private val prefs = context.applicationContext.getSharedPreferences("plenty_connect", Context.MODE_PRIVATE)
    private val keys = ConnectKeys("plenty-connect-$app")
    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    /** A problem to show the person, in plain words. */
    class ConnectException(val code: String, message: String, val status: Int = 0) : IOException(message)

    val isJoined: Boolean get() = prefs.getString(DEVICE, null) != null
    val serverName: String? get() = prefs.getString(HOUSE, null)
    val personName: String? get() = prefs.getString(PERSON_NAME, null)
    val home: String? get() = prefs.getString(HOME, null)
    val away: String? get() = prefs.getString(AWAY, null)
    val lastWorked: String? get() = prefs.getString(LAST, null)
    val deviceId: String? get() = prefs.getString(DEVICE, null)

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
            })
        }
        val out = send("POST", "/api/v1/join", json.encodeToString(JsonObject.serializer(), body).toByteArray(), ConnectProtocol.addressOrder(link.home, link.away, null), signed = false)
        val o = out.jsonObject
        val addresses = o["addresses"]?.jsonObject
        prefs.edit()
            .putString(SERVER, o["serverId"]?.jsonPrimitive?.contentOrNull)
            .putString(DEVICE, o["deviceId"]?.jsonPrimitive?.contentOrNull)
            .putString(HOUSE, o["house"]?.jsonPrimitive?.contentOrNull)
            .putString(PERSON, o["person"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull)
            .putString(PERSON_NAME, o["person"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull)
            .putString(HOME, addresses?.get("home")?.jsonPrimitive?.contentOrNull ?: link.home)
            .putString(AWAY, addresses?.get("away")?.jsonPrimitive?.contentOrNull ?: link.away)
            .apply()
        return o
    }

    /** Leaves the server (tells it, if it can) and forgets everything about it on this phone. */
    fun leave() {
        try {
            if (isJoined) call("POST", "/api/v1/leave")
        } catch (e: IOException) {
            // Still leave on this phone; the server can remove it from the web page.
        }
        prefs.edit().clear().apply()
        keys.forget()
    }

    /** A signed call. `body` is JSON. Returns the answer's JSON. */
    fun call(method: String, path: String, body: JsonElement? = null): JsonElement {
        if (!isJoined) throw ConnectException("not-joined", "This phone isn't connected to a Plenty Connect server.")
        val bytes = body?.let { json.encodeToString(JsonElement.serializer(), it).toByteArray() }
        val answer = send(method, path, bytes, ConnectProtocol.addressOrder(home, away, lastWorked), signed = true)
        // The server may have new addresses for itself.
        (answer as? JsonObject)?.get("addresses")?.let { a ->
            val o = a.jsonObject
            prefs.edit().putString(HOME, o["home"]?.jsonPrimitive?.contentOrNull ?: home).putString(AWAY, o["away"]?.jsonPrimitive?.contentOrNull ?: away).apply()
        }
        return answer
    }

    /** Raw bytes up (pictures, backup files): returns the answer's JSON. */
    fun upload(path: String, bytes: ByteArray, type: String): JsonElement =
        send("PUT", path, bytes, ConnectProtocol.addressOrder(home, away, lastWorked), signed = true, contentType = type)

    /** Raw bytes down (pictures, backup files). */
    fun download(path: String): ByteArray = sendRaw("GET", path, null, ConnectProtocol.addressOrder(home, away, lastWorked), signed = true)

    private fun send(method: String, path: String, body: ByteArray?, addresses: List<String>, signed: Boolean, contentType: String = "application/json"): JsonElement {
        val raw = sendRaw(method, path, body, addresses, signed, contentType)
        return if (raw.isEmpty()) JsonObject(emptyMap()) else json.parseToJsonElement(String(raw))
    }

    private fun sendRaw(method: String, path: String, body: ByteArray?, addresses: List<String>, signed: Boolean, contentType: String = "application/json"): ByteArray {
        if (addresses.isEmpty()) throw ConnectException("address", "This server has no address set. Add one on its web page under Settings.")
        var lastError: IOException? = null
        for ((i, base) in addresses.withIndex()) {
            val isHome = base == home && addresses.size > 1 && i == 0
            try {
                val out = once(method, base, path, body, signed, contentType, if (isHome) HOME_TIMEOUT else AWAY_TIMEOUT)
                prefs.edit().putString(LAST, base).apply()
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

    private fun once(method: String, base: String, path: String, body: ByteArray?, signed: Boolean, contentType: String, timeout: Int): ByteArray {
        val c = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeout
            c.readTimeout = READ_TIMEOUT
            c.instanceFollowRedirects = false
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("X-Plenty-App", "$app/$appVersion")
            if (signed) {
                val t = System.currentTimeMillis()
                val nonce = ConnectProtocol.b64u(ByteArray(18).also { random.nextBytes(it) })
                val sig = keys.sign(ConnectProtocol.signingString(method, path, t, nonce, body).toByteArray())
                c.setRequestProperty("Authorization", ConnectProtocol.authorization(prefs.getString(DEVICE, "")!!, t, nonce, sig))
            }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val status = c.responseCode
            val bytes = (if (status in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (status !in 200..299) {
                val err = try {
                    json.parseToJsonElement(String(bytes)).jsonObject
                } catch (e: Exception) {
                    null
                }
                val code = err?.get("error")?.jsonPrimitive?.contentOrNull ?: "server"
                val message = err?.get("message")?.jsonPrimitive?.contentOrNull ?: "The server answered $status."
                if (code == "removed") prefs.edit().clear().apply()
                throw ConnectException(code, message, status)
            }
            return bytes
        } catch (e: SocketTimeoutException) {
            throw IOException("timed out", e)
        } finally {
            c.disconnect()
        }
    }

    private companion object {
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
    }
}
