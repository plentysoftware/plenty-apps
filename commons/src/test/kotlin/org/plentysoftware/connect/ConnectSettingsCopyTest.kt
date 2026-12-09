package org.plentysoftware.connect

import org.junit.Assert.assertEquals
import org.junit.Test
import org.plentysoftware.connect.ConnectSettingsCopy.Step

class ConnectSettingsCopyTest {
    private fun plan(ours: String, sent: String?, theirs: String?, seen: String?) = ConnectSettingsCopy.plan(ours, sent, theirs, seen)

    @Test
    fun firstTimeOnAServerSendsWhatsHere() = assertEquals(Step.SEND_OURS, plan("a", null, null, null))

    @Test
    fun aNewPhoneGetsYourSettingsBack() = assertEquals(Step.TAKE_THEIRS, plan("defaults", null, "yours", null))

    @Test
    fun aNewPhoneThatAlreadyMatchesDoesNothing() = assertEquals(Step.NOTHING, plan("a", null, "a", null))

    @Test
    fun aChangeHereGoesUp() = assertEquals(Step.SEND_OURS, plan("b", "a", "a", "a"))

    @Test
    fun aChangeOnYourOtherPhoneComesIn() = assertEquals(Step.TAKE_THEIRS, plan("a", "a", "c", "a"))

    @Test
    fun bothChangedTheNewestHereWins() = assertEquals(Step.SEND_OURS, plan("b", "a", "c", "a"))

    @Test
    fun nothingChangedNothingHappens() = assertEquals(Step.NOTHING, plan("a", "a", "a", "a"))

    @Test
    fun takenButAProtectedSettingDiffersDoesntLoop() {
        // after taking "c", this phone's settings hash to "c2" (a protected setting stayed on): recorded as sent, seen "c"
        assertEquals(Step.NOTHING, plan("c2", "c2", "c", "c"))
    }

    @Test
    fun theServerLostItsCopyAndNothingChangedHere() = assertEquals(Step.NOTHING, plan("a", "a", null, "a"))
}
