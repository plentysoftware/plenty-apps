package org.plentysoftware.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import org.plentysoftware.theme.PlentyIcons
import org.plentysoftware.theme.PlentyRegion
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.PlentyUi
import org.plentysoftware.ui.showPlenty
import org.plentysoftware.ui.choose
import org.fossify.commons.R
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL
import org.fossify.commons.helpers.DATE_FORMAT_EIGHT
import org.fossify.commons.helpers.DATE_FORMAT_FIVE
import org.fossify.commons.helpers.DATE_FORMAT_FOUR
import org.fossify.commons.helpers.DATE_FORMAT_ONE
import org.fossify.commons.helpers.DATE_FORMAT_SIX
import org.fossify.commons.helpers.DATE_FORMAT_THREE
import org.fossify.commons.helpers.DATE_FORMAT_TWO
import org.fossify.commons.helpers.PROTECTION_FINGERPRINT
import org.fossify.commons.helpers.SHOW_ALL_TABS
import org.fossify.commons.dialogs.SecurityDialog
import org.fossify.commons.dialogs.ConfirmationDialog

/** Settings pages every Plenty app has, worded and laid out the same everywhere (Restock's wording). */
object SharedPages {
    const val MAKE_IT_YOURS = "make_it_yours"
    const val ACCESSIBILITY = "accessibility"
    const val PRIVACY = "privacy"
    const val LANGUAGE = "language"

    /** Set by apps that sync with Home Assistant: Make it yours then offers the Home Assistant colour. */
    var usesHomeAssistant = false

    /** Set by apps that show distances or temperatures (Plenty Maps): Language and region then offers Units. */
    var usesUnits = false
    const val ADVANCED = "advanced"
    /** Your data: moving it (a folder, another app, a phone nearby) and the app's own import and export. */
    const val YOUR_DATA = "your_data"

    private fun s(c: Context, id: Int) = c.getString(id)
    private fun s(c: Context, id: Int, vararg args: Any) = c.getString(id, *args)

