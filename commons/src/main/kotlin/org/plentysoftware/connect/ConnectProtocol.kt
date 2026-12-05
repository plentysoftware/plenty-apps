package org.plentysoftware.connect

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64

/**
 * The parts of the Plenty Connect protocol that don't need Android (plenty-connect/docs/protocol.md), so they can
 * be tested on their own: reading a join link, the string a phone signs, and the order to try addresses in.
 */
object ConnectProtocol {
    const val SCHEME = "plentyconnect"
    const val VERSION = "plenty-connect-v1"

    /** What a QR code from the server's web page holds. */
    data class JoinLink(val serverId: String, val code: String, val home: String?, val away: String?, val keyFingerprint: String? = null)

    /** Reads `plentyconnect://join?s=…&c=…&k=…&h=…&a=…`, or null if it isn't one. `k` (0.2.0) is the server key's fingerprint. */
    fun parseJoinLink(text: String): JoinLink? {
        val uri = try {
            URI(text.trim())
        } catch (e: Exception) {
            return null
        }
        if (!uri.scheme.equals(SCHEME, ignoreCase = true) || uri.host != "join") return null
        val q = (uri.rawQuery ?: return null).split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
        val s = q["s"] ?: return null
        val c = q["c"] ?: return null
        if (!Regex("^srv_[A-Za-z0-9_-]{16}$").matches(s) || !Regex("^[A-Za-z0-9_-]{16,64}$").matches(c)) return null
        val home = q["h"]?.takeIf { okAddress(it, away = false) }
        val away = q["a"]?.takeIf { okAddress(it, away = true) }
        if (home == null && away == null) return null
        val k = q["k"]?.takeIf { Regex("^[A-Za-z0-9_-]{43}$").matches(it) }
        return JoinLink(s, c, home, away, k)
    }

    /** Phones only use http:// at home; away from home is always https://. */
    fun okAddress(address: String, away: Boolean): Boolean {
        val u = try {
            URI(address)
        } catch (e: Exception) {
            return false
        }
        val scheme = u.scheme?.lowercase() ?: return false
        if (u.host.isNullOrEmpty()) return false
        // http only for an address on your own network (192.168..., nas.local, a Tailscale address).
        return if (away) scheme == "https" else scheme == "https" || (scheme == "http" && org.plentysoftware.PlentyNet.isLocal(u.host))
    }

    /** Addresses to try, home first, then away; or the one that worked last time first. */
    fun addressOrder(home: String?, away: String?, lastWorked: String?): List<String> {
        val all = listOfNotNull(home, away).distinct()
        return if (lastWorked != null && lastWorked in all) listOf(lastWorked) + (all - lastWorked) else all
    }

    fun b64u(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    /** The exact text a phone signs for a request. */
    fun signingString(method: String, pathWithQuery: String, t: Long, nonce: String, body: ByteArray?, bodyHash: String? = null): String =
        "$VERSION\n${method.uppercase()}\n$pathWithQuery\n$t\n$nonce\n${bodyHash ?: b64u(sha256(body ?: ByteArray(0)))}"

    fun authorization(deviceId: String, t: Long, nonce: String, signature: ByteArray): String =
        "PlentyConnect1 d=$deviceId, t=$t, n=$nonce, s=${b64u(signature)}"

    /** Signing version 2 (Plenty Connect 0.20.0): the encrypted link's header is signed too (security review F-01). */
    const val VERSION_2 = "plenty-connect-v2"

    /**
     * The text a phone signs with version 2: version 1's six lines (with "v2"), then the X-Plenty-Box header exactly as
     * sent, or "-" when the request has no box. Signing it means nobody on the way can swap in their own key and read
     * the answer. [bodyHash]: for a streamed upload, the X-Content-SHA256 value instead of the body's hash.
     */
    fun signingStringV2(method: String, pathWithQuery: String, t: Long, nonce: String, body: ByteArray?, boxHeader: String?, bodyHash: String? = null): String =
        "$VERSION_2\n${method.uppercase()}\n$pathWithQuery\n$t\n$nonce\n${bodyHash ?: b64u(sha256(body ?: ByteArray(0)))}\n${boxHeader?.trim()?.ifEmpty { null } ?: "-"}"

    fun authorizationV2(deviceId: String, t: Long, nonce: String, signature: ByteArray): String =
        "PlentyConnect1 d=$deviceId, t=$t, n=$nonce, s=${b64u(signature)}, v=2"

    /** Whether a server's "signing" list (from /api/v1/box, or hello's signing.versions) includes version 2. */
    fun signsV2(versions: List<Int>?): Boolean = versions?.contains(2) == true
}
