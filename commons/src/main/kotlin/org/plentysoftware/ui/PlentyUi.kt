package org.plentysoftware.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import org.plentysoftware.theme.PlentyTheme
import org.fossify.commons.R
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize

/**
 * The parts every Plenty app's main screens are built from, so they look and behave the same everywhere:
 * a coloured top bar with curved bottom corners (title, actions, search, and room for pinned contacts or
 * chips inside it), a bottom bar like Restock's, cards, and the + button. Colours and corners follow Make it
 * yours (Simple style: square and flat) and Accessibility.
 */
object PlentyUi {
    /** How long ago [at] was, in words: "just now" under a minute (not "0 minutes ago"), then "5 minutes ago"... */
    fun ago(context: android.content.Context, at: Long): CharSequence {
        val now = System.currentTimeMillis()
        return if (now - at in 0 until android.text.format.DateUtils.MINUTE_IN_MILLIS) context.getString(org.fossify.commons.R.string.plenty_just_now)
        else android.text.format.DateUtils.getRelativeTimeSpanString(at, now, android.text.format.DateUtils.MINUTE_IN_MILLIS)
    }

    fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    /**
     * A short screen: a phone turned sideways (under 480 dp tall). The bars, headers and titles shrink on one, so the
     * thing being looked at gets most of the height.
     */
    fun isShort(context: Context) = context.resources.configuration.screenHeightDp in 1 until 480

    /** A rounded rectangle in [color]; [top]/[bottom] say which corners are curved. */
    fun rounded(context: Context, color: Int, radiusDp: Int, top: Boolean = true, bottom: Boolean = true, stroke: Int = 0): GradientDrawable {
        val r = PlentyTheme.corner(context, radiusDp)
        return GradientDrawable().apply {
            setColor(color)
            cornerRadii = floatArrayOf(
                if (top) r else 0f, if (top) r else 0f, if (top) r else 0f, if (top) r else 0f,
                if (bottom) r else 0f, if (bottom) r else 0f, if (bottom) r else 0f, if (bottom) r else 0f,
            )
            if (stroke != 0) setStroke(dp(context, 1), stroke)
        }
    }

    /** The colour of a card on this page: a little lighter (dark) or white (light). */
    fun cardColor(context: Context): Int {
        val page = context.getProperBackgroundColor()
        return when {
            PlentyTheme.isSimple(context) -> page
            PlentyTheme.luminance(page) > 0.5 -> Color.WHITE
            page == Color.BLACK -> 0xFF15181E.toInt()
            else -> PlentyTheme.mix(page, Color.WHITE, 0.07f)
        }
    }

    /** Makes [view] a card: rounded, card colour, an outline in Simple and High contrast. */
    fun card(view: View, radiusDp: Int = 18) {
        val c = view.context
        val outline = if (PlentyTheme.isSimple(c) || PlentyTheme.highContrast(c)) PlentyTheme.mix(c.getProperTextColor(), c.getProperBackgroundColor(), 0.7f) else 0
        view.background = rounded(c, cardColor(c), radiusDp, stroke = outline)
        if (!PlentyTheme.isSimple(c) && PlentyTheme.luminance(c.getProperBackgroundColor()) > 0.5) view.elevation = dp(c, 1).toFloat()
    }

