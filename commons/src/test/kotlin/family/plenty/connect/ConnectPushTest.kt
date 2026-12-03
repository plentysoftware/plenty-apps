package family.plenty.connect

import family.plenty.connect.ConnectPush.Deletes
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
}
