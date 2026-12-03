package org.plentysoftware.connect

import org.plentysoftware.connect.ConnectPush.Deletes
import org.junit.Assert.assertEquals
import org.junit.Test

/** A phone that briefly reads nothing (or most things missing) mustn't wipe its backup on the server. */
class ConnectPushTest {
    private val hour = ConnectPush.CONFIRM_MS

    @Test
    fun smallDeletesGoStraightAway() {
        assertEquals(Deletes.SEND, ConnectPush.deletes(known = 500, deleting = 3, heldSince = null, now = 0))
        assertEquals(Deletes.SEND, ConnectPush.deletes(known = 30, deleting = 20, heldSince = null, now = 0))
        assertEquals(Deletes.SEND, ConnectPush.deletes(known = 500, deleting = 240, heldSince = null, now = 0))
        assertEquals(Deletes.SEND, ConnectPush.deletes(known = 0, deleting = 0, heldSince = null, now = 0))
    }

    @Test
    fun anEmptyReadIsHeld() {
        assertEquals(Deletes.HOLD, ConnectPush.deletes(known = 5000, deleting = 5000, heldSince = null, now = 10))
        assertEquals(Deletes.HOLD, ConnectPush.deletes(known = 100, deleting = 60, heldSince = null, now = 10))
    }

    @Test
    fun aBigDeleteStillSeenAnHourLaterGoesAhead() {
        assertEquals(Deletes.HOLD, ConnectPush.deletes(known = 5000, deleting = 5000, heldSince = 0, now = hour - 1))
        assertEquals(Deletes.SEND, ConnectPush.deletes(known = 5000, deleting = 5000, heldSince = 0, now = hour))
    }

    @Test
    fun goneIsWhatWasSentAndIsntThereNow() {
        val sent = listOf("abc.1", "abc.2", "abc.3", "other.9")
        assertEquals(listOf("abc.2"), ConnectPush.gone(sent, "abc.", present = listOf("1", "3")))
        // another phone's records are never this phone's to delete
        assertEquals(emptyList<String>(), ConnectPush.gone(listOf("other.1"), "abc.", present = emptyList()))
    }

    @Test
    fun olderThingsLeftOutAreNotDeleted() {
        // only the newest texts are sent: the older ones still on the phone stay on the server
        val sent = listOf("abc.sms1", "abc.sms2", "abc.sms3")
        assertEquals(emptyList<String>(), ConnectPush.gone(sent, "abc.", present = listOf("sms3"), stillThere = listOf("sms1", "sms2")))
        assertEquals(listOf("abc.sms1"), ConnectPush.gone(sent, "abc.", present = listOf("sms3"), stillThere = listOf("sms2")))
    }

    @Test
    fun longIdsMatchTheWayTheyWereSent() {
        val long = "x".repeat(200)
        assertEquals(emptyList<String>(), ConnectPush.gone(listOf("abc." + long.take(110)), "abc.", present = listOf(long)))
    }
}
