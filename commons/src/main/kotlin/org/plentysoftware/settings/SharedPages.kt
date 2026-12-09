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

    // Shared pages added in 0.20.0. Their ids start "plenty_" so they never clash with an app's own page ids.
    /** Notifications: the app's notification rows, then Android's notification settings. */
    const val NOTIFICATIONS = "plenty_notifications"
    /** Permissions: each permission, what it's for, Allowed or Not allowed ([PlentyPermissions]). */
    const val PERMISSIONS = "plenty_permissions"
    /** Format: units, temperature, currency, date format, 12/24-hour, first day of the week. */
    const val FORMAT = "plenty_format"
    /** Other ways to sync (under Plenty Connect): only shown when something is registered ([PlentyOtherSync]). */
    const val OTHER_SYNC = "plenty_other_sync"
    /** About: the shared layout ([about]). */
    const val ABOUT = "plenty_about"
    /** Backups, made from the rows an app passes as backupRows (apps with their own page pass backupsPage). */
    const val BACKUPS = "plenty_backups"

    /** Widgets and other look settings of the app's own, added at the end of Make it yours. Set by the app at start. */
    @Volatile
    var makeItYoursExtras: (Context) -> List<SettingsSection> = { emptyList() }

    /**
     * What [main] was last given that its shared pages need (Notifications, Permissions, Backups, Advanced, About).
     * [PlentySettingsScreen] builds the main page before any other, so these are always the app's.
     */
    private object Given {
        @Volatile var notificationRows: List<SettingsRow> = emptyList()
        @Volatile var androidNotifications: Boolean = true
        @Volatile var permissions: List<PlentyPermissions.Need>? = null
        @Volatile var permissionRows: List<SettingsRow> = emptyList()
        @Volatile var backupRows: List<SettingsRow> = emptyList()
        @Volatile var advanced: List<SettingsSection> = emptyList()
        @Volatile var about: AboutInfo? = null
    }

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
        ) + try {
            makeItYoursExtras(context)
        } catch (_: Exception) {
            emptyList()
        }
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

    /**
     * Language and region: the app's language (English for now) and the region, which sets Format's defaults (units,
     * currency, how dates are written...). The phone's region unless you pick one.
     */
    fun language(context: Context) = SettingsPage(
        id = LANGUAGE,
        title = s(context, R.string.plenty_language),
        icon = R.drawable.plenty_ic_language,
        description = s(context, R.string.plenty_language_desc),
        sections = listOf(
            SettingsSection(
                null, listOf(
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_app_language),
                        info = s(context, R.string.plenty_app_language_info),
                        options = { listOf("en" to "English") },
                        get = { "en" },
                        set = { },
                    ),
                    SettingsRow.Choice(
                        title = s(context, R.string.plenty_region),
                        info = s(context, R.string.plenty_region_info),
                        options = {
                            listOf(PlentyRegion.DEVICE to s(context, R.string.plenty_device_default_value, PlentyRegion.countryName(PlentyRegion.phoneCountry()))) +
                                PlentyRegion.countries()
                        },
                        get = { PlentyRegion.countryChoice(context) },
                        set = { PlentyRegion.setCountryChoice(context, it) },
                    ),
                )
            ),
            SettingsSection(null, listOf(SettingsRow.Page(s(context, R.string.plenty_format), R.drawable.plenty_ic_globe, FORMAT))),
        ),
    )

    /** "Region default: Metric": the first choice of every Format row, showing what the region writes. */
    private fun regionDefault(context: Context, shown: String) = s(context, R.string.plenty_region_default_value, shown)

    /**
     * Format: how things are written. Each starts from the region (Language and region) and can be changed on its
     * own. Apps read them with [PlentyRegion]'s getters: metric, fahrenheit, currency, dateFormat, use24Hour,
     * firstDayOfWeek.
     */
    fun format(context: Context): SettingsPage {
        val today = java.util.Date()
        fun show(f: String) = try {
            java.text.SimpleDateFormat(f, java.util.Locale.ENGLISH).format(today)
        } catch (_: Exception) {
            f
        }
        return SettingsPage(
            id = FORMAT,
            title = s(context, R.string.plenty_format),
            icon = R.drawable.plenty_ic_globe,
            description = s(context, R.string.plenty_format_desc),
            sections = listOf(
                SettingsSection(
                    s(context, R.string.plenty_format_measuring), listOf(
                        SettingsRow.Choice(
                            title = s(context, R.string.plenty_units),
                            info = s(context, R.string.plenty_units_info),
                            options = {
                                val metric = PlentyRegion.defaults(context).metric
                                listOf(
                                    PlentyRegion.DEVICE to regionDefault(context, s(context, if (metric) R.string.plenty_metric else R.string.plenty_imperial)),
                                    PlentyRegion.METRIC to s(context, R.string.plenty_metric),
                                    PlentyRegion.IMPERIAL to s(context, R.string.plenty_imperial),
                                )
                            },
                            get = { PlentyRegion.unitsChoice(context) },
                            set = { PlentyRegion.setUnitsChoice(context, it) },
                        ),
                        SettingsRow.Choice(
                            title = s(context, R.string.plenty_temperature),
                            info = s(context, R.string.plenty_temperature_info),
                            options = {
                                val f = PlentyRegion.defaults(context).fahrenheit
                                listOf(
                                    PlentyRegion.DEVICE to regionDefault(context, s(context, if (f) R.string.plenty_fahrenheit else R.string.plenty_celsius)),
                                    PlentyRegion.CELSIUS to s(context, R.string.plenty_celsius),
                                    PlentyRegion.FAHRENHEIT to s(context, R.string.plenty_fahrenheit),
                                )
                            },
                            get = { PlentyRegion.temperatureChoice(context) },
                            set = { PlentyRegion.setTemperatureChoice(context, it) },
                        ),
                        SettingsRow.Choice(
                            title = s(context, R.string.plenty_currency),
                            info = s(context, R.string.plenty_currency_info),
                            options = {
                                val region = PlentyRegion.defaults(context).currency.ifEmpty { "AUD" }
                                val common = listOf("AUD", "NZD", "USD", "CAD", "GBP", "EUR", "JPY", "CNY", "INR", "SGD", "HKD", "ZAR", "CHF", "SEK", "NOK", "DKK")
                                val all = (listOf(region) + common + java.util.Currency.getAvailableCurrencies().map { it.currencyCode }.sorted()).distinct()
                                listOf(PlentyRegion.DEVICE to regionDefault(context, currencyName(region))) + all.map { it to currencyName(it) }
                            },
                            get = { PlentyRegion.currencyChoice(context) },
                            set = { PlentyRegion.setCurrencyChoice(context, it) },
                        ),
                    )
                ),
                SettingsSection(
                    s(context, R.string.plenty_format_dates), listOf(
                        SettingsRow.Choice(
                            title = s(context, R.string.plenty_date_format),
                            info = s(context, R.string.plenty_date_format_info),
                            options = {
                                listOf(PlentyRegion.DEVICE to regionDefault(context, show(PlentyRegion.deviceDateFormat(context)))) +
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
                                    PlentyRegion.DEVICE to regionDefault(context, s(context, if (PlentyRegion.default24Hour(context)) R.string.plenty_24_hour_short else R.string.plenty_12_hour_short)),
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
                                val names = java.text.DateFormatSymbols.getInstance(java.util.Locale.ENGLISH).weekdays
                                listOf(PlentyRegion.DEVICE to regionDefault(context, names[PlentyRegion.defaultFirstDay(context)])) +
                                    listOf(java.util.Calendar.MONDAY, java.util.Calendar.SUNDAY, java.util.Calendar.SATURDAY).map { it.toString() to names[it] }
                            },
                            get = { PlentyRegion.weekChoice(context) },
                            set = { PlentyRegion.setWeekChoice(context, it) },
                        ),
                    )
                ),
            ),
        )
    }

    private fun currencyName(code: String) = try {
        val c = java.util.Currency.getInstance(code)
        "${c.getDisplayName(java.util.Locale.ENGLISH)} ($code)"
    } catch (_: Exception) {
        code
    }

    // ------------------------------------------------------------------ The main page, the same in every app

    /** What [SharedPages.main] puts on the pages it makes, checked by [PlentySettingsScreen]. */
    const val MAIN_SHAPE = "plenty-main-3"

    /**
     * Every app's main settings page has the same shape, in the same order, with the same names (agreed for 0.20.0,
     * see [PlentyMainOrder]):
     *
     *  1. Plenty Connect: the Plenty Connect page, [connectRows], and Other ways to sync (only once something is
     *     registered with [PlentyOtherSync]). Apps without Plenty Connect ([connect] false) skip it.
     *  2. Your data (one row: export and import, Move to a new phone, what's on this phone), Backups (its own row:
     *     [backupsPage], or a page made from [backupRows]), Recycle bin
     *  3. The app's own settings: [appSections]
     *  4. Notifications: one row, opening [notificationsPage] or the shared one ([notificationRows], then Android's
     *     notification settings last)
     *  5. Permissions: its own section, never inside Notifications. One row, opening the shared page ([permissions],
     *     by default everything the manifest asks for, then App permissions). Left out only with
     *     [hidePermissionsWhenNone] when there's nothing to allow
     *  6. Look and feel: Make it yours (widgets too: [makeItYoursExtras]), Accessibility, Language and region, Format
     *  7. Privacy and security: Privacy, [privacyRows]
     *  8. Advanced: only when the app has real advanced settings ([advanced])
     *  9. Help and About: [extraHelp], Help ([helpPage], or the [helpUrl] link), Send feedback (email or GitHub),
     *     About ([aboutPage], by default the shared one made from [about])
     *
     * The sections are fixed: an app fills them and can't add its own between them, so apps can't drift apart. A
     * section with nothing in it isn't shown. Rows on this page show no words under them and no ⓘ. The main page of a
     * debug build that wasn't made here stops with an error.
     *
     * Older parameters still work: [permissionRows] go on the Permissions page, [syncRows] with [connectRows],
     * [moveData] false hides Your data, [notifications] false leaves Android's notification settings out.
     */
    fun main(
        context: Context,
        icon: Int,
        description: String,
        appSections: List<SettingsSection>,
        notificationRows: List<SettingsRow> = emptyList(),
        /** Android's own notification settings for this app, at the end of Notifications (apps with no notifications: false). */
        notifications: Boolean = true,
        /** The app's own Notifications page (made with [notifications]): the Notifications row opens it. */
        notificationsPage: String? = null,
        /** Before 0.20.0: rows for the Permissions section. Now they go on the Permissions page, after [permissions]. */
        permissionRows: List<SettingsRow> = emptyList(),
        connectRows: List<SettingsRow> = emptyList(),
        /** Rows for the shared Backups page (one Backups row opens it). Apps with their own page pass [backupsPage]. */
        backupRows: List<SettingsRow> = emptyList(),
        privacyRows: List<SettingsRow> = emptyList(),
        /** Before 0.11: rows for "Sync and your data". They go in the Plenty Connect section: use [connectRows]. */
        syncRows: List<SettingsRow> = emptyList(),
        connect: Boolean = true,
        bin: Boolean = true,
        moveData: Boolean = true,
        /** The app's own Your data page (made with [yourData]), or the shared one. */
        dataPage: String = YOUR_DATA,
        helpUrl: String,
        /** The app's own About page, or the shared one ([about]). */
        aboutPage: String = ABOUT,
        extraHelp: List<SettingsRow> = emptyList(),
        /** Apps with a bin of their own (Notes keeps it in the notes folder) open it here instead. */
        openBin: ((Activity) -> Unit)? = null,
        /** The app's own Backups page (made with [backups]). */
        backupsPage: String? = null,
        /** The Permissions page's list. Null: everything the app's manifest asks for ([PlentyPermissions.declared]). */
        permissions: List<PlentyPermissions.Need>? = null,
        /** Real advanced or developer settings: the Advanced row shows only when there are some. */
        advanced: List<SettingsSection> = emptyList(),
        /** An in-app Help page; otherwise Help opens [helpUrl] (the README's #help). */
        helpPage: String? = null,
        /** What the shared About page shows (source, what's new, credits). Null: worked out from [issuesUrl]. */
        about: AboutInfo? = null,
        /**
         * True: leave Permissions out when there's nothing to allow (no [permissions], nothing in the manifest that
         * needs allowing, no [permissionRows]), as in Calculator. False (the default): Permissions always shows.
         */
        hidePermissionsWhenNone: Boolean = false,
    ): SettingsPage {
        // for the shared pages this main page opens
        Given.notificationRows = notificationRows
        Given.androidNotifications = notifications
        Given.permissions = permissions
        Given.permissionRows = permissionRows
        Given.backupRows = backupRows
        Given.advanced = advanced
        Given.about = about

        val parts = PlentyMainOrder.parts(
            connect = connect || connectRows.isNotEmpty() || syncRows.isNotEmpty() || PlentyOtherSync.hasAny(context),
            data = true,
            app = appSections.isNotEmpty(),
            notifications = notifications || notificationRows.isNotEmpty() || notificationsPage != null,
            advanced = advanced.isNotEmpty(),
            permissions = !hidePermissionsWhenNone || permissionRows.isNotEmpty() || try {
                (permissions ?: PlentyPermissions.declared(context)).isNotEmpty()
            } catch (_: Exception) {
                true
            },
        )
        val sections = parts.flatMap { part ->
            when (part) {
                PlentyMainOrder.Part.CONNECT -> listOf(
                    SettingsSection(
                        null, listOfNotNull(
                            if (connect) SettingsRow.Page(s(context, R.string.plenty_connect), R.drawable.plenty_ic_sync, ConnectPage.ID) else null,
                        ) + connectRows + syncRows + listOf(
                            // hidden until an app (or a shared sync engine) registers a way: never a "coming soon" row
                            SettingsRow.Page(s(context, R.string.plenty_other_sync), R.drawable.plenty_ic_sync, OTHER_SYNC, visible = { PlentyOtherSync.hasAny(context) }),
                        )
                    )
                )
                PlentyMainOrder.Part.YOUR_DATA -> listOf(
                    SettingsSection(
                        null, listOfNotNull(
                            if (moveData || dataPage != YOUR_DATA) SettingsRow.Page(s(context, R.string.plenty_your_data), R.drawable.plenty_ic_data, dataPage) else null,
                            when {
                                backupsPage != null -> SettingsRow.Page(s(context, R.string.plenty_backups), R.drawable.plenty_ic_backup, backupsPage)
                                backupRows.isNotEmpty() -> SettingsRow.Page(s(context, R.string.plenty_backups), R.drawable.plenty_ic_backup, BACKUPS)
                                else -> null
                            },
                            if (bin) SettingsRow.Action(s(context, R.string.plenty_bin), icon = R.drawable.plenty_ic_bin) { a ->
                                (openBin ?: { x -> org.plentysoftware.bin.PlentyBin.open(x) })(a)
                            } else null,
                        )
                    )
                )
                PlentyMainOrder.Part.APP -> appSections
                PlentyMainOrder.Part.NOTIFICATIONS -> listOf(
                    SettingsSection(null, listOf(SettingsRow.Page(s(context, R.string.plenty_section_notifications), R.drawable.plenty_ic_bell, notificationsPage ?: NOTIFICATIONS)))
                )
                PlentyMainOrder.Part.PERMISSIONS -> listOf(
                    SettingsSection(null, listOf(SettingsRow.Page(s(context, R.string.plenty_section_permissions), R.drawable.plenty_ic_shield, PERMISSIONS)))
                )
                PlentyMainOrder.Part.LOOK -> listOf(
                    SettingsSection(
                        s(context, R.string.plenty_section_look), listOf(
                            SettingsRow.Page(s(context, R.string.plenty_make_it_yours), R.drawable.plenty_ic_palette, MAKE_IT_YOURS),
                            SettingsRow.Page(s(context, R.string.plenty_accessibility), R.drawable.plenty_ic_accessibility, ACCESSIBILITY),
                            SettingsRow.Page(s(context, R.string.plenty_language), R.drawable.plenty_ic_language, LANGUAGE),
                            SettingsRow.Page(s(context, R.string.plenty_format), R.drawable.plenty_ic_globe, FORMAT),
                        )
                    )
                )
                PlentyMainOrder.Part.PRIVACY -> listOf(
                    SettingsSection(null, listOf(SettingsRow.Page(s(context, R.string.plenty_privacy), R.drawable.plenty_ic_lock, PRIVACY)) + privacyRows)
                )
                PlentyMainOrder.Part.ADVANCED -> listOf(
                    SettingsSection(null, listOf(SettingsRow.Page(s(context, R.string.plenty_advanced), R.drawable.plenty_ic_key, ADVANCED)))
                )
                PlentyMainOrder.Part.HELP -> listOf(
                    SettingsSection(
                        s(context, R.string.plenty_section_help), extraHelp + listOf(
                            if (helpPage != null) SettingsRow.Page(s(context, R.string.plenty_help), R.drawable.plenty_ic_help, helpPage)
                            else SettingsRow.Action(s(context, R.string.plenty_help), icon = R.drawable.plenty_ic_help) { a -> openLink(a, helpUrl) },
                            SettingsRow.Action(s(context, R.string.plenty_send_feedback), icon = R.drawable.plenty_ic_feedback) { a -> sendFeedback(a) },
                            SettingsRow.Page(s(context, R.string.plenty_about), R.drawable.plenty_ic_about, aboutPage),
                        )
                    )
                )
            }
        }
        return SettingsPage(
            id = PlentySettingsScreen.MAIN,
            title = s(context, org.fossify.commons.R.string.settings),
            icon = icon,
            description = description,
            shape = MAIN_SHAPE,
            sections = sections,
        )
    }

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
    fun notifications(context: Context, id: String, description: String, sections: List<SettingsSection>, android: Boolean = true) = SettingsPage(
        id, s(context, R.string.plenty_section_notifications), R.drawable.plenty_ic_bell, description,
        sections + listOfNotNull(
            if (sections.isEmpty() && !android) SettingsSection(null, listOf(SettingsRow.Note(s(context, R.string.plenty_notifications_none)))) else null,
            if (!android) null else SettingsSection(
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

    /** The app's name, never a debug build's label ("Gallery_debug" is "Plenty Gallery"). */
    fun appName(context: Context): String = PlentyFeedback.appDisplayName(
        org.plentysoftware.share.PlentyData.app?.appName ?: try {
            context.applicationInfo.loadLabel(context.packageManager).toString()
        } catch (_: Exception) {
            null
        }
    )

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

    /**
     * Opens [url] in the browser. With no browser on the phone (or none that would open it), the link is copied and
     * a note says so, so a tap is never silent.
     */
    fun openLink(activity: Activity, url: String) {
        try {
            activity.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
            )
        } catch (_: Exception) {
            try {
                val clip = activity.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clip.setPrimaryClip(android.content.ClipData.newPlainText(url, url))
                android.widget.Toast.makeText(activity, s(activity, R.string.plenty_no_browser_link_copied, url), android.widget.Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * The pages every app has: call from the app's page lookup before its own. Pages that need what the app gave
     * [main] (Notifications, Permissions, Backups, Advanced, About) use what it was last given.
     */
    fun shared(context: Context, id: String, redraw: () -> Unit): SettingsPage? = when (id) {
        MAKE_IT_YOURS -> makeItYours(context)
        ACCESSIBILITY -> accessibility(context)
        LANGUAGE -> language(context)
        FORMAT -> format(context)
        PRIVACY -> privacy(context, redraw)
        // Advanced only when the app has real advanced settings; an old link to it opens Your data
        ADVANCED -> if (Given.advanced.isNotEmpty()) advanced(context, Given.advanced) else yourData(context)
        YOUR_DATA -> yourData(context)
        NOTIFICATIONS -> notifications(context, NOTIFICATIONS, s(context, R.string.plenty_notifications_desc), listOfNotNull(
            Given.notificationRows.takeIf { it.isNotEmpty() }?.let { SettingsSection(null, it) },
        ), android = Given.androidNotifications)
        PERMISSIONS -> PlentyPermissions.page(context, Given.permissions ?: PlentyPermissions.declared(context), Given.permissionRows)
        BACKUPS -> backups(context, BACKUPS, listOf(SettingsSection(null, Given.backupRows)))
        ABOUT -> about(context, Given.about ?: AboutInfo())
        OTHER_SYNC -> PlentyOtherSync.page(context)
        // the pages the ways to sync open (Sync with your other phone, Sync through a folder)
        else -> PlentyOtherSync.pageFor(context, id, redraw)
    }

    // ------------------------------------------------------------------ Your data

    /**
     * Every app's Your data page, top part (agreed for 0.20.0):
     *  - a one-line intro, or the app's own [note] (Weather, Mail, Files and Gallery: Plenty Connect keeps only their
     *    settings);
     *  - Export and import: "Choose what to export" (the app's own picker if it has one, [PlentyDataSource.pickExport],
     *    else tick boxes for each kind of the app's data, Settings (the settings file) and Plenty Connect details) and
     *    "Choose what to import";
     *  - Move to a new phone: a full copy of everything, with a plain warning on its page.
     * Then the app's own sections ([yourData]'s appSections), then [onThisPhone] (What's stored, Reset all settings).
     */
    fun dataSections(context: Context, note: String? = null): List<SettingsSection> = listOf(
        SettingsSection(null, listOf(SettingsRow.Note(note ?: s(context, R.string.plenty_your_data_intro)))),
        SettingsSection(
            s(context, R.string.plenty_data_export_label), listOf(
                SettingsRow.Action(s(context, R.string.plenty_data_choose_export), s(context, R.string.plenty_data_choose_export_info), icon = R.drawable.plenty_ic_checklist) {
                    chooseExport(it)
                },
                SettingsRow.Action(s(context, R.string.plenty_data_choose_import), s(context, R.string.plenty_data_choose_import_info), icon = R.drawable.plenty_ic_import) {
                    org.plentysoftware.share.PlentyEverythingActivity.start(it, org.plentysoftware.share.PlentyEverythingActivity.IMPORT)
                },
            )
        ),
        SettingsSection(
            s(context, R.string.plenty_move_to_new_phone), listOf(
                SettingsRow.Action(s(context, R.string.plenty_move_to_new_phone), s(context, R.string.plenty_data_move_note), icon = R.drawable.plenty_ic_send) {
                    it.startActivity(android.content.Intent(it, org.plentysoftware.share.PlentyTransferActivity::class.java))
                },
            )
        ),
    )

    /** "Choose what to export": the app's own picker when it has one (Wallet), otherwise the shared tick boxes. */
    fun chooseExport(activity: Activity) {
        val own = try {
            org.plentysoftware.share.PlentyData.app?.pickExport(activity) == true
        } catch (_: Exception) {
            false
        }
        if (!own) org.plentysoftware.share.PlentyEverythingActivity.start(activity, org.plentysoftware.share.PlentyEverythingActivity.PICK)
    }

    /** The end of every Your data page: what this app keeps on the phone, and putting every setting back (in red). */
    fun onThisPhone(context: Context) = SettingsSection(
        s(context, R.string.plenty_storage_label), listOf(
            SettingsRow.Action(title = s(context, R.string.plenty_whats_stored), info = s(context, R.string.plenty_whats_stored_info)) { a ->
                PlentySettingsFile.showStored(a)
            },
            SettingsRow.Action(title = s(context, R.string.plenty_reset_settings), info = s(context, R.string.plenty_reset_settings_info), danger = true) { a ->
                PlentySettingsFile.reset(a)
            },
        )
    )

    /** Before 0.12: one section for the top of Your data. Use [yourData] (with the app's sections). */
    @Deprecated("Use yourData(context, appSections, id, note)", ReplaceWith("dataSections(context)"))
    fun moveSection(context: Context) = SettingsSection(null, dataSections(context).flatMap { it.rows })

    /**
     * The Your data page: [dataSections] (with the app's [note]), then the app's own sections (its own imports and
     * exports, like Maps' saved places), then On this phone. [description]: the app's own words under the title.
     */
    fun yourData(
        context: Context,
        appSections: List<SettingsSection> = emptyList(),
        id: String = YOUR_DATA,
        note: String? = null,
        description: String? = null,
    ) = SettingsPage(
        id, s(context, R.string.plenty_your_data), R.drawable.plenty_ic_data, description ?: s(context, R.string.plenty_your_data_desc),
        dataSections(context, note) + appSections + listOf(onThisPhone(context)),
    )

    /** A Backups page (its own row on the main page): the app's backup sections. */
    fun backups(context: Context, id: String = BACKUPS, sections: List<SettingsSection>, description: String? = null) = SettingsPage(
        id, s(context, R.string.plenty_backups), R.drawable.plenty_ic_backup, description ?: s(context, R.string.plenty_backups_desc),
        sections.filter { it.rows.isNotEmpty() }.ifEmpty { listOf(SettingsSection(null, listOf(SettingsRow.Note(s(context, R.string.plenty_backups_none))))) },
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

    /**
     * Advanced: the app's real advanced or developer settings ([more]). Shown only when there are some: What's stored
     * and Reset all settings moved to Your data (On this phone), the settings file to Choose what to export.
     */
    fun advanced(context: Context, more: List<SettingsSection> = emptyList()) = SettingsPage(
        id = ADVANCED,
        title = s(context, R.string.plenty_advanced),
        icon = R.drawable.plenty_ic_key,
        description = s(context, R.string.plenty_advanced_desc),
        sections = more.ifEmpty { listOf(onThisPhone(context)) },
    )

    // ------------------------------------------------------------------ About

    /**
     * What the shared About page shows. Everything has a default: the source is worked out from [issuesUrl] (every app
     * sets it), what's new is its releases, the licence GPL-3.0, credits Fossify (whose code the apps grew from).
     */
    class AboutInfo(
        val sourceUrl: String? = null,
        val whatsNewUrl: String? = null,
        val licence: String = "GPL-3.0",
        val licenceUrl: String = "https://www.gnu.org/licenses/gpl-3.0.html",
        /** Name and link (or null) of each credit, after Fossify. */
        val credits: List<Pair<String, String?>> = emptyList(),
        /** Rows of the app's own, before the shared ones (a donation link). Privacy is a shared row: don't add one. */
        val extra: List<SettingsRow> = emptyList(),
        /** Where the Privacy row goes: the family's privacy page, unless the app has its own page there. */
        val privacyUrl: String = "https://apps.plentysoftware.org/privacy/",
    )

    /** The app's source: [AboutInfo.sourceUrl], or its GitHub page from [issuesUrl]. */
    fun sourceUrl(info: AboutInfo) = info.sourceUrl ?: issuesUrl.removeSuffix("/").removeSuffix("/issues")

    /**
     * The About page, the same in every app: the version (tap to copy), Made by Plenty Software, Privacy, the
     * licence, the source code, what's new, and credits.
     */
    fun about(context: Context, info: AboutInfo = AboutInfo(), id: String = ABOUT): SettingsPage {
        val (version, code) = versionOf(context)
        val source = sourceUrl(info)
        val shown = listOfNotNull(version, code?.let { "($it)" }).joinToString(" ").ifEmpty { "?" }
        return SettingsPage(
            id, s(context, R.string.plenty_about), R.drawable.plenty_ic_about, s(context, R.string.plenty_about_desc, appName(context)),
            listOfNotNull(
                SettingsSection(null, info.extra + listOf(
                    // tap to copy: "Copied" shows on the row for a moment on every Android version (13 and later
                    // also show their own clipboard popup, so no toast there)
                    SettingsRow.Action(s(context, R.string.plenty_about_version), s(context, R.string.plenty_about_version_info), value = { shown },
                        confirm = s(context, R.string.plenty_about_version_copied)) { a ->
                        try {
                            val clip = a.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clip.setPrimaryClip(android.content.ClipData.newPlainText(appName(a), "${appName(a)} $shown"))
                        } catch (_: Exception) {
                        }
                    },
                    SettingsRow.Action(s(context, R.string.plenty_about_made_by), value = { "Plenty Software" }) { a -> openLink(a, "https://plentysoftware.org") },
                    // the same in every app: the promise in the ⓘ, the whole privacy page when tapped
                    SettingsRow.Action(s(context, R.string.plenty_about_privacy), s(context, R.string.plenty_privacy_promise)) { a -> openLink(a, info.privacyUrl) },
                    SettingsRow.Action(s(context, R.string.plenty_about_licence), s(context, R.string.plenty_about_licence_info), value = { info.licence }) { a -> openLink(a, info.licenceUrl) },
                    SettingsRow.Action(s(context, R.string.plenty_about_source)) { a -> openLink(a, source) },
                    SettingsRow.Action(s(context, R.string.plenty_about_whats_new)) { a -> openLink(a, info.whatsNewUrl ?: "$source/releases") },
                )),
                SettingsSection(
                    s(context, R.string.plenty_about_credits), listOf(
                        SettingsRow.Action(s(context, R.string.plenty_about_fossify), s(context, R.string.plenty_about_fossify_info)) { a -> openLink(a, "https://www.fossify.org") },
                    ) + info.credits.map { (name, url) ->
                        if (url != null) SettingsRow.Action(name) { a -> openLink(a, url) } else SettingsRow.Note(name)
                    }
                ),
            ),
        )
    }
}
