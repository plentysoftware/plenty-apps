package org.plentysoftware.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The app icon's colour. An app offers icon colours by listing launcher activity-aliases in
 * res/values/plenty_icons.xml (`plenty_icon_aliases`, one per colour in [PlentyTheme.BAR_COLORS], same order).
 * An app with no aliases simply doesn't show the App icon setting.
 */
object PlentyIcons {
    fun aliases(context: Context): List<String> = try {
        context.resources.getStringArray(org.fossify.commons.R.array.plenty_icon_aliases).toList()
    } catch (_: Exception) {
        emptyList()
    }

    fun available(context: Context) = aliases(context).size == PlentyTheme.BAR_COLORS.size

    /** The icon colour in use: the chosen one, or the bar colour (or the closest offered one). */
    fun shown(context: Context): Int = nearest(PlentyTheme.iconColour(context) ?: PlentyTheme.barColor(context))

    fun nearest(color: Int): Int = PlentyTheme.BAR_COLORS.minBy { distance(it, color) }

    private fun distance(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return dr * dr * 2 + dg * dg * 4 + db * db * 3
    }

    /** Turns on the launcher alias for the icon colour in use, and the rest off. Quick if nothing changed. */
    fun apply(context: Context) {
        if (!available(context)) return
        val names = aliases(context)
        val want = PlentyTheme.BAR_COLORS.indexOf(shown(context)).coerceAtLeast(0)
        val pm = context.packageManager
        names.forEachIndexed { i, name ->
            val component = ComponentName(context.packageName, name)
            val state = if (i == want) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            try {
                // The first alias is on in the manifest, the rest off; only change what differs.
                val now = when (pm.getComponentEnabledSetting(component)) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> i == 0
                    else -> false
                }
                if (now != (i == want)) pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            } catch (_: Exception) {
            }
        }
    }
}
