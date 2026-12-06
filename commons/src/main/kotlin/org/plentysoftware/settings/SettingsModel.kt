package org.plentysoftware.settings

import android.app.Activity

/**
 * A settings page, Restock style: a header card (icon, name, what this page is for), then cards of rows,
 * with small labels between the cards. Every setting can carry an explanation, shown in a card when its
 * ⓘ is tapped. Pages are plain data so each app describes its own and [PlentySettingsActivity] draws them.
 */
class SettingsPage(
    val id: String,
    val title: String,
    val icon: Int,
    val description: String,
    val sections: List<SettingsSection>,
    /** Set by [SharedPages.main] only: the main page has the shape every Plenty app shares. */
    val shape: String? = null,
)

class SettingsSection(val label: String?, val rows: List<SettingsRow>)

sealed class SettingsRow {
    abstract val title: String
    /** Shown when the ⓘ next to the setting is tapped. Null: no ⓘ. */
    abstract val info: String?
    /** Hidden rows aren't drawn (for settings that don't apply on this phone). */
    abstract val visible: () -> Boolean

    /** Opens another settings page. */
    class Page(
        override val title: String,
        val icon: Int,
        val pageId: String,
        val summary: () -> String? = { null },
        override val visible: () -> Boolean = { true },
    ) : SettingsRow() {
        override val info: String? = null
    }

    /** On or off. */
    class Toggle(
        override val title: String,
        override val info: String? = null,
        val get: () -> Boolean,
        val set: (Boolean) -> Unit,
        val summary: () -> String? = { null },
        override val visible: () -> Boolean = { true },
    ) : SettingsRow()

    /** One of a few choices, picked from a list. */
    class Choice<T>(
        override val title: String,
        override val info: String? = null,
        val options: () -> List<Pair<T, String>>,
        val get: () -> T,
        val set: (T) -> Unit,
        override val visible: () -> Boolean = { true },
    ) : SettingsRow()

    /** Does something when tapped (opens a screen, starts an export...). [value] is shown on the right. */
    class Action(
        override val title: String,
        override val info: String? = null,
        val value: () -> String? = { null },
        val danger: Boolean = false,
        override val visible: () -> Boolean = { true },
        /** An icon on an accent tile, like a page row (Help, Send feedback, Recycle bin). */
        val icon: Int? = null,
        /** False: just a setting's value to read (Encrypted link: On), nothing happens on a tap and it doesn't look tappable. */
        val tappable: Boolean = true,
        /** Shown on the row for a moment after a tap, in place of its value ("Copied"). */
        val confirm: String? = null,
        val onClick: (Activity) -> Unit,
    ) : SettingsRow()

    /** A colour, picked from a palette or the colour wheel. */
    class Colour(
        override val title: String,
        override val info: String? = null,
        val palette: List<Int>,
        val get: () -> Int,
        val set: (Int) -> Unit,
        override val visible: () -> Boolean = { true },
    ) : SettingsRow()

    /** Anything else (a live preview, a picker): the view is built each time the page is drawn. */
    class Custom(
        override val title: String,
        override val visible: () -> Boolean = { true },
        val build: (Activity) -> android.view.View,
    ) : SettingsRow() {
        override val info: String? = null
    }

    /** Just words, for a short note inside a card. */
    class Note(
        override val title: String,
        override val visible: () -> Boolean = { true },
    ) : SettingsRow() {
        override val info: String? = null
    }
}
