package org.plentysoftware.ui

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.plentysoftware.theme.PlentyTheme
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

/**
 * The Plenty look for dialogs: a rounded card in the page's colours (no grey box), the main button filled with
 * the accent colour, Cancel and the other button outlined in the accent colour. Every button's text is checked to
 * read clearly on what's behind it. Call [style] once the dialog is showing, or build with [PlentyAlertBuilder] /
 * [showPlenty], which do it. Fossify's own dialogs (setupDialogStuff) come through here too.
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
        // One style for dialog buttons in every app: the main one filled with the accent, Cancel and the other one
        // outlined (accent edge and words, see-through). Never a solid black pill: that came from taking a
        // MaterialButton's background tint away (it falls back to the theme's dark fill).
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { filled(activity, it, PlentyTheme.buttonColor(activity)) }
        listOfNotNull(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), dialog.getButton(AlertDialog.BUTTON_NEUTRAL)).forEach {
            outlined(activity, it, accent)
        }
    }

    private fun filled(activity: Activity, button: Button, accent: Int) {
        val ink = PlentyTheme.onColor(accent)
        val ripple = ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x33000000)
        paint(button, RippleDrawable(ripple, PlentyUi.rounded(activity, accent, 20), null))
        button.setTextColor(ink)
        shape(activity, button)
    }

    private fun outlined(activity: Activity, button: Button, accent: Int) {
        val ripple = ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x33000000)
        val edge = PlentyUi.rounded(activity, Color.TRANSPARENT, 20).apply { setStroke(PlentyUi.dp(activity, 1).coerceAtLeast(2), accent) }
        paint(button, RippleDrawable(ripple, edge, PlentyUi.rounded(activity, Color.WHITE, 20)))
        button.setTextColor(accent)
        shape(activity, button)
    }

    /**
     * Gives [button] our own background, drawn exactly as made. MaterialButton (and AppCompat's tint helper) tint a
     * background from the theme: taking the tint away (null) let the theme's dark fill through. A tint that keeps
     * what's underneath (DST) leaves ours alone whatever the theme or button kind.
     */
    private fun paint(button: Button, background: android.graphics.drawable.Drawable) {
        button.background = background
        ViewCompat.setBackgroundTintList(button, ColorStateList.valueOf(Color.WHITE))
        ViewCompat.setBackgroundTintMode(button, PorterDuff.Mode.DST)
        if (button is MaterialButton) button.elevation = 0f
        button.stateListAnimator = null
    }

    /** What both kinds share: words as written, bold, room inside, at least 48dp tall, a gap between buttons. */
    private fun shape(activity: Activity, button: Button) {
        val pad = PlentyUi.dp(activity, 18)
        button.isAllCaps = false
        button.setTypeface(button.typeface, Typeface.BOLD)
        button.setPadding(pad, button.paddingTop, pad, button.paddingBottom)
        button.minHeight = PlentyUi.dp(activity, if (PlentyTheme.bigTouch(activity)) 56 else 48)
        button.minimumHeight = button.minHeight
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
    if (!note.isNullOrEmpty()) list.addView(words(note, 13f, PlentyTheme.readableHint(text, card)).apply { setPadding(0, dp(12), 0, 0) })
    val scroll = android.widget.ScrollView(activity).apply { addView(list) }
    val builder = AlertDialog.Builder(activity).setTitle(title).setView(scroll).setPositiveButton(yes) { _, _ -> onYes() }
    if (no != null) builder.setNegativeButton(no) { _, _ -> onNo() }
    return builder.showPlenty(activity)
}

/**
 * One choice in [choose]: what the row says, a line under it, whether it's the dangerous one (red), and what it does.
 * [icon] (optional) puts a small icon tile at the start of the row.
 */
class PlentyChoice(val label: String, val info: String? = null, val danger: Boolean = false, val onPick: () -> Unit) {
    var icon: Int? = null
        private set

    constructor(label: String, info: String?, danger: Boolean, icon: Int?, onPick: () -> Unit) : this(label, info, danger, onPick) {
        this.icon = icon
    }
}

/**
 * A choice between a few things, in the same look as a Settings page: one row each (an optional icon, the name and a
 * line under it), a thin line between rows, a tick in the accent colour on [picked] (the index of the one that's set
 * now, or -1), the dangerous one in red, and Cancel at the bottom. Picking a row closes the dialog and runs it.
 */
fun PlentyDialogs.choose(activity: Activity, title: String, message: String?, choices: List<PlentyChoice>, picked: Int = -1): AlertDialog? =
    list(activity, title, message, PlentyListRows.fromChoices(choices, picked))

/**
 * A list of rows in the Settings look ([PlentyListItem]), with Cancel at the bottom: for pickers and for menus that
 * open as a dialog. [title] can be null for a plain menu. Picking a row closes the dialog and runs it.
 */
fun PlentyDialogs.list(activity: Activity, title: String?, message: String?, items: List<PlentyListItem>): AlertDialog? {
    if (activity.isFinishing || activity.isDestroyed) return null
    val dp = { v: Int -> PlentyUi.dp(activity, v) }
    var dialog: AlertDialog? = null
    val box = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(4))
    }
    if (!message.isNullOrEmpty()) box.addView(PlentyUi.text(activity, message, 0.95f).apply {
        setPadding(dp(24), 0, dp(24), dp(10))
    })
    box.addView(listRows(activity, items) { item ->
        dialog?.dismiss()
        item.onPick()
    })
    val builder = AlertDialog.Builder(activity).setView(android.widget.ScrollView(activity).apply { addView(box) })
        .setNegativeButton(org.fossify.commons.R.string.cancel, null)
    if (!title.isNullOrEmpty()) builder.setTitle(title)
    dialog = builder.showPlenty(activity)
    return dialog
}

