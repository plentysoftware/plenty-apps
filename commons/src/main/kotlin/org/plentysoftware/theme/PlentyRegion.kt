package org.plentysoftware.theme

import android.content.Context
import android.text.format.DateFormat
import org.fossify.commons.extensions.baseConfig
import java.util.Calendar
import java.util.Locale

/**
 * Language and region, and Format. The apps are in English. The region (Settings, Language and region) is the
 * phone's unless you pick one; it sets the defaults for Format: units, temperature, currency, how dates are written,
 * 12- or 24-hour time and the first day of the week ([PlentyFormatDefaults]). Each of those can be changed on its own.
 *
 * With the region left as the phone's, the phone's own choices win where Android has them (its 24-hour switch, its
 * date order). Apps read everything through the getters here ([metric], [fahrenheit], [currency], [dateFormat],
 * [use24Hour], [firstDayOfWeek]), never the stored values.
 */
object PlentyRegion {
    const val DEVICE = ""
    private const val DATE = "plenty_region_date"
    private const val HOURS = "plenty_region_hours"
    private const val WEEK = "plenty_region_week"
    private const val UNITS = "plenty_region_units"
    private const val COUNTRY = "plenty_region_country"
    private const val CURRENCY = "plenty_format_currency"
    private const val TEMPERATURE = "plenty_format_temperature"

    const val H12 = "12"
    const val H24 = "24"
    const val METRIC = "metric"
    const val IMPERIAL = "imperial"
    const val CELSIUS = "c"
    const val FAHRENHEIT = "f"

    private fun prefs(c: Context) = c.getSharedPreferences("Prefs", Context.MODE_PRIVATE)

    /**
     * A stored choice, only if it's one the app can use ([org.plentysoftware.settings.PlentySettingsRules.textOk]):
     * anything else (a damaged or hand-edited file) counts as the default, so a bad value can never crash a screen.
     */
    private fun choice(c: Context, key: String): String = try {
        prefs(c).getString(key, DEVICE)?.takeIf { org.plentysoftware.settings.PlentySettingsRules.textOk(key, it) } ?: DEVICE
    } catch (_: Exception) {
        DEVICE
    }

    private fun put(c: Context, key: String, v: String) {
        prefs(c).edit().putString(key, v).apply()
        apply(c)
    }

    fun dateChoice(c: Context) = choice(c, DATE)
    fun setDateChoice(c: Context, v: String) = put(c, DATE, v)
    fun hoursChoice(c: Context) = choice(c, HOURS)
    fun setHoursChoice(c: Context, v: String) = put(c, HOURS, v)
    /** "" = the region's, or Calendar.SUNDAY..SATURDAY as text. */
    fun weekChoice(c: Context) = choice(c, WEEK)
    fun setWeekChoice(c: Context, v: String) = put(c, WEEK, v)
    fun unitsChoice(c: Context) = choice(c, UNITS)
    fun setUnitsChoice(c: Context, v: String) = put(c, UNITS, v)
    /** "" = the phone's region, or a country code ("AU"). */
    fun countryChoice(c: Context) = choice(c, COUNTRY)
    fun setCountryChoice(c: Context, v: String) = put(c, COUNTRY, v)
    /** "" = the region's currency, or a currency code ("AUD"). */
    fun currencyChoice(c: Context) = choice(c, CURRENCY)
    fun setCurrencyChoice(c: Context, v: String) = put(c, CURRENCY, v)
    /** "" = the region's, [CELSIUS] or [FAHRENHEIT]. */
    fun temperatureChoice(c: Context) = choice(c, TEMPERATURE)
    fun setTemperatureChoice(c: Context, v: String) = put(c, TEMPERATURE, v)

    /** The phone's own region ("AU"), or Australia if it has none. */
    fun phoneCountry(): String = Locale.getDefault().country.takeIf { it.length == 2 } ?: "AU"

    /** The region in use: picked in Language and region, or the phone's. */
    fun country(c: Context): String = countryChoice(c).ifEmpty { phoneCountry() }

    /** Whether the region is the phone's (then the phone's own date order and 24-hour switch are used). */
    fun followsPhone(c: Context) = countryChoice(c).isEmpty()

    /** What the region writes by default. */
    fun defaults(c: Context): PlentyFormatDefaults.Defaults = PlentyFormatDefaults.forCountry(country(c))

