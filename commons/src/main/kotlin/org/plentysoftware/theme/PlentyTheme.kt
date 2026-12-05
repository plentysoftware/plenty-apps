package org.plentysoftware.theme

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
    private const val TRUE_BLACK = "plenty_true_black"
    private const val STYLE = "plenty_style"
    private const val BAND = "plenty_band"
    private const val BOLD = "plenty_bold"
    private const val SPACING = "plenty_spacing"
    private const val BIG_TOUCH = "plenty_big_touch"
    private const val NO_SWIPING = "plenty_no_swiping"
    private const val LONG_MESSAGES = "plenty_long_messages"
    private const val ICON = "plenty_icon"
    private const val LABELS = "plenty_tab_labels"
    private const val FAMILY = "plenty_family_colours"
    private const val ROUNDNESS = "plenty_roundness"
    private const val DENSITY = "plenty_density"
    private const val SECURE_SCREEN = "plenty_secure_screen"

    /** How round corners are: a multiplier on every corner in the Plenty style. */
    const val ROUND_SQUARE = 0
    const val ROUND_SOFT = 1
    const val ROUND_NORMAL = 2
    const val ROUND_EXTRA = 3

    /** Space around rows and cards. */
    const val DENSITY_COMPACT = 0
    const val DENSITY_NORMAL = 1
    const val DENSITY_ROOMY = 2

    /** The Plenty Apps family colours: the same in every app when "Use the Plenty Apps colours" is on. */
    const val FAMILY_BAR = 0xFF0F1F3A.toInt()
    const val FAMILY_ACCENT = 0xFF2FBF71.toInt()

    /** Style: the Plenty look (curved bars and cards, the default) or Simple (square, flat, one colour). */
    const val STYLE_PLENTY = 0
    const val STYLE_SIMPLE = 1

    /** Tab labels in the bottom bar. */
    const val LABELS_ALWAYS = 0
    const val LABELS_SELECTED = 1

    const val DEFAULT_BAR = 0xFF0F1F3A.toInt()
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

    /** Every app starts in its own colours (its icon's); this switch puts every app in the family colours. */
    fun familyColours(context: Context) = prefs(context).getBoolean(FAMILY, false)
    fun setFamilyColours(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(FAMILY, on).remove(BAR_COLOR).remove(ACCENT_COLOR).apply()

    /** An app's own starting colours (res/values: plenty_default_bar, plenty_default_accent), or the family's. */
    fun defaultBar(context: Context) = if (familyColours(context)) FAMILY_BAR else appBar(context)
    fun defaultAccent(context: Context) = if (familyColours(context)) FAMILY_ACCENT else appAccent(context)

    fun appBar(context: Context) = try {
        context.getColor(org.fossify.commons.R.color.plenty_default_bar)
    } catch (_: Exception) {
        DEFAULT_BAR
    }

    fun appAccent(context: Context) = try {
        context.getColor(org.fossify.commons.R.color.plenty_default_accent)
    } catch (_: Exception) {
        DEFAULT_ACCENT
    }

    fun barColor(context: Context) = prefs(context).getInt(BAR_COLOR, defaultBar(context))
    fun setBarColor(context: Context, color: Int) = prefs(context).edit().putInt(BAR_COLOR, color or 0xFF000000.toInt()).apply()

    fun accentColor(context: Context) = prefs(context).getInt(ACCENT_COLOR, defaultAccent(context))
    fun resetColours(context: Context) = prefs(context).edit().remove(BAR_COLOR).remove(ACCENT_COLOR).apply()
    fun coloursChanged(context: Context) = prefs(context).contains(BAR_COLOR) || prefs(context).contains(ACCENT_COLOR)
    fun hasOwnColours(context: Context) = coloursChanged(context)

    /** A pure black page in dark mode (OLED). On to start with, like Restock. */
    fun trueBlack(context: Context) = prefs(context).getBoolean(TRUE_BLACK, true)
    fun setTrueBlack(context: Context, on: Boolean) = prefs(context).edit().putBoolean(TRUE_BLACK, on).apply()

    fun style(context: Context) = prefs(context).getInt(STYLE, STYLE_PLENTY)
    fun setStyle(context: Context, style: Int) = prefs(context).edit().putInt(STYLE, style).apply()
    fun isSimple(context: Context) = style(context) == STYLE_SIMPLE

    /** Simple style: keep the coloured band at the top in dark mode (off: plain black). */
    fun band(context: Context) = prefs(context).getBoolean(BAND, true)
    fun setBand(context: Context, on: Boolean) = prefs(context).edit().putBoolean(BAND, on).apply()

    fun bold(context: Context) = prefs(context).getBoolean(BOLD, false)
    fun setBold(context: Context, on: Boolean) = prefs(context).edit().putBoolean(BOLD, on).apply()
    fun spacing(context: Context) = prefs(context).getBoolean(SPACING, false)
    fun setSpacing(context: Context, on: Boolean) = prefs(context).edit().putBoolean(SPACING, on).apply()
    fun bigTouch(context: Context) = prefs(context).getBoolean(BIG_TOUCH, false)
    fun setBigTouch(context: Context, on: Boolean) = prefs(context).edit().putBoolean(BIG_TOUCH, on).apply()
    fun noSwiping(context: Context) = prefs(context).getBoolean(NO_SWIPING, false)
    fun setNoSwiping(context: Context, on: Boolean) = prefs(context).edit().putBoolean(NO_SWIPING, on).apply()
    fun longMessages(context: Context) = prefs(context).getBoolean(LONG_MESSAGES, false)
    fun setLongMessages(context: Context, on: Boolean) = prefs(context).edit().putBoolean(LONG_MESSAGES, on).apply()
    fun tabLabels(context: Context) = prefs(context).getInt(LABELS, LABELS_ALWAYS)
    fun setTabLabels(context: Context, v: Int) = prefs(context).edit().putInt(LABELS, v).apply()

    /** The app icon's colour: null means "match my accent colour" (the default). */
    fun iconColour(context: Context): Int? = prefs(context).getInt(ICON, 0).takeIf { it != 0 }
    fun setIconColour(context: Context, color: Int?) = prefs(context).edit().putInt(ICON, color ?: 0).apply()

    fun roundness(context: Context) = prefs(context).getInt(ROUNDNESS, ROUND_NORMAL)
    fun setRoundness(context: Context, v: Int) = prefs(context).edit().putInt(ROUNDNESS, v).apply()
    fun density(context: Context) = prefs(context).getInt(DENSITY, DENSITY_NORMAL)
    fun setDensity(context: Context, v: Int) = prefs(context).edit().putInt(DENSITY, v).apply()

    /** Space in dp, scaled by the chosen density (compact 0.75x, roomy 1.3x). */
    fun space(context: Context, dp: Int): Int = (dp * when (density(context)) {
        DENSITY_COMPACT -> 0.75f
        DENSITY_ROOMY -> 1.3f
        else -> 1f
    } * context.resources.displayMetrics.density).toInt()

    /** Corner rounding for bars and cards, in dp: none in Simple, scaled by the chosen roundness. */
    fun corner(context: Context, dp: Int): Float {
        if (isSimple(context)) return 0f
        val factor = when (roundness(context)) {
            ROUND_SQUARE -> 0f
            ROUND_SOFT -> 0.5f
            ROUND_EXTRA -> 1.4f
            else -> 1f
        }
        return dp * factor * context.resources.displayMetrics.density
    }

    /** Hide the app's screens from screenshots, screen recording and the recent-apps preview. */
    fun secureScreen(context: Context) = prefs(context).getBoolean(SECURE_SCREEN, false)
    fun setSecureScreen(context: Context, on: Boolean) = prefs(context).edit().putBoolean(SECURE_SCREEN, on).apply()
    fun setAccentColor(context: Context, color: Int) = prefs(context).edit().putInt(ACCENT_COLOR, color or 0xFF000000.toInt()).apply()

    fun highContrast(context: Context) = prefs(context).getBoolean(HIGH_CONTRAST, false)
    fun setHighContrast(context: Context, on: Boolean) = prefs(context).edit().putBoolean(HIGH_CONTRAST, on).apply()

    /** Fewer moving parts: lists don't animate in and screens don't fade. */
    fun reduceMotion(context: Context) = prefs(context).getBoolean(REDUCE_MOTION, false)
    fun setReduceMotion(context: Context, on: Boolean) = prefs(context).edit().putBoolean(REDUCE_MOTION, on).apply()

    /** The colour of the bars as shown: in Simple dark mode without the band, plain black. */
    fun shownBarColor(context: Context): Int =
        if (isSimple(context) && isDark(context) && !band(context)) Color.BLACK else barColor(context)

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
        PlentyRegion.apply(context)
        val config = context.baseConfig
        val dark = isDark(context)
        val contrast = highContrast(context)
        val page = when {
            themeMode(context) == BLACK -> Color.BLACK
            dark && (trueBlack(context) || isSimple(context)) -> Color.BLACK
            dark -> if (contrast) Color.BLACK else DARK_PAGE
            isSimple(context) -> Color.WHITE
            else -> if (contrast) Color.WHITE else LIGHT_PAGE
        }
        val text = when {
            dark -> if (contrast) Color.WHITE else DARK_TEXT
            else -> if (contrast) Color.BLACK else LIGHT_TEXT
        }
        // The accent is the colour exactly as chosen: buttons, switches, icon tiles, the selected tab and anything
        // else filled with it (whatever's on top in black or white). Only text and thin lines in the accent use
        // textAccent(), darkened or lightened until it reads on the page. High contrast uses the readable one for all.
        val button = accentColor(context) or 0xFF000000.toInt()
        val accent = if (contrast) readableAccent(button, page, true) else button

        val changed = config.backgroundColor != page || config.textColor != text ||
            config.primaryColor != accent || config.accentColor != button ||
            config.isSystemThemeEnabled || config.isGlobalThemeEnabled
        if (changed) {
            config.isSystemThemeEnabled = false
            config.isGlobalThemeEnabled = false
            config.backgroundColor = page
            config.textColor = text
            config.primaryColor = accent
            config.accentColor = button
        }
        return changed
    }

    /** Things synced with Home Assistant are shown in this colour (Home Assistant blue unless you pick another). */
    const val HA_BLUE = 0xFF18BCF2.toInt()
    fun haColour(context: Context) = prefs(context).getInt("plenty_ha_colour", HA_BLUE)
    fun setHaColour(context: Context, colour: Int) = prefs(context).edit().putInt("plenty_ha_colour", colour).apply()

    /** The accent for text and thin lines (section titles, values): readable on the page, so yellow becomes gold. */
    fun textAccent(context: Context): Int {
        val config = context.baseConfig
        return readableAccent(accentColor(context) or 0xFF000000.toInt(), config.backgroundColor, highContrast(context))
    }

    /** The colour for filled buttons (the + button and the like): the accent exactly as chosen. */
    fun buttonColor(context: Context) = accentColor(context) or 0xFF000000.toInt()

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

    /**
     * Softer words (hints in search boxes and text fields, the line under a list row) in [text]'s colour, faded
     * toward [behind] as far as they can go while still reading at [needed]:1 against it (WCAG 2.2 AA: 4.5:1). Fades
     * at most [softest] of the way. [behind] is the actual colour the words sit on (the card, the search box), opaque.
     * If even the full [text] colour doesn't reach [needed], black or white, whichever reads better.
     */
    fun readableHint(text: Int, behind: Int, needed: Double = 4.5, softest: Float = 0.5f): Int {
        val back = behind or 0xFF000000.toInt()
        val ink = text or 0xFF000000.toInt()
        var amount = softest
        while (amount > 0f) {
            val c = mix(ink, back, amount)
            if (contrastRatio(c, back) >= needed) return c
            amount -= 0.05f
        }
        return if (contrastRatio(ink, back) >= needed) ink else onColor(back)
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
