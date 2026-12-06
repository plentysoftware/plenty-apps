package org.plentysoftware.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.PopupWindow
import android.widget.ScrollView
import org.fossify.commons.R
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.plentysoftware.theme.PlentyTheme

/**
 * The ⋮ menus in the Plenty look: a rounded card in the card colour (white in light mode) with the page's text
 * colour, in light, dark and true black. Never white words on black in light mode.
 *
 * Two ways in:
 *  - Android's own menus (PopupMenu, the top bar's ⋮ overflow, Fossify's `PopupMenu(ContextThemeWrapper(this,
 *    getPopupMenuTheme()), view)`) follow by themselves: [applyTheme] puts the right `PlentyPopups.*` theme over every
 *    Plenty activity (BaseSimpleActivity calls it), and Fossify's `getPopupMenuTheme()` returns [themeFor].
 *  - [show]: a menu built on the same rows as the pickers ([PlentyListItem]: icon, name, a line under it, a tick, red
 *    for the dangerous one), anchored to the ⋮ button. It follows every Make it yours choice exactly (Simple's square
 *    corners, High contrast's outline) and is the one to use for new menus.
 */
object PlentyMenu {
    /** The popup theme for this page: light (white card), dark, or true black. */
    fun themeFor(context: Context): Int {
        val page = context.getProperBackgroundColor()
        return when {
            PlentyTheme.luminance(page) > 0.5 -> R.style.PlentyPopups_Light
            (page or 0xFF000000.toInt()) == Color.BLACK -> R.style.PlentyPopups_Black
            else -> R.style.PlentyPopups_Dark
        }
    }

    /** Puts the Plenty popup look over [activity]'s theme. Call after every setTheme (BaseSimpleActivity does). */
    fun applyTheme(activity: Activity) {
        try {
            activity.theme.applyStyle(themeFor(activity), true)
        } catch (_: Exception) {
            // a theme that can't take it keeps Android's menus as they were
        }
    }

    /**
     * Shows [items] as a menu card under [anchor] (the ⋮ button). Tapping a row closes the menu, then runs it.
     * Returns the window (null when there's no screen to show it on).
     */
    fun show(anchor: View, items: List<PlentyListItem>): PopupWindow? {
        val activity = activityOf(anchor.context) ?: return null
        if (activity.isFinishing || activity.isDestroyed || items.isEmpty()) return null
        val dp = { v: Int -> PlentyUi.dp(activity, v) }
        var window: PopupWindow? = null
        val rows = PlentyDialogs.listRows(activity, items) { item ->
            window?.dismiss()
            item.onPick()
        }
        rows.setPadding(0, dp(6), 0, dp(6))
        val scroll = ScrollView(activity).apply {
            addView(rows)
            isVerticalScrollBarEnabled = false
        }
        val edge = if (PlentyTheme.highContrast(activity) || PlentyTheme.isSimple(activity))
            PlentyTheme.mix(activity.getProperTextColor(), activity.getProperBackgroundColor(), 0.6f) else 0
        val width = minOf(dp(300), activity.resources.displayMetrics.widthPixels - dp(32))
        window = PopupWindow(scroll, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(PlentyUi.rounded(activity, PlentyUi.cardColor(activity), 16, stroke = edge))
            elevation = dp(8).toFloat()
            isOutsideTouchable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        // the card's corners clip the rows' ripples
        scroll.clipToOutline = true
        scroll.background = PlentyUi.rounded(activity, PlentyUi.cardColor(activity), 16, stroke = edge)
        window.showAsDropDown(anchor, 0, belowBar(anchor) + dp(4), Gravity.END)
        return window
    }

    /**
     * How far below [anchor] the card starts so it sits under the top bar the button is on (a [PlentyTopBar], a
     * Toolbar or an app bar), never over the bar's title: the bar's bottom less the button's. 0 for a button that
     * isn't on a bar (the card opens just under it).
     */
    private fun belowBar(anchor: View): Int {
        var bar: View? = null
        var p = anchor.parent
        while (p is View) {
            if (isBar(p)) bar = p
            p = p.parent
        }
        bar ?: return 0
        val a = IntArray(2)
        val b = IntArray(2)
        anchor.getLocationInWindow(a)
        bar.getLocationInWindow(b)
        return ((b[1] + bar.height) - (a[1] + anchor.height)).coerceAtLeast(0)
    }

    private fun isBar(v: View): Boolean {
        if (v is PlentyTopBar) return true
        val name = v.javaClass.name
        return name.endsWith("Toolbar") || name.endsWith("AppBarLayout")
    }

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
