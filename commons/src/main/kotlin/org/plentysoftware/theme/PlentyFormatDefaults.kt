package org.plentysoftware.theme

import java.util.Calendar
import java.util.Currency
import java.util.Locale

/**
 * What a region writes by default: units, temperature, currency, date order, 12- or 24-hour time and the first day
 * of the week. Settings, Format starts from these for the region picked in Language and region (or the phone's), and
 * each can be changed on its own.
 *
 * Plain Kotlin (no Android), so it's tested on its own (PlentyFormatDefaultsTest).
 */
object PlentyFormatDefaults {
    data class Defaults(
        val country: String,
        val metric: Boolean,
        val fahrenheit: Boolean,
        /** ISO 4217 ("AUD"), or "" when the region has none. */
        val currency: String,
        /** One of the app's date formats (see PlentySettingsRules.DATE_FORMATS). */
        val dateFormat: String,
        val use24Hour: Boolean,
        /** Calendar.SUNDAY (1) .. Calendar.SATURDAY (7). */
        val firstDayOfWeek: Int,
    )

    /** Countries that still use miles and pounds. */
    private val IMPERIAL = setOf("US", "LR", "MM")

    /** Countries that give temperatures in Fahrenheit. */
    private val FAHRENHEIT = setOf("US", "BS", "BZ", "KY", "PW", "LR", "FM", "MH")

    /** Regions where English is the main language: their English conventions are the region's own. */
    private val ENGLISH = setOf(
        "AU", "NZ", "US", "GB", "IE", "CA", "ZA", "IN", "SG", "PH", "MY", "HK", "NG", "KE", "GH", "JM", "TT", "BS", "BZ",
        "FJ", "PG", "WS", "TO", "VU", "SB", "KY", "BM", "MT", "UG", "ZW", "ZM", "BW", "NA", "PK", "LR", "PW", "FM", "MH",
    )

    /** The main language of regions that have several (otherwise the first, by name, that isn't English). */
    private val MAIN = mapOf(
        "BE" to "nl", "CH" to "de", "LU" to "fr", "CN" to "zh", "TW" to "zh", "NO" to "nb", "ES" to "es", "IL" to "he",
        "FI" to "fi", "IQ" to "ar", "MA" to "ar", "DZ" to "ar", "SN" to "fr", "CM" to "fr", "RW" to "rw",
    )

    /**
     * A locale for [country] in the language people there mostly write dates in (for its date and time patterns): English
     * for English-speaking regions, else the region's main language.
     */
    fun localeFor(country: String): Locale {
        val cc = country.uppercase(Locale.ROOT)
        val all = Locale.getAvailableLocales().filter { it.country == cc && it.variant.isEmpty() && it.script.isEmpty() }.sortedBy { it.language }
        val pick = when {
            cc in ENGLISH -> all.firstOrNull { it.language == "en" }
            cc in MAIN -> all.firstOrNull { it.language == MAIN[cc] }
            else -> null
        } ?: all.firstOrNull { it.language != "en" } ?: all.firstOrNull()
        return pick ?: Locale.Builder().setLanguage("en").setRegion(cc).build()
    }

    fun forCountry(country: String): Defaults {
        val cc = country.uppercase(Locale.ROOT).takeIf { Regex("^[A-Z]{2}$").matches(it) } ?: "AU"
        val locale = localeFor(cc)
        val datePattern = pattern { (java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, locale) as? java.text.SimpleDateFormat)?.toPattern() }
        val timePattern = pattern { (java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, locale) as? java.text.SimpleDateFormat)?.toPattern() }
        val currency = try {
            Currency.getInstance(Locale.Builder().setRegion(cc).build())?.currencyCode.orEmpty()
        } catch (_: Exception) {
            ""
        }
        val first = try {
            Calendar.getInstance(Locale.Builder().setLanguage(locale.language).setRegion(cc).build()).firstDayOfWeek
        } catch (_: Exception) {
            Calendar.MONDAY
        }
        return Defaults(
            country = cc,
            metric = cc !in IMPERIAL,
            fahrenheit = cc in FAHRENHEIT,
            currency = currency,
            dateFormat = dateFormatFor(datePattern),
            use24Hour = timePattern?.let { it.contains('H') || it.contains('k') } ?: (cc != "US"),
            firstDayOfWeek = first,
        )
    }

    /** How a region writes numbers: the decimal mark ("1.5" or "1,5") and the thousands separator ("1,000", "1.000", "1 000"). */
    data class Separators(val decimal: Char, val thousands: Char)

    /** [Separators] for [country] (in the language people there mostly write in, see [localeFor]). */
    fun separatorsFor(country: String): Separators {
        val cc = country.uppercase(Locale.ROOT).takeIf { Regex("^[A-Z]{2}$").matches(it) } ?: "AU"
        return try {
            val sym = java.text.DecimalFormatSymbols.getInstance(localeFor(cc))
            Separators(sym.decimalSeparator, sym.groupingSeparator)
        } catch (_: Exception) {
            Separators('.', ',')
        }
    }

    /** One of the app's date formats with the same order and separator as a region's short date pattern. */
    fun dateFormatFor(pattern: String?): String {
        val p = pattern?.trim().orEmpty()
        val first = p.firstOrNull { it == 'y' || it == 'M' || it == 'd' }
        return when {
            first == 'y' -> "yyyy-MM-dd"
            first == 'M' -> "MM/dd/yyyy"
            p.contains('.') -> "dd.MM.yyyy"
            p.contains('-') -> "dd-MM-yyyy"
            else -> "dd/MM/yyyy"
        }
    }

    private fun pattern(get: () -> String?): String? = try {
        get()
    } catch (_: Exception) {
        null
    }
}
