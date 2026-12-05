package org.plentysoftware.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/** Export everything and Move carry on when the app's own data can't be made. */
class PlentyEverythingZipTest {
    private fun entries(zip: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                out[e.name] = String(z.readBytes())
            }
        }
        return out
    }

    private fun part(id: String, name: String, text: String) =
        PlentyEverythingZip.Part(id, listOf(id)) { PlentyEverythingZip.Entry(name, { it.write(text.toByteArray()) }) }

    @Test
    fun theDataFailingStillSavesSettingsAndConnect() {
        val out = ByteArrayOutputStream()
        var seen: Pair<List<String>, List<String>>? = null
        val skipped = PlentyEverythingZip.write(out, listOf(
            PlentyEverythingZip.Part("data", listOf("data", "data:calls")) { throw IllegalStateException("The database is locked.\n\tat x.y") },
            part("settings", "settings.json", "{\"a\":1}"),
            part("connect", "connect.json", "{\"b\":2}"),
        )) { included, s ->
            seen = included to s.map { it.id }
            "manifest".toByteArray()
        }
        assertEquals(listOf("data"), skipped.map { it.id })
        // a short reason, never a stack trace
        assertEquals("The database is locked.", skipped[0].problem)
        assertEquals(listOf("settings", "connect") to listOf("data"), seen)
        val files = entries(out.toByteArray())
        assertEquals(listOf("settings.json", "connect.json", "manifest.json"), files.keys.toList())
        assertEquals("{\"a\":1}", files["settings.json"])
    }

    @Test
    fun everythingGoesInWhenNothingFails() {
        val out = ByteArrayOutputStream()
        val skipped = PlentyEverythingZip.write(out, listOf(part("data", "data/notes.zip", "notes"), part("settings", "settings.json", "{}"))) { included, _ ->
            included.joinToString(",").toByteArray()
        }
        assertTrue(skipped.isEmpty())
        val files = entries(out.toByteArray())
        assertEquals("notes", files["data/notes.zip"])
        assertEquals("data,settings", files["manifest.json"])
    }

    @Test
    fun aProblemWithNoMessageStillSaysSomething() {
        val skipped = PlentyEverythingZip.write(ByteArrayOutputStream(), listOf(PlentyEverythingZip.Part("data", listOf("data")) { throw RuntimeException() })) { _, _ -> ByteArray(0) }
        assertEquals("RuntimeException", skipped[0].problem)
    }

    @Test
    fun aFailureWhileWritingStopsEverything() {
        // the zip would be damaged: that still throws, as before
        try {
            PlentyEverythingZip.write(ByteArrayOutputStream(), listOf(PlentyEverythingZip.Part("data", listOf("data")) {
                PlentyEverythingZip.Entry("data/x", { throw IOException("No space left on device (ENOSPC)") })
            })) { _, _ -> ByteArray(0) }
            fail("should have thrown")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("ENOSPC"))
        }
    }
}
