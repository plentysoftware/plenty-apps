package org.plentysoftware.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Send feedback's email: the address in the mailto: link itself, and exactly what the tick box adds. */
class PlentyFeedbackTest {
    @Test
    fun subjectHasTheAppAndVersion() {
        assertEquals("Plenty Notes 0.20.0 feedback", PlentyFeedback.subject("Plenty Notes", "0.20.0"))
        assertEquals("Plenty Notes feedback", PlentyFeedback.subject("Plenty Notes", null))
        assertEquals("Plenty app feedback", PlentyFeedback.subject(" ", ""))
    }

    @Test
    fun theAddressIsInTheLink() {
        val link = PlentyFeedback.mailto(PlentyFeedback.SUPPORT_EMAIL, "Plenty Notes 0.20.0 feedback", "")
        assertEquals("mailto:support@plentysoftware.org?subject=Plenty%20Notes%200.20.0%20feedback", link)
    }

    @Test
    fun theBodyIsEncodedWithoutPluses() {
        val details = PlentyFeedback.details("Plenty Notes", "0.20.0", 2000L, "15", 35, "Google", "Pixel 8")
        val link = PlentyFeedback.mailto(PlentyFeedback.SUPPORT_EMAIL, "Plenty Notes 0.20.0 feedback", PlentyFeedback.body(details))
        assertTrue(link, link.contains("&body=%0A%0A%0A--%0AApp%3A%20Plenty%20Notes%200.20.0%20%282000%29%0AAndroid%3A%2015%20%28API%2035%29%0APhone%3A%20Google%20Pixel%208"))
        assertFalse(link.contains("+"))
        assertEquals("caf%C3%A9%20%26%20more%3F", PlentyFeedback.encode("café & more?"))
    }

    @Test
    fun detailsAreExactlyWhatIsShown() {
        assertEquals("App: Plenty Notes 0.20.0 (2000)\nAndroid: 15 (API 35)\nPhone: Google Pixel 8", PlentyFeedback.details("Plenty Notes", "0.20.0", 2000L, "15", 35, "Google", "Pixel 8"))
        // a model that already starts with the maker isn't doubled
        assertTrue(PlentyFeedback.details("A", "1", null, "14", 34, "samsung", "Samsung Galaxy S23").endsWith("Phone: Samsung Galaxy S23"))
        assertTrue(PlentyFeedback.details("A", null, null, "14", 34, "", "").contains("App: A ?\n"))
    }

    @Test
    fun nothingIsAddedUnlessTicked() {
        assertEquals("", PlentyFeedback.body(null))
        assertEquals("\n\n\n--\nx", PlentyFeedback.body("x"))
        assertFalse(PlentyFeedback.mailto(PlentyFeedback.SUPPORT_EMAIL, "s", "").contains("body="))
    }

    @Test
    fun aDebugLabelBecomesTheAppsName() {
        assertEquals("Plenty Gallery", PlentyFeedback.appDisplayName("Gallery_debug"))
        assertEquals("Plenty Notes", PlentyFeedback.appDisplayName("Notes (debug)"))
        assertEquals("Plenty Notes", PlentyFeedback.appDisplayName("Plenty Notes Debug"))
        assertEquals("Plenty Notes", PlentyFeedback.appDisplayName("Plenty Notes"))
        assertEquals("Restock", PlentyFeedback.appDisplayName("Restock"))
        assertEquals("Plenty app", PlentyFeedback.appDisplayName(null))
        assertEquals("Plenty app", PlentyFeedback.appDisplayName("_debug"))
    }
}
