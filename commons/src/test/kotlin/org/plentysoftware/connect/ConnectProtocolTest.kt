package org.plentysoftware.connect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectProtocolTest {
    @Test
    fun signingStringMatchesTheServer() {
        // The same string plenty-connect's src/auth.mjs makes for these inputs.
        val s = ConnectProtocol.signingString("post", "/api/v1/sync?c=todo", 1764560000000, "AAAAAAAAAAAAAAAAAAAAAAAA", """{"changes":[]}""".toByteArray())
        assertEquals("plenty-connect-v1\nPOST\n/api/v1/sync?c=todo\n1764560000000\nAAAAAAAAAAAAAAAAAAAAAAAA\nHHsL58_LUp1h33x7ULqpHmkZ3PDrpA5oZpZTqyiAxxE", s)
    }

    @Test
    fun readsAJoinLink() {
        val l = ConnectProtocol.parseJoinLink("plentyconnect://join?s=srv_AbCdEfGhIjKlMnOp&c=Zx9yW8vU7tS6rQ5pO4nM3lK2&h=http%3A%2F%2F192.168.1.20%3A8787&a=https%3A%2F%2Fconnect.example.com")
        assertNotNull(l)
        assertEquals("srv_AbCdEfGhIjKlMnOp", l!!.serverId)
        assertEquals("http://192.168.1.20:8787", l.home)
        assertEquals("https://connect.example.com", l.away)
    }

    @Test
    fun refusesBadLinks() {
        assertNull(ConnectProtocol.parseJoinLink("https://example.com/join?s=srv_AbCdEfGhIjKlMnOp&c=Zx9yW8vU7tS6rQ5pO4nM3lK2"))
        assertNull(ConnectProtocol.parseJoinLink("plentyconnect://join?s=nope&c=Zx9yW8vU7tS6rQ5pO4nM3lK2&h=http%3A%2F%2F1.2.3.4"))
        // an away address must be https; with no usable address at all, the link is refused
        assertNull(ConnectProtocol.parseJoinLink("plentyconnect://join?s=srv_AbCdEfGhIjKlMnOp&c=Zx9yW8vU7tS6rQ5pO4nM3lK2&a=http%3A%2F%2Fconnect.example.com"))
    }

    @Test
    fun triesTheLastWorkingAddressFirst() {
        assertEquals(listOf("http://h", "https://a"), ConnectProtocol.addressOrder("http://h", "https://a", null))
        assertEquals(listOf("https://a", "http://h"), ConnectProtocol.addressOrder("http://h", "https://a", "https://a"))
        assertEquals(listOf("https://a"), ConnectProtocol.addressOrder(null, "https://a", "http://gone"))
    }
}
