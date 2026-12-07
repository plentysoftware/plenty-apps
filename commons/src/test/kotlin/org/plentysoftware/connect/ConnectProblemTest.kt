package org.plentysoftware.connect

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The server's reason for each record it didn't keep reaches the app, with words to show. */
class ConnectProblemTest {
    private fun o(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun reasonsComeThrough() {
        val p = ConnectProblem.of(o("""{"c":"mailsettings","id":"dev123456789.acct1","error":"private-only","message":"Mail settings backups are only ever yours."}"""),
            "dev123456789.acct1", "mailsettings", "dev123456789.")!!
        assertEquals("private-only", p.code)
        assertEquals("acct1", p.localId)
        assertEquals("mailsettings", p.collection)
        assertEquals("Mail settings backups are only ever yours.", p.words)
        val big = ConnectProblem.of(o("""{"c":"notes","id":"d.n1","error":"too-big"}"""), "d.n1", "notes", "d.")!!
        assertEquals(ConnectProblem.wordsFor("too-big"), big.words)
        assertTrue(big.words.contains("too big"))
        // an answer with no error at all still says something
        assertEquals("unknown", ConnectProblem.of(o("""{"c":"notes","id":"d.n2"}"""), "d.n2", "notes", "d.")!!.code)
        // a code this phone doesn't know: plain words, never the code itself on screen
        val newer = ConnectProblem.of(o("""{"c":"notes","id":"d.n3","error":"quota-weekly"}"""), "d.n3", "notes", "d.")!!
        assertTrue(newer.words.isNotBlank())
        assertTrue("quota-weekly" !in newer.words)
        assertTrue("unknown" !in ConnectProblem.wordsFor("unknown"))
    }

    @Test
    fun keptAndConflictsAreNotProblems() {
        assertNull(ConnectProblem.of(o("""{"c":"notes","id":"d.n1","ok":true,"rev":3}"""), "d.n1", "notes", "d."))
        assertNull(ConnectProblem.of(o("""{"c":"notes","id":"d.n1","conflict":true}"""), "d.n1", "notes", "d."))
    }

    @Test
    fun counted() {
        val ps = listOf("full", "full", "taken").mapIndexed { i, c -> ConnectProblem("notes", "d.$i", "$i", c, null) }
        assertEquals(mapOf("full" to 2, "taken" to 1), ConnectProblem.counts(ps))
    }

    @Test
    fun oneSharedPlaceForPlainWords() {
        for (code in listOf("name-taken", "too-long", "note-too-long", "bad", "no-data", "taken", "too-big")) {
            assertEquals(ConnectProblem.wordsFor(code), ConnectProblem.words(code))
            assertTrue(code, code !in ConnectProblem.words(code))
        }
        assertTrue(ConnectProblem.words("too-long").contains("too long"))
        assertEquals(ConnectProblem.words("taken"), ConnectProblem.words("name-taken"))
    }
}
