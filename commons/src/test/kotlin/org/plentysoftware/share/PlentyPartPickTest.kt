package org.plentysoftware.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlentyPartPickTest {
    private fun parts() = listOf(
        PlentyPartPick.Part("data:calls", "Call history", "320 calls", 40_000_000),
        PlentyPartPick.Part("data:texts", "Texts", "1,204 texts", 2_000_000),
        PlentyPartPick.Part("settings", "Settings, colours and look", "42 settings"),
        PlentyPartPick.Part("connect", "Plenty Connect details", null, 1024),
    )

    @Test
    fun everythingStartsTicked() {
        val p = PlentyPartPick(parts())
        assertTrue(p.allTicked)
        assertEquals(4, p.count)
        assertEquals(listOf("data:calls", "data:texts", "settings", "connect"), p.chosen.toList())
    }

    @Test
    fun selectNoneThenAll() {
        val p = PlentyPartPick(parts())
        p.selectNone()
        assertTrue(p.noneTicked)
        assertEquals(-1L, p.bytes)
        p.selectAll()
        assertTrue(p.allTicked)
    }

    @Test
    fun togglingKeepsTheShownOrder() {
        val p = PlentyPartPick(parts(), ticked = emptySet())
        p.toggle("connect")
        p.toggle("data:calls")
        assertEquals(listOf("data:calls", "connect"), p.chosen.toList())
        p.toggle("data:calls")
        assertEquals(listOf("connect"), p.chosen.toList())
        assertFalse(p.isTicked("data:calls"))
    }

    @Test
    fun unknownPartsAreIgnored() {
        val p = PlentyPartPick(parts(), ticked = setOf("nope", "settings"))
        p.toggle("also-nope")
        assertEquals(setOf("settings"), p.chosen)
    }

    @Test
    fun theSizeCountsOnlyTickedPartsThatKnowTheirs() {
        val p = PlentyPartPick(parts())
        assertEquals(42_001_024L, p.bytes)
        p.toggle("data:calls")
        assertEquals(2_001_024L, p.bytes)
        val unknown = PlentyPartPick(parts(), ticked = setOf("settings"))
        assertEquals(-1L, unknown.bytes)
    }

    @Test
    fun sizesInPlainWords() {
        assertEquals("800 bytes", PlentyPartPick.size(800))
        assertEquals("12 KB", PlentyPartPick.size(12_000))
        assertEquals("1.5 KB", PlentyPartPick.size(1_500))
        assertEquals("42 MB", PlentyPartPick.size(42_001_024))
        assertEquals("4.2 MB", PlentyPartPick.size(4_200_000))
        assertEquals("1.3 GB", PlentyPartPick.size(1_300_000_000))
        assertEquals("2 GB", PlentyPartPick.size(2_000_000_000))
    }
}
