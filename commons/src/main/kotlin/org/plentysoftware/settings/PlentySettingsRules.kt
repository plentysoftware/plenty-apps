package org.plentysoftware.settings

/**
 * What a settings file (or the settings part of a Move or Export everything file) may change on this phone, and to
 * what. Every way settings come in goes through [accept], so a crafted, damaged or foreign file can't:
 *  - set anything secret (app lock codes, keys, tokens, addresses) or anything about this phone only (folders, storage
 *    paths, root access, Plenty Connect's own state);
 *  - add settings the app doesn't have, or change a setting's kind (a switch into text);
 *  - put in a value the app can't use (a date format that would crash every screen, a choice out of range, text
 *    that's far too long).
 * Anything not allowed is skipped quietly; nothing here throws.
 *
 * Plain Kotlin (no Android), so it's tested on its own (PlentySettingsRulesTest).
 */
object PlentySettingsRules {
    /** A setting's value as it came in, with its kind. */
    sealed class Value {
        data class Bool(val v: Boolean) : Value()
        data class Whole(val v: Long) : Value()
        data class Decimal(val v: Double) : Value()
        data class Text(val v: String) : Value()
        data class Texts(val v: Set<String>) : Value()
    }

    /** Never written to a file, and never read from one, whatever it says: anywhere in the name... */
    private val SECRET = Regex(
        "(?i)(password|passcode|passphrase|pincode|pattern|token|secret|cookie|session|protection|protected_folder|server|address|lock_timestamp|retry|countdown|keystore|passkey|apikey)"
    )

    /**
     * ...or as a word of the name ("app_pin", "boxKey", "ha_url") or its ending ("lockpin", "folderkeys", "baseurl").
     * Short words are only matched as words, so "shopping_tab", "prevent_phone_from_sleeping" and "notify_hourly"
     * are ordinary settings (they used to be taken for secrets and never went to a new phone).
     */
    private val SECRET_WORDS = setOf("pin", "pins", "key", "keys", "hash", "hashes", "url", "urls")
    private val WORD_BREAK = Regex("[^A-Za-z0-9]+|(?<=[a-z0-9])(?=[A-Z])")

    fun isSecret(name: String): Boolean {
        if (SECRET.containsMatchIn(name)) return true
        if (name.split(WORD_BREAK).any { it.lowercase() in SECRET_WORDS }) return true
        val lower = name.lowercase()
        return SECRET_WORDS.any { lower.endsWith(it) }
    }

    /**
     * Settings about this phone, not about how you like the app: folders and storage on it (SAF tree URIs, SD and USB
     * paths), root access, what happened last on it, and this app's Plenty Connect and first-time setup state. Never
     * written to a settings file or sent to another phone (Move your data, sync), and never taken from one.
     */
    private val THIS_PHONE_ONLY = Regex(
        "(?i)(root|(^|_)uri($|_)|(^|_)tree($|_)|otg|^sd_|sd_card|storage_volume|volume_(id|uuid|name|path)|internal_storage|external_storage|_path$|_path_|^path_|^was_|^last_|temporarily|^plenty_connect|^plenty_welcome|^plenty_sync_peer|^plenty_folder_sync)"
    )

    /**
     * What the app and Fossify keep track of on this phone, not settings anyone chose: how often the app was opened,
     * the last version that showed "What's new", rate-us and donation prompts, one-time notes already shown, and the
     * colours worked out from Make it yours (they follow the phone's dark mode). Left out of settings files, Move your
     * data and phone sync, so opening the app (or the phone going dark) is never a change to send.
     */
    private val PHONE_STATE_KEYS = setOf(
        // Fossify's counters and one-time markers
        "app_run_count", "support_prompt_first_launch_timestamp", "had_thank_you_installed", "is_using_modified_app_icon",
        "initial_widget_height", "widget_id_to_measure", "app_sideloading_status", "color_picker_recent_colors",
        "favorites_custom_order_selected",
        // files and sounds on this phone
        "auto_backup_folder", "custom_font_file_name", "your_alarm_sounds",
        // colours Plenty works out from Make it yours and the phone's dark mode (PlentyTheme.apply writes them)
        "text_color", "background_color", "primary_color_2", "accent_color", "app_icon_color", "is_global_theme_enabled",
        "is_using_system_theme",
        // Plenty's own once-only notes
        "plenty_bin_told", "plenty_bin_tell_pending", "plenty_open_by_default_asked",
    )

