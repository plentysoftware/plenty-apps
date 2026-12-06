package org.plentysoftware.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.plentysoftware.settings.PlentyMainOrder.Part

/** Every app's main settings page in the agreed 0.20.0 order. */
class PlentyMainOrderTest {
    @Test
    fun theAgreedOrder() {
        assertEquals(
            listOf(Part.CONNECT, Part.YOUR_DATA, Part.APP, Part.NOTIFICATIONS, Part.PERMISSIONS, Part.LOOK, Part.PRIVACY, Part.ADVANCED, Part.HELP),
            PlentyMainOrder.ORDER,
        )
        assertEquals("plenty-main-3", SharedPages.MAIN_SHAPE)
    }

    @Test
    fun everythingShownInOrder() {
        assertEquals(PlentyMainOrder.ORDER, PlentyMainOrder.parts(connect = true, data = true, app = true, notifications = true, advanced = true))
    }

    @Test
    fun noAdvancedWithoutRealSettings() {
        val parts = PlentyMainOrder.parts(connect = true, data = true, app = true, notifications = true, advanced = false)
        assertFalse(Part.ADVANCED in parts)
        assertEquals(Part.HELP, parts.last())
    }

    @Test
    fun calculatorHasNoPlentyConnect() {
        val parts = PlentyMainOrder.parts(connect = false, data = true, app = true, notifications = false, advanced = false)
        assertEquals(Part.YOUR_DATA, parts.first())
        assertFalse(Part.CONNECT in parts)
        assertFalse(Part.NOTIFICATIONS in parts)
        // Permissions stays, as its own section
        assertTrue(Part.PERMISSIONS in parts)
    }

    @Test
    fun permissionsDirectlyUnderNotifications() {
        val parts = PlentyMainOrder.parts(connect = true, data = true, app = true, notifications = true, advanced = false)
        assertEquals(parts.indexOf(Part.NOTIFICATIONS) + 1, parts.indexOf(Part.PERMISSIONS))
        assertTrue(parts.indexOf(Part.YOUR_DATA) < parts.indexOf(Part.APP))
        assertEquals(Part.CONNECT, parts.first())
    }

    @Test
    fun permissionsCanBeLeftOutWhenTheresNothingToAllow() {
        val parts = PlentyMainOrder.parts(connect = false, data = true, app = true, notifications = false, advanced = false, permissions = false)
        assertFalse(Part.PERMISSIONS in parts)
        assertEquals(listOf(Part.YOUR_DATA, Part.APP, Part.LOOK, Part.PRIVACY, Part.HELP), parts)
    }
}
