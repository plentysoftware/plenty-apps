package family.plenty.settings

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import family.plenty.theme.PlentyTheme
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.databinding.PlentyActivitySettingsBinding
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getBottomNavigationBackgroundColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.models.RadioItem
import org.fossify.commons.views.MyMaterialSwitch

/**
 * Draws a [SettingsPage] into Plenty's settings layout. Any activity can host it (so each app's settings
 * screen can be the app's own kind of activity): call [onCreate] from onCreate and [onResume] from onResume.
 *
 * Accessibility: every row is one focusable item that reads its name, its value or on/off state and what
 * it does; switches are announced as switches; the ⓘ buttons are separate, labelled "About <setting>";
 * page names are headings; rows are at least 56dp tall; text follows the app's text size.
 */
class PlentySettingsScreen(
    private val activity: BaseSimpleActivity,
    private val pages: (String) -> SettingsPage?,
    /** Called after any setting changes, e.g. to redraw colours. */
    private val onChanged: (SettingsRow) -> Unit = {},
) {
    lateinit var binding: PlentyActivitySettingsBinding
        private set
    private lateinit var page: SettingsPage
    private var pageId = MAIN

    fun onCreate() {
        binding = PlentyActivitySettingsBinding.inflate(activity.layoutInflater)
        activity.setContentView(binding.root)
        activity.setupEdgeToEdge(padBottomSystem = listOf(binding.plentySettingsScroll))
        activity.setupMaterialScrollListener(binding.plentySettingsScroll, binding.plentySettingsAppbar)
    }

    fun onResume() {
        pageId = activity.intent.getStringExtra(EXTRA_PAGE) ?: MAIN
        page = pages(pageId) ?: pages(MAIN) ?: return
        binding.plentySettingsToolbar.title = page.title
        activity.setupTopAppBar(binding.plentySettingsAppbar, NavigationIcon.Arrow)
        draw()
    }

    /** Redraws the page (after a setting changed something else on it). */
    fun draw() {
        // build the page again: what it shows may have changed (a link added, an account joined...)
        pages(pageId)?.let { page = it }
        val holder = binding.plentySettingsHolder
        holder.removeAllViews()
        binding.root.setBackgroundColor(activity.getProperBackgroundColor())
        holder.addView(headerCard())
        page.sections.forEach { section ->
            val rows = section.rows.filter { it.visible() }
            if (rows.isEmpty()) {
                return@forEach
            }
            section.label?.let { holder.addView(label(it)) }
            holder.addView(card(rows))
        }
    }

    // ------------------------------------------------------------------ pieces

    private val textColor get() = activity.getProperTextColor()
    private val accent get() = activity.getProperPrimaryColor()
    private val cardColor get() = family.plenty.ui.PlentyUi.cardColor(activity)
    private val textSize get() = activity.getTextSize()
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    private fun headerCard(): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = family.plenty.ui.PlentyUi.rounded(activity, PlentyTheme.shownBarColor(activity), 22)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            isFocusable = true
            contentDescription = "${page.title}. ${page.description}"
        }
        val onBar = PlentyTheme.onColor(PlentyTheme.shownBarColor(activity))
        val icon = ImageView(activity).apply {
            setImageResource(page.icon)
            setBackgroundResource(R.drawable.plenty_round)
            backgroundTintList = ColorStateList.valueOf(accent)
            imageTintList = ColorStateList.valueOf(PlentyTheme.onColor(accent))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) }
        }
        texts.addView(text(page.title, textSize * 1.25f, onBar, bold = true).apply {
            ViewCompat.setAccessibilityHeading(this, true)
        })
        texts.addView(text(page.description, textSize * 0.9f, onBar).apply { alpha = 0.85f })
        card.addView(icon)
        card.addView(texts)
        return card
    }

    private fun label(value: String) = text(value.uppercase(), textSize * 0.75f, textColor, bold = true).apply {
        letterSpacing = 0.06f
        alpha = 0.75f
        setPadding(dp(8), dp(20), dp(8), dp(8))
        ViewCompat.setAccessibilityHeading(this, true)
        contentDescription = value
    }

    private fun card(rows: List<SettingsRow>): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = family.plenty.ui.PlentyUi.rounded(activity, cardColor, 20, stroke = if (PlentyTheme.isSimple(activity) || PlentyTheme.highContrast(activity)) PlentyTheme.mix(textColor, activity.getProperBackgroundColor(), 0.7f) else 0)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(if (rows.isEmpty()) 0 else 4)
            }
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                card.addView(View(activity).apply {
                    setBackgroundColor(textColor)
                    alpha = 0.08f
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                        marginStart = dp(16)
                        marginEnd = dp(16)
                    }
                })
            }
            card.addView(row(row))
        }
        return card
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        setTextColor(color)
        if (bold || PlentyTheme.bold(activity)) setTypeface(typeface, Typeface.BOLD)
        if (PlentyTheme.spacing(activity)) {
            letterSpacing = 0.05f
            setLineSpacing(0f, 1.25f)
        }
    }

    private fun row(row: SettingsRow): View {
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (PlentyTheme.bigTouch(activity)) 64 else 56)
            setPadding(dp(16), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        if (row is SettingsRow.Custom) return row.build(activity)

        if (row is SettingsRow.Note) {
            line.addView(text(row.title, textSize * 0.85f, textColor).apply { alpha = 0.8f })
            line.setPadding(dp(16), dp(14), dp(16), dp(14))
            return line
        }

        val clickable = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val ripple = TypedValue()
            activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            foreground = activity.getDrawable(ripple.resourceId)
            isClickable = true
            isFocusable = true
        }

        if (row is SettingsRow.Page) {
            line.addView(ImageView(activity).apply {
                setImageResource(row.icon)
                imageTintList = ColorStateList.valueOf(accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) }
            })
        }

        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleColor = if (row is SettingsRow.Action && row.danger) {
            PlentyTheme.readableAccent(activity.getColor(R.color.md_red_700), activity.getProperBackgroundColor(), true)
        } else {
            textColor
        }
        texts.addView(text(row.title, textSize, titleColor))
        val summary = when (row) {
            is SettingsRow.Page -> row.summary()
            is SettingsRow.Toggle -> row.summary()
            is SettingsRow.Choice<*> -> choiceText(row)
            is SettingsRow.Action -> row.value()
            else -> null
        }
        if (!summary.isNullOrEmpty()) {
            texts.addView(text(summary, textSize * 0.82f, if (row is SettingsRow.Choice<*>) accent else textColor).apply {
                if (row !is SettingsRow.Choice<*>) alpha = 0.75f
            })
        }
        line.addView(texts)

        row.info?.let { info ->
            line.addView(ImageButton(activity).apply {
                setImageResource(R.drawable.plenty_ic_info)
                imageTintList = ColorStateList.valueOf(textColor)
                alpha = 0.7f
                background = null
                contentDescription = activity.getString(R.string.plenty_about_setting, row.title)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener { showInfo(row.title, info) }
            })
        }

        when (row) {
            is SettingsRow.Toggle -> {
                val switch = MyMaterialSwitch(activity).apply {
                    isChecked = row.get()
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setColors(textColor, accent, activity.getProperBackgroundColor())
                }
                line.addView(switch)
                clickable.setOnClickListener {
                    val value = !row.get()
                    row.set(value)
                    switch.isChecked = value
                    clickable.contentDescription = describe(row.title, summary)
                    onChanged(row)
                }
                clickable.contentDescription = describe(row.title, summary)
                ViewCompat.setAccessibilityDelegate(clickable, object : AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = android.widget.Switch::class.java.name
                        info.isCheckable = true
                        info.isChecked = row.get()
                    }
                })
            }

            is SettingsRow.Colour -> {
                line.addView(View(activity).apply {
                    setBackgroundResource(R.drawable.plenty_round)
                    backgroundTintList = ColorStateList.valueOf(row.get())
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(8) }
                })
                clickable.contentDescription = "${row.title}, ${ColourDialog.describe(activity, row.get())}"
                clickable.setOnClickListener {
                    ColourDialog(activity, row.title, row.palette, row.get()) { colour ->
                        row.set(colour)
                        onChanged(row)
                        draw()
                    }
                }
            }

            is SettingsRow.Page -> {
                line.addView(chevron())
                clickable.contentDescription = describe(row.title, summary)
                clickable.setOnClickListener { open(activity, activity.javaClass, row.pageId) }
            }

            is SettingsRow.Choice<*> -> {
                clickable.contentDescription = describe(row.title, summary)
                clickable.setOnClickListener { pickChoice(row) }
            }

            is SettingsRow.Action -> {
                clickable.contentDescription = describe(row.title, summary)
                clickable.setOnClickListener {
                    row.onClick(activity)
                    onChanged(row)
                }
            }

            else -> {}
        }

        clickable.addView(line)
        return clickable
    }

    private fun describe(title: String, summary: String?): String {
        val parts = mutableListOf(title)
        if (!summary.isNullOrEmpty()) parts.add(summary)
        return parts.joinToString(", ")
    }

    private fun chevron() = ImageView(activity).apply {
        setImageResource(R.drawable.ic_chevron_right_vector)
        imageTintList = ColorStateList.valueOf(textColor)
        alpha = 0.5f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(8) }
    }

    private fun <T> choiceText(row: SettingsRow.Choice<T>): String? {
        val current = row.get()
        return row.options().firstOrNull { it.first == current }?.second
    }

    @Suppress("UNCHECKED_CAST")
    private fun pickChoice(row: SettingsRow.Choice<*>) {
        val choice = row as SettingsRow.Choice<Any?>
        val options = choice.options()
        val items = ArrayList(options.mapIndexed { index, option -> RadioItem(index, option.second) })
        val checked = options.indexOfFirst { it.first == choice.get() }
        RadioGroupDialog(activity, items, checked) { picked ->
            choice.set(options[picked as Int].first)
            onChanged(row)
            draw()
        }
    }

    private fun showInfo(title: String, info: String) {
        val view = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        view.addView(text(info, textSize, textColor))
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.plenty_got_it, null)
            .apply { activity.setupDialogStuff(view, this, titleText = title) }
    }

    companion object {
        const val EXTRA_PAGE = "plenty_settings_page"
        const val MAIN = "main"

        fun open(activity: Activity, screen: Class<out Activity>, pageId: String) {
            activity.startActivity(Intent(activity, screen).putExtra(EXTRA_PAGE, pageId))
        }
    }
}
