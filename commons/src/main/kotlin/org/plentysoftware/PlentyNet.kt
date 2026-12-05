package org.plentysoftware

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Where plain (unencrypted) http is allowed. Plenty apps may use http:// only for addresses on your own
 * network (a server at home, a Tailscale address): everything going out to the internet must be https, so
 * nobody along the way can read or change it. Android's own setting has to allow http for the home case, so
 * every Plenty request checks this first.
 */
object PlentyNet {
    /** True for https, and for http to an address on your own network. */
    fun safeToUse(url: String): Boolean {
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        return when (uri.scheme?.lowercase()) {
            "https" -> true
            "http" -> isLocal(uri.host ?: return false)
            else -> false
        }
    }

    /**
     * Like [safeToUse], but for a plain http address with a name ("nas.lan", "server"), the name is looked up and every
     * address it has must be on your own network: a name only sounds local, and a search domain or a bad DNS answer
     * can point it at the internet. Numbers ("192.168.1.10") need no lookup. Does a lookup: call off the main thread.
     */
    fun safeToConnect(url: String, lookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): Boolean {
        if (!safeToUse(url)) return false
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        if (uri.scheme.equals("https", ignoreCase = true)) return true
        val h = (uri.host ?: return false).trim('[', ']')
        if (Regex("^[0-9.]+$").matches(h) || h.contains(':')) return true // a number, already checked by safeToUse
        val found = try {
            lookup(h)
        } catch (_: Exception) {
            return false
        }
        return found.isNotEmpty() && found.all { isLocal(it) }
    }

    /** An address on your own network: private, link-local, loopback, Tailscale, or a local name. */
    fun isLocal(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase().trimEnd('.')
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa") ||
            h.endsWith(".internal") || h.endsWith(".home") || h.endsWith(".ts.net")
        ) return true
        val literal = Regex("^[0-9.]+$").matches(h) || h.contains(':')
        if (!literal) return !h.contains('.')        // a single-label name ("nas") only works at home
        val ip = try {
            InetAddress.getByName(h)                    // a literal: no lookup happens
        } catch (_: Exception) {
            return false
        }
        return isLocal(ip)
    }

    fun isLocal(ip: InetAddress): Boolean {
        if (ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isSiteLocalAddress) return true
        val b = ip.address
        return when (ip) {
            // 100.64.0.0/10: carrier-grade NAT, used by Tailscale
            is Inet4Address -> (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
            // fc00::/7: unique local addresses
            is Inet6Address -> (b[0].toInt() and 0xFE) == 0xFC
            else -> false
        }
    }
}