    /** The same kind of thing by name: counters, "already shown/asked/told/seen" markers, what's new, rate-us. */
    private val PHONE_STATE = Regex(
        "(?i)(run_count|launch_count|first_launch|launch_timestamp|open_count|_shown$|_asked$|_told$|_seen$|_dismissed$|^remember_sim_|whats_new|what_s_new|rate_prompt|rate_us|rating_prompt|donation_prompt|_version_seen|seen_version|^version_code$)"
    )

    /** Whether [name] is about this phone only (see above): never sent anywhere, never taken from a file. */
    fun isThisPhoneOnly(name: String) =
        name in PHONE_STATE_KEYS || THIS_PHONE_ONLY.containsMatchIn(name) || PHONE_STATE.containsMatchIn(name)

    /**
     * [isThisPhoneOnly], or one of the app's own this-phone-only settings for its file ([appPhoneOnly]: exact keys,
     * or a prefix ending in "*", such as "folder_view_*").
     */
    fun isThisPhoneOnly(name: String, appPhoneOnly: Set<String>): Boolean =
        isThisPhoneOnly(name) || name in appPhoneOnly ||
            appPhoneOnly.any { it.endsWith('*') && it.length > 1 && name.startsWith(it.dropLast(1)) }

    /** Longest text setting taken from a file. */
    const val MAX_TEXT = 4000

    /** Most entries in a set of texts taken from a file. */
    const val MAX_SET = 1000

    /** Choices kept in range, whatever a file says. */
    private val RANGES = mapOf(
        "font_size" to 0..3, "plenty_theme_mode" to 0..3, "plenty_style" to 0..1, "plenty_roundness" to 0..3,
        "plenty_density" to 0..2, "plenty_tab_labels" to 0..1, "first_day_of_week" to 1..7,
    )

    fun clamp(key: String, v: Int) = RANGES[key]?.let { v.coerceIn(it) } ?: v

