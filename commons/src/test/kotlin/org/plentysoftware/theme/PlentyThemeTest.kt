package org.plentysoftware.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlentyThemeTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val lightPage = 0xFFF4F6F9.toInt()
    private val darkPage = 0xFF0F1724.toInt()

    @Test
    fun contrastOfBlackOnWhiteIs21() {
        assertEquals(21.0, PlentyTheme.contrastRatio(black, white), 0.01)
    }

    @Test
    fun barColoursAllTakeWhiteText() {
        PlentyTheme.BAR_COLORS.forEach {
            assertEquals("bar ${Integer.toHexString(it)}", white, PlentyTheme.onColor(it))
            assertTrue(PlentyTheme.contrastRatio(white, it) >= 4.5)
        }
    }

    @Test
    fun accentsAreMadeReadableOnEveryPage() {
        PlentyTheme.ACCENT_COLORS.forEach { accent ->
            listOf(lightPage, darkPage, white, black).forEach { page ->
                assertTrue(PlentyTheme.contrastRatio(PlentyTheme.readableAccent(accent, page, false), page) >= 3.0)
                assertTrue(PlentyTheme.contrastRatio(PlentyTheme.readableAccent(accent, page, true), page) >= 4.5)
            }
        }
    }

    @Test
    fun readableAccentLeavesGoodColoursAlone() {
        val navyOnLight = 0xFF13233F.toInt()
        assertEquals(navyOnLight, PlentyTheme.readableAccent(navyOnLight, lightPage, true))
    }
}
