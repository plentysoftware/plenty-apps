package org.plentysoftware.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** Format's defaults come from the region. */
class PlentyFormatDefaultsTest {
    @Test
    fun australia() {
        val d = PlentyFormatDefaults.forCountry("AU")
        assertTrue(d.metric)
        assertFalse(d.fahrenheit)
        assertEquals("AUD", d.currency)
        assertEquals("dd/MM/yyyy", d.dateFormat)
        assertFalse(d.use24Hour)
    }

    @Test
    fun unitedStates() {
        val d = PlentyFormatDefaults.forCountry("us")
        assertFalse(d.metric)
        assertTrue(d.fahrenheit)
        assertEquals("USD", d.currency)
        assertEquals("MM/dd/yyyy", d.dateFormat)
        assertFalse(d.use24Hour)
        assertEquals(Calendar.SUNDAY, d.firstDayOfWeek)
    }

    @Test
    fun germanyAndBritain() {
        val de = PlentyFormatDefaults.forCountry("DE")
        assertEquals("EUR", de.currency)
        assertEquals("dd.MM.yyyy", de.dateFormat)
        assertTrue(de.use24Hour)
        assertEquals(Calendar.MONDAY, de.firstDayOfWeek)
        val gb = PlentyFormatDefaults.forCountry("GB")
        assertEquals("GBP", gb.currency)
        assertEquals("dd/MM/yyyy", gb.dateFormat)
        assertTrue(gb.use24Hour)
        assertTrue(gb.metric)
    }

    @Test
    fun yearFirstRegions() {
        assertEquals("yyyy-MM-dd", PlentyFormatDefaults.forCountry("JP").dateFormat)
        assertEquals("yyyy-MM-dd", PlentyFormatDefaults.forCountry("CA").dateFormat)
    }

    @Test
    fun aBadRegionFallsBackToAustralia() {
        assertEquals("AU", PlentyFormatDefaults.forCountry("x1").country)
        assertEquals("AU", PlentyFormatDefaults.forCountry("").country)
    }

    @Test
    fun datePatternsMapToTheAppsFormats() {
        assertEquals("dd/MM/yyyy", PlentyFormatDefaults.dateFormatFor("d/M/yy"))
        assertEquals("MM/dd/yyyy", PlentyFormatDefaults.dateFormatFor("M/d/yy"))
        assertEquals("yyyy-MM-dd", PlentyFormatDefaults.dateFormatFor("y/MM/dd"))
        assertEquals("dd.MM.yyyy", PlentyFormatDefaults.dateFormatFor("dd.MM.yy"))
        assertEquals("dd-MM-yyyy", PlentyFormatDefaults.dateFormatFor("dd-MM-y"))
        assertEquals("dd/MM/yyyy", PlentyFormatDefaults.dateFormatFor(null))
    }

    @Test
    fun numberSeparatorsFollowTheRegion() {
        assertEquals(PlentyFormatDefaults.Separators('.', ','), PlentyFormatDefaults.separatorsFor("AU"))
        assertEquals(PlentyFormatDefaults.Separators('.', ','), PlentyFormatDefaults.separatorsFor("us"))
        assertEquals(PlentyFormatDefaults.Separators(',', '.'), PlentyFormatDefaults.separatorsFor("DE"))
        assertEquals(',', PlentyFormatDefaults.separatorsFor("FR").decimal)
        assertTrue(PlentyFormatDefaults.separatorsFor("FR").thousands.isWhitespace() || PlentyFormatDefaults.separatorsFor("FR").thousands == '\u202F')
        // nonsense: Australia's
        assertEquals(PlentyFormatDefaults.Separators('.', ','), PlentyFormatDefaults.separatorsFor("??"))
    }
}
