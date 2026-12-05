package org.plentysoftware.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hint and secondary words chosen by contrast (WCAG 2.2 AA, 4.5:1), in every mode and on every bar colour. */
class PlentyHintTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val lightText = 0xFF13233F.toInt()
    private val darkText = 0xFFF2F5F9.toInt()

    /** (text, what the words sit on): light card, dark card, true-black card, high contrast both ways, Simple pages. */
    private val modes = listOf(
        lightText to white,
        darkText to PlentyTheme.mix(0xFF0F1724.toInt(), white, 0.07f),
        darkText to 0xFF15181E.toInt(),
        darkText to black,
        black to white,
        white to black,
        lightText to 0xFFF4F6F9.toInt(),
    )

    @Test
    fun hintsReadInEveryMode() {
        modes.forEach { (text, behind) ->
            val hint = PlentyTheme.readableHint(text, behind)
            assertTrue("${Integer.toHexString(text)} on ${Integer.toHexString(behind)}", PlentyTheme.contrastRatio(hint, behind) >= 4.5)
        }
    }

    @Test
    fun hintsAreStillSofterThanTheWordsWhenThereIsRoom() {
        val hint = PlentyTheme.readableHint(lightText, white)
        assertNotEquals(lightText, hint)
        assertTrue(PlentyTheme.contrastRatio(hint, white) < PlentyTheme.contrastRatio(lightText, white))
    }

    /** The top bar's search box: a little lighter or darker than the bar, the words in the bar's own text colour. */
    @Test
    fun searchHintsReadOnEveryBarColour() {
        val bars = PlentyTheme.BAR_COLORS + PlentyTheme.ACCENT_COLORS + listOf(
            0xFF8A5A2B, 0xFF6B4226, 0xFF1E88E5, 0xFFC62828, 0xFF7E57C2, 0xFFB0B0B0, 0xFF808080, 0xFFFFEB3B, 0xFFFFFFFF, 0xFF000000,
        ).map { it.toInt() }
        bars.forEach { bar ->
            val box = PlentyTheme.mix(bar, if (PlentyTheme.luminance(bar) > 0.4) black else white, 0.14f)
            val hint = PlentyTheme.readableHint(PlentyTheme.onColor(box), box)
            assertTrue("bar ${Integer.toHexString(bar)}", PlentyTheme.contrastRatio(hint, box) >= 4.5)
        }
    }

    @Test
    fun aTextColourThatCannotReachFallsBackToBlackOrWhite() {
        val grey = 0xFF777777.toInt()
        val hint = PlentyTheme.readableHint(grey, 0xFF888888.toInt())
        assertTrue(hint == black || hint == white)
        assertTrue(PlentyTheme.contrastRatio(hint, 0xFF888888.toInt()) >= 4.5)
    }

    @Test
    fun aHigherBarCanBeAskedFor() {
        val hint = PlentyTheme.readableHint(lightText, white, needed = 7.0)
        assertTrue(PlentyTheme.contrastRatio(hint, white) >= 7.0)
        assertEquals(0xFF000000.toInt() or hint, hint)
    }
}
