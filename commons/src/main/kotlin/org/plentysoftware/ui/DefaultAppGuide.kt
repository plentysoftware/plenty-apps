package org.plentysoftware.ui

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import org.fossify.commons.R

/**
 * Being the default phone, SMS, calendar or contacts app.
 *
 * Phone and SMS have an Android "role" the app asks for. Only if that comes back without it does this show clear,
 * numbered steps: on Android 13 and later an app installed from GitHub, F-Droid or Obtainium has to have its
 * restricted settings allowed first; on older Android you just pick it in Default apps.
 *
 * Calendar and contacts have no role: Android remembers an app per kind of file or link ("Open by default").
 * [openByDefault] explains that in steps, and is offered once on first open and from settings.
 */
object DefaultAppGuide {
    const val PHONE = "phone"
    const val TEXTS = "texts"
    const val CALENDAR = "calendar"
    const val CONTACTS = "contacts"

    /** Whether the role is held now (true on older Android, where there's no role to check). */
    fun holds(activity: Activity, which: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        val rm = activity.getSystemService(RoleManager::class.java) ?: return true
        val role = if (which == PHONE) RoleManager.ROLE_DIALER else RoleManager.ROLE_SMS
        return !rm.isRoleAvailable(role) || rm.isRoleHeld(role)
    }

    private fun appName(activity: Activity) = try {
        activity.packageManager.getApplicationLabel(activity.applicationInfo).toString()
    } catch (_: Exception) {
        "this app"
    }

    /** Shows the steps only if the app still isn't the default for [which] after asking. */
    fun afterAsking(activity: Activity, which: String) {
        if (activity.isFinishing || activity.isDestroyed || holds(activity, which)) return
        val name = appName(activity)
        val kind = activity.getString(if (which == PHONE) R.string.plenty_default_phone else R.string.plenty_default_texts)
        val role = activity.getString(if (which == PHONE) R.string.plenty_steps_phone_role else R.string.plenty_steps_sms_role)
        val restricted = Build.VERSION.SDK_INT >= 33
        val steps = if (restricted) listOf(
            activity.getString(R.string.plenty_steps_r1),
            activity.getString(R.string.plenty_steps_r2),
            activity.getString(R.string.plenty_steps_r3),
        ) else listOf(
            activity.getString(R.string.plenty_steps_d1),
            activity.getString(R.string.plenty_steps_d2, role),
            activity.getString(R.string.plenty_steps_d3, name),
        )
        PlentyDialogs.steps(
            activity,
            title = activity.getString(R.string.plenty_steps_title, name, kind),
            intro = activity.getString(R.string.plenty_steps_intro),
            steps = steps,
            note = if (restricted) activity.getString(R.string.plenty_steps_r_note) else null,
            yes = activity.getString(if (restricted) R.string.plenty_default_open_info else R.string.plenty_default_open_defaults),
            onYes = { open(activity, restricted) },
            no = activity.getString(R.string.plenty_default_later),
        )
    }

    /** Calendar or contacts: how to make this app the one that opens invites or contact cards. */
    fun openByDefault(activity: Activity, which: String, onDone: () -> Unit = {}) {
        if (activity.isFinishing || activity.isDestroyed) return
        val name = appName(activity)
        val kind = activity.getString(if (which == CALENDAR) R.string.plenty_calendar_kind else R.string.plenty_contacts_kind)
        val thing = activity.getString(if (which == CALENDAR) R.string.plenty_calendar_thing else R.string.plenty_contacts_thing)
        PlentyDialogs.steps(
            activity,
            title = activity.getString(R.string.plenty_open_by_default_title, name),
            intro = activity.getString(R.string.plenty_open_by_default_intro, kind, name),
            steps = listOf(
                activity.getString(R.string.plenty_open_by_default_1, thing),
                activity.getString(R.string.plenty_open_by_default_2, name),
                activity.getString(R.string.plenty_open_by_default_3),
            ),
            note = activity.getString(R.string.plenty_open_by_default_note),
            yes = activity.getString(R.string.plenty_got_it),
            onYes = onDone,
        )
    }

    private const val ASKED = "plenty_open_by_default_asked"

    /** Once, after the welcome: offers the open-by-default steps for calendar or contacts. */
    fun offerOnce(activity: Activity, which: String) {
        val prefs = activity.getSharedPreferences("Prefs", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean(ASKED, false)) return
        prefs.edit().putBoolean(ASKED, true).apply()
        openByDefault(activity, which)
    }

    /** A settings row (Sync and your data) for calendar or contacts apps. */
    fun row(activity: android.content.Context, which: String) = org.plentysoftware.settings.SettingsRow.Action(
        activity.getString(R.string.plenty_set_default),
        activity.getString(
            R.string.plenty_set_default_info,
            activity.getString(if (which == CALENDAR) R.string.plenty_calendar_thing else R.string.plenty_contacts_thing),
        ),
    ) { openByDefault(it, which) }

    fun open(activity: Activity, appInfo: Boolean) {
        try {
            activity.startActivity(
                if (appInfo) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
                else Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            )
        } catch (_: Exception) {
            try {
                activity.startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }
}
