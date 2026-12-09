package org.plentysoftware.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.plentysoftware.PlentyApps

/** 0.22: Restock joins with the family through a pinned key. */
class ConnectTrustTest {
    @Test
    fun fingerprintsAreSha256Hex() {
        val hex = Regex("^[0-9a-f]{64}$")
        assertTrue(ConnectTrust.PLENTY_KEY.matches(hex))
        assertTrue(ConnectTrust.RESTOCK_KEY.matches(hex))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ConnectTrust.sha256("abc".toByteArray()))
    }

    @Test
    fun onlyRestockIsPinned() {
        assertEquals(setOf(PlentyApps.RESTOCK), ConnectTrust.PINNED.keys)
        assertEquals(setOf(ConnectTrust.RESTOCK_KEY), ConnectTrust.PINNED[PlentyApps.RESTOCK])
    }

    @Test
    fun restockJoinsWithTheFamily() {
        assertTrue(PlentyApps.RESTOCK in PlentyApps.SYNCING)
        assertTrue(!PlentyApps.readsPrivateContacts(PlentyApps.RESTOCK))
        assertEquals(PlentyApps.RESTOCK, PlentyApps.id("org.plentysoftware.restock.debug"))
    }
}
