package family.plenty.ui

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.R

/**
 * Android 15 and later won't let an app that wasn't installed from an app store (one from GitHub, F-Droid or
 * Obtainium) be the phone or texting app, or read texts, until you allow its "restricted settings". This
 * explains that in plain words and opens the right page. Call it when asking to be the default app came back
 * without it.
 */
object DefaultAppGuide {
    const val PHONE = "phone"
    const val TEXTS = "texts"

    /** Whether the role is held now (true on older Android, where there's no role to check). */
    fun holds(activity: Activity, which: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        val rm = activity.getSystemService(RoleManager::class.java) ?: return true
        val role = if (which == PHONE) RoleManager.ROLE_DIALER else RoleManager.ROLE_SMS
        return !rm.isRoleAvailable(role) || rm.isRoleHeld(role)
    }

    /** Shows the guide if the app still isn't the default for [which] (after asking). */
    fun afterAsking(activity: Activity, which: String) {
        if (activity.isFinishing || activity.isDestroyed || holds(activity, which)) return
        val restricted = Build.VERSION.SDK_INT >= 33
        val message = activity.getString(
            if (restricted) R.string.plenty_default_restricted else R.string.plenty_default_declined,
            activity.getString(if (which == PHONE) R.string.plenty_default_phone else R.string.plenty_default_texts),
        )
        AlertDialog.Builder(activity)
            .setTitle(R.string.plenty_default_title)
            .setMessage(message)
            .setPositiveButton(if (restricted) R.string.plenty_default_open_info else R.string.plenty_default_open_defaults) { _, _ -> open(activity, restricted) }
            .setNegativeButton(R.string.plenty_default_later, null)
            .show()
    }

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
