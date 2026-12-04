package org.plentysoftware.security

import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File

/**
 * Links handed in by other apps (Share, Open with, a file in an extra). An app can read its own private storage and
 * its own content providers, so a link into those passed in by another app would have the app open, import, show or
 * send its own private files on that app's behalf. Every exported door that takes a link asks [allowed] first.
 *
 * Refused: file:// links into the app's own storage (its data folder, and Android/data/<app> in shared storage), and
 * content:// links to any of the app's own providers. Plenty Files has its own fuller version (it opens any file).
 */
object PlentyInbound {
    private fun canonical(path: String): String? = try {
        File(path).canonicalPath
    } catch (_: Exception) {
        null
    }

    private fun privateRoots(c: Context): List<String> {
        val pkg = c.packageName
        val roots = ArrayList<String>()
        listOfNotNull(c.applicationInfo.dataDir, c.filesDir.parent, "/data/data/$pkg", "/data/user/0/$pkg", "/data/user_de/0/$pkg",
            c.getExternalFilesDir(null)?.parentFile?.absolutePath, File(Environment.getExternalStorageDirectory(), "Android/data/$pkg").absolutePath,
        ).forEach {
            roots += it
            canonical(it)?.let { cp -> roots += cp }
        }
        return roots.map { it.trimEnd('/') }.distinct()
    }

    /** Is [path] inside this app's own storage (after following ../ and links)? */
    fun isPrivatePath(c: Context, path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        val candidates = listOfNotNull(path, canonical(path)).map { it.trimEnd('/') }
        if (candidates.any { Regex("^/data/(user|user_de)/\\d+/" + Regex.escape(c.packageName) + "(/|$)").containsMatchIn(it) }) return true
        val roots = privateRoots(c)
        return candidates.any { p -> roots.any { r -> p == r || p.startsWith("$r/") } }
    }

    /** Is [uri] one of this app's own content providers? */
    fun isOwnProvider(c: Context, uri: Uri): Boolean {
        val authority = uri.authority ?: return false
        if (authority.startsWith(c.packageName)) return true
        return try {
            c.packageManager.resolveContentProvider(authority, 0)?.packageName == c.packageName
        } catch (_: Exception) {
            true // can't tell: refused rather than guessed at
        }
    }

    /** May a link from another app be opened? (null is fine: there's nothing to open) */
    fun allowed(c: Context, uri: Uri?): Boolean {
        uri ?: return true
        return when (uri.scheme?.lowercase()) {
            "content" -> !isOwnProvider(c, uri)
            "file" -> !isPrivatePath(c, uri.path)
            else -> true
        }
    }

    /** May a file path from another app (an extra) be opened? */
    fun allowedPath(c: Context, path: String?): Boolean = !isPrivatePath(c, path)
}