/**
 * The rows of [list] on their own (for a menu card, a sheet or a page): each row is a button for screen readers, the
 * ticked one reads as "selected". [onPick] gets the row tapped (the caller closes whatever holds the rows, then runs it).
 */
fun PlentyDialogs.listRows(activity: Activity, items: List<PlentyListItem>, onPick: (PlentyListItem) -> Unit): android.widget.LinearLayout {
    val dp = { v: Int -> PlentyUi.dp(activity, v) }
    val text = activity.getProperTextColor()
    val card = PlentyUi.cardColor(activity)
    val hc = PlentyTheme.highContrast(activity)
    val accent = PlentyTheme.readableAccent(PlentyTheme.buttonColor(activity), card, hc)
    val danger = PlentyTheme.readableAccent(0xFFC62828.toInt(), card, true)
    val secondary = PlentyTheme.readableHint(text, card)
    val anyIcon = items.any { it.icon != null }
    val box = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
    items.forEachIndexed { i, item ->
        if (i > 0) box.addView(android.view.View(activity).apply {
            setBackgroundColor(PlentyTheme.mix(text, card, if (hc) 0.6f else 0.88f))
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                marginStart = dp(PlentyListRows.dividerStartDp(anyIcon))
                marginEnd = dp(24)
            }
        })
        val ink = if (item.danger) danger else text
        val row = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            minimumHeight = dp(PlentyListRows.minHeightDp(PlentyTheme.bigTouch(activity)))
            setPadding(dp(24), dp(8), dp(20), dp(8))
            if (!item.enabled) alpha = 0.5f
        }
        item.icon?.let { icon ->
            row.addView(android.widget.FrameLayout(activity).apply {
                background = PlentyUi.rounded(activity, PlentyTheme.mix(card, if (item.danger) danger else accent, if (PlentyTheme.isDark(activity)) 0.28f else 0.16f), 12)
                addView(android.widget.ImageView(activity).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(if (item.danger) danger else accent)
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, android.widget.FrameLayout.LayoutParams(dp(20), dp(20), android.view.Gravity.CENTER))
            }, android.widget.LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
        }
        if (item.icon == null && anyIcon) row.addView(android.view.View(activity), android.widget.LinearLayout.LayoutParams(dp(48), dp(1)))
        row.addView(android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(PlentyUi.text(activity, item.label, 1f, color = ink, bold = item.picked || item.danger))
            if (!item.value.isNullOrBlank()) addView(PlentyUi.text(activity, item.value, 0.85f, color = secondary).apply {
                setPadding(0, dp(2), 0, 0)
            })
        }, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // the tick's column is always there, so names don't shift when the tick moves
        row.addView(android.widget.ImageView(activity).apply {
            setImageResource(org.fossify.commons.R.drawable.ic_check_vector)
            imageTintList = ColorStateList.valueOf(accent)
            visibility = if (item.picked) android.view.View.VISIBLE else android.view.View.INVISIBLE
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, android.widget.LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(12) })
        row.contentDescription = PlentyListRows.description(item)
        row.isEnabled = item.enabled
        androidx.core.view.ViewCompat.setAccessibilityDelegate(row, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: android.view.View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                if (item.picked) info.stateDescription = activity.getString(org.fossify.commons.R.string.plenty_selected)
            }
        })
        row.isClickable = true
        row.isFocusable = true
        val ripple = android.util.TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        row.foreground = activity.getDrawable(ripple.resourceId)
        if (item.enabled) row.setOnClickListener { onPick(item) }
        box.addView(row)
    }
    return box
}

/**
 * Asks for a line of text (a name, a passphrase, an address) in the Plenty look. [inputType]: the keyboard to show
 * (`InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL` for a rate, `TYPE_TEXT_VARIATION_URI` for an
 * address); null: text, or a password with [password]. [onField] gets the field as soon as it's made, for anything
 * more (a filter, a length limit), so apps don't have to look for it in the dialog afterwards.
 */
fun PlentyDialogs.ask(
    activity: Activity, title: String, hint: String, initial: String = "", password: Boolean = false, note: String? = null,
    yes: String = activity.getString(org.fossify.commons.R.string.ok), inputType: Int? = null,
    onField: ((android.widget.EditText) -> Unit)? = null, onYes: (String) -> Unit,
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
        setHintTextColor(PlentyTheme.readableHint(activity.getProperTextColor(), PlentyUi.cardColor(activity)))
        this.inputType = inputType ?: if (password) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        else android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        // sideways, the keyboard leaves the dialog in view (no full-screen typing box)
        imeOptions = imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        if (!password && inputType == null) PlentyUi.wrapField(this)
        onField?.invoke(this)
    }
    val box = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(dp(24), dp(4), dp(24), 0)
        addView(field)
        if (!note.isNullOrEmpty()) addView(android.widget.TextView(activity).apply {
            text = note
            textSize = 13f
            setTextColor(PlentyTheme.readableHint(activity.getProperTextColor(), PlentyUi.cardColor(activity)))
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

/**
 * A MaterialAlertDialogBuilder that gives every dialog it makes the Plenty look ([PlentyDialogs.style]) when it
 * appears, however it's shown (`show()`, `create().show()`, Fossify's setupDialogStuff). Use it instead of
 * AlertDialog.Builder / MaterialAlertDialogBuilder in app code, so old-style popups match the rest.
 * (A dialog's own setOnShowListener replaces this one: call [PlentyDialogs.style] in it yourself.)
 */
open class PlentyAlertBuilder(private val activity: Activity) : MaterialAlertDialogBuilder(activity) {
    override fun create(): AlertDialog {
        val dialog = super.create()
        dialog.setOnShowListener {
            PlentyDialogs.style(activity, dialog)
        }
        return dialog
    }
}
