package org.plentysoftware.ui

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import org.plentysoftware.theme.PlentyTheme
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

/**
 * The Plenty look for dialogs: a rounded card in the page's colours (no grey box), the main button filled with
 * the accent colour, the others in the accent colour as text. Every button's text is checked to read clearly
 * on what's behind it. Call [style] once the dialog is showing.
 */
object PlentyDialogs {
    fun style(activity: Activity, dialog: Dialog) {
        val page = activity.getProperBackgroundColor()
        val text = activity.getProperTextColor()
        val card = PlentyUi.cardColor(activity)
        val accent = PlentyTheme.readableAccent(activity.getProperPrimaryColor(), card, PlentyTheme.highContrast(activity))
        val edge = if (PlentyTheme.highContrast(activity) || PlentyTheme.isSimple(activity)) PlentyTheme.mix(text, page, 0.6f) else 0
        val inset = PlentyUi.dp(activity, 16)
        dialog.window?.setBackgroundDrawable(InsetDrawable(PlentyUi.rounded(activity, card, 28, stroke = edge), inset))
        // the title and words in the page's text colour on every dialog (the theme's own can be washed out)
        dialog.findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(text)
        dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(text)
        if (dialog !is AlertDialog) return
        // a list of choices (setItems / setSingleChoiceItems) in the page's text colour too: on some themes its rows
        // came out white on the white card, so the dialog looked empty
        dialog.listView?.let { list ->
            fun paint(v: android.view.View) {
                (v as? android.widget.TextView)?.setTextColor(text)
                (v as? android.view.ViewGroup)?.let { g -> for (i in 0 until g.childCount) paint(g.getChildAt(i)) }
            }
            for (i in 0 until list.childCount) paint(list.getChildAt(i))
            list.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: android.view.View?, child: android.view.View?) { child?.let { paint(it) } }
                override fun onChildViewRemoved(parent: android.view.View?, child: android.view.View?) {}
            })
        }
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        positive?.let { filled(activity, it, PlentyTheme.buttonColor(activity)) }
        listOfNotNull(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), dialog.getButton(AlertDialog.BUTTON_NEUTRAL)).forEach {
            it.setTextColor(accent)
            // a clear button with a ripple (with no background of its own, MaterialButton's theme fill showed through:
            // a black pill with dark green words in light mode)
            val ripple = (accent and 0x00FFFFFF) or 0x33000000
            it.background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(ripple), null, PlentyUi.rounded(activity, android.graphics.Color.WHITE, 20))
            it.backgroundTintList = null
            it.isAllCaps = false
            it.setTypeface(it.typeface, Typeface.BOLD)
        }
    }

    private fun filled(activity: Activity, button: Button, accent: Int) {
        val pad = PlentyUi.dp(activity, 18)
        button.background = PlentyUi.rounded(activity, accent, 20)
        button.backgroundTintList = ColorStateList.valueOf(accent)
        button.setTextColor(PlentyTheme.onColor(accent))
        button.isAllCaps = false
        button.setTypeface(button.typeface, Typeface.BOLD)
        button.setPadding(pad, button.paddingTop, pad, button.paddingBottom)
        (button.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.let {
            it.marginStart = PlentyUi.dp(activity, 8)
            button.layoutParams = it
        }
    }

    /** A plain message dialog in the Plenty look: title, words, a main button and an optional second one. */
    fun show(
        activity: Activity, title: String, message: String, yes: String, onYes: () -> Unit,
        no: String? = null, onNo: () -> Unit = {},
    ): AlertDialog? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val builder = AlertDialog.Builder(activity).setTitle(title).setMessage(message).setPositiveButton(yes) { _, _ -> onYes() }
        if (no != null) builder.setNegativeButton(no) { _, _ -> onNo() }
        val dialog = builder.create()
        dialog.setOnShowListener {
            style(activity, dialog)
            dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(activity.getProperTextColor())
            dialog.findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(activity.getProperTextColor())
        }
        dialog.show()
        return dialog
    }
}

/**
 * Numbered steps in the Plenty look: each step on its own line with an accent number badge, and an optional note
 * underneath. For anything you have to do outside the app (like Android's default-app settings).
 */
fun PlentyDialogs.steps(
    activity: Activity, title: String, intro: String?, steps: List<String>, note: String?,
    yes: String, onYes: () -> Unit, no: String? = null, onNo: () -> Unit = {},
): AlertDialog? {
    if (activity.isFinishing || activity.isDestroyed) return null
    val text = activity.getProperTextColor()
    val card = PlentyUi.cardColor(activity)
    val accent = PlentyTheme.readableAccent(activity.getProperPrimaryColor(), card, PlentyTheme.highContrast(activity))
    val dp = { v: Int -> PlentyUi.dp(activity, v) }
    val list = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(dp(24), dp(8), dp(24), dp(4))
    }
    fun words(t: String, size: Float, colour: Int) = android.widget.TextView(activity).apply {
        this.text = t
        textSize = size
        setTextColor(colour)
    }
    if (!intro.isNullOrEmpty()) list.addView(words(intro, 15f, text).apply { setPadding(0, 0, 0, dp(12)) })
    steps.forEachIndexed { i, step ->
        val row = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(words("${i + 1}", 14f, PlentyTheme.onColor(accent)).apply {
            gravity = android.view.Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            background = PlentyUi.rounded(activity, accent, 14)
            layoutParams = android.widget.LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(14) }
        })
        row.addView(words(step, 15f, text).apply {
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        list.addView(row)
    }
    if (!note.isNullOrEmpty()) list.addView(words(note, 13f, text).apply { alpha = 0.75f; setPadding(0, dp(12), 0, 0) })
    val scroll = android.widget.ScrollView(activity).apply { addView(list) }
    val builder = AlertDialog.Builder(activity).setTitle(title).setView(scroll).setPositiveButton(yes) { _, _ -> onYes() }
    if (no != null) builder.setNegativeButton(no) { _, _ -> onNo() }
    return builder.showPlenty(activity)
}

