package org.fossify.commons.views

import android.content.Context
import android.util.AttributeSet
import android.widget.AutoCompleteTextView
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.applyFontToTextView

open class MyAutoCompleteTextView : AutoCompleteTextView {
    constructor(context: Context) : super(context) {
        init()
    }

    constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
        init()
    }

    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(context, attrs, defStyle) {
        init()
    }

    private fun init() {
        if (!isInEditMode) context.applyFontToTextView(this)
    }

    fun setColors(textColor: Int, accentColor: Int, backgroundColor: Int) {
        background?.mutate()?.applyColorFilter(accentColor)

        // requires android:textCursorDrawable="@null" in xml to color the cursor too
        setTextColor(textColor)
        // hint words that read at 4.5:1 (WCAG 2.2 AA) wherever the field sits, not a faded copy of the text
        try {
            org.plentysoftware.ui.PlentyUi.readableHintOnAll(this, backgroundColor)
        } catch (_: Exception) {
            setHintTextColor(textColor.adjustAlpha(0.6f))
        }
        setLinkTextColor(accentColor)
    }
}