    /** A text view sized from the person's text size setting. */
    fun text(context: Context, value: CharSequence, scale: Float = 1f, color: Int = context.getProperTextColor(), bold: Boolean = false) = TextView(context).apply {
        text = value
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, context.getTextSize() * scale)
        if (bold || PlentyTheme.bold(context)) setTypeface(typeface, Typeface.BOLD)
        if (PlentyTheme.spacing(context)) {
            letterSpacing = 0.05f
            setLineSpacing(0f, 1.25f)
        }
    }

    /** A round icon button, 48 dp (56 with Bigger buttons). */
    fun iconButton(context: Context, icon: Int, description: String, tint: Int, onClick: (View) -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        contentDescription = description
        val size = dp(context, if (PlentyTheme.bigTouch(context)) 56 else 48)
        layoutParams = LinearLayout.LayoutParams(size, size)
        setBackgroundResource(android.R.attr.selectableItemBackgroundBorderless.let { a ->
            val tv = TypedValue()
            context.theme.resolveAttribute(a, tv, true)
            tv.resourceId
        })
        scaleType = ImageView.ScaleType.CENTER
        setOnClickListener(onClick)
    }

    /** The round avatar used for people: their photo, or their initials on a colour worked out from the name. */
    fun avatar(context: Context, name: String, photo: Bitmap?, sizeDp: Int, ring: Int = 0): View {
        val size = dp(context, sizeDp)
        return if (photo != null) {
            ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(size, size)
                setImageBitmap(photo)
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.GRAY); if (ring != 0) setStroke(dp(context, 2), ring) }
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        } else {
            val colour = AVATAR_COLOURS[Math.floorMod(name.hashCode(), AVATAR_COLOURS.size)]
            TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(size, size)
                gravity = Gravity.CENTER
                text = initials(name)
                setTextColor(PlentyTheme.onColor(colour))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.36f)
                setTypeface(typeface, Typeface.BOLD)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colour); if (ring != 0) setStroke(dp(context, 2), ring) }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
    }

    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it[0].isLetterOrDigit() }
        return when {
            words.isEmpty() -> "#"
            words.size == 1 -> words[0].take(1).uppercase()
            else -> (words.first().take(1) + words.last().take(1)).uppercase()
        }
    }

    private val AVATAR_COLOURS = listOf(0xFF2FBF71, 0xFF4C8DF6, 0xFFE5566B, 0xFFF2994A, 0xFF8B6CF2, 0xFF1FB5A8, 0xFFE3B341, 0xFF8A9A5B).map { it.toInt() }

    /** Places the + button: above the bottom bar (with room to breathe) and in from the edge. */
    fun placeFab(fab: View, bottomBar: View?) {
        val c = fab.context
        // with no bottom bar, clear of Android's own bars too (the gesture bar, a tablet's taskbar, a side nav bar)
        var insetBottom = 0
        var insetRight = 0
        val apply = {
            val lp = fab.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                lp.rightMargin = dp(c, 20) + (if (bottomBar == null) insetRight else 0)
                lp.bottomMargin = (bottomBar?.height ?: insetBottom) + dp(c, 20)
                fab.layoutParams = lp
            }
        }
        if (bottomBar == null) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(fab) { _, insets ->
                val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
                if (bars.bottom != insetBottom || bars.right != insetRight) {
                    insetBottom = bars.bottom
                    insetRight = bars.right
                    apply()
                }
                insets
            }
            apply()
            androidx.core.view.ViewCompat.requestApplyInsets(fab)
        } else {
            bottomBar.post { apply() }
        }
        bottomBar?.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom -> if (bottom - top != oldBottom - oldTop) apply() }
    }

    /**
     * Hint words in [field] that read at 4.5:1 (WCAG 2.2 AA) on [behind], the colour actually behind the field
     * (a card by default). Call after setting the field's text colour.
     */
    fun readableHint(field: TextView, behind: Int = cardColor(field.context)) {
        field.setHintTextColor(PlentyTheme.readableHint(field.currentTextColor, behind))
    }

    /**
     * A one-line search or name field whose words wrap instead of being cut off at the largest text sizes (the hint
     * "Search notes, folders and tags" at 200%): still one line to type (Enter searches, never a new line), shown on
     * up to [lines] lines. The keyboard never takes the whole screen sideways (no full-screen typing box).
     */
    fun wrapField(field: EditText, lines: Int = 3) {
        field.isSingleLine = true
        field.setHorizontallyScrolling(false)
        field.maxLines = lines
        field.imeOptions = field.imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
    }

    /**
     * Hint words for [text] that read at 4.5:1 on every one of [behinds] (a field that can sit on the page or on a
     * card, as Fossify's own fields do): worked out against the one closest to the text.
     */
    fun readableHintColour(text: Int, vararg behinds: Int): Int {
        val ink = text or 0xFF000000.toInt()
        val worst = behinds.minByOrNull { PlentyTheme.contrastRatio(ink, it or 0xFF000000.toInt()) } ?: return PlentyTheme.readableHint(ink, 0xFFFFFFFF.toInt())
        return PlentyTheme.readableHint(ink, worst)
    }

    /** [readableHint] for a field that can sit on the page or a card: readable on both (and on [also]). */
    fun readableHintOnAll(field: TextView, vararg also: Int) {
        val context = field.context
        field.setHintTextColor(readableHintColour(field.currentTextColor, context.getProperBackgroundColor(), cardColor(context), *also))
    }

    /**
     * Keeps the end of a list clear of what sits over it, so the last rows (and anything focused with a keyboard or
     * switch access, WCAG 2.4.11) are never hidden: with a [bar] (the bottom bar), its height; without one, Android's
     * navigation bar or a tablet's taskbar. Plus [extraDp] to breathe. The list scrolls behind them (clipToPadding off).
     * Call once, after the list has its own padding; it follows the bar's height and the insets as they change.
     */
    fun padForBottomBar(list: View, bar: View? = null, extraDp: Int = 16) {
        val base = (list.getTag(R.id.plenty_pad_base) as? Int) ?: list.paddingBottom.also { list.setTag(R.id.plenty_pad_base, it) }
        (list as? ViewGroup)?.clipToPadding = false
        val update = Runnable {
            val insets = ViewCompat.getRootWindowInsets(list)
            val bars = WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.tappableElement()
            // a tablet's taskbar counts even while it's tucked away (it comes back over the last row when touched),
            // and so do the system's own gesture areas at the bottom
            val system = maxOf(
                insets?.getInsets(bars)?.bottom ?: 0,
                insets?.getInsetsIgnoringVisibility(bars)?.bottom ?: 0,
                insets?.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())?.bottom ?: 0,
            )
            val under = if (bar != null && bar.visibility == View.VISIBLE && bar.height > 0) maxOf(bar.height, system) else system
            val want = base + under + dp(list.context, extraDp)
            if (list.paddingBottom != want) list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, want)
        }
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> list.post(update) }
        // insets arrive (or change, a taskbar shown or stashed) after the first layout: look again once attached
        list.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                list.post(update)
                list.postDelayed(update, 500)
            }

            override fun onViewDetachedFromWindow(v: View) {}
        })
        bar?.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom -> if (bottom - top != oldBottom - oldTop) list.post(update) }
        list.post(update)
    }

    fun hideKeyboard(view: View) {
        (view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/**
 * The top bar of a Plenty app's main screens: the title (and a line under it, like a date), action buttons
 * on the right (the settings cog sits here, not in the search bar), an optional rounded search field, and
 * [slot] for things that live inside the bar (pinned contacts, chips). Draws behind the status bar.
 */
@SuppressLint("ViewConstructor")
class PlentyTopBar(context: Context) : LinearLayout(context) {
    private val bar get() = PlentyTheme.shownBarColor(context)
    private val on get() = PlentyTheme.onColor(bar)
    private val titleRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val titles = LinearLayout(context).apply { orientation = VERTICAL }
    private val title = PlentyUi.text(context, "", 1.5f, bold = true)
    private val subtitle = PlentyUi.text(context, "", 0.85f).apply { visibility = GONE; alpha = 0.8f }
    private val actions = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private var searchBox: LinearLayout? = null
    var searchField: EditText? = null
        private set

    /** Room inside the bar, under the title and search: pinned contacts, chips. */
    val slot = FrameLayout(context)

    init {
        orientation = VERTICAL
        val p = PlentyUi.dp(context, 16)
        setPadding(p, 0, PlentyUi.dp(context, 6), PlentyUi.dp(context, 14))
        titles.addView(title)
        titles.addView(subtitle)
        titleRow.addView(titles, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(actions)
        titleRow.minimumHeight = PlentyUi.dp(context, if (PlentyUi.isShort(context)) 44 else 56)
        if (PlentyUi.isShort(context)) {
            // sideways: a slimmer bar, so the page gets the height
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, title.textSize * 0.8f)
            setPadding(paddingLeft, 0, paddingRight, PlentyUi.dp(context, 6))
        }
        addView(titleRow)
        addView(slot)
        ViewCompat.setAccessibilityHeading(title, true)
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
            v.setPadding(v.paddingLeft, top + PlentyUi.dp(context, if (PlentyUi.isShort(context)) 0 else 4), v.paddingRight, v.paddingBottom)
            insets
        }
        colour()
    }

    /** Paints the bar and everything on it from Make it yours. Call again from onResume. */
    fun colour() {
        background = PlentyUi.rounded(context, bar, 28, top = false)
        title.setTextColor(on)
        subtitle.setTextColor(on)
        for (i in 0 until actions.childCount) (actions.getChildAt(i) as? ImageButton)?.imageTintList = ColorStateList.valueOf(on)
        backButton?.imageTintList = ColorStateList.valueOf(on)
        val box = PlentyTheme.mix(bar, if (PlentyTheme.luminance(bar) > 0.4) Color.BLACK else Color.WHITE, 0.14f)
        // the words on the box in whichever of black or white reads better on the box itself (not the bar), and the
        // hint as soft as it can be while still reading at 4.5:1 on it (WCAG 2.2 AA), on every bar colour
        val onBox = PlentyTheme.onColor(box)
        searchBox?.background = PlentyUi.rounded(context, box, 24)
        searchField?.setTextColor(onBox)
        searchField?.setHintTextColor(PlentyTheme.readableHint(onBox, box))
        (searchBox?.getChildAt(0) as? ImageView)?.imageTintList = ColorStateList.valueOf(onBox)
        (searchBox?.getChildAt(2) as? ImageButton)?.imageTintList = ColorStateList.valueOf(onBox)
    }

    fun setTitle(text: CharSequence) {
        title.text = text
    }

    fun setSubtitle(text: CharSequence?) {
        subtitle.text = text
        subtitle.visibility = if (text.isNullOrEmpty()) GONE else VISIBLE
    }

    /** An icon button on the right of the title (settings, filter, sort). */
    fun addAction(icon: Int, description: String, onClick: (View) -> Unit): ImageButton =
        PlentyUi.iconButton(context, icon, description, on, onClick).also { actions.addView(it) }

    fun clearActions() = actions.removeAllViews()

    private var backButton: ImageButton? = null

    /** A back arrow before the title, for screens a step in (the recycle bin, a list). */
    fun showBack(onClick: () -> Unit) {
        if (backButton != null) return
        backButton = PlentyUi.iconButton(context, org.fossify.commons.R.drawable.ic_arrow_left_vector, context.getString(org.fossify.commons.R.string.back), on) { onClick() }
            .also { titleRow.addView(it, 0) }
    }

    /** The rounded search field inside the bar. [onText] gets every change; empty means search is cleared. */
    fun enableSearch(hint: String, onText: (String) -> Unit): EditText {
        val box = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(PlentyUi.dp(context, 14), 0, PlentyUi.dp(context, 4), 0)
            minimumHeight = PlentyUi.dp(context, 48)
        }
        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_search_vector)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val field = EditText(context).apply {
            this.hint = hint
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(TypedValue.COMPLEX_UNIT_PX, context.getTextSize())
            setPadding(PlentyUi.dp(context, 10), PlentyUi.dp(context, 6), 0, PlentyUi.dp(context, 6))
            contentDescription = hint
        }
        // the hint wraps at the largest text instead of being cut off, and sideways the keyboard leaves the app in view
        PlentyUi.wrapField(field)
        val clear = PlentyUi.iconButton(context, R.drawable.ic_cross_vector, context.getString(R.string.plenty_clear_search), on) {
            field.setText("")
            PlentyUi.hideKeyboard(field)
            field.clearFocus()
        }.apply { visibility = GONE }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clear.visibility = if (s.isNullOrEmpty()) GONE else VISIBLE
                onText(s?.toString().orEmpty())
            }
        })
        field.setOnEditorActionListener { v, _, _ ->
            PlentyUi.hideKeyboard(v)
            true
        }
        box.addView(icon)
        box.addView(field, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        box.addView(clear)
        addView(box, 1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = PlentyUi.dp(context, 4)
            rightMargin = PlentyUi.dp(context, 10)
            bottomMargin = PlentyUi.dp(context, 6)
        })
        searchBox = box
        searchField = field
        colour()
        return field
    }

    val isSearching get() = !searchField?.text.isNullOrEmpty()

    fun clearSearch() {
        searchField?.setText("")
        searchField?.clearFocus()
        searchField?.let { PlentyUi.hideKeyboard(it) }
    }

    /** Pill chips inside the bar (All, Pinned, folders...). Returns the row so the selection can change. */
    fun setChips(chips: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
        slot.removeAllViews()
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false }
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        chips.forEach { (id, label) ->
            val isOn = id == selected
            val chip = PlentyUi.text(context, label, 0.9f, color = if (isOn) PlentyTheme.onColor(context.getProperPrimaryColor()) else on, bold = isOn).apply {
                gravity = Gravity.CENTER
                // 48dp to tap (56 with Bigger buttons), WCAG 2.5.8 and Android's guideline
                minHeight = PlentyUi.dp(context, if (PlentyTheme.bigTouch(context)) 56 else 48)
                setPadding(PlentyUi.dp(context, 16), 0, PlentyUi.dp(context, 16), 0)
                background = PlentyUi.rounded(context, if (isOn) context.getProperPrimaryColor() else PlentyTheme.mix(bar, if (PlentyTheme.luminance(bar) > 0.4) Color.BLACK else Color.WHITE, 0.14f), 20)
                isSelected = isOn
                contentDescription = label
                ViewCompat.setAccessibilityDelegate(this, object : androidx.core.view.AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.RadioButton"
                        info.isCheckable = true
                        info.isChecked = isOn
                    }
                })
                setOnClickListener { onPick(id) }
            }
            row.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { rightMargin = PlentyUi.dp(context, 8) })
        }
        scroll.addView(row)
        slot.addView(scroll)
        slot.setPadding(0, PlentyUi.dp(context, 4), 0, 0)
    }
}

