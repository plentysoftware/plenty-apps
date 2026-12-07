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

    /** To Do's own settings file, as To Do registers it. */
    private val todo = mapOf<String, Any>(
        "look" to "sticky", "list_sort" to "custom", "grid" to true, "new_at_top" to true, "ticked_to_bottom" to true,
        "day_reminder_at" to 540, "notify_changes" to true, "notify_new_lists" to true, "shopping_tab" to false, "share_today" to true,
    )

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

    @Test
    fun aFreshPhoneTakesTheAppsSettingsAsTheirKinds() {
        val incoming = mapOf(
            "look" to Value.Text("classic"), "list_sort" to Value.Text("name"), "grid" to Value.Bool(false),
            "new_at_top" to Value.Bool(false), "ticked_to_bottom" to Value.Bool(false), "day_reminder_at" to Value.Whole(480),
            "notify_changes" to Value.Bool(false), "notify_new_lists" to Value.Bool(false), "shopping_tab" to Value.Bool(true),
            "share_today" to Value.Bool(false),
        )
        val out = PlentySettingsRules.accept(emptyMap(), incoming, defaults = todo)
        assertEquals(
            mapOf<String, Any>(
                "look" to "classic", "list_sort" to "name", "grid" to false, "new_at_top" to false, "ticked_to_bottom" to false,
                "day_reminder_at" to 480, "notify_changes" to false, "notify_new_lists" to false, "shopping_tab" to true, "share_today" to false,
            ),
            out,
        )
        assertTrue(out["day_reminder_at"] is Int)
        // without the defaults, the old way: none of them came across
        assertTrue(PlentySettingsRules.accept(emptyMap(), incoming).isEmpty())
    }

    @Test
    fun aFreshPhoneRefusesTheWrongKind() {
        val out = PlentySettingsRules.accept(
            emptyMap(),
            mapOf("grid" to Value.Text("yes"), "day_reminder_at" to Value.Text("9am"), "look" to Value.Bool(true), "list_sort" to Value.Whole(2),
                "day_reminder_at_2" to Value.Whole(1), "not_ours" to Value.Bool(true)),
            defaults = todo,
        )
        assertTrue(out.toString(), out.isEmpty())
        // a whole number for an Int setting must fit; Long and Float defaults take their kinds
        assertTrue(PlentySettingsRules.accept(emptyMap(), mapOf("day_reminder_at" to Value.Whole(Long.MAX_VALUE)), defaults = todo).isEmpty())
        val kinds = mapOf<String, Any>("since" to 0L, "zoom" to 1f, "tabs" to setOf("a"))
        val more = PlentySettingsRules.accept(emptyMap(), mapOf("since" to Value.Whole(7), "zoom" to Value.Whole(2), "tabs" to Value.Texts(setOf("b"))), defaults = kinds)
        assertEquals(mapOf<String, Any>("since" to 7L, "zoom" to 2f, "tabs" to setOf("b")), more)
        // what the phone has wins over the default's kind
        assertTrue(PlentySettingsRules.accept(mapOf("grid" to "x"), mapOf("grid" to Value.Bool(true)), defaults = todo).isEmpty())
    }

    @Test
    fun aFreshPhoneStillRefusesSecretsThisPhoneOnlyAndBadText() {
        PlentySettingsRules.appTextRules = mapOf("look" to { v -> v in setOf("sticky", "classic") })
        val defaults = todo + mapOf("app_pin" to "", "box_key" to "", "tree_uri" to "", "last_list" to "", "plenty_connect_server" to "", "folder_path" to "")
        val out = PlentySettingsRules.accept(
            emptyMap(),
            mapOf("app_pin" to Value.Text("1234"), "box_key" to Value.Text("k"), "tree_uri" to Value.Text("content://x"), "last_list" to Value.Text("a"),
                "plenty_connect_server" to Value.Text("s"), "folder_path" to Value.Text("/x"), "look" to Value.Text("neon"),
                "list_sort" to Value.Text("bad\u0000")),
            defaults = defaults,
        )
        assertTrue(out.toString(), out.isEmpty())
        assertEquals("classic", PlentySettingsRules.accept(emptyMap(), mapOf("look" to Value.Text("classic")), defaults = todo)["look"])
        // ranges still hold for a setting the phone hasn't set
        assertEquals(3, PlentySettingsRules.accept(emptyMap(), mapOf("font_size" to Value.Whole(99)), defaults = PlentySettingsRules.SHARED_KINDS)["font_size"])
    }

    @Test
    fun everySharedSettingComesToAFreshPhone() {
        val shared = PlentySettingsRules.SHARED_KINDS
        for ((k, v) in shared) {
            assertFalse("$k counts as secret", PlentySettingsRules.isSecret(k))
            assertFalse("$k counts as this phone only", PlentySettingsRules.isThisPhoneOnly(k))
            val incoming = when (v) {
                is Boolean -> Value.Bool(!v)
                is Int -> Value.Whole(if (k == "first_day_of_week") 2 else 1)
                is Long -> Value.Whole(60_000)
                else -> Value.Text(if (k == "date_format") "yyyy-MM-dd" else "")
            }
            assertEquals(k, 1, PlentySettingsRules.accept(emptyMap(), mapOf(k to incoming), defaults = shared).size)
        }
        assertEquals(60_000L, PlentySettingsRules.accept(emptyMap(), mapOf("unlock_timeout_duration_ms" to Value.Whole(60_000)), defaults = shared)["unlock_timeout_duration_ms"])
        // Fossify's and Plenty's settings that people change in the shared pages
        listOf("font_size", "show_checkmarks_on_switches", "unlock_timeout_duration_ms", "plenty_theme_mode", "plenty_accent_color",
            "plenty_bar_color", "plenty_region_country", "plenty_format_currency", "plenty_secure_screen", "plenty_high_contrast")
            .forEach { assertTrue(it, it in shared) }
    }

    @Test
    fun ordinaryNamesAreNotSecrets() {
        listOf("shopping_tab", "prevent_phone_from_sleeping", "notify_hourly", "pinned_lists", "keyboard_sound", "volume_buttons", "hashtags_on")
            .forEach {
                assertFalse(it, PlentySettingsRules.isSecret(it))
                assertFalse(it, PlentySettingsRules.isThisPhoneOnly(it))
            }
        listOf("pin", "app_pin", "lockpin", "pin_hash", "app_password_hash", "box_key", "boxKey", "folderkeys", "plenty_sync_keys", "ai_key",
            "ha_url", "baseUrl", "home_address", "warranty_server", "mail_passphrase", "protected_folder_type_/storage/x", "password_retry_count")
            .forEach { assertTrue(it, PlentySettingsRules.isSecret(it)) }
        listOf("storage_volume", "volume_uuid", "otg_real_path_2", "sd_card_path_2", "last_folder", "protected_folder_path_/x")
            .forEach { assertTrue(it, PlentySettingsRules.isSecret(it) || PlentySettingsRules.isThisPhoneOnly(it)) }
    }

    @Test
    fun protectedSettingsOnlyEverTurnOn() {
        val guard = mapOf<String, Any?>("lock_id_cards" to true)
        val kinds = mapOf<String, Any>("lock_id_cards" to true)
        // on stays on: a file can't turn it off
        assertTrue(PlentySettingsRules.accept(mapOf("lock_id_cards" to true), mapOf("lock_id_cards" to Value.Bool(false)), guarded = guard).isEmpty())
        // a fresh phone (locked by default) can't be unlocked by a file either
        assertTrue(PlentySettingsRules.accept(emptyMap(), mapOf("lock_id_cards" to Value.Bool(false)), defaults = kinds, guarded = guard).isEmpty())
        // off can be turned on
        assertEquals(true, PlentySettingsRules.accept(mapOf("lock_id_cards" to false), mapOf("lock_id_cards" to Value.Bool(true)), guarded = guard)["lock_id_cards"])
        // already on: nothing to do
        assertTrue(PlentySettingsRules.accept(mapOf("lock_id_cards" to true), mapOf("lock_id_cards" to Value.Bool(true)), guarded = guard).isEmpty())
        // no safe value: never changed at all
        val never = mapOf<String, Any?>("lock_after" to null)
        assertTrue(PlentySettingsRules.accept(mapOf("lock_after" to 5), mapOf("lock_after" to Value.Whole(60)), guarded = never).isEmpty())
        // the rest of the file still comes in
        val out = PlentySettingsRules.accept(mapOf("lock_id_cards" to true, "grid" to true), mapOf("lock_id_cards" to Value.Bool(false), "grid" to Value.Bool(false)), guarded = guard)
        assertEquals(mapOf<String, Any>("grid" to false), out)
    }

    @Test
    fun defaultsOfOddKindsAreLeftOut() {
        assertEquals(null, PlentySettingsRules.kindOf(listOf("a")))
        assertEquals(null, PlentySettingsRules.kindOf(setOf(1)))
        assertEquals(1.5f, PlentySettingsRules.kindOf(1.5))
        assertEquals(true, PlentySettingsRules.kindOf(true))
    }

    @Test
    fun countersAndOneTimeMarkersStayOnThisPhone() {
        // Fossify's and Plenty's own bookkeeping: opening the app must never be a change to send
        listOf("app_run_count", "last_version", "was_rate_prompt_shown", "was_donation_prompt_shown", "support_prompt_first_launch_timestamp",
            "had_thank_you_installed", "plenty_bin_told", "plenty_bin_tell_pending", "plenty_open_by_default_asked", "text_color",
            "background_color", "primary_color_2", "accent_color", "app_icon_color", "is_using_system_theme", "whats_new_version",
            "events_seen", "hide_folder_tooltip_shown", "was_local_account_initialized")
            .forEach { assertTrue(it, PlentySettingsRules.isThisPhoneOnly(it)) }
        // ...and never taken from a file either
        val out = PlentySettingsRules.accept(mapOf("app_run_count" to 3, "text_color" to 1, "grid" to true),
            mapOf("app_run_count" to Value.Whole(99), "text_color" to Value.Whole(5), "grid" to Value.Bool(false)))
        assertEquals(mapOf<String, Any>("grid" to false), out)
        // real settings with similar names are still settings
        listOf("show_info_bubble", "contacts_grid_column_count", "plenty_accent_color", "widget_bg_color", "use_english")
            .forEach { assertFalse(it, PlentySettingsRules.isThisPhoneOnly(it)) }
    }

    @Test
    fun appsMarkTheirOwnThisPhoneOnlySettings() {
        val mine = setOf("start_folder", "folder_view_*")
        assertTrue(PlentySettingsRules.isThisPhoneOnly("start_folder", mine))
        assertTrue(PlentySettingsRules.isThisPhoneOnly("folder_view_/storage/emulated/0/DCIM", mine))
        assertFalse(PlentySettingsRules.isThisPhoneOnly("folder_view", mine))
        assertFalse(PlentySettingsRules.isThisPhoneOnly("grid", mine))
        // a lone "*" marks nothing
        assertFalse(PlentySettingsRules.isThisPhoneOnly("grid", setOf("*")))
        val out = PlentySettingsRules.accept(mapOf("start_folder" to "a", "grid" to true, "folder_view_x" to 1),
            mapOf("start_folder" to Value.Text("b"), "grid" to Value.Bool(false), "folder_view_x" to Value.Whole(2)), phoneOnly = mine)
        assertEquals(mapOf<String, Any>("grid" to false), out)
    }

    @Test
    fun theSimChosenForANumberIsThisPhonesOwn() {
        assertTrue(PlentySettingsRules.isThisPhoneOnly("remember_sim_0412345678"))
        assertTrue(PlentySettingsRules.isThisPhoneOnly("remember_sim_"))
        assertFalse(PlentySettingsRules.isThisPhoneOnly("show_sim_in_list"))
    }
}
