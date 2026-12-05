package org.plentysoftware.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlentyListRowsTest {
    private fun choices() = listOf(
        PlentyChoice("Follow phone") {},
        PlentyChoice("Light", "White pages") {},
        PlentyChoice("Delete everything", "Can't be undone", danger = true) {},
    )

    @Test
    fun theTickGoesOnThePickedRowOnly() {
        val rows = PlentyListRows.fromChoices(choices(), picked = 1)
        assertEquals(listOf(false, true, false), rows.map { it.picked })
    }

    @Test
    fun noTickWhenNothingIsPickedOrTheIndexIsOutOfRange() {
        assertTrue(PlentyListRows.fromChoices(choices()).none { it.picked })
        assertTrue(PlentyListRows.fromChoices(choices(), picked = 7).none { it.picked })
    }

    @Test
    fun rowsKeepTheNameLineDangerAndAction() {
        var ran = ""
        val rows = PlentyListRows.fromChoices(listOf(PlentyChoice("Email", "support@plentysoftware.org") { ran = "email" }))
        assertEquals("Email", rows[0].label)
        assertEquals("support@plentysoftware.org", rows[0].value)
        assertFalse(rows[0].danger)
        rows[0].onPick()
        assertEquals("email", ran)
        assertTrue(PlentyListRows.fromChoices(choices())[2].danger)
    }

    @Test
    fun anIconCarriesThrough() {
        val rows = PlentyListRows.fromChoices(listOf(PlentyChoice("GitHub", null, false, icon = 42) {}, PlentyChoice("Plain") {}))
        assertEquals(42, rows[0].icon)
        assertNull(rows[1].icon)
    }

    @Test
    fun rowsAreBigEnoughToTap() {
        assertEquals(56, PlentyListRows.minHeightDp(false))
        assertEquals(64, PlentyListRows.minHeightDp(true))
        assertTrue(PlentyListRows.minHeightDp(false) >= 48)
    }

    @Test
    fun dividersStartUnderTheWords() {
        assertEquals(24, PlentyListRows.dividerStartDp(false))
        assertEquals(72, PlentyListRows.dividerStartDp(true))
    }

    @Test
    fun screenReadersHearTheNameAndTheLine() {
        assertEquals("Light. White pages", PlentyListRows.description(PlentyListItem("Light", "White pages") {}))
        assertEquals("Light", PlentyListRows.description(PlentyListItem("Light", " ") {}))
    }
}