    /** A country's name in English ("Australia"). */
    fun countryName(code: String): String = Locale("", code).getDisplayCountry(Locale.ENGLISH).ifEmpty { code }

    /** Every region, by name. */
    fun countries(): List<Pair<String, String>> = Locale.getISOCountries().map { it to countryName(it) }.sortedBy { it.second }

    /** The default date format: the phone's date order when following the phone, else the region's. */
    fun deviceDateFormat(c: Context): String {
        if (!followsPhone(c)) return defaults(c).dateFormat
        val order = try {
            String(DateFormat.getDateFormatOrder(c))
        } catch (_: Exception) {
            "dMy"
        }
        return when {
            order.startsWith("y") -> "yyyy-MM-dd"
            order.startsWith("M") -> "MM/dd/yyyy"
            else -> "dd/MM/yyyy"
        }
    }

    /** How dates are written. */
    fun dateFormat(c: Context): String = dateChoice(c).ifEmpty { deviceDateFormat(c) }

    /** The default for 12- or 24-hour time: the phone's switch when following the phone, else the region's. */
    fun default24Hour(c: Context): Boolean = if (followsPhone(c)) DateFormat.is24HourFormat(c) else defaults(c).use24Hour

    fun use24Hour(c: Context) = when (hoursChoice(c)) {
        H24 -> true
        H12 -> false
        else -> default24Hour(c)
    }

    /** The region's first day of the week. */
    fun defaultFirstDay(c: Context): Int =
        if (followsPhone(c)) Calendar.getInstance(Locale.getDefault()).firstDayOfWeek else defaults(c).firstDayOfWeek

    /** Calendar.SUNDAY (1) .. Calendar.SATURDAY (7). */
    fun firstDayOfWeek(c: Context): Int = weekChoice(c).toIntOrNull()?.takeIf { it in 1..7 } ?: defaultFirstDay(c)

    /** Kilometres, kilograms and litres (true), or miles, pounds and gallons. */
    fun metric(c: Context) = when (unitsChoice(c)) {
        METRIC -> true
        IMPERIAL -> false
        else -> defaults(c).metric
    }

    /** Temperatures in Fahrenheit (true) or Celsius. */
    fun fahrenheit(c: Context) = when (temperatureChoice(c)) {
        FAHRENHEIT -> true
        CELSIUS -> false
        else -> defaults(c).fahrenheit
    }

    /** The currency code money is shown in ("AUD"): picked in Format, or the region's. */
    fun currencyCode(c: Context): String = currencyChoice(c).ifEmpty { defaults(c).currency }.ifEmpty { "AUD" }

    /** The currency, for formatting money (NumberFormat.getCurrencyInstance().currency = PlentyRegion.currency(c)). */
    fun currency(c: Context): java.util.Currency = try {
        java.util.Currency.getInstance(currencyCode(c))
    } catch (_: Exception) {
        java.util.Currency.getInstance("AUD")
    }

    /** How numbers are written in the region (Language and region, or the phone's): see [decimalSeparator]. */
    fun separators(c: Context): PlentyFormatDefaults.Separators = PlentyFormatDefaults.separatorsFor(country(c))

    /** The region's decimal mark: '.' (Australia, "1.5") or ',' (Germany, "1,5"). */
    fun decimalSeparator(c: Context): Char = separators(c).decimal

    /** The region's thousands separator: ',' (Australia, "1,000"), '.' (Germany), a narrow space (France). */
    fun thousandsSeparator(c: Context): Char = separators(c).thousands

    /** Puts the choices (or the region's) into the app's own settings. Call at start and after a change. */
    fun apply(c: Context) {
        try {
            val config = c.baseConfig
            val date = dateFormat(c)
            if (config.dateFormat != date) config.dateFormat = date
            val h24 = use24Hour(c)
            if (config.use24HourFormat != h24) config.use24HourFormat = h24
            val first = firstDayOfWeek(c)
            val iso = org.fossify.commons.helpers.getISODayOfWeekFromJava(first)
            if (config.firstDayOfWeek != iso) config.firstDayOfWeek = iso
            val sunday = first == Calendar.SUNDAY
            if (config.isSundayFirst != sunday) config.isSundayFirst = sunday
        } catch (_: Exception) {
        }
    }
}
