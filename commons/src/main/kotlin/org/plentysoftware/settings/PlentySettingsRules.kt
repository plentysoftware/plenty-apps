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

    /** Never written to a file, and never read from one, whatever it says. */
    private val SECRET = Regex("(?i)(password|passcode|pin|hash|pattern|token|secret|key|cookie|session|protection|server|address|url|lock_timestamp|retry|countdown)")

    fun isSecret(name: String) = SECRET.containsMatchIn(name)

    /**
     * Settings about this phone, not about how you like the app: folders and storage on it (SAF tree URIs, SD and USB
     * paths), root access, what happened last on it, and this app's Plenty Connect and first-time setup state. Never
     * written to a settings file or sent to another phone (Move your data, sync), and never taken from one.
     */
    private val THIS_PHONE_ONLY = Regex(
        "(?i)(root|(^|_)uri($|_)|(^|_)tree($|_)|otg|^sd_|sd_card|volume|internal_storage|external_storage|_path$|^path_|^was_|^last_|temporarily|^plenty_connect|^plenty_welcome|^plenty_sync_peer|^plenty_folder_sync)"
    )

    fun isThisPhoneOnly(name: String) = THIS_PHONE_ONLY.containsMatchIn(name)

    /** Longest text setting taken from a file. */
    const val MAX_TEXT = 4000

    /** Most entries in a set of texts taken from a file. */
    const val MAX_SET = 1000

    /** Choices kept in range, whatever a file says. */
    private val RANGES = mapOf(
        "font_size" to 0..3, "plenty_theme_mode" to 0..3, "plenty_style" to 0..1, "plenty_roundness" to 0..3,
        "plenty_density" to 0..2, "plenty_tab_labels" to 0..1,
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
     * What to write: the [incoming] settings this phone takes, each as the kind [current] already has (an Int stays
     * an Int). [current] is what the settings file on this phone holds now. [anyKeys]: a file of the app's own that
     * holds entries rather than settings (Talk's call notes): keys this phone doesn't have yet are taken too.
     */
    fun accept(current: Map<String, Any?>, incoming: Map<String, Value>, anyKeys: Boolean = false): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in incoming) {
            if (!okKey(k) || isSecret(k) || isThisPhoneOnly(k)) continue
            val taken = try {
                take(k, current[k], v, anyKeys)
            } catch (_: Exception) {
                null
            }
            if (taken != null) out[k] = taken
        }
        return out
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
