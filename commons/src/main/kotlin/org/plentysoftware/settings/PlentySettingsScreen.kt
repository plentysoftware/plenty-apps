package org.plentysoftware.settings

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.EditText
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
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.choose
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.databinding.PlentyActivitySettingsBinding
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getBottomNavigationBackgroundColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.NavigationIcon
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
    private var query = ""
    private lateinit var top: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var search: EditText

    fun onCreate() {
        // before anything reads the intent: an outside app's page or extras are dropped (see [isFromInside])
        if (!isFromInside(activity)) dropOutsideExtras(activity)
        binding = PlentyActivitySettingsBinding.inflate(activity.layoutInflater)
        activity.setContentView(binding.root)
        // The search bar stays put while the rows under it are redrawn, so typing never loses its place.
        top = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        search = searchBar()
        binding.plentySettingsHolder.addView(top)
        binding.plentySettingsHolder.addView(search)
        binding.plentySettingsHolder.addView(content)
        // the last rows clear of the navigation bar and a tablet's taskbar (taps on them landed on the taskbar)
        activity.setupEdgeToEdge()
        org.plentysoftware.ui.PlentyUi.padForBottomBar(binding.plentySettingsScroll, null, extraDp = 8)
        activity.setupMaterialScrollListener(binding.plentySettingsScroll, binding.plentySettingsAppbar)
    }

    fun onResume() {
        // Only the app itself may open a page other than the main one: Android's "app settings" link and every other
        // app land on the main page, whatever they asked for (see [isFromInside]).
        if (!isFromInside(activity)) dropOutsideExtras(activity)
        pageId = activity.intent.getStringExtra(EXTRA_PAGE) ?: MAIN
        // the main page first, always: the shared pages it opens use what the app gave it (SharedPages.main)
        val main = pages(MAIN)
        page = (if (pageId == MAIN) main else pages(pageId)) ?: main ?: return
        // every app's main page has the same sections in the same order (SharedPages.main): a debug build that drifted
        // stops here, so the screen checks catch it before a release does
        if (pageId == MAIN && page.shape != SharedPages.MAIN_SHAPE && (activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 && isAppSettings()) {
            // (only the app's settings screen, the one Android opens for "app settings": other screens drawn this way,
            // like Plenty Connect's Run the server, have main pages of their own)
            throw IllegalStateException("The main settings page must be made with SharedPages.main, so every Plenty app's settings are in the same order.")
        }
        // The page's name is in the big title (main page) or the header card (other pages), Restock style.
        binding.plentySettingsToolbar.title = ""
        activity.setupTopAppBar(binding.plentySettingsAppbar, NavigationIcon.Arrow)
        draw()
    }

    /**
     * Whether this is the app's settings screen: the one that answers Android's "app settings" (APPLICATION_PREFERENCES),
     * itself or through an activity-alias (then the alias's [android.content.pm.ActivityInfo.targetActivity] is it).
     */
    private fun isAppSettings(): Boolean = try {
        val i = Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(activity.packageName)
        activity.packageManager.queryIntentActivities(i, 0).any { (it.activityInfo.targetActivity ?: it.activityInfo.name) == activity.javaClass.name }
    } catch (_: Exception) {
        false
    }

    /** Redraws the page (after a setting changed something else on it). */
    fun draw() {
        // build the page again: what it shows may have changed (a link added, an account joined...)
        pages(pageId)?.let { page = it }
        binding.root.setBackgroundColor(activity.getProperBackgroundColor())
        top.removeAllViews()
        top.addView(if (pageId == MAIN) bigTitle() else headerCard())
        styleSearch()
        content.removeAllViews()
        if (query.isNotBlank()) {
            drawResults()
            return
        }
        plain = page.shape == SharedPages.MAIN_SHAPE
        page.sections.forEach { section ->
            val rows = section.rows.filter { it.visible() }
            if (rows.isEmpty()) {
                return@forEach
            }
            // a card without a label still stands apart from the one above it
            if (section.label != null) content.addView(label(section.label)) else if (content.childCount > 0) content.addView(gap())
            content.addView(card(rows))
        }
        plain = false
    }

    /** Drawing the main page: rows show no summary, no status and no ⓘ (the same in every app); a choice keeps its value. */
    private var plain = false

    private fun gap() = View(activity).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PlentyTheme.space(activity, 14))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Every page reachable from the main one, each once, in the order they're found. */
    private fun allPages(): List<SettingsPage> {
        val found = LinkedHashMap<String, SettingsPage>()
        val queue = ArrayDeque(listOf(MAIN))
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (id in found) continue
            val p = (if (id == pageId) page else pages(id)) ?: continue
            found[id] = p
            p.sections.flatMap { it.rows }.filterIsInstance<SettingsRow.Page>().forEach { queue.add(it.pageId) }
        }
        return found.values.toList()
    }

    /** Searching looks through every page, not just this one, and shows matches under their page's name. */
    private fun drawResults() {
        val words = query.lowercase().split(" ").filter { it.isNotBlank() }
        fun matches(vararg texts: String?) = words.all { w -> texts.any { it?.lowercase()?.contains(w) == true } }
        var any = false
        allPages().forEach { p ->
            val rows = p.sections.flatMap { s -> s.rows.filter { r ->
                r !is SettingsRow.Custom && r !is SettingsRow.Note && r.visible() &&
                    matches(r.title, r.info, s.label, p.title)
            } }
            if (rows.isNotEmpty()) {
                any = true
                content.addView(label(p.title))
                content.addView(card(rows))
            }
        }
        if (!any) {
            content.addView(text(activity.getString(R.string.plenty_no_settings_found, query), textSize, textColor).apply {
                alpha = 0.75f
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(32), dp(16), dp(32))
            })
        }
    }

    // ------------------------------------------------------------------ pieces

    private val textColor get() = activity.getProperTextColor()
    /** Fills (icon tiles, switches): the accent as chosen. */
    private val accent get() = activity.getProperPrimaryColor()
    /** Text in the accent (section titles, chosen values): readable on the page. */
    private val accentText get() = PlentyTheme.textAccent(activity)
    private val cardColor get() = org.plentysoftware.ui.PlentyUi.cardColor(activity)
    /** Every row's value (Choice, Action, Page): the accent, made to read at 4.5:1 on the card (WCAG 2.2 AA). */
    private val valueColor get() = PlentyTheme.readableAccent(PlentyTheme.buttonColor(activity), cardColor, true)
    private val textSize get() = activity.getTextSize()
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    /** Sideways (a short screen): smaller titles and headers, so the settings get the height. */
    private val short get() = org.plentysoftware.ui.PlentyUi.isShort(activity)

    /** The main page: a big "Settings" title with the cog, Restock style. */
    private fun bigTitle(): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(if (short) 6 else 14))
        }
        row.addView(tile(R.drawable.ic_settings_cog_vector, if (short) 32 else 44))
        row.addView(text(page.title, textSize * (if (short) 1.4f else 2f), textColor, bold = true).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            setPadding(dp(14), 0, 0, 0)
        })
        return row
    }

    /** Every other page opens with a centred card: the page's icon, its name and what it's for. */
    private fun headerCard(): View {
        if (short) return headerRow()
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = org.plentysoftware.ui.PlentyUi.rounded(activity, cardColor, 22,
                stroke = if (PlentyTheme.isSimple(activity) || PlentyTheme.highContrast(activity)) PlentyTheme.mix(textColor, activity.getProperBackgroundColor(), 0.7f) else 0)
            setPadding(dp(20), dp(22), dp(20), dp(22))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
            isFocusable = true
            contentDescription = "${page.title}. ${page.description}"
        }
        card.addView(tile(page.icon, 60))
        card.addView(text(page.title, textSize * 1.35f, textColor, bold = true).apply {
            ViewCompat.setAccessibilityHeading(this, true)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
        })
        card.addView(text(page.description, textSize * 0.9f, textColor).apply {
            alpha = 0.8f
            gravity = Gravity.CENTER
        })
        return card
    }

    /** The header card on a short screen: icon beside the name and what it's for, in a slim row. */
    private fun headerRow(): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = org.plentysoftware.ui.PlentyUi.rounded(activity, cardColor, 18,
                stroke = if (PlentyTheme.isSimple(activity) || PlentyTheme.highContrast(activity)) PlentyTheme.mix(textColor, activity.getProperBackgroundColor(), 0.7f) else 0)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            isFocusable = true
            contentDescription = "${page.title}. ${page.description}"
        }
        row.addView(tile(page.icon, 36))
        val words = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        words.addView(text(page.title, textSize * 1.1f, textColor, bold = true).apply { ViewCompat.setAccessibilityHeading(this, true) })
        words.addView(text(page.description, textSize * 0.85f, textColor).apply {
            alpha = 0.8f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    /** An icon on a rounded tile in the accent colour (page rows and header cards). */
    private fun tile(icon: Int, size: Int) = ImageView(activity).apply {
        setImageResource(icon)
        background = org.plentysoftware.ui.PlentyUi.rounded(activity, accent, size / 4)
        imageTintList = ColorStateList.valueOf(PlentyTheme.onColor(accent))
        val pad = size / 5
        setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun searchBar() = EditText(activity).apply {
        hint = activity.getString(R.string.plenty_search_settings)
        setSingleLine()
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        org.plentysoftware.ui.PlentyUi.wrapField(this)
        contentDescription = activity.getString(R.string.plenty_search_settings)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                if (q != query) {
                    query = q
                    draw()
                }
            }
        })
    }

    private fun styleSearch() = search.apply {
        background = org.plentysoftware.ui.PlentyUi.rounded(activity, cardColor, 24,
            stroke = PlentyTheme.mix(textColor, activity.getProperBackgroundColor(), 0.8f))
        setTextColor(textColor)
        // the hint as soft as it can be while still reading at 4.5:1 on the box (the card colour), WCAG 2.2 AA
        setHintTextColor(PlentyTheme.readableHint(textColor, cardColor))
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        minHeight = dp(if (PlentyTheme.bigTouch(activity)) 56 else 48)
        val icon = activity.getDrawable(R.drawable.ic_search_vector)?.mutate()?.apply {
            setTint(PlentyTheme.readableHint(textColor, cardColor, needed = 3.0))
            setBounds(0, 0, dp(20), dp(20))
        }
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = dp(10)
        setPadding(dp(16), dp(10), dp(16), dp(10))
    }

    private fun label(value: String) = text(value, textSize * 0.9f, accentText, bold = true).apply {
        setPadding(dp(8), PlentyTheme.space(activity, 22), dp(8), PlentyTheme.space(activity, 8))
        ViewCompat.setAccessibilityHeading(this, true)
        contentDescription = value
    }

    private fun card(rows: List<SettingsRow>): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = org.plentysoftware.ui.PlentyUi.rounded(activity, cardColor, 20, stroke = if (PlentyTheme.isSimple(activity) || PlentyTheme.highContrast(activity)) PlentyTheme.mix(textColor, activity.getProperBackgroundColor(), 0.7f) else 0)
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
            minimumHeight = if (PlentyTheme.bigTouch(activity)) dp(64) else PlentyTheme.space(activity, 56)
            setPadding(dp(16), PlentyTheme.space(activity, 10), dp(8), PlentyTheme.space(activity, 10))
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

        val rowIcon = when (row) {
            is SettingsRow.Page -> row.icon
            is SettingsRow.Action -> row.icon
            else -> null
        }
        if (rowIcon != null) {
            line.addView(tile(rowIcon, 36).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(14)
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
        val titleView = text(row.title, textSize, titleColor).apply {
            // whole words only: a word that doesn't fit moves the value under the name instead (see [fitRow])
            breakStrategy = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY
            hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        }
        texts.addView(titleView)
        line.addView(texts)
        // Restock style: no descriptions under rows (the ⓘ has those). A row's current value sits on the right.
        val summary = when (row) {
            is SettingsRow.Page -> row.summary()
            is SettingsRow.Choice<*> -> choiceText(row)
            // only a short value (On, 3 lists...): longer words are what the ⓘ is for
            is SettingsRow.Action -> row.value()?.takeIf { it.length <= 32 || !row.tappable }
            else -> null
        }?.takeIf { (row !is SettingsRow.Page || it.length <= 32) && (!plain || row is SettingsRow.Choice<*>) }
        // Values, ⓘ and controls line up down the card: every row has the same columns on the right (value, then
        // the ⓘ column, empty when the row has none, then the control column: switch, chevron or colour), and every
        // value is in one colour (the accent, darkened or lightened until it reads at 4.5:1 on the card).
        var valueView: TextView? = null
        if (!summary.isNullOrEmpty()) {
            line.addView(text(summary, textSize * 0.85f, valueColor).apply {
                valueView = this
                // a plain value row may have a few more words (Waiting: update your server to 0.2.0)
                maxLines = if (row is SettingsRow.Action && !row.tappable) 2 else 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = (activity.resources.displayMetrics.widthPixels * 0.4).toInt()
                gravity = Gravity.END
                setPadding(dp(8), 0, dp(4), 0)
            })
        }

        // the main page has no ⓘ at all (the same in every app), so no ⓘ column there either
        if (!plain) {
            val info = row.info
            if (info != null) {
                line.addView(ImageButton(activity).apply {
                    setImageResource(R.drawable.plenty_ic_info)
                    imageTintList = ColorStateList.valueOf(PlentyTheme.readableHint(textColor, cardColor, needed = 3.0))
                    background = null
                    val ripple = TypedValue()
                    activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
                    setBackgroundResource(ripple.resourceId)
                    contentDescription = activity.getString(R.string.plenty_about_setting, row.title)
                    layoutParams = LinearLayout.LayoutParams(dp(INFO_SIZE), dp(INFO_SIZE))
                    setOnClickListener { showInfo(row.title, info) }
                })
            } else {
                line.addView(View(activity).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    layoutParams = LinearLayout.LayoutParams(dp(INFO_SIZE), dp(1))
                })
            }
        }
        // the control column: the same width on every row, so switches, chevrons and colours sit one above the other
        val control = FrameLayout(activity).apply {
            minimumWidth = dp(CONTROL_SIZE)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        fun inControl(v: View, w: Int, h: Int) = control.addView(v, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
        line.addView(control)

        when (row) {
            is SettingsRow.Toggle -> {
                val switch = MyMaterialSwitch(activity).apply {
                    isChecked = row.get()
                    isClickable = false
                    isFocusable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setColors(textColor, accent, activity.getProperBackgroundColor())
                }
                inControl(switch, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                clickable.setOnClickListener {
                    val value = !row.get()
                    row.set(value)
                    switch.isChecked = value
                    clickable.contentDescription = row.title
                    onChanged(row)
                }
                clickable.contentDescription = row.title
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
                inControl(View(activity).apply {
                    setBackgroundResource(R.drawable.plenty_round)
                    backgroundTintList = ColorStateList.valueOf(row.get())
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, dp(32), dp(32))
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
                inControl(chevron(), dp(24), dp(24))
                clickable.contentDescription = describe(row.title, summary)
                clickable.setOnClickListener { open(activity, activity.javaClass, row.pageId) }
            }

            is SettingsRow.Choice<*> -> {
                clickable.contentDescription = describe(row.title, summary)
                clickable.setOnClickListener { pickChoice(row) }
            }

            is SettingsRow.Action -> {
                clickable.contentDescription = describe(row.title, summary)
                if (row.tappable) {
                    clickable.setOnClickListener {
                        row.onClick(activity)
                        onChanged(row)
                        row.confirm?.let { confirmOnRow(clickable, texts, valueView, summary, it) }
                    }
                } else {
                    // just a value: no ripple, no tap, but a screen reader still reads it
                    clickable.foreground = null
                    clickable.isClickable = false
                    clickable.isFocusable = true
                }
            }

            else -> {}
        }

        clickable.addView(line)
        valueView?.let { v -> line.post { fitRow(titleView, v, texts) } }
        return clickable
    }

    /**
     * At large text sizes (or with a long value) a row's name and value don't both fit on one line: the name would
     * break in the middle of a word ("Temperatu-re") or the value would be cut off ("Two weeks bef…"). Then the
     * value goes under the name, in full, wrapping as it needs.
     */
    private fun fitRow(titleView: TextView, valueView: TextView, texts: LinearLayout) {
        if (valueView.parent === texts) return
        val title = titleView.text?.toString().orEmpty()
        val tl = titleView.layout ?: return
        val vl = valueView.layout ?: return
        val value = valueView.text?.toString().orEmpty()
        val cut = (0 until vl.lineCount).any { vl.getEllipsisCount(it) > 0 } || vl.getLineEnd(maxOf(0, vl.lineCount - 1)) < value.length
        if (!PlentyRowFit.breaksWord(title, (0 until tl.lineCount).map { tl.getLineEnd(it) }) && !cut) return
        (valueView.parent as? ViewGroup)?.removeView(valueView)
        valueView.maxWidth = Int.MAX_VALUE
        valueView.maxLines = 6
        valueView.ellipsize = null
        valueView.gravity = Gravity.START
        valueView.setPadding(0, dp(2), 0, 0)
        valueView.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        texts.addView(valueView, 1)
    }

    /**
     * Words on the row itself after a tap, said by a screen reader too, so every Android version shows something
     * (Android 13 and later also show their own clipboard popup, outside the app): "Copied" in place of the value for
     * a moment, and a line under the row's name ("Version copied") that stays until the page is drawn again.
     */
    private fun confirmOnRow(row: View, texts: LinearLayout, valueView: TextView?, value: String?, words: String) {
        row.announceForAccessibility(words)
        val line = texts.findViewWithTag<TextView>(CONFIRM_TAG) ?: text("", textSize * 0.8f, valueColor).apply {
            tag = CONFIRM_TAG
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            texts.addView(this)
        }
        line.text = words
        if (valueView == null) return
        valueView.text = words
        valueView.removeCallbacks(valueView.getTag(R.id.plenty_confirm_back) as? Runnable)
        val back = Runnable { valueView.text = value }
        valueView.setTag(R.id.plenty_confirm_back, back)
        valueView.postDelayed(back, 3_000)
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
    }

    private fun <T> choiceText(row: SettingsRow.Choice<T>): String? {
        val current = row.get()
        return row.options().firstOrNull { it.first == current }?.second
    }

    /** A choice opens the shared picker: Settings-style rows with a tick on the one that's set now, and Cancel. */
    @Suppress("UNCHECKED_CAST")
    private fun pickChoice(row: SettingsRow.Choice<*>) {
        val choice = row as SettingsRow.Choice<Any?>
        val options = choice.options()
        val checked = options.indexOfFirst { it.first == choice.get() }
        org.plentysoftware.ui.PlentyDialogs.choose(activity, row.title, null, options.map { option ->
            org.plentysoftware.ui.PlentyChoice(option.second) {
                choice.set(option.first)
                onChanged(row)
                draw()
            }
        }, picked = checked)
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

    /**
     * Opening settings from outside the app.
     *
     * Each app's settings activity answers Android's "app settings" link (APPLICATION_PREFERENCES), so it has to be
     * reachable from other apps. Deep pages (Plenty Connect's leave and rejoin, Reset all settings, Your data's
     * import) must not be: another app could open them over itself to trick someone into a tap. So:
     *
     *  - This screen only follows [EXTRA_PAGE] (and keeps the intent's other extras) when the intent came from inside
     *    the app: it names this activity's own class (an alias's name or an action means outside), there's no
     *    APPLICATION_PREFERENCES action, and either the activity isn't exported or the intent carries this run's
     *    private token (which [open] adds). Anything else opens the main page with the extras dropped.
     *  - Each app's manifest makes the settings activity private and gives Android an exported alias instead
     *    (Phase 2, every app):
     *
     * ```xml
     * <activity
     *     android:name=".activities.SettingsActivity"
     *     android:exported="false" />                       <!-- was true, with the intent-filter below -->
     * <activity-alias
     *     android:name=".activities.SettingsEntry"
     *     android:exported="true"
     *     android:label="@string/settings"
     *     android:targetActivity=".activities.SettingsActivity">
     *     <intent-filter>
     *         <action android:name="android.intent.action.APPLICATION_PREFERENCES" />
     *         <category android:name="android.intent.category.DEFAULT" />
     *     </intent-filter>
     * </activity-alias>
     * ```
     *
     *    (the alias must come after its target in the manifest). Inside the app nothing changes: [open] targets
     *    the class itself. The debug-build shape check still finds the screen through the alias's targetActivity.
     *  - Until an app's manifest has the alias, its activity is still exported and the token does the job (after
     *    Android restarts the app, a page reopened from history lands on the main page, which is harmless).
     */
    companion object {
        const val EXTRA_PAGE = "plenty_settings_page"
        /** The ⓘ column (a 48dp touch area, WCAG 2.5.8 asks 24) and the control column, in dp: the same on every row. */
        const val INFO_SIZE = 48
        const val CONTROL_SIZE = 56
        const val MAIN = "main"
        /** The line a row's tap leaves under its name ([SettingsRow.Action.confirm]). */
        const val CONFIRM_TAG = "plenty_confirm"

        fun open(activity: Activity, screen: Class<out Activity>, pageId: String) {
            activity.startActivity(org.plentysoftware.security.PlentyInside.mark(Intent(activity, screen).putExtra(EXTRA_PAGE, pageId)))
        }

        /** Whether [activity]'s intent came from inside the app (see the notes above). Apps can check this too. */
        fun isFromInside(activity: Activity): Boolean {
            val intent = activity.intent ?: return false
            if (intent.action == Intent.ACTION_APPLICATION_PREFERENCES) return false
            val component = intent.component ?: return false
            if (component.packageName != activity.packageName || component.className != activity.javaClass.name) return false
            if (org.plentysoftware.security.PlentyInside.isMarked(intent)) return true
            // not exported (the alias pattern): only the app itself can start it by its class
            return try {
                !activity.packageManager.getActivityInfo(component, 0).exported
            } catch (_: Exception) {
                false
            }
        }

        /** Forgets what an outside intent asked for: the main page, and no extras for anything else to read. */
        fun dropOutsideExtras(activity: Activity) {
            val intent = activity.intent ?: return
            try {
                intent.replaceExtras(null as android.os.Bundle?)
            } catch (_: Exception) {
                activity.intent = Intent(intent).apply { replaceExtras(android.os.Bundle()) }
            }
        }
    }
}