    val DATE_FORMATS = setOf("dd.MM.yyyy", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy-MM-dd", "d MMMM yyyy", "MMMM d yyyy", "MM-dd-yyyy", "dd-MM-yyyy", "yyyyMMdd")

    /**
     * Text settings whose values the shared code knows: only these values are taken. "" is "as the region/phone".
     * Keys starting "plenty_" that aren't on this phone yet are taken too, when their value passes here.
     */
    private val TEXT_RULES: Map<String, (String) -> Boolean> = mapOf(
        "date_format" to { v -> v in DATE_FORMATS },
        "plenty_region_date" to { v -> v.isEmpty() || v in DATE_FORMATS },
        "plenty_region_hours" to { v -> v in setOf("", "12", "24") },
        "plenty_region_week" to { v -> v.isEmpty() || (v.toIntOrNull() ?: 0) in 1..7 },
        "plenty_region_units" to { v -> v in setOf("", "metric", "imperial") },
        "plenty_region_country" to { v -> v.isEmpty() || Regex("^[A-Z]{2}$").matches(v) },
        "plenty_format_currency" to { v -> v.isEmpty() || Regex("^[A-Z]{3}$").matches(v) },
        "plenty_format_temperature" to { v -> v in setOf("", "c", "f") },
        "plenty_format_cooking" to { v -> v in setOf("", "metric", "us", "uk") },
    )

    /** An app's own rules for its own text settings (key to "is this value all right?"). Set once at start. */
    @Volatile
    var appTextRules: Map<String, (String) -> Boolean> = emptyMap()

    /** Whether a text value is one the app can use: a known key's rule, else short, plain text. */
    fun textOk(key: String, v: String): Boolean {
        val rule = TEXT_RULES[key] ?: appTextRules[key]
        if (rule != null) return try {
            rule(v)
        } catch (_: Exception) {
            false
        }
        return v.length <= MAX_TEXT && v.none { it.code < 0x20 && it != '\n' && it != '\t' }
    }

    /** Whether [key] is one the shared code knows and may add even when this phone hasn't set it yet. */
    private fun knownText(key: String) = key in TEXT_RULES || key in appTextRules

    /** A name that can be a setting's key: short, no odd characters. */
    private fun okKey(key: String) = key.isNotEmpty() && key.length <= 200 && key.none { it.code < 0x20 }

    /**
     * The kind of every setting in the shared settings file ("Prefs") that people can change in the shared Settings
     * pages (or the Fossify settings the apps show), as its default. A phone that hasn't set one yet (a new phone,
     * after Move your data) still takes it, as this kind. The app's own settings in "Prefs" are added with
     * [PlentySettingsFile.addDefaults].
     */
    val SHARED_KINDS: Map<String, Any> = mapOf(
        // Make it yours
        "plenty_theme_mode" to 0, "plenty_style" to 0, "plenty_true_black" to true, "plenty_band" to true,
        "plenty_ha_colour" to 0, "plenty_family_colours" to false, "plenty_accent_color" to 0, "plenty_bar_color" to 0,
        "plenty_icon" to 0, "plenty_roundness" to 2, "plenty_density" to 1, "plenty_tab_labels" to 0,
        // Accessibility
        "font_size" to 1, "plenty_bold" to false, "plenty_high_contrast" to false, "plenty_spacing" to false,
        "show_checkmarks_on_switches" to false, "plenty_big_touch" to false, "plenty_no_swiping" to false,
        "plenty_reduce_motion" to false, "plenty_long_messages" to false,
        // Language and region, Format (text ones are checked by TEXT_RULES)
        "plenty_region_country" to "", "plenty_region_units" to "", "plenty_format_temperature" to "",
        "plenty_format_currency" to "", "plenty_format_cooking" to "", "plenty_region_date" to "", "plenty_region_hours" to "",
        "plenty_region_week" to "", "date_format" to "dd/MM/yyyy", "use_24_hour_format" to false, "sunday_first" to false,
        "first_day_of_week" to 1,
        // Privacy and security (the lock itself and its code never move)
        "plenty_secure_screen" to false, "unlock_timeout_duration_ms" to 30_000L,
        // Fossify's own settings some apps show on their pages
        "keep_last_modified" to true, "use_english" to false, "sort_order" to 0, "skip_delete_confirmation" to false,
        "enable_pull_to_refresh" to true, "scroll_horizontally" to false, "prevent_phone_from_sleeping" to true,
        "use_same_snooze" to true, "snooze_delay" to 10, "vibrate_on_button_press" to false, "block_unknown_numbers" to false,
        "block_hidden_numbers" to false, "default_tab" to 0, "start_name_with_surname" to false,
        "show_call_confirmation" to false, "show_contact_thumbnails" to true, "show_phone_numbers" to false,
        "format_phone_numbers" to true, "show_only_contacts_with_numbers" to false, "on_contact_click" to 0,
        "show_dialpad_button" to true, "show_private_contacts" to true, "merge_duplicate_contacts" to true, "view_type" to 0,
        "contacts_grid_column_count" to 4, "show_info_bubble" to true, "use_binary_storage_units" to false,
    )

    /**
     * A default as a kind [accept] understands (Boolean, Int, Long, Float, String or a set of texts), or null if it
     * can't be a setting. A Double becomes a Float (settings files have no Double).
     */
    fun kindOf(default: Any?): Any? = when (default) {
        is Boolean, is Int, is Long, is Float, is String -> default
        is Double -> default.toFloat()
        is Short -> default.toInt()
        is Byte -> default.toInt()
        is Set<*> -> if (default.all { it is String }) default else null
        else -> null
    }

    /**
     * What to write: the [incoming] settings this phone takes, each as the kind [current] already has (an Int stays
     * an Int). [current] is what the settings file on this phone holds now.
     *
     * [defaults]: the app's settings in this file, each with its default (its kind), from
     * [PlentySettingsFile.addFile]/[PlentySettingsFile.addDefaults]. A setting this phone hasn't set yet is taken as
     * its default's kind, with the same checks (text rules, ranges), so a new phone gets every setting.
     *
     * [anyKeys]: a file of the app's own that holds entries rather than settings (Talk's call notes): keys this phone
     * doesn't have yet are taken too.
     *
     * [guarded]: settings that keep you safe (Wallet's "Lock ID cards"). A file never changes them, except to the
     * safe value given for one ([PlentySettingsFile.protect]): it can turn protection on, never off.
     *
     * [phoneOnly]: the app's own this-phone-only settings in this file ([PlentySettingsFile.phoneOnly]): never taken.
     */
    fun accept(
        current: Map<String, Any?>,
        incoming: Map<String, Value>,
        anyKeys: Boolean = false,
        defaults: Map<String, Any> = emptyMap(),
        guarded: Map<String, Any?> = emptyMap(),
        phoneOnly: Set<String> = emptySet(),
    ): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in incoming) {
            if (!okKey(k) || isSecret(k) || isThisPhoneOnly(k, phoneOnly)) continue
            val taken = try {
                val now = current[k] ?: kindOf(defaults[k])
                take(k, now, v, anyKeys)
            } catch (_: Exception) {
                null
            }
            if (taken == null) continue
            if (k in guarded) {
                val safe = guarded[k]
                // only ever to the safe value, and only when it's a change
                if (safe == null || !same(taken, safe) || current[k]?.let { same(it, safe) } == true) continue
            }
            out[k] = taken
        }
        return out
    }

    private fun same(a: Any, b: Any): Boolean = when {
        a is Number && b is Number -> if (a is Float || a is Double || b is Float || b is Double) a.toDouble() == b.toDouble() else a.toLong() == b.toLong()
        else -> a == b
    }

    private fun take(k: String, now: Any?, v: Value, anyKeys: Boolean): Any? = when (now) {
        is Boolean -> (v as? Value.Bool)?.v
        is Int -> whole(v)?.takeIf { fitsInt(it) }?.let { clamp(k, it.toInt()) }
        is Long -> whole(v)
        is Float -> decimal(v)?.toFloat()
        is String -> (v as? Value.Text)?.v?.takeIf { textOk(k, it) }
        is Set<*> -> texts(k, v)
        null -> when {
            // a shared setting this phone hasn't set yet, with a value the shared code knows is all right
            knownText(k) -> (v as? Value.Text)?.v?.takeIf { textOk(k, it) }
            anyKeys -> when (v) {
                is Value.Bool -> v.v
                is Value.Whole -> if (fitsInt(v.v)) v.v.toInt() else v.v
                is Value.Decimal -> v.v.takeIf { it.isFinite() }?.toFloat()
                is Value.Text -> v.v.takeIf { textOk(k, it) }
                is Value.Texts -> texts(k, v)
            }
            k.startsWith("plenty_") -> when (v) {
                is Value.Bool -> v.v
                is Value.Whole -> v.v.takeIf { fitsInt(it) }?.let { clamp(k, it.toInt()) }
                else -> null
            }
            else -> null
        }
        else -> null
    }

    private fun fitsInt(v: Long) = v >= Int.MIN_VALUE && v <= Int.MAX_VALUE

    private fun whole(v: Value): Long? = when (v) {
        is Value.Whole -> v.v
        is Value.Decimal -> v.v.takeIf { it.isFinite() && it == Math.rint(it) && it >= Long.MIN_VALUE.toDouble() && it <= Long.MAX_VALUE.toDouble() }?.toLong()
        else -> null
    }

    private fun decimal(v: Value): Double? = when (v) {
        is Value.Decimal -> v.v
        is Value.Whole -> v.v.toDouble()
        else -> null
    }?.takeIf { it.isFinite() && kotlin.math.abs(it) <= Float.MAX_VALUE }

    private fun texts(k: String, v: Value): Set<String>? {
        val set = (v as? Value.Texts)?.v ?: return null
        if (set.size > MAX_SET) return null
        return set.filter { it.length <= MAX_TEXT && it.none { c -> c.code < 0x20 && c != '\n' && c != '\t' } }.toSet()
    }
}
