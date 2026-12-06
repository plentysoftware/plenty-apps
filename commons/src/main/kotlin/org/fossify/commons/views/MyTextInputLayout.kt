package org.fossify.commons.views

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import com.google.android.material.textfield.TextInputLayout
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.value
import org.fossify.commons.helpers.FontHelper

open class MyTextInputLayout : TextInputLayout {
    constructor(context: Context) : super(context) {
        applyCustomFont()
    }

    constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
        applyCustomFont()
    }

    constructor(context: Context, attrs: AttributeSet, defStyle: Int) : super(context, attrs, defStyle) {
        applyCustomFont()
    }

    private fun applyCustomFont() {
        if (isInEditMode) return
        val customTypeface = FontHelper.getTypeface(context)
        typeface = customTypeface
    }

    // we need to use reflection to make some colors work well
    fun setColors(textColor: Int, accentColor: Int, backgroundColor: Int) {
        try {
            editText!!.setTextColor(textColor)
            editText!!.backgroundTintList = ColorStateList.valueOf(accentColor)

            // hint words that read at 4.5:1 (WCAG 2.2 AA) on the page and on a card, not a faded copy of the text
            val readable = org.plentysoftware.ui.PlentyUi.readableHintColour(
                textColor, backgroundColor, context.getProperBackgroundColor(), org.plentysoftware.ui.PlentyUi.cardColor(context)
            )
            editText!!.setHintTextColor(readable)
            val hintColor = if (editText!!.value.isEmpty()) readable else textColor
            val defaultTextColor = TextInputLayout::class.java.getDeclaredField("defaultHintTextColor")
            defaultTextColor.isAccessible = true
            defaultTextColor.set(this, ColorStateList(arrayOf(intArrayOf(0)), intArrayOf(hintColor)))

            val focusedTextColor = TextInputLayout::class.java.getDeclaredField("focusedTextColor")
            focusedTextColor.isAccessible = true
            focusedTextColor.set(this, ColorStateList(arrayOf(intArrayOf(0)), intArrayOf(accentColor)))

            val defaultHintTextColor = readable
            val boxColorState = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_active),
                    intArrayOf(android.R.attr.state_focused)
                ),
                intArrayOf(
                    defaultHintTextColor,
                    accentColor
                )
            )

            setEndIconTintList(ColorStateList(arrayOf(intArrayOf(0)), intArrayOf(hintColor)))
            setBoxStrokeColorStateList(boxColorState)
            defaultTextColor.set(this, ColorStateList(arrayOf(intArrayOf(0)), intArrayOf(defaultHintTextColor)))
            setHelperTextColor(ColorStateList.valueOf(textColor))
        } catch (e: Exception) {
        }
    }
}
