package org.plentysoftware.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A row's name broken inside a word moves the value under it; whole-word wrapping is fine. */
class PlentyRowFitTest {
    @Test
    fun midWordBreaksAreFound() {
        assertTrue(PlentyRowFit.breaksWord("Temperature", listOf(9, 11)))
        assertTrue(PlentyRowFit.breaksWord("Currency", listOf(6, 8)))
        assertFalse(PlentyRowFit.breaksWord("First day of week", listOf(10, 17)))
        assertFalse(PlentyRowFit.breaksWord("Temperature", listOf(11)))
        assertFalse(PlentyRowFit.breaksWord("Day-to-day", listOf(4, 10)))
        assertFalse(PlentyRowFit.breaksWord("", emptyList()))
    }
}