/**
 * The bottom bar, styled like Restock's: the bar colour with curved top corners, each tab an icon and a
 * label, the open tab on a pill in the accent colour. Sits above the phone's navigation bar.
 */
@SuppressLint("ViewConstructor")
class PlentyBottomBar(context: Context) : LinearLayout(context) {
    data class Tab(val id: String, val icon: Int, val label: String)

    private val tabs = ArrayList<Tab>()
    private val views = HashMap<String, LinearLayout>()
    private val badges = HashMap<String, TextView>()
    var selected: String? = null
        private set
    var onSelect: ((String) -> Unit)? = null
    var onReselect: ((String) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val pad = PlentyUi.dp(context, if (PlentyUi.isShort(context)) 3 else 8)
            v.setPadding(PlentyUi.dp(context, 8), pad, PlentyUi.dp(context, 8), bottom + pad)
            insets
        }
        setPadding(PlentyUi.dp(context, 8), PlentyUi.dp(context, 8), PlentyUi.dp(context, 8), PlentyUi.dp(context, 8))
    }

    fun setTabs(list: List<Tab>, select: String? = null) {
        tabs.clear()
        tabs.addAll(list)
        removeAllViews()
        views.clear()
        badges.clear()
        list.forEachIndexed { index, tab ->
            val holder = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                // sideways: icons only (the names are still read out), so the bar takes less height
                minimumHeight = PlentyUi.dp(context, (if (PlentyTheme.bigTouch(context)) 64 else 56) - (if (PlentyUi.isShort(context)) 14 else 0))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (selected == tab.id) onReselect?.invoke(tab.id) else {
                        select(tab.id)
                        onSelect?.invoke(tab.id)
                    }
                }
                ViewCompat.setAccessibilityDelegate(this, object : androidx.core.view.AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = "android.widget.Button"
                        info.isSelected = selected == tab.id
                        info.roleDescription = context.getString(R.string.plenty_tab)
                        info.contentDescription = context.getString(R.string.plenty_tab_n_of, tab.label, index + 1, list.size) +
                            (badges[tab.id]?.takeIf { it.visibility == VISIBLE }?.let { ", " + it.contentDescription } ?: "")
                    }
                })
            }
            val pill = FrameLayout(context).apply {
                setPadding(PlentyUi.dp(context, 18), PlentyUi.dp(context, 5), PlentyUi.dp(context, 18), PlentyUi.dp(context, 5))
            }
            val icon = ImageView(context).apply { setImageResource(tab.icon); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
            pill.addView(icon, FrameLayout.LayoutParams(PlentyUi.dp(context, 24), PlentyUi.dp(context, 24), Gravity.CENTER))
            val badge = PlentyUi.text(context, "", 0.6f, bold = true).apply {
                visibility = GONE
                gravity = Gravity.CENTER
                minWidth = PlentyUi.dp(context, 18)
                setPadding(PlentyUi.dp(context, 4), 0, PlentyUi.dp(context, 4), 0)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            pill.addView(badge, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, PlentyUi.dp(context, 18), Gravity.TOP or Gravity.END).apply { topMargin = -PlentyUi.dp(context, 2); rightMargin = PlentyUi.dp(context, 4) })
            val label = PlentyUi.text(context, tab.label, 0.72f).apply {
                gravity = Gravity.CENTER
                // at the largest text sizes a long name takes a second line rather than being cut short
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
                includeFontPadding = false
                setPadding(0, PlentyUi.dp(context, 4), 0, 0)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                if (PlentyUi.isShort(context)) visibility = GONE
            }
            // The pill and label are only as wide as they need to be and centred in the tab (a vertical
            // LinearLayout would otherwise stretch them, pushing the icon to the left).
            holder.addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
            holder.addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(holder, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            views[tab.id] = holder
            badges[tab.id] = badge
        }
        select(select ?: selected?.takeIf { s -> list.any { it.id == s } } ?: list.firstOrNull()?.id ?: return)
    }

    /** A count on a tab (missed calls, unread texts); 0 hides it. */
    fun setBadge(id: String, count: Int) {
        val b = badges[id] ?: return
        b.visibility = if (count > 0) VISIBLE else GONE
        b.text = if (count > 99) "99+" else count.toString()
        b.contentDescription = context.resources.getQuantityString(R.plurals.plenty_badge, count, count)
    }

    fun select(id: String) {
        selected = id
        colour()
    }

    /** Paints the bar from Make it yours. Call again from onResume. */
    fun colour() {
        val bar = PlentyTheme.shownBarColor(context)
        val on = PlentyTheme.onColor(bar)
        val accent = PlentyTheme.readableAccent(PlentyTheme.accentColor(context), bar, PlentyTheme.highContrast(context))
        background = PlentyUi.rounded(context, bar, 28, bottom = false)
        elevation = if (PlentyTheme.isSimple(context)) 0f else PlentyUi.dp(context, 8).toFloat()
        val labels = PlentyTheme.tabLabels(context)
        for ((id, holder) in views) {
            val isOn = id == selected
            val pill = holder.getChildAt(0) as FrameLayout
            val icon = pill.getChildAt(0) as ImageView
            val label = holder.getChildAt(1) as TextView
            pill.background = if (isOn) PlentyUi.rounded(context, accent, 16) else null
            icon.imageTintList = ColorStateList.valueOf(if (isOn) PlentyTheme.onColor(accent) else on)
            // the other tabs' names a little softer, but still 4.5:1 on the bar (a fade with alpha could drop below)
            label.setTextColor(if (isOn) on else PlentyTheme.readableHint(on, bar, softest = 0.2f))
            label.alpha = 1f
            label.setTypeface(Typeface.create(label.typeface, if (isOn || PlentyTheme.bold(context)) Typeface.BOLD else Typeface.NORMAL))
            label.visibility = if (labels == PlentyTheme.LABELS_SELECTED && !isOn) GONE else VISIBLE
            badges[id]?.background = PlentyUi.rounded(context, 0xFFE5484D.toInt(), 9)
            badges[id]?.setTextColor(Color.WHITE)
        }
    }
}

