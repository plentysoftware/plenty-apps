package family.plenty.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import family.plenty.theme.PlentyTheme
import org.fossify.commons.R
import org.fossify.commons.extensions.baseConfig
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL

/** Settings pages every Plenty app has, worded and laid out the same everywhere. */
object SharedPages {
    const val MAKE_IT_YOURS = "make_it_yours"
    const val ACCESSIBILITY = "accessibility"

    fun makeItYours(context: Context) = SettingsPage(
        id = MAKE_IT_YOURS,
        title = context.getString(R.string.plenty_make_it_yours),
        icon = R.drawable.plenty_ic_palette,
        description = context.getString(R.string.plenty_make_it_yours_desc),
        sections = listOf(
            SettingsSection(
                null, listOf(
                    SettingsRow.Choice(
                        title = context.getString(R.string.plenty_theme),
                        info = context.getString(R.string.plenty_theme_info),
                        options = {
                            listOf(
                                PlentyTheme.FOLLOW_PHONE to context.getString(R.string.plenty_theme_follow),
                                PlentyTheme.LIGHT to context.getString(R.string.plenty_theme_light),
                                PlentyTheme.DARK to context.getString(R.string.plenty_theme_dark),
                                PlentyTheme.BLACK to context.getString(R.string.plenty_theme_black),
                            )
                        },
                        get = { PlentyTheme.themeMode(context) },
                        set = { PlentyTheme.setThemeMode(context, it) },
                    ),
                )
            ),
            SettingsSection(
                context.getString(R.string.plenty_colours_label), listOf(
                    SettingsRow.Colour(
                        title = context.getString(R.string.plenty_bar_colour),
                        info = context.getString(R.string.plenty_bar_colour_info),
                        palette = PlentyTheme.BAR_COLORS,
                        get = { PlentyTheme.barColor(context) },
                        set = { PlentyTheme.setBarColor(context, it) },
                    ),
                    SettingsRow.Colour(
                        title = context.getString(R.string.plenty_accent_colour),
                        info = context.getString(R.string.plenty_accent_colour_info),
                        palette = PlentyTheme.ACCENT_COLORS,
                        get = { PlentyTheme.accentColor(context) },
                        set = { PlentyTheme.setAccentColor(context, it) },
                    ),
                    SettingsRow.Action(
                        title = context.getString(R.string.plenty_reset_colours),
                        visible = {
                            PlentyTheme.barColor(context) != PlentyTheme.DEFAULT_BAR || PlentyTheme.accentColor(context) != PlentyTheme.DEFAULT_ACCENT
                        },
                    ) {
                        PlentyTheme.setBarColor(context, PlentyTheme.DEFAULT_BAR)
                        PlentyTheme.setAccentColor(context, PlentyTheme.DEFAULT_ACCENT)
                    },
                )
            ),
        )
    )

    fun accessibility(context: Context) = SettingsPage(
        id = ACCESSIBILITY,
        title = context.getString(R.string.plenty_accessibility),
        icon = R.drawable.plenty_ic_accessibility,
        description = context.getString(R.string.plenty_accessibility_desc),
        sections = listOf(
            SettingsSection(
                null, listOf(
                    SettingsRow.Choice(
                        title = context.getString(R.string.plenty_text_size),
                        info = context.getString(R.string.plenty_text_size_info),
                        options = {
                            listOf(
                                FONT_SIZE_SMALL to context.getString(R.string.plenty_text_small),
                                FONT_SIZE_MEDIUM to context.getString(R.string.plenty_text_normal),
                                FONT_SIZE_LARGE to context.getString(R.string.plenty_text_large),
                                FONT_SIZE_EXTRA_LARGE to context.getString(R.string.plenty_text_extra_large),
                            )
                        },
                        get = { context.baseConfig.fontSize },
                        set = { context.baseConfig.fontSize = it },
                    ),
                    SettingsRow.Toggle(
                        title = context.getString(R.string.plenty_high_contrast),
                        info = context.getString(R.string.plenty_high_contrast_info),
                        get = { PlentyTheme.highContrast(context) },
                        set = { PlentyTheme.setHighContrast(context, it) },
                    ),
                    SettingsRow.Toggle(
                        title = context.getString(R.string.plenty_reduce_motion),
                        info = context.getString(R.string.plenty_reduce_motion_info),
                        get = { PlentyTheme.reduceMotion(context) },
                        set = { PlentyTheme.setReduceMotion(context, it) },
                    ),
                    SettingsRow.Toggle(
                        title = context.getString(R.string.plenty_switch_marks),
                        info = context.getString(R.string.plenty_switch_marks_info),
                        get = { context.baseConfig.showCheckmarksOnSwitches },
                        set = { context.baseConfig.showCheckmarksOnSwitches = it },
                    ),
                )
            ),
            SettingsSection(
                null, listOf(
                    SettingsRow.Note(context.getString(R.string.plenty_screen_reader_note)),
                    SettingsRow.Action(title = context.getString(R.string.plenty_phone_accessibility)) { activity: Activity ->
                        try {
                            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        } catch (_: Exception) {
                        }
                    },
                )
            ),
        )
    )

    /** Whether a changed row means the screen's colours must be redrawn. */
    fun changesLook(row: SettingsRow, context: Context) =
        row.title in setOf(
            context.getString(R.string.plenty_theme),
            context.getString(R.string.plenty_bar_colour),
            context.getString(R.string.plenty_accent_colour),
            context.getString(R.string.plenty_reset_colours),
            context.getString(R.string.plenty_high_contrast),
            context.getString(R.string.plenty_switch_marks),
            context.getString(R.string.plenty_text_size),
        )
}
