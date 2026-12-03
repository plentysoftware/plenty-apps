package org.plentysoftware.net

import org.plentysoftware.PlentyHash
import org.plentysoftware.PlentyNet
import org.plentysoftware.connect.ConnectProtocol
import org.plentysoftware.settings.PlentySettingsFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlentyNetTest {
    @Test
    fun httpsIsAlwaysFine() {
        assertTrue(PlentyNet.safeToUse("https://connect.example.com/api"))
    }

    @Test
    fun httpOnlyAtHome() {
        listOf(
            "http://192.168.1.20:8787", "http://10.0.0.5", "http://172.16.4.1", "http://127.0.0.1:8787",
            "http://169.254.1.2", "http://100.101.102.103", "http://nas.local:8787", "http://nas", "http://nas.lan",
            "http://[fd12:3456::1]:8787", "http://[fe80::1]", "http://box.home.arpa", "http://pc.tail1234.ts.net",
        ).forEach { assertTrue(it, PlentyNet.safeToUse(it)) }
        listOf(
            "http://example.com", "http://8.8.8.8", "http://172.32.0.1", "http://100.128.0.1", "http://192.169.0.1",
            "http://[2001:db8::1]", "ftp://192.168.1.2", "file:///etc/passwd", "javascript:alert(1)", "",
        ).forEach { assertFalse(it, PlentyNet.safeToUse(it)) }
    }

    @Test
    fun joinLinksRefusePlainHttpOnTheInternet() {
        val good = "plentyconnect://join?s=srv_abcdefghijklmnop&c=abcdefghijklmnop&h=http%3A%2F%2F192.168.1.20%3A8787"
        assertEquals("http://192.168.1.20:8787", ConnectProtocol.parseJoinLink(good)!!.home)
        val bad = "plentyconnect://join?s=srv_abcdefghijklmnop&c=abcdefghijklmnop&h=http%3A%2F%2Fevil.example.com"
        assertNull(ConnectProtocol.parseJoinLink(bad))
        val badAway = "plentyconnect://join?s=srv_abcdefghijklmnop&c=abcdefghijklmnop&a=http%3A%2F%2F192.168.1.20"
        assertNull(ConnectProtocol.parseJoinLink(badAway))
    }

    @Test
    fun pinHashesAreSaltedAndSlow() {
        val legacy = "7110eda4d09e062aa5e4a390b0a572ac0d2c0220"       // SHA-1 of "1234"
        val first = PlentyHash.forCompare(legacy, "")
        assertTrue(first.startsWith("p2:"))
        assertFalse(first.contains(legacy))
        // the same PIN, checked against what was stored, matches
        assertEquals(first, PlentyHash.forCompare(legacy, first))
        // a different PIN doesn't
        assertNotEquals(first, PlentyHash.forCompare("0000000000000000000000000000000000000000", first))
        // a second lock made with the same PIN gets a different salt
        assertNotEquals(first, PlentyHash.forCompare(legacy, ""))
        // locks set before keep working
        assertEquals(legacy, PlentyHash.forCompare(legacy, legacy))
    }

    @Test
    fun settingsFilesNeverCarrySecrets() {
        listOf("app_password_hash", "password_protection", "app_protection_type", "ha_token", "box_key", "server",
            "home_address", "plenty_connect_url", "pin_hash", "lock_timestamp").forEach { assertTrue(it, PlentySettingsFile.isSecret(it)) }
        listOf("plenty_accent_color", "plenty_theme_mode", "font_size", "date_format", "use_24_hour_format",
            "plenty_density").forEach { assertFalse(it, PlentySettingsFile.isSecret(it)) }
    }
}
