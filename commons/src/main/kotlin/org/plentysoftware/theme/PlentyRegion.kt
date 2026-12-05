package org.plentysoftware.theme

import android.content.Context
import android.text.format.DateFormat
import org.fossify.commons.extensions.baseConfig
import java.util.Calendar
import java.util.Locale

/**
 * Language and region. The apps are in English. Date format, 12- or 24-hour time, the first day of the week and
 * units each follow the phone's own settings unless you pick something else (Settings, Language and region).
 */
object PlentyRegion {
    const val DEVICE = ""
    private const val DATE = "plenty_region_date"
    private const val HOURS = "plenty_region_hours"
    private const val WEEK = "plenty_region_week"
    private const val UNITS = "plenty_region_units"

    const val H12 = "12"
    const val H24 = "24"
    const val METRIC = "metric"
    const val IMPERIAL = "imperial"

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

    fun dateChoice(c: Context) = choice(c, DATE)
    fun setDateChoice(c: Context, v: String) = prefs(c).edit().putString(DATE, v).apply().also { apply(c) }
    fun hoursChoice(c: Context) = choice(c, HOURS)
    fun setHoursChoice(c: Context, v: String) = prefs(c).edit().putString(HOURS, v).apply().also { apply(c) }
    /** "" = the phone's, or Calendar.SUNDAY..SATURDAY as text. */
    fun weekChoice(c: Context) = choice(c, WEEK)
    fun setWeekChoice(c: Context, v: String) = prefs(c).edit().putString(WEEK, v).apply().also { apply(c) }
    fun unitsChoice(c: Context) = choice(c, UNITS)
    fun setUnitsChoice(c: Context, v: String) = prefs(c).edit().putString(UNITS, v).apply()

    /** The phone's date order as one of the app's date formats (day/month/year here in Australia). */
    fun deviceDateFormat(c: Context): String {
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

    fun use24Hour(c: Context) = when (hoursChoice(c)) {
        H24 -> true
        H12 -> false
        else -> DateFormat.is24HourFormat(c)
    }

    /** Calendar.SUNDAY (1) .. Calendar.SATURDAY (7). */
    fun firstDayOfWeek(c: Context): Int = weekChoice(c).toIntOrNull() ?: Calendar.getInstance(Locale.getDefault()).firstDayOfWeek

    fun metric(c: Context) = when (unitsChoice(c)) {
        METRIC -> true
        IMPERIAL -> false
        else -> Locale.getDefault().country !in setOf("US", "LR", "MM")
    }

    /** Puts the choices (or the phone's) into the app's own settings. Call at start and after a change. */
    fun apply(c: Context) {
        val config = c.baseConfig
        val date = dateChoice(c).ifEmpty { deviceDateFormat(c) }
        if (config.dateFormat != date) config.dateFormat = date
        val h24 = use24Hour(c)
        if (config.use24HourFormat != h24) config.use24HourFormat = h24
        val first = firstDayOfWeek(c)
        val iso = org.fossify.commons.helpers.getISODayOfWeekFromJava(first)
        if (config.firstDayOfWeek != iso) config.firstDayOfWeek = iso
        val sunday = first == Calendar.SUNDAY
        if (config.isSundayFirst != sunday) config.isSundayFirst = sunday
    }
}
