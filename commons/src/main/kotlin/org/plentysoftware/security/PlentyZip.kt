package org.plentysoftware.security

import java.io.File

/** Where a zip's entries may go: inside the folder they're unpacked into, and nowhere else (no "zip slip"). */
object PlentyZip {
    /** Is [path] inside [folder] once ../, doubled slashes and links are followed? */
    fun isInside(folder: File, path: File): Boolean = try {
        val root = folder.canonicalPath.trimEnd(File.separatorChar)
        val target = path.canonicalPath
        target == root || target.startsWith(root + File.separator)
    } catch (_: Exception) {
        false
    }

    /** An entry name that could never be inside the folder (absolute, or with a NUL in it). */
    fun isBadName(name: String) = name.startsWith("/") || name.startsWith("\\") || name.contains('\u0000')

    /** Where entry [name] goes in [folder], or null if it would land outside it. */
    fun target(folder: File, name: String): File? {
        if (isBadName(name)) return null
        val f = File(folder, name)
        return if (isInside(folder, f)) f else null
    }
}
