package org.plentysoftware.ui

import android.graphics.Typeface
import android.widget.Button
import android.widget.CompoundButton
import android.widget.TextView
import org.plentysoftware.theme.PlentyTheme

/** Applies Accessibility's Bold text, Easier reading spacing and Bigger buttons to a text view as it's made. */
object PlentyA11y {
    fun text(view: TextView) {
        val c = view.context
        if (PlentyTheme.bold(c)) view.setTypeface(view.typeface, Typeface.BOLD)
        if (PlentyTheme.spacing(c)) {
            view.letterSpacing = 0.05f
            view.setLineSpacing(view.lineSpacingExtra, 1.25f)
        }
        if (PlentyTheme.bigTouch(c) && (view is Button || view is CompoundButton)) {
            view.minHeight = PlentyUi.dp(c, 56)
            view.minimumHeight = PlentyUi.dp(c, 56)
        }
    }
}
