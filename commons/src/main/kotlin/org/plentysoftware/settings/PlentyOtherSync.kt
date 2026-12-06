package org.plentysoftware.settings

import android.app.Activity
import android.content.Context

/**
 * Other ways to sync, under Plenty Connect: local folders, and phone-to-phone sync (QR pairing, encrypted, over
 * Wi-Fi). The page and its row on the main page only show once something is registered here, so a release never
 * shows a way that isn't there yet.
 *
 * The hook for the sync engines (and any app with a way of its own): call [register] when the app starts, once per
 * way, with its row. Each way is a row on the Other ways to sync page; it opens its own page or screen.
 */
object PlentyOtherSync {
    /** One way to sync: its name, what it does (behind its ⓘ), whether it's set up, and what a tap does. */
    class Way(
        val id: String,
        val title: (Context) -> String,
        val info: (Context) -> String? = { null },
        val value: (Context) -> String? = { null },
        val available: (Context) -> Boolean = { true },
        val open: (Activity) -> Unit,
    )

    @Volatile
    private var ways: List<Way> = emptyList()

    /** Adds (or replaces, by id) a way to sync. */
    fun register(way: Way) {
        ways = ways.filter { it.id != way.id } + way
    }

    fun unregister(id: String) {
        ways = ways.filter { it.id != id }
    }

    @Volatile
    private var pages: Map<String, (Context, () -> Unit) -> SettingsPage> = emptyMap()

    /**
     * A page a way opens (its own settings page, drawn like any other: open it with
     * `PlentySettingsScreen.open(activity, activity.javaClass, id)` from [Way.open]). [SharedPages.shared] finds it.
     */
    fun registerPage(id: String, build: (Context, () -> Unit) -> SettingsPage) {
        pages = pages + (id to build)
    }

    /** A page registered with [registerPage], or null. */
    fun pageFor(context: Context, id: String, redraw: () -> Unit): SettingsPage? = pages[id]?.let {
        try {
            it(context, redraw)
        } catch (_: Exception) {
            null
        }
    }

    /** The ways that can be used on this phone. */
    fun available(context: Context): List<Way> = ways.filter {
        try {
            it.available(context)
        } catch (_: Exception) {
            false
        }
    }

    fun hasAny(context: Context) = available(context).isNotEmpty()

    /** The Other ways to sync page. */
    fun page(context: Context): SettingsPage = SettingsPage(
        SharedPages.OTHER_SYNC, context.getString(org.fossify.commons.R.string.plenty_other_sync), org.fossify.commons.R.drawable.plenty_ic_sync,
        context.getString(org.fossify.commons.R.string.plenty_other_sync_desc),
        listOf(
            SettingsSection(null, available(context).map { w ->
                SettingsRow.Action(w.title(context), w.info(context), value = { w.value(context) }) { a -> w.open(a) }
            }),
        ),
    )
}
