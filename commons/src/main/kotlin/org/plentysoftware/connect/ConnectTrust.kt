package org.plentysoftware.connect

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.plentysoftware.PlentyApps
import java.security.MessageDigest

/**
 * Who may use a Plenty app's door ([ConnectFamilyProvider]) and who an app asks through it (0.22).
 *
 * The Plenty apps share one release key, so "signed with the same key as me" covers them. Restock is its own brand
 * with its own key, so it's trusted by name and by its key's fingerprint, pinned here. Restock pins the Plenty Apps
 * key the same way on its side. A package with Restock's name but any other key is refused.
 */
object ConnectTrust {
    /** SHA-256 of the Plenty Apps release certificate (Plenty Connect 0.21.3's APK). */
    const val PLENTY_KEY = "1a5e1a45d5a311f2806e65d273ced968aea737f7d70c9c5c8eb4bfe62a45d83b"

    /** SHA-256 of Restock's release certificate (Restock 1.3.1's APK). */
    const val RESTOCK_KEY = "5e107467758d87fe3db0a26c2ec069f763a5c642a872ce3bb25b6d393a64bbe3"

    /** Apps outside the Plenty Apps key that are trusted, each with the keys it may be signed with. */
    val PINNED: Map<String, Set<String>> = mapOf(PlentyApps.RESTOCK to setOf(RESTOCK_KEY))

    /** The SHA-256 of each certificate [pkg] is signed with now (lower-case hex). Empty if it isn't installed. */
    fun certs(context: Context, pkg: String): Set<String> = try {
        val pm = context.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null) emptyArray() else if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory.takeLast(1).toTypedArray()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures ?: emptyArray()
        }
        sigs.map { sha256(it.toByteArray()) }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    /** Whether [pkg] (installed on this phone) is one this app may talk to through the door, both ways. */
    fun trusts(context: Context, pkg: String): Boolean {
        if (pkg == context.packageName) return false
        if (!pkg.startsWith("org.plentysoftware.")) return false
        // a debug build only talks to debug builds, a release build to release builds
        if (pkg.endsWith(".debug") != context.packageName.endsWith(".debug")) return false
        val pm = context.packageManager
        val same = try {
            pm.checkSignatures(pkg, context.packageName) == PackageManager.SIGNATURE_MATCH
        } catch (_: Exception) {
            false
        }
        if (same) return true
        val keys = PINNED[PlentyApps.id(pkg)] ?: return false
        val theirs = certs(context, pkg)
        return theirs.isNotEmpty() && theirs.all { it in keys }
    }

    internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
