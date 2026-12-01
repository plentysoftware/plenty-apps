package family.plenty.theme

import android.content.Context
import android.graphics.Color
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.isSystemInDarkMode

/**
 * The Plenty look, shared by every Plenty app: a coloured top bar (the same colour as the app icon's
 * background), one accent colour (the logo and highlights), and light, dark or true-black pages.
 *
 * Fossify's code reads its colours from BaseConfig (text, background, primary, accent). [apply] works
 * those out from the person's choices in Make it yours and Accessibility and writes them there, so all of
 * Fossify's screens follow along without being changed one by one. Every screen calls it when it opens,
 * so "Follow phone" switches between light and dark as the phone does.
 */
object PlentyTheme {
    const val FOLLOW_PHONE = 0
    const val LIGHT = 1
    const val DARK = 2
    const val BLACK = 3

    private const val THEME_MODE = "plenty_theme_mode"
    private const val BAR_COLOR = "plenty_bar_color"
    private const val ACCENT_COLOR = "plenty_accent_color"
    private const val HIGH_CONTRAST = "plenty_high_contrast"
    private const val REDUCE_MOTION = "plenty_reduce_motion"

    const val DEFAULT_BAR = 0xFF13233F.toInt()
    const val DEFAULT_ACCENT = 0xFF2FBF71.toInt()

    /** Top bar colours offered first. Each one is dark enough for white text and icons on it. */
    val BAR_COLORS = listOf(
        0xFF13233F, // Navy
        0xFF1F2937, // Slate
        0xFF0F3D2E, // Forest
        0xFF0B4F6C, // Ocean
        0xFF3B1E4A, // Plum
        0xFF5A1F2B, // Wine
        0xFF4A3B12, // Bronze
        0xFF000000, // Black
    ).map { it.toInt() }

    /** Accent colours offered first. Each one reads clearly on both light and dark pages. */
    val ACCENT_COLORS = listOf(
        0xFF2FBF71, // Green
        0xFF1FB5A8, // Teal
        0xFF4C8DF6, // Blue
        0xFF8B6CF2, // Violet
        0xFFE5566B, // Rose
        0xFFF2994A, // Orange
        0xFFE3B341, // Gold
        0xFF8A9A5B, // Olive
    ).map { it.toInt() }

    private const val LIGHT_PAGE = 0xFFF4F6F9.toInt()
    private const val LIGHT_TEXT = 0xFF13233F.toInt()
    private const val DARK_PAGE = 0xFF0F1724.toInt()
    private const val DARK_TEXT = 0xFFF2F5F9.toInt()

    private fun prefs(context: Context) = context.getSharedPreferences("Prefs", Context.MODE_PRIVATE)

    fun themeMode(context: Context) = prefs(context).getInt(THEME_MODE, FOLLOW_PHONE)
    fun setThemeMode(context: Context, mode: Int) = prefs(context).edit().putInt(THEME_MODE, mode).apply()

    fun barColor(context: Context) = prefs(context).getInt(BAR_COLOR, DEFAULT_BAR)
    fun setBarColor(context: Context, color: Int) = prefs(context).edit().putInt(BAR_COLOR, color or 0xFF000000.toInt()).apply()

    fun accentColor(context: Context) = prefs(context).getInt(ACCENT_COLOR, DEFAULT_ACCENT)
    fun setAccentColor(context: Context, color: Int) = prefs(context).edit().putInt(ACCENT_COLOR, color or 0xFF000000.toInt()).apply()

    fun highContrast(context: Context) = prefs(context).getBoolean(HIGH_CONTRAST, false)
    fun setHighContrast(context: Context, on: Boolean) = prefs(context).edit().putBoolean(HIGH_CONTRAST, on).apply()

    /** Fewer moving parts: lists don't animate in and screens don't fade. */
    fun reduceMotion(context: Context) = prefs(context).getBoolean(REDUCE_MOTION, false)
    fun setReduceMotion(context: Context, on: Boolean) = prefs(context).edit().putBoolean(REDUCE_MOTION, on).apply()

    fun isDark(context: Context) = when (themeMode(context)) {
        LIGHT -> false
        DARK, BLACK -> true
        else -> context.isSystemInDarkMode()
    }

    /**
     * Works out the page, text and accent colours from the person's choices and writes them where
     * Fossify's code reads them. Returns true if anything changed (the screen should be redrawn).
     */
    fun apply(context: Context): Boolean {
        val config = context.baseConfig
        val dark = isDark(context)
        val contrast = highContrast(context)
        val page = when {
            themeMode(context) == BLACK -> Color.BLACK
            dark -> if (contrast) Color.BLACK else DARK_PAGE
            else -> if (contrast) Color.WHITE else LIGHT_PAGE
        }
        val text = when {
            dark -> if (contrast) Color.WHITE else DARK_TEXT
            else -> if (contrast) Color.BLACK else LIGHT_TEXT
        }
        val accent = readableAccent(accentColor(context), page, contrast)

        val changed = config.backgroundColor != page || config.textColor != text ||
            config.primaryColor != accent || config.accentColor != accent ||
            config.isSystemThemeEnabled || config.isGlobalThemeEnabled
        if (changed) {
            config.isSystemThemeEnabled = false
            config.isGlobalThemeEnabled = false
            config.backgroundColor = page
            config.textColor = text
            config.primaryColor = accent
            config.accentColor = accent
        }
        return changed
    }

    /** White or black, whichever reads better on [color]. */
    fun onColor(color: Int) = if (contrastRatio(Color.WHITE, color) >= contrastRatio(Color.BLACK, color)) Color.WHITE else Color.BLACK

    /**
     * The accent as shown on [page]: darkened (light pages) or lightened (dark pages) until it stands out
     * enough to read: 3:1 normally, 4.5:1 with high contrast on. The chosen colour itself is kept.
     */
    fun readableAccent(accent: Int, page: Int, highContrast: Boolean): Int {
        val needed = if (highContrast) 4.5 else 3.0
        val towards = if (luminance(page) > 0.5) Color.BLACK else Color.WHITE
        var color = accent or 0xFF000000.toInt()
        var step = 0
        while (contrastRatio(color, page) < needed && step < 20) {
            color = mix(color, towards, 0.08f)
            step++
        }
        return color
    }

    fun contrastRatio(a: Int, b: Int): Double {
        val la = luminance(a) + 0.05
        val lb = luminance(b) + 0.05
        return if (la > lb) la / lb else lb / la
    }

    fun luminance(color: Int): Double {
        fun channel(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(red(color)) + 0.7152 * channel(green(color)) + 0.0722 * channel(blue(color))
    }

    fun mix(from: Int, to: Int, amount: Float): Int {
        val r = red(from) + ((red(to) - red(from)) * amount).toInt()
        val g = green(from) + ((green(to) - green(from)) * amount).toInt()
        val b = blue(from) + ((blue(to) - blue(from)) * amount).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun red(color: Int) = (color shr 16) and 0xFF
    private fun green(color: Int) = (color shr 8) and 0xFF
    private fun blue(color: Int) = color and 0xFF
}