/** Pinned people: up to 8, in rows of 4, as round photos or initials with a first name under each. */
@SuppressLint("ViewConstructor")
class PlentyPins(context: Context, private val onBar: Boolean) : LinearLayout(context) {
    data class Pin(val key: String, val name: String, val photo: Bitmap?, val description: String = name)

    var onTap: ((Pin) -> Unit)? = null
    var onHold: ((Pin) -> Unit)? = null

    init {
        orientation = VERTICAL
    }

    /** Shows [pins]; with [addLabel], a "+" cell to pin someone else while there's room. */
    fun show(pins: List<Pin>, addLabel: String? = null, onAdd: (() -> Unit)? = null) {
        removeAllViews()
        val text = if (onBar) PlentyTheme.onColor(PlentyTheme.shownBarColor(context)) else context.getProperTextColor()
        val cells: List<Pin?> = pins.take(MAX) + (if (onAdd != null && pins.size < MAX) listOf(null) else emptyList())
        cells.chunked(4).forEach { rowPins ->
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            rowPins.forEach { maybe ->
                if (maybe == null) {
                    row.addView(addCell(text, addLabel ?: "+", onAdd!!), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    return@forEach
                }
                val pin: Pin = maybe
                val cell = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, PlentyUi.dp(context, 6), 0, PlentyUi.dp(context, 6))
                    isClickable = true
                    isFocusable = true
                    contentDescription = pin.description
                    background = PlentyUi.rounded(context, Color.TRANSPARENT, 16)
                    setOnClickListener { onTap?.invoke(pin) }
                    setOnLongClickListener {
                        onHold?.invoke(pin)
                        onHold != null
                    }
                }
                cell.addView(PlentyUi.avatar(context, pin.name, pin.photo, 52, ring = if (onBar) (text and 0x00FFFFFF) or 0x40000000 else 0))
                cell.addView(PlentyUi.text(context, pin.name.trim().substringBefore(' '), 0.78f, color = text).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(PlentyUi.dp(context, 2), PlentyUi.dp(context, 4), PlentyUi.dp(context, 2), 0)
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
                row.addView(cell, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(4 - rowPins.size) { row.addView(View(context), LayoutParams(0, 1, 1f)) }
            addView(row)
        }
        visibility = if (cells.isEmpty()) GONE else VISIBLE
    }

    private fun addCell(text: Int, label: String, onAdd: () -> Unit) = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, PlentyUi.dp(context, 6), 0, PlentyUi.dp(context, 6))
        isClickable = true
        isFocusable = true
        contentDescription = label
        setOnClickListener { onAdd() }
        val size = PlentyUi.dp(context, 52)
        addView(TextView(context).apply {
            this.text = "+"
            gravity = Gravity.CENTER
            setTextColor(text)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.45f)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT); setStroke(PlentyUi.dp(context, 2), (text and 0x00FFFFFF) or 0x80000000.toInt()) }
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(size, size))
        addView(PlentyUi.text(context, label, 0.78f, color = text).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            alpha = 0.85f
            setPadding(0, PlentyUi.dp(context, 4), 0, 0)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    companion object {
        /** Two rows of four. */
        const val MAX = 8
    }
}
