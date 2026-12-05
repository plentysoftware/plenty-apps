package org.plentysoftware.share

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes an Export everything file (a zip) part by part, so that one part going wrong never stops the rest: if the
 * app's own data can't be made (a bug, an empty database, a file it can't read), the settings and the Plenty Connect
 * details still go in, the manifest lists what was left out, and the person is told which part and why.
 *
 * Plain Kotlin (no Android), so it's tested on its own (PlentyEverythingZipTest).
 */
object PlentyEverythingZip {
    /** One entry in the file, made when it's written. */
    class Entry(val name: String, val write: (OutputStream) -> Unit, val done: () -> Unit = {})

    /**
     * A part: its id in the parts list ("data", "settings", "connect"), the ids it adds to the manifest's parts when it
     * goes in, and how to make its entry ([make] may throw: the part is then skipped).
     */
    class Part(val id: String, val included: List<String>, val make: () -> Entry)

    /** A part that was left out, and why (in the app's own words when it gave any). */
    class Skipped(val id: String, val problem: String)

    /**
     * Writes [parts] into [out] (closed at the end), then the manifest made by [manifest] from what went in and what
     * was skipped. Returns the skipped parts. A part that fails while it's being written (the phone ran out of room,
     * the file can't be read) stops everything, because the zip would be damaged: that throws as before.
     */
    fun write(out: OutputStream, parts: List<Part>, manifest: (included: List<String>, skipped: List<Skipped>) -> ByteArray): List<Skipped> {
        val included = ArrayList<String>()
        val skipped = ArrayList<Skipped>()
        ZipOutputStream(out).use { zip ->
            for (part in parts) {
                val entry = try {
                    part.make()
                } catch (e: Exception) {
                    skipped.add(Skipped(part.id, problem(e)))
                    continue
                } catch (e: OutOfMemoryError) {
                    skipped.add(Skipped(part.id, "it was too big to make"))
                    continue
                }
                zip.putNextEntry(ZipEntry(entry.name))
                entry.write(zip)
                zip.closeEntry()
                try {
                    entry.done()
                } catch (_: Exception) {
                }
                included.addAll(part.included)
            }
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest(included, skipped))
            zip.closeEntry()
        }
        return skipped
    }

    const val MANIFEST = "manifest.json"

    /** A short reason, never a stack trace. */
    fun problem(e: Throwable): String = e.message?.lineSequence()?.firstOrNull()?.trim()?.take(200)?.takeIf { it.isNotEmpty() }
        ?: e.javaClass.simpleName.ifEmpty { "something went wrong" }
}
