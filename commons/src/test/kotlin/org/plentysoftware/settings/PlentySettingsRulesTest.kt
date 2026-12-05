package org.plentysoftware.settings

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.plentysoftware.settings.PlentySettingsRules.Value

/** What a settings file (or a Move file's settings) may change: known keys, right kinds, sane values, never a crash. */
class PlentySettingsRulesTest {
    @After
    fun reset() {
        PlentySettingsRules.appTextRules = emptyMap()
    }

    private fun accept(current: Map<String, Any?>, vararg incoming: Pair<String, Value>, anyKeys: Boolean = false) =
        PlentySettingsRules.accept(current, mapOf(*incoming), anyKeys)

    @Test
    fun takesKnownSettingsAsTheSameKind() {
        val out = accept(
            mapOf("show_week_numbers" to false, "font_size" to 1, "last_backup_count" to 5L, "zoom" to 1.0f, "sort_by" to "name"),
            "show_week_numbers" to Value.Bool(true), "font_size" to Value.Whole(2), "zoom" to Value.Decimal(1.5), "sort_by" to Value.Text("date"),
        )
        assertEquals(true, out["show_week_numbers"])
        assertEquals(2, out["font_size"])
        assertEquals(1.5f, out["zoom"])
        assertEquals("date", out["sort_by"])
    }

    @Test
    fun refusesAChangeOfKind() {
        val out = accept(mapOf("show_week_numbers" to false, "font_size" to 1), "show_week_numbers" to Value.Text("yes"), "font_size" to Value.Bool(true))
        assertTrue(out.isEmpty())
    }

    @Test
    fun neverTakesSecretsOrThisPhonesOwnSettings() {
        val current = mapOf<String, Any?>("app_password_hash" to "x", "pin" to "1", "tree_uri" to "content://a", "sd_card_path" to "/x", "last_folder" to "/y", "plenty_connect_server" to "s", "was_shown" to false)
        val out = accept(current, "app_password_hash" to Value.Text("evil"), "pin" to Value.Text("0000"), "tree_uri" to Value.Text("content://b"),
            "sd_card_path" to Value.Text("/z"), "last_folder" to Value.Text("/q"), "plenty_connect_server" to Value.Text("t"), "was_shown" to Value.Bool(true))
        assertTrue(out.toString(), out.isEmpty())
    }

    @Test
    fun onlyKnownKeys() {
        val out = accept(emptyMap(), "some_other_apps_flag" to Value.Bool(true), "plenty_new_switch" to Value.Bool(true), "plenty_new_text" to Value.Text("hi"))
        assertEquals(mapOf<String, Any>("plenty_new_switch" to true), out)
    }

    @Test
    fun sharedTextSettingsOnlyWithGoodValues() {
        val out = accept(emptyMap(), "plenty_region_date" to Value.Text("dd/MM/yyyy"), "plenty_region_hours" to Value.Text("25"),
            "plenty_region_country" to Value.Text("AU"), "plenty_format_currency" to Value.Text("dollars"))
        assertEquals(mapOf<String, Any>("plenty_region_date" to "dd/MM/yyyy", "plenty_region_country" to "AU"), out)
        // a date format that would crash every screen
        assertTrue(accept(mapOf("date_format" to "dd/MM/yyyy"), "date_format" to Value.Text("'unterminated")).isEmpty())
        assertTrue(accept(mapOf("plenty_region_date" to ""), "plenty_region_date" to Value.Text("QQQQ")).isEmpty())
    }

    @Test
    fun choicesAreKeptInRange() {
        assertEquals(3, accept(mapOf("font_size" to 1), "font_size" to Value.Whole(99))["font_size"])
        assertEquals(0, accept(mapOf("plenty_theme_mode" to 1), "plenty_theme_mode" to Value.Whole(-4))["plenty_theme_mode"])
    }

    @Test
    fun numbersMustFit() {
        assertTrue(accept(mapOf("count" to 1), "count" to Value.Whole(Long.MAX_VALUE)).isEmpty())
        assertEquals(2, accept(mapOf("count" to 1), "count" to Value.Decimal(2.0))["count"])
        assertTrue(accept(mapOf("count" to 1), "count" to Value.Decimal(2.5)).isEmpty())
        assertTrue(accept(mapOf("zoom" to 1f), "zoom" to Value.Decimal(Double.NaN)).isEmpty())
        assertTrue(accept(mapOf("zoom" to 1f), "zoom" to Value.Decimal(1e300)).isEmpty())
        assertEquals(7L, accept(mapOf("since" to 1L), "since" to Value.Whole(7))["since"])
    }

    @Test
    fun textMustBeSane() {
        assertTrue(accept(mapOf("name" to "a"), "name" to Value.Text("x".repeat(PlentySettingsRules.MAX_TEXT + 1))).isEmpty())
        assertTrue(accept(mapOf("name" to "a"), "name" to Value.Text("bad\u0000value")).isEmpty())
        assertEquals("two\nlines", accept(mapOf("name" to "a"), "name" to Value.Text("two\nlines"))["name"])
    }

    @Test
    fun setsOnlyForSetsAndNotTooBig() {
        assertEquals(setOf("a", "b"), accept(mapOf("tabs" to setOf("x")), "tabs" to Value.Texts(setOf("a", "b")))["tabs"])
        assertTrue(accept(mapOf("tabs" to setOf("x")), "tabs" to Value.Texts((0..PlentySettingsRules.MAX_SET).map { "$it" }.toSet())).isEmpty())
        assertTrue(accept(mapOf("tabs" to "x"), "tabs" to Value.Texts(setOf("a"))).isEmpty())
    }

    @Test
    fun entriesFilesTakeNewKeys() {
        val out = accept(emptyMap(), "call_123" to Value.Text("Rang about the car"), "pin" to Value.Text("1234"), anyKeys = true)
        assertEquals(mapOf<String, Any>("call_123" to "Rang about the car"), out)
    }

    @Test
    fun anAppsOwnRuleIsUsedAndNeverCrashes() {
        PlentySettingsRules.appTextRules = mapOf("plenty_my_mode" to { v -> v in setOf("a", "b") }, "plenty_broken" to { _ -> error("boom") })
        assertEquals("a", accept(emptyMap(), "plenty_my_mode" to Value.Text("a"))["plenty_my_mode"])
        assertTrue(accept(emptyMap(), "plenty_my_mode" to Value.Text("c")).isEmpty())
        assertFalse(PlentySettingsRules.textOk("plenty_broken", "x"))
        assertTrue(accept(mapOf("" to 1), "" to Value.Whole(2)).isEmpty())
    }
}