/** One choice in [choose]: what the button says, a line under it, whether it's the dangerous one, and what it does. */
class PlentyChoice(val label: String, val info: String? = null, val danger: Boolean = false, val onPick: () -> Unit)

/** A choice between a few things (each a big button with a line under it), and Cancel, in the Plenty look. */
fun PlentyDialogs.choose(activity: Activity, title: String, message: String?, choices: List<PlentyChoice>): AlertDialog? {
    if (activity.isFinishing || activity.isDestroyed) return null
    val text = activity.getProperTextColor()
    val card = PlentyUi.cardColor(activity)
    val accent = PlentyTheme.readableAccent(activity.getProperPrimaryColor(), card, PlentyTheme.highContrast(activity))
    val danger = PlentyTheme.readableAccent(0xFFC62828.toInt(), card, PlentyTheme.highContrast(activity))
    val dp = { v: Int -> PlentyUi.dp(activity, v) }
    var dialog: AlertDialog? = null
    val list = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(dp(24), dp(8), dp(24), dp(4))
    }
    if (!message.isNullOrEmpty()) list.addView(android.widget.TextView(activity).apply {
        this.text = message
        textSize = 15f
        setTextColor(text)
        setPadding(0, 0, 0, dp(12))
    })
    for (c in choices) {
        val colour = if (c.danger) danger else accent
        list.addView(android.widget.TextView(activity).apply {
            this.text = c.label
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(PlentyTheme.onColor(colour))
            background = PlentyUi.rounded(activity, colour, 24)
            minHeight = dp(52)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = listOfNotNull(c.label, c.info).joinToString(". ")
            setOnClickListener {
                dialog?.dismiss()
                c.onPick()
            }
            layoutParams = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
        })
        if (!c.info.isNullOrEmpty()) list.addView(android.widget.TextView(activity).apply {
            this.text = c.info
            textSize = 13f
            alpha = 0.75f
            setTextColor(text)
            setPadding(dp(4), dp(6), dp(4), dp(4))
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
    }
    val scroll = android.widget.ScrollView(activity).apply { addView(list) }
    dialog = AlertDialog.Builder(activity).setTitle(title).setView(scroll)
        .setNegativeButton(org.fossify.commons.R.string.cancel, null)
        .showPlenty(activity)
    return dialog
}

/** Asks for a line of text (a name, a passphrase, an address) in the Plenty look. */
fun PlentyDialogs.ask(
    activity: Activity, title: String, hint: String, initial: String = "", password: Boolean = false, note: String? = null,
    yes: String = activity.getString(org.fossify.commons.R.string.ok), onYes: (String) -> Unit,
): AlertDialog? {
    if (activity.isFinishing || activity.isDestroyed) return null
    val dp = { v: Int -> PlentyUi.dp(activity, v) }
    val field = android.widget.EditText(activity).apply {
        this.hint = hint
        contentDescription = hint
        setText(initial)
        setSelection(initial.length)
        setTextColor(activity.getProperTextColor())
        minHeight = dp(52)
        isSingleLine = true
        inputType = if (password) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
    val box = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(dp(24), dp(4), dp(24), 0)
        addView(field)
        if (!note.isNullOrEmpty()) addView(android.widget.TextView(activity).apply {
            text = note
            textSize = 13f
            alpha = 0.75f
            setTextColor(activity.getProperTextColor())
            setPadding(0, dp(8), 0, 0)
        })
    }
    return AlertDialog.Builder(activity).setTitle(title).setView(box)
        .setPositiveButton(yes) { _, _ -> field.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onYes) }
        .setNegativeButton(org.fossify.commons.R.string.cancel, null)
        .showPlenty(activity)
}

/** Shows a dialog built with AlertDialog.Builder in the Plenty look. */
fun AlertDialog.Builder.showPlenty(activity: Activity): AlertDialog {
    val dialog = create()
    dialog.setOnShowListener {
        PlentyDialogs.style(activity, dialog)
        val text = activity.getProperTextColor()
        dialog.findViewById<android.widget.TextView>(android.R.id.message)?.setTextColor(text)
        dialog.findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)?.setTextColor(text)
    }
    dialog.show()
    return dialog
}