    fun makeItYours(context: Context) = SettingsPage(
        id = MAKE_IT_YOURS,
        title = s(context, R.string.plenty_make_it_yours),
        icon = R.drawable.plenty_ic_palette,
        description = s(context, R.string.plenty_make_it_yours_desc),
        sections = listOf(
            SettingsSection(null, listOf(SettingsRow.Custom(s(context, R.string.plenty_preview)) { a -> preview(a) })),
            SettingsSection(
                null, listOf(
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_theme),
                        info = s(context, R.string.plenty_theme_info),
                        options = {
                            listOf(
                                PlentyTheme.FOLLOW_PHONE to s(context, R.string.plenty_theme_follow),
                                PlentyTheme.LIGHT to s(context, R.string.plenty_theme_light),
                                PlentyTheme.DARK to s(context, R.string.plenty_theme_dark),
                            )
                        },
                        get = { PlentyTheme.themeMode(context).let { if (it == PlentyTheme.BLACK) PlentyTheme.DARK else it } },
                        set = { PlentyTheme.setThemeMode(context, it) },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_style),
                        info = s(context, R.string.plenty_style_info),
                        options = { listOf(PlentyTheme.STYLE_PLENTY to s(context, R.string.plenty_style_plenty), PlentyTheme.STYLE_SIMPLE to s(context, R.string.plenty_style_simple)) },
                        get = { PlentyTheme.style(context) },
                        set = { PlentyTheme.setStyle(context, it) },
                    ),
                    SettingsRow.Toggle(
                        title = s(context, R.string.plenty_true_black),
                        info = s(context, R.string.plenty_true_black_info),
                        get = { PlentyTheme.trueBlack(context) },
                        set = { PlentyTheme.setTrueBlack(context, it) },
                        summary = { s(context, R.string.plenty_true_black_summary) },
                        visible = { !PlentyTheme.isSimple(context) },
                    ),
                    SettingsRow.Toggle(
                        title = s(context, R.string.plenty_band),
                        info = s(context, R.string.plenty_band_info),
                        get = { PlentyTheme.band(context) },
                        set = { PlentyTheme.setBand(context, it) },
                        summary = { s(context, R.string.plenty_band_summary) },
                        visible = { PlentyTheme.isSimple(context) },
                    ),
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_colours_label), listOf(
                    SettingsRow.Colour(
                        title = s(context, R.string.plenty_ha_colour),
                        info = s(context, R.string.plenty_ha_colour_info),
                        palette = listOf(PlentyTheme.HA_BLUE, 0xFF03A9F4.toInt(), 0xFF1E88E5.toInt(), 0xFF00897B.toInt(), 0xFF7E57C2.toInt(), 0xFFF4511E.toInt()),
                        get = { PlentyTheme.haColour(context) },
                        set = { PlentyTheme.setHaColour(context, it) },
                        visible = { usesHomeAssistant },
                    ),
                    SettingsRow.Toggle(
                        title = s(context, R.string.plenty_family_colours),
                        info = s(context, R.string.plenty_family_colours_info),
                        get = { PlentyTheme.familyColours(context) },
                        set = { PlentyTheme.setFamilyColours(context, it) },
                    ),
                    SettingsRow.Colour(
                        title = s(context, R.string.plenty_accent_colour),
                        info = s(context, R.string.plenty_accent_colour_info),
                        palette = PlentyTheme.ACCENT_COLORS,
                        get = { PlentyTheme.accentColor(context) },
                        set = { PlentyTheme.setAccentColor(context, it) },
                    ),
                    SettingsRow.Colour(
                        title = s(context, R.string.plenty_bar_colour),
                        info = s(context, R.string.plenty_bar_colour_info),
                        palette = PlentyTheme.BAR_COLORS,
                        get = { PlentyTheme.barColor(context) },
                        set = {
                            PlentyTheme.setBarColor(context, it)
                            PlentyIcons.apply(context)
                        },
                    ),
                    SettingsRow.Toggle(
                        title = s(context, R.string.plenty_icon_match),
                        info = s(context, R.string.plenty_icon_info),
                        get = { PlentyTheme.iconColour(context) == null },
                        set = { on ->
                            PlentyTheme.setIconColour(context, if (on) null else PlentyIcons.shown(context))
                            PlentyIcons.apply(context)
                        },
                        visible = { PlentyIcons.available(context) },
                    ),
                    SettingsRow.Colour(
                        title = s(context, R.string.plenty_icon_colour),
                        info = s(context, R.string.plenty_icon_info),
                        palette = PlentyTheme.BAR_COLORS,
                        get = { PlentyIcons.shown(context) },
                        set = {
                            PlentyTheme.setIconColour(context, PlentyIcons.nearest(it))
                            PlentyIcons.apply(context)
                        },
                        visible = { PlentyIcons.available(context) && PlentyTheme.iconColour(context) != null },
                    ),
                    SettingsRow.Action(
                        title = s(context, R.string.plenty_reset_colours),
                        visible = { PlentyTheme.coloursChanged(context) || PlentyTheme.iconColour(context) != null },
                    ) {
                        PlentyTheme.resetColours(context)
                        PlentyTheme.setIconColour(context, null)
                        PlentyIcons.apply(context)
                    },
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_layout_label), listOf(
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_roundness),
                        info = s(context, R.string.plenty_roundness_info),
                        options = {
                            listOf(
                                PlentyTheme.ROUND_SQUARE to s(context, R.string.plenty_round_square),
                                PlentyTheme.ROUND_SOFT to s(context, R.string.plenty_round_soft),
                                PlentyTheme.ROUND_NORMAL to s(context, R.string.plenty_round_normal),
                                PlentyTheme.ROUND_EXTRA to s(context, R.string.plenty_round_extra),
                            )
                        },
                        get = { PlentyTheme.roundness(context) },
                        set = { PlentyTheme.setRoundness(context, it) },
                        visible = { !PlentyTheme.isSimple(context) },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_density),
                        info = s(context, R.string.plenty_density_info),
                        options = {
                            listOf(
                                PlentyTheme.DENSITY_COMPACT to s(context, R.string.plenty_density_compact),
                                PlentyTheme.DENSITY_NORMAL to s(context, R.string.plenty_density_normal),
                                PlentyTheme.DENSITY_ROOMY to s(context, R.string.plenty_density_roomy),
                            )
                        },
                        get = { PlentyTheme.density(context) },
                        set = { PlentyTheme.setDensity(context, it) },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_tab_labels),
                        info = s(context, R.string.plenty_tab_labels_info),
                        options = { listOf(PlentyTheme.LABELS_ALWAYS to s(context, R.string.plenty_tab_labels_always), PlentyTheme.LABELS_SELECTED to s(context, R.string.plenty_tab_labels_selected)) },
                        get = { PlentyTheme.tabLabels(context) },
                        set = { PlentyTheme.setTabLabels(context, it) },
                    ),
                )
            ),
        )
    )

    /** A small picture of the app in the chosen colours: top bar, a card, a button, a switch, the bottom bar. */
    private fun preview(activity: Activity): View {
        val c = activity
        val bar = PlentyTheme.shownBarColor(c)
        val onBar = PlentyTheme.onColor(bar)
        val accent = c.getProperPrimaryColor()
        val holder = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(PlentyUi.dp(c, 12), PlentyUi.dp(c, 12), PlentyUi.dp(c, 12), PlentyUi.dp(c, 12))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val phone = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = PlentyUi.rounded(c, c.getProperBackgroundColor(), 18, stroke = PlentyTheme.mix(c.getProperTextColor(), c.getProperBackgroundColor(), 0.8f))
            clipToOutline = true
        }
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = PlentyUi.rounded(c, bar, 18, top = false)
            setPadding(PlentyUi.dp(c, 14), PlentyUi.dp(c, 12), PlentyUi.dp(c, 14), PlentyUi.dp(c, 12))
        }
        top.addView(PlentyUi.text(c, c.getString(R.string.plenty_preview_title), 1.1f, onBar, bold = true))
        top.addView(View(c).apply {
            background = PlentyUi.rounded(c, PlentyTheme.mix(bar, if (PlentyTheme.luminance(bar) > 0.4) Color.BLACK else Color.WHITE, 0.14f), 14)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, PlentyUi.dp(c, 28)).apply { topMargin = PlentyUi.dp(c, 8) })
        phone.addView(top)
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(PlentyUi.dp(c, 12), PlentyUi.dp(c, 10), PlentyUi.dp(c, 12), PlentyUi.dp(c, 10))
            PlentyUi.card(this, 14)
        }
        card.addView(PlentyUi.avatar(c, "Plenty", null, 32))
        card.addView(PlentyUi.text(c, c.getString(R.string.plenty_preview_card), 0.9f).apply { setPadding(PlentyUi.dp(c, 10), 0, 0, 0) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(PlentyUi.text(c, c.getString(R.string.plenty_preview_button), 0.8f, PlentyTheme.onColor(accent), bold = true).apply {
            background = PlentyUi.rounded(c, accent, 14)
            setPadding(PlentyUi.dp(c, 12), PlentyUi.dp(c, 6), PlentyUi.dp(c, 12), PlentyUi.dp(c, 6))
        })
        phone.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(PlentyUi.dp(c, 10), PlentyUi.dp(c, 10), PlentyUi.dp(c, 10), PlentyUi.dp(c, 10)) })
        val bottom = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = PlentyUi.rounded(c, bar, 18, bottom = false)
            setPadding(0, PlentyUi.dp(c, 8), 0, PlentyUi.dp(c, 8))
        }
        repeat(3) { i ->
            bottom.addView(View(c).apply {
                background = PlentyUi.rounded(c, if (i == 0) PlentyTheme.readableAccent(PlentyTheme.accentColor(c), bar, false) else (onBar and 0x00FFFFFF) or 0x55000000, 10)
            }, LinearLayout.LayoutParams(PlentyUi.dp(c, if (i == 0) 44 else 22), PlentyUi.dp(c, 20)).apply { setMargins(PlentyUi.dp(c, 16), 0, PlentyUi.dp(c, 16), 0) })
        }
        phone.addView(bottom)
        holder.addView(phone)
        return holder
    }

    fun accessibility(context: Context) = SettingsPage(
        id = ACCESSIBILITY,
        title = s(context, R.string.plenty_accessibility),
        icon = R.drawable.plenty_ic_accessibility,
        description = s(context, R.string.plenty_accessibility_desc),
        sections = listOf(
            SettingsSection(
                s(context, R.string.plenty_seeing), listOf(
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_text_size),
                        info = s(context, R.string.plenty_text_size_info),
                        options = {
                            listOf(
                                FONT_SIZE_SMALL to s(context, R.string.plenty_text_small),
                                FONT_SIZE_MEDIUM to s(context, R.string.plenty_text_normal),
                                FONT_SIZE_LARGE to s(context, R.string.plenty_text_large),
                                FONT_SIZE_EXTRA_LARGE to s(context, R.string.plenty_text_extra_large),
                            )
                        },
                        get = { context.baseConfig.fontSize },
                        set = { context.baseConfig.fontSize = it },
                    ),
                    SettingsRow.Toggle(s(context, R.string.plenty_bold), s(context, R.string.plenty_bold_info), { PlentyTheme.bold(context) }, { PlentyTheme.setBold(context, it) }, summary = { s(context, R.string.plenty_bold_summary) }),
                    SettingsRow.Toggle(s(context, R.string.plenty_high_contrast), s(context, R.string.plenty_high_contrast_info), { PlentyTheme.highContrast(context) }, { PlentyTheme.setHighContrast(context, it) }),
                    SettingsRow.Toggle(s(context, R.string.plenty_spacing), s(context, R.string.plenty_spacing_info), { PlentyTheme.spacing(context) }, { PlentyTheme.setSpacing(context, it) }, summary = { s(context, R.string.plenty_spacing_summary) }),
                    SettingsRow.Toggle(s(context, R.string.plenty_switch_marks), s(context, R.string.plenty_switch_marks_info), { context.baseConfig.showCheckmarksOnSwitches }, { context.baseConfig.showCheckmarksOnSwitches = it }),
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_moving), listOf(
                    SettingsRow.Toggle(s(context, R.string.plenty_big_touch), s(context, R.string.plenty_big_touch_info), { PlentyTheme.bigTouch(context) }, { PlentyTheme.setBigTouch(context, it) }, summary = { s(context, R.string.plenty_big_touch_summary) }),
                    SettingsRow.Toggle(s(context, R.string.plenty_no_swiping), s(context, R.string.plenty_no_swiping_info), { PlentyTheme.noSwiping(context) }, { PlentyTheme.setNoSwiping(context, it) }, summary = { s(context, R.string.plenty_no_swiping_summary) }),
                    SettingsRow.Toggle(s(context, R.string.plenty_reduce_motion), s(context, R.string.plenty_reduce_motion_info), { PlentyTheme.reduceMotion(context) }, { PlentyTheme.setReduceMotion(context, it) }),
                    SettingsRow.Toggle(s(context, R.string.plenty_long_messages), s(context, R.string.plenty_long_messages_info), { PlentyTheme.longMessages(context) }, { PlentyTheme.setLongMessages(context, it) }, summary = { s(context, R.string.plenty_long_messages_summary) }),
                )
            ),
            SettingsSection(
                null, listOf(
                    SettingsRow.Note(s(context, R.string.plenty_screen_reader_note)),
                    SettingsRow.Action(title = s(context, R.string.plenty_phone_accessibility)) { activity: Activity ->
                        try {
                            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        } catch (_: Exception) {
                        }
                    },
                )
            ),
        )
    )

    /** Whether a changed row means the screen must be drawn again with the new look. */
    fun changesLook(row: SettingsRow, context: Context) =
        row.title in setOf(
            R.string.plenty_theme, R.string.plenty_style, R.string.plenty_true_black, R.string.plenty_band,
            R.string.plenty_bar_colour, R.string.plenty_accent_colour, R.string.plenty_reset_colours,
            R.string.plenty_high_contrast, R.string.plenty_switch_marks, R.string.plenty_text_size,
            R.string.plenty_bold, R.string.plenty_spacing, R.string.plenty_big_touch, R.string.plenty_tab_labels,
            R.string.plenty_family_colours, R.string.plenty_roundness, R.string.plenty_density,
            // not Actions that open a dialog (reset, import, app lock): recreating would close the dialog at once
        ).map { context.getString(it) }

    // ------------------------------------------------------------------ Language and region

    fun language(context: Context) = SettingsPage(
        id = LANGUAGE,
        title = s(context, R.string.plenty_language),
        icon = R.drawable.plenty_ic_language,
        description = s(context, R.string.plenty_language_desc),
        sections = listOf(
            SettingsSection(
                s(context, R.string.plenty_language_label), listOf(
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_app_language),
                        info = s(context, R.string.plenty_app_language_info),
                        options = { listOf("en" to "English") },
                        get = { "en" },
                        set = { },
                    ),
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_region_label), listOf(
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_date_format),
                        info = s(context, R.string.plenty_date_format_info),
                        options = {
                            val today = java.util.Date()
                            fun show(f: String) = java.text.SimpleDateFormat(f, java.util.Locale.getDefault()).format(today)
                            listOf(PlentyRegion.DEVICE to s(context, R.string.plenty_device_default_value, show(PlentyRegion.deviceDateFormat(context)))) +
                                listOf(DATE_FORMAT_TWO, DATE_FORMAT_ONE, DATE_FORMAT_THREE, DATE_FORMAT_FOUR, DATE_FORMAT_FIVE, DATE_FORMAT_EIGHT, DATE_FORMAT_SIX).map { it to show(it) }
                        },
                        get = { PlentyRegion.dateChoice(context) },
                        set = { PlentyRegion.setDateChoice(context, it) },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_time_format),
                        info = s(context, R.string.plenty_24_hour_info),
                        options = {
                            listOf(
                                PlentyRegion.DEVICE to s(context, R.string.plenty_device_default_value,
                                    s(context, if (android.text.format.DateFormat.is24HourFormat(context)) R.string.plenty_24_hour_short else R.string.plenty_12_hour_short)),
                                PlentyRegion.H12 to s(context, R.string.plenty_12_hour_short),
                                PlentyRegion.H24 to s(context, R.string.plenty_24_hour_short),
                            )
                        },
                        get = { PlentyRegion.hoursChoice(context) },
                        set = { PlentyRegion.setHoursChoice(context, it) },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_first_day),
                        info = s(context, R.string.plenty_first_day_info),
                        options = {
                            val names = java.text.DateFormatSymbols.getInstance().weekdays
                            val device = java.util.Calendar.getInstance(java.util.Locale.getDefault()).firstDayOfWeek
                            listOf(PlentyRegion.DEVICE to s(context, R.string.plenty_device_default_value, names[device])) +
                                listOf(java.util.Calendar.MONDAY, java.util.Calendar.SUNDAY, java.util.Calendar.SATURDAY).map { it.toString() to names[it] }
                        },
                        get = { PlentyRegion.weekChoice(context) },
                        set = { PlentyRegion.setWeekChoice(context, it) },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_units),
                        info = s(context, R.string.plenty_units_info),
                        options = {
                            val device = java.util.Locale.getDefault().country !in setOf("US", "LR", "MM")
                            listOf(
                                PlentyRegion.DEVICE to s(context, R.string.plenty_device_default_value, s(context, if (device) R.string.plenty_metric else R.string.plenty_imperial)),
                                PlentyRegion.METRIC to s(context, R.string.plenty_metric),
                                PlentyRegion.IMPERIAL to s(context, R.string.plenty_imperial),
                            )
                        },
                        get = { PlentyRegion.unitsChoice(context) },
                        set = { PlentyRegion.setUnitsChoice(context, it) },
                        visible = { usesUnits },
                    ),
                )
            ),
        ),
    )

    // ------------------------------------------------------------------ The main page, the same in every app

    /** What [SharedPages.main] puts on the pages it makes, checked by [PlentySettingsScreen]. */
    const val MAIN_SHAPE = "plenty-main-2"

    /**
     * Every app's main settings page has the same shape, in the same order, with the same names (agreed 4 Dec 2026):
     *
     *  1. Search settings (at the top of every page, drawn by [PlentySettingsScreen])
     *  2. Plenty Connect: the Plenty Connect page, then [connectRows] (accounts that sync through other apps). At the
     *     top since 6 Dec 2026: it's what most people set up first.
     *  3. The app's own settings: [appSections]
     *  4. Look and feel: Make it yours, Accessibility, Language
     *  5. Notifications: one Notifications row. An app with its own notification settings gives [notificationsPage]
     *     (made with [notifications], Android's settings at the end); otherwise [notificationRows] then Android's.
     *  6. Permissions: [permissionRows] (default apps, full-screen alerts...), then Android's permissions for this app.
     *     Always its own section, never inside Notifications.
     *  7. Backups and moving: Your data (choose what to export or import, the settings file, move your data),
     *     [backupRows], the recycle bin
     *  8. Privacy and security: Privacy, [privacyRows], Advanced
     *  9. Help and About: [extraHelp], Help, Send feedback (email or GitHub), About
     *
     * The sections are fixed: an app fills them and can't add its own between them, so apps can't drift apart. A
     * section with nothing in it isn't shown. The main page of a debug build that wasn't made here stops with an error.
     */
    fun main(
        context: Context,
        icon: Int,
        description: String,
        appSections: List<SettingsSection>,
        notificationRows: List<SettingsRow> = emptyList(),
        /** Android's own notification settings for this app, at the end of Notifications (apps with no notifications: false). */
        notifications: Boolean = true,
        /** The app's own Notifications page (made with [notifications]): one row opens it. */
        notificationsPage: String? = null,
        /** Permissions the app needs explained or set up (default apps, alarms...). Android's permission page follows. */
        permissionRows: List<SettingsRow> = emptyList(),
        connectRows: List<SettingsRow> = emptyList(),
        backupRows: List<SettingsRow> = emptyList(),
        privacyRows: List<SettingsRow> = emptyList(),
        /** Before 0.11: rows for "Sync and your data". They go in the Plenty Connect section: use [connectRows] or [backupRows]. */
        syncRows: List<SettingsRow> = emptyList(),
        connect: Boolean = true,
        bin: Boolean = true,
        moveData: Boolean = true,
        /** The app's own Your data page (with [moveSection] first), or the shared one. */
        dataPage: String = YOUR_DATA,
        helpUrl: String,
        aboutPage: String,
        extraHelp: List<SettingsRow> = emptyList(),
        /** Apps with a bin of their own (Notes keeps it in the notes folder) open it here instead. */
        openBin: ((Activity) -> Unit)? = null,
    ) = SettingsPage(
        id = PlentySettingsScreen.MAIN,
        title = s(context, org.fossify.commons.R.string.settings),
        icon = icon,
        description = description,
        shape = MAIN_SHAPE,
        sections = listOf(
            SettingsSection(
                s(context, R.string.plenty_section_connect),
                listOfNotNull(
                    if (connect) SettingsRow.Page(s(context, R.string.plenty_connect), R.drawable.plenty_ic_sync, ConnectPage.ID) else null,
                ) + connectRows + syncRows,
            ),
        ) + appSections + listOf(
            SettingsSection(
                s(context, R.string.plenty_section_look), listOf(
                    SettingsRow.Page(s(context, R.string.plenty_make_it_yours), R.drawable.plenty_ic_palette, MAKE_IT_YOURS),
                    SettingsRow.Page(s(context, R.string.plenty_accessibility), R.drawable.plenty_ic_accessibility, ACCESSIBILITY),
                    SettingsRow.Page(s(context, R.string.plenty_language), R.drawable.plenty_ic_language, LANGUAGE),
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_section_notifications),
                if (notificationsPage != null) {
                    listOf(SettingsRow.Page(s(context, R.string.plenty_section_notifications), R.drawable.plenty_ic_bell, notificationsPage))
                } else {
                    notificationRows + listOfNotNull(
                        if (notifications) SettingsRow.Action(s(context, R.string.plenty_notifications_system), s(context, R.string.plenty_notifications_system_info), icon = R.drawable.plenty_ic_bell) { a ->
                            openNotificationSettings(a)
                        } else null,
                    )
                }
            ),
            SettingsSection(
                s(context, R.string.plenty_section_permissions),
                permissionRows + listOf(
                    SettingsRow.Action(s(context, R.string.plenty_permissions_system), s(context, R.string.plenty_permissions_system_info), icon = R.drawable.plenty_ic_shield) { a ->
                        openAppDetails(a)
                    },
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_section_backups),
                listOfNotNull(
                    if (moveData || dataPage != YOUR_DATA) SettingsRow.Page(s(context, R.string.plenty_your_data), R.drawable.plenty_ic_data, dataPage) else null,
                ) + backupRows + listOfNotNull(
                    if (bin) SettingsRow.Action(s(context, R.string.plenty_bin), s(context, R.string.plenty_bin_info, org.plentysoftware.bin.PlentyBin.DAYS), icon = R.drawable.plenty_ic_bin) { a ->
                        (openBin ?: { x -> org.plentysoftware.bin.PlentyBin.open(x) })(a)
                    } else null,
                )
            ),
            SettingsSection(
                s(context, R.string.plenty_section_privacy),
                listOf(SettingsRow.Page(s(context, R.string.plenty_privacy), R.drawable.plenty_ic_lock, PRIVACY)) + privacyRows +
                    listOf(SettingsRow.Page(s(context, R.string.plenty_advanced), R.drawable.plenty_ic_key, ADVANCED)),
            ),
            SettingsSection(
                s(context, R.string.plenty_section_help), extraHelp + listOf(
                    SettingsRow.Action(s(context, R.string.plenty_help), icon = R.drawable.plenty_ic_help) { a -> openLink(a, helpUrl) },
                    SettingsRow.Action(s(context, R.string.plenty_send_feedback), icon = R.drawable.plenty_ic_feedback) { a -> sendFeedback(a) },
                    SettingsRow.Page(s(context, R.string.plenty_about), R.drawable.plenty_ic_about, aboutPage),
                )
            ),
        ),
    )

    /** Android's notification settings for this app (its channels, sounds, which are on). */
    fun openNotificationSettings(activity: Activity) {
        val i = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.packageName)
        } else {
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", activity.packageName, null))
        }
        try {
            activity.startActivity(i)
        } catch (_: Exception) {
            try {
                activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", activity.packageName, null)))
            } catch (_: Exception) {
            }
        }
    }

    /** Android's page for this app: its permissions, storage, battery and defaults. */
    fun openAppDetails(activity: Activity) {
        try {
            activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", activity.packageName, null)))
        } catch (_: Exception) {
        }
    }

    /**
     * A Notifications page: the app's own notification settings ([sections]), then Android's notification settings
     * for this app (sounds, vibration, which kinds are on) at the end.
     */
    fun notifications(context: Context, id: String, description: String, sections: List<SettingsSection>) = SettingsPage(
        id, s(context, R.string.plenty_section_notifications), R.drawable.plenty_ic_bell, description,
        sections + listOf(
            SettingsSection(
                s(context, R.string.plenty_notifications_android_label), listOf(
                    SettingsRow.Action(s(context, R.string.plenty_notifications_system), s(context, R.string.plenty_notifications_system_info), icon = R.drawable.plenty_ic_bell) { a ->
                        openNotificationSettings(a)
                    },
                )
            ),
        ),
    )

    /** Where Send feedback's "Report on GitHub" goes: the app's GitHub issues (set by the app). */
    var issuesUrl: String = "https://github.com/plentysoftware/plenty-fdroid/issues"

    /** Where Send feedback's email goes. */
    const val SUPPORT_EMAIL = PlentyFeedback.SUPPORT_EMAIL

    /**
     * Send feedback: email Plenty Software (no account needed) or report it on GitHub. Not everyone has GitHub, so
     * email comes first. The email can carry the app's version, the phone's model and the Android version, but only
     * if you tick it: nothing else, and nothing personal.
     */
    fun sendFeedback(activity: Activity) {
        val app = appName(activity)
        org.plentysoftware.ui.PlentyDialogs.choose(
            activity, s(activity, R.string.plenty_send_feedback), s(activity, R.string.plenty_feedback_intro), listOf(
                org.plentysoftware.ui.PlentyChoice(s(activity, R.string.plenty_feedback_email), s(activity, R.string.plenty_feedback_email_info, SUPPORT_EMAIL)) {
                    feedbackEmail(activity, app)
                },
                org.plentysoftware.ui.PlentyChoice(s(activity, R.string.plenty_feedback_github), s(activity, R.string.plenty_feedback_github_info)) {
                    openLink(activity, issuesUrl.removeSuffix("/") + "/new")
                },
            )
        )
    }

    private fun appName(context: Context) = try {
        context.applicationInfo.loadLabel(context.packageManager).toString()
    } catch (_: Exception) {
        "Plenty app"
    }

    private fun versionOf(context: Context): Pair<String?, Long?> = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        info.versionName to code
    } catch (_: Exception) {
        null to null
    }

    /** The details an email can carry, if ticked: the app and its version, the Android version, the phone's model. */
    fun feedbackDetails(context: Context): String {
        val (version, code) = versionOf(context)
        return PlentyFeedback.details(appName(context), version, code, android.os.Build.VERSION.RELEASE ?: "?", android.os.Build.VERSION.SDK_INT,
            android.os.Build.MANUFACTURER ?: "", android.os.Build.MODEL ?: "")
    }

    private fun feedbackEmail(activity: Activity, app: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dp = { v: Int -> org.plentysoftware.ui.PlentyUi.dp(activity, v) }
        val details = feedbackDetails(activity)
        val text = activity.getProperTextColor()
        val tick = android.widget.CheckBox(activity).apply {
            this.text = s(activity, R.string.plenty_feedback_add_details)
            setTextColor(text)
            isChecked = false
            minHeight = dp(48)
            buttonTintList = android.content.res.ColorStateList.valueOf(PlentyTheme.readableAccent(activity.getProperPrimaryColor(), org.plentysoftware.ui.PlentyUi.cardColor(activity), true))
        }
        // exactly what the tick adds, shown before anything is sent
        val preview = android.widget.TextView(activity).apply {
            this.text = details
            textSize = 13f
            setTextColor(PlentyTheme.mix(text, org.plentysoftware.ui.PlentyUi.cardColor(activity), 0.25f))
            setPadding(dp(32), 0, 0, dp(8))
            contentDescription = s(activity, R.string.plenty_feedback_details_preview, details)
        }
        val box = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(android.widget.TextView(activity).apply {
                this.text = s(activity, R.string.plenty_feedback_email_note)
                textSize = 15f
                setTextColor(text)
                setPadding(0, 0, 0, dp(8))
            })
            addView(tick)
            addView(preview)
        }
        androidx.appcompat.app.AlertDialog.Builder(activity)
            .setTitle(s(activity, R.string.plenty_feedback_email))
            .setView(android.widget.ScrollView(activity).apply { addView(box) })
            .setPositiveButton(s(activity, R.string.plenty_feedback_write)) { _, _ ->
                val subject = PlentyFeedback.subject(app, versionOf(activity).first)
                val body = PlentyFeedback.body(if (tick.isChecked) details else null)
                // the address in the mailto: link itself (some email apps ignore the extras), and in the extras too
                val mail = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse(PlentyFeedback.mailto(SUPPORT_EMAIL, subject, body)))
                    .putExtra(android.content.Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, subject)
                    .putExtra(android.content.Intent.EXTRA_TEXT, body)
                try {
                    activity.startActivity(mail)
                } catch (_: Exception) {
                    // no email app: the address is copied, so it can go in any email
                    try {
                        val clip = activity.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clip.setPrimaryClip(android.content.ClipData.newPlainText(SUPPORT_EMAIL, SUPPORT_EMAIL))
                    } catch (_: Exception) {
                    }
                    android.widget.Toast.makeText(activity, s(activity, R.string.plenty_feedback_no_email, SUPPORT_EMAIL), android.widget.Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .showPlenty(activity)
    }

    fun openLink(activity: Activity, url: String) {
        try {
            activity.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        } catch (_: Exception) {
        }
    }

    /** The pages every app has: call from the app's page lookup before its own. */
    fun shared(context: Context, id: String, redraw: () -> Unit): SettingsPage? = when (id) {
        MAKE_IT_YOURS -> makeItYours(context)
        ACCESSIBILITY -> accessibility(context)
        LANGUAGE -> language(context)
        PRIVACY -> privacy(context, redraw)
        ADVANCED -> advanced(context)
        YOUR_DATA -> yourData(context)
        else -> null
    }

    // ------------------------------------------------------------------ Your data

    /**
     * The top of every app's Your data page: what it's for, in plain words, and Move your data (save everything to
     * a folder, share it to another app, send it to a phone nearby by QR code, or bring it in from any of those).
     */
    /**
     * The top of every app's Your data page (agreed 6 Dec 2026):
     *  - Export and import: "Choose what to export" and "Choose what to import", with a tick box for each kind of the
     *    app's data (Talk: call history, texts, contacts), Settings (the settings file, folded in from Advanced) and
     *    Plenty Connect details. Ticking only Settings is the old "Save my settings to a file".
     *  - Move your data: a full copy of everything, with a plain warning that it is everything.
     */
    fun dataSections(context: Context): List<SettingsSection> = listOf(
        SettingsSection(null, listOf(SettingsRow.Note(s(context, R.string.plenty_your_data_note)))),
        SettingsSection(
            s(context, R.string.plenty_data_export_label), listOf(
                SettingsRow.Action(s(context, R.string.plenty_data_choose_export), s(context, R.string.plenty_data_choose_export_info), icon = R.drawable.plenty_ic_checklist) {
                    org.plentysoftware.share.PlentyEverythingActivity.start(it, org.plentysoftware.share.PlentyEverythingActivity.PICK)
                },
                SettingsRow.Action(s(context, R.string.plenty_data_choose_import), s(context, R.string.plenty_data_choose_import_info), icon = R.drawable.plenty_ic_import) {
                    org.plentysoftware.share.PlentyEverythingActivity.start(it, org.plentysoftware.share.PlentyEverythingActivity.IMPORT)
                },
            )
        ),
        SettingsSection(
            s(context, R.string.plenty_move_data), listOf(
                SettingsRow.Note(s(context, R.string.plenty_data_move_note)),
                SettingsRow.Action(s(context, R.string.plenty_move_data), s(context, R.string.plenty_move_row_info), icon = R.drawable.plenty_ic_send) {
                    it.startActivity(android.content.Intent(it, org.plentysoftware.share.PlentyTransferActivity::class.java))
                },
            )
        ),
    )

    /** Before 0.12: one section for the top of Your data. Use [dataSections] (an app's page: dataSections + its own). */
    @Deprecated("Use dataSections", ReplaceWith("dataSections(context)"))
    fun moveSection(context: Context) = SettingsSection(null, dataSections(context).flatMap { it.rows })

    /** The Your data page: [dataSections], then the app's own sections (backups, its own imports). */
    fun yourData(context: Context, appSections: List<SettingsSection> = emptyList(), id: String = YOUR_DATA) = SettingsPage(
        id, s(context, R.string.plenty_your_data), R.drawable.plenty_ic_data, s(context, R.string.plenty_your_data_desc),
        dataSections(context) + appSections,
    )

    // ------------------------------------------------------------------ Privacy and security

    /**
     * The rows every app's Privacy and security page starts with: App lock (fingerprint, PIN or pattern), how
     * soon it locks again, and hiding the app from screenshots and the recent-apps preview.
     */
    fun privacyRows(context: Context, redraw: () -> Unit): List<SettingsRow> = listOf(
        // Turning the lock on or off asks for the fingerprint, PIN or pattern first.
        SettingsRow.Action(
            title = s(context, R.string.plenty_app_lock),
            info = s(context, R.string.plenty_app_lock_info),
            value = { s(context, if (context.baseConfig.isAppPasswordProtectionOn) R.string.plenty_on else R.string.plenty_off) },
        ) { activity -> toggleAppLock(activity, redraw) },
        SettingsRow.Choice(
            title = s(context, R.string.plenty_lock_after),
            info = s(context, R.string.plenty_lock_after_info),
            options = {
                listOf(
                    0L to s(context, R.string.plenty_lock_straight_away),
                    60_000L to s(context, R.string.plenty_lock_1_min),
                    5 * 60_000L to s(context, R.string.plenty_lock_5_min),
                    30 * 60_000L to s(context, R.string.plenty_lock_30_min),
                )
            },
            get = { context.baseConfig.unlockTimeoutDurationMs.let { v -> listOf(0L, 60_000L, 300_000L, 1_800_000L).minBy { kotlin.math.abs(it - v) } } },
            set = { context.baseConfig.unlockTimeoutDurationMs = it },
            visible = { context.baseConfig.isAppPasswordProtectionOn },
        ),
        SettingsRow.Toggle(
            title = s(context, R.string.plenty_hide_screens),
            info = s(context, R.string.plenty_hide_screens_info),
            get = { PlentyTheme.secureScreen(context) },
            set = { PlentyTheme.setSecureScreen(context, it) },
        ),
    )

    /**
     * Turns App lock on or off, after the fingerprint, PIN or pattern. If the lock can't be shown on this phone (no
     * fingerprint support Android lets the app use, a screen that can't host it), it says so instead of closing the app.
     */
    fun toggleAppLock(activity: Activity, redraw: () -> Unit) {
        val config = activity.baseConfig
        val tab = if (config.isAppPasswordProtectionOn) config.appProtectionType else SHOW_ALL_TABS
        fun cantLock() {
            org.plentysoftware.ui.PlentyDialogs.show(
                activity, s(activity, R.string.plenty_app_lock), s(activity, R.string.plenty_app_lock_failed), s(activity, R.string.plenty_got_it), {},
            )
        }
        // the lock's dialog hosts Android's fingerprint prompt, which needs a FragmentActivity
        if (activity !is androidx.fragment.app.FragmentActivity || activity.isFinishing || activity.isDestroyed) return cantLock()
        try {
            showLockDialog(activity, config, tab, redraw)
        } catch (_: Exception) {
            // SecurityException (fingerprint not allowed), or the dialog couldn't be made: nothing changes
            cantLock()
        }
    }

    private fun showLockDialog(activity: Activity, config: org.fossify.commons.helpers.BaseConfig, tab: Int, redraw: () -> Unit) {
        SecurityDialog(activity = activity, requiredHash = config.appPasswordHash, showTabIndex = tab) { hash, type, success ->
            if (success) {
                val wasOn = config.isAppPasswordProtectionOn
                config.isAppPasswordProtectionOn = !wasOn
                config.appPasswordHash = if (wasOn) "" else hash
                config.appProtectionType = type
                // You just proved it's you: count that as unlocking, or the app would lock itself (and send you
                // to the lock screen, where Back leaves the app) the moment you come back from the dialog.
                activity.appLockManager.unlock()
                if (!wasOn) {
                    val done = if (type == PROTECTION_FINGERPRINT) R.string.fingerprint_setup_successfully else R.string.protection_setup_successfully
                    ConfirmationDialog(activity, "", done, R.string.ok, 0) { }
                }
            }
            redraw()
        }
    }

    /** A Privacy and security page with just the shared rows (apps with more add their own sections). */
    fun privacy(context: Context, redraw: () -> Unit, more: List<SettingsSection> = emptyList()) = SettingsPage(
        id = PRIVACY,
        title = s(context, R.string.plenty_privacy),
        icon = R.drawable.plenty_ic_lock,
        description = s(context, R.string.plenty_privacy_desc),
        sections = listOf(SettingsSection(null, privacyRows(context, redraw))) + more + listOf(
            SettingsSection(s(context, R.string.plenty_privacy_promise_label), listOf(SettingsRow.Note(s(context, R.string.plenty_privacy_promise)))),
        ),
    )

    // ------------------------------------------------------------------ Advanced

    /** For people who like to tinker: settings as a file, what's stored, starting over. */
    fun advanced(context: Context, more: List<SettingsSection> = emptyList()) = SettingsPage(
        id = ADVANCED,
        title = s(context, R.string.plenty_advanced),
        icon = R.drawable.plenty_ic_key,
        description = s(context, R.string.plenty_advanced_desc),
        // the settings file moved to Your data (Choose what to export / import, tick Settings) on 6 Dec 2026
        sections = more + listOf(
            SettingsSection(
                s(context, R.string.plenty_storage_label), listOf(
                    SettingsRow.Action(title = s(context, R.string.plenty_whats_stored), info = s(context, R.string.plenty_whats_stored_info)) { a ->
                        PlentySettingsFile.showStored(a)
                    },
                    SettingsRow.Action(title = s(context, R.string.plenty_reset_settings), info = s(context, R.string.plenty_reset_settings_info), danger = true) { a ->
                        PlentySettingsFile.reset(a)
                    },
                )
            ),
        ),
    )
}
