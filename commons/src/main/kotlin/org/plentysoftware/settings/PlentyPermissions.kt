package org.plentysoftware.settings

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.fossify.commons.R

/**
 * The Permissions page, the same in every Plenty app: each permission the app has, what it's for, whether it's
 * Allowed or Not allowed, and a tap that asks for it (or opens Android's page for it when Android won't ask again),
 * then "App permissions" (Android's page for the app) at the end.
 *
 * By default the list is made from what the app's manifest asks for ([declared]): runtime permissions in plain-words
 * groups (Contacts, Phone, Texts...), plus exact alarms, full-screen alerts, all files and battery when declared. An
 * app can give its own words for what a group is for ([why]), add its own ([Need], e.g. [role] for being the default
 * phone app), or pass a complete list to [SharedPages.main] (`permissions = ...`).
 */
object PlentyPermissions {
    /** One permission (or a group that's allowed together). [allowed] is checked each time the page is drawn. */
    class Need(
        val id: String,
        val title: String,
        val why: String,
        val allowed: (Context) -> Boolean,
        val ask: (Activity) -> Unit,
    )

    /** What each group is for, by group id, set by the app at start (otherwise the shared words). */
    @Volatile
    var why: Map<String, String> = emptyMap()

    const val CAMERA = "camera"
    const val NOTIFICATIONS = "notifications"
    const val CONTACTS = "contacts"
    const val PHONE = "phone"
    const val CALL_LOG = "call_log"
    const val TEXTS = "texts"
    const val MICROPHONE = "microphone"
    const val LOCATION = "location"
    const val CALENDAR = "calendar"
    const val PHOTOS = "photos"
    const val AUDIO = "audio"
    const val STORAGE = "storage"
    const val NEARBY = "nearby"
    const val ACTIVITY = "activity"
    const val EXACT_ALARMS = "exact_alarms"
    const val FULL_SCREEN = "full_screen"
    const val ALL_FILES = "all_files"
    const val BATTERY = "battery"

    /** Runtime permission groups, in the order they're listed. */
    private val GROUPS: List<Triple<String, List<String>, Pair<Int, Int>>> = listOf(
        Triple(NOTIFICATIONS, listOf("android.permission.POST_NOTIFICATIONS"), R.string.plenty_perm_notifications to R.string.plenty_perm_notifications_why),
        Triple(CONTACTS, listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS, Manifest.permission.GET_ACCOUNTS), R.string.plenty_perm_contacts to R.string.plenty_perm_contacts_why),
        Triple(PHONE, listOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.ANSWER_PHONE_CALLS), R.string.plenty_perm_phone to R.string.plenty_perm_phone_why),
        Triple(CALL_LOG, listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG), R.string.plenty_perm_call_log to R.string.plenty_perm_call_log_why),
        Triple(TEXTS, listOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.RECEIVE_MMS), R.string.plenty_perm_texts to R.string.plenty_perm_texts_why),
        Triple(MICROPHONE, listOf(Manifest.permission.RECORD_AUDIO), R.string.plenty_perm_microphone to R.string.plenty_perm_microphone_why),
        Triple(CAMERA, listOf(Manifest.permission.CAMERA), R.string.plenty_perm_camera to R.string.plenty_perm_camera_why),
        Triple(LOCATION, listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), R.string.plenty_perm_location to R.string.plenty_perm_location_why),
        Triple(CALENDAR, listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), R.string.plenty_perm_calendar to R.string.plenty_perm_calendar_why),
        Triple(PHOTOS, listOf("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO"), R.string.plenty_perm_photos to R.string.plenty_perm_photos_why),
        Triple(AUDIO, listOf("android.permission.READ_MEDIA_AUDIO"), R.string.plenty_perm_audio to R.string.plenty_perm_audio_why),
        Triple(STORAGE, listOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), R.string.plenty_perm_storage to R.string.plenty_perm_storage_why),
        Triple(NEARBY, listOf("android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_SCAN", "android.permission.NEARBY_WIFI_DEVICES"), R.string.plenty_perm_nearby to R.string.plenty_perm_nearby_why),
        Triple(ACTIVITY, listOf(Manifest.permission.ACTIVITY_RECOGNITION), R.string.plenty_perm_activity to R.string.plenty_perm_activity_why),
    )

    /** Permissions that only exist from a version of Android (asking for them earlier does nothing). */
    private val SINCE = mapOf(
        "android.permission.POST_NOTIFICATIONS" to 33, "android.permission.READ_MEDIA_IMAGES" to 33,
        "android.permission.READ_MEDIA_VIDEO" to 33, "android.permission.READ_MEDIA_AUDIO" to 33,
        "android.permission.BLUETOOTH_CONNECT" to 31, "android.permission.BLUETOOTH_SCAN" to 31,
        "android.permission.NEARBY_WIFI_DEVICES" to 33, Manifest.permission.ACTIVITY_RECOGNITION to 29,
        Manifest.permission.ANSWER_PHONE_CALLS to 26, Manifest.permission.READ_PHONE_NUMBERS to 26,
    )

    /** Permissions Android stopped granting (storage on Android 13 and later: photos, videos and audio instead). */
    private val UNTIL = mapOf(Manifest.permission.READ_EXTERNAL_STORAGE to 32, Manifest.permission.WRITE_EXTERNAL_STORAGE to 29)

    private fun applies(p: String) = Build.VERSION.SDK_INT >= (SINCE[p] ?: 0) && Build.VERSION.SDK_INT <= (UNTIL[p] ?: Int.MAX_VALUE)

    /** What the app's manifest asks for. */
    fun requested(context: Context): Set<String> = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet().orEmpty()
    } catch (_: Exception) {
        emptySet()
    }

    private fun granted(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    /** A group of runtime permissions: allowed when every one of them that applies here is granted. */
    fun runtime(context: Context, id: String, permissions: List<String>, title: String, whyText: String): Need {
        val list = permissions.filter { applies(it) }
        return Need(id, title, why[id] ?: whyText, { c -> list.all { granted(c, it) } }) { a -> request(a, list) }
    }

    /**
     * Asks Android for [permissions]. If it won't ask any more (turned down twice, or "don't ask again"), opens
     * Android's page for the app instead, where it can be allowed by hand.
     */
    fun request(activity: Activity, permissions: List<String>) {
        val missing = permissions.filter { !granted(activity, it) }
        if (missing.isEmpty()) return SharedPages.openAppDetails(activity)
        val asked = activity.getSharedPreferences(ASKED_FILE, Context.MODE_PRIVATE)
        val askedBefore = missing.any { asked.getBoolean(it, false) }
        val canAsk = !askedBefore || missing.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        if (!canAsk) return SharedPages.openAppDetails(activity)
        asked.edit().apply { missing.forEach { putBoolean(it, true) } }.apply()
        try {
            ActivityCompat.requestPermissions(activity, missing.toTypedArray(), REQUEST)
        } catch (_: Exception) {
            SharedPages.openAppDetails(activity)
        }
    }

    /** Where it's noted which permissions were asked for already (this phone only; never in a settings file). */
    private const val ASKED_FILE = "plenty_permissions_asked"
    const val REQUEST = 0x504c

    /** Notifications: on every Android version (from 13 a permission, before that Android's switch for the app). */
    fun notifications(context: Context): Need = Need(
        NOTIFICATIONS, context.getString(R.string.plenty_perm_notifications), why[NOTIFICATIONS] ?: context.getString(R.string.plenty_perm_notifications_why),
        { c -> NotificationManagerCompat.from(c).areNotificationsEnabled() },
    ) { a ->
        if (Build.VERSION.SDK_INT >= 33 && !granted(a, "android.permission.POST_NOTIFICATIONS")) {
            request(a, listOf("android.permission.POST_NOTIFICATIONS"))
        } else {
            SharedPages.openNotificationSettings(a)
        }
    }

    /** Alarms and reminders at the exact minute (Android 12 and later ask for it). */
    fun exactAlarms(context: Context): Need = Need(
        EXACT_ALARMS, context.getString(R.string.plenty_perm_exact_alarms), why[EXACT_ALARMS] ?: context.getString(R.string.plenty_perm_exact_alarms_why),
        { c -> Build.VERSION.SDK_INT < 31 || (c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() ?: true) },
    ) { a -> open(a, if (Build.VERSION.SDK_INT >= 31) Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM else null, withPackage = true) }

    /** Alerts that fill the screen (alarms, calls) even when the phone is locked (Android 14 and later ask). */
    fun fullScreen(context: Context): Need = Need(
        FULL_SCREEN, context.getString(R.string.plenty_perm_full_screen), why[FULL_SCREEN] ?: context.getString(R.string.plenty_perm_full_screen_why),
        { c -> Build.VERSION.SDK_INT < 34 || (c.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: true) },
    ) { a -> open(a, if (Build.VERSION.SDK_INT >= 34) Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT else null, withPackage = true) }

    /** Every file on the phone (a file manager). */
    fun allFiles(context: Context): Need = Need(
        ALL_FILES, context.getString(R.string.plenty_perm_all_files), why[ALL_FILES] ?: context.getString(R.string.plenty_perm_all_files_why),
        { _ -> Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager() },
    ) { a -> open(a, if (Build.VERSION.SDK_INT >= 30) Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION else null, withPackage = true) }

    /** Running in the background without Android's battery saving stopping it (alarms, sync). */
    fun battery(context: Context): Need = Need(
        BATTERY, context.getString(R.string.plenty_perm_battery), why[BATTERY] ?: context.getString(R.string.plenty_perm_battery_why),
        { c -> c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) ?: true },
    ) { a -> open(a, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, withPackage = false) }

    /**
     * Being the phone's default app for something (an Android role: RoleManager.ROLE_DIALER, ROLE_SMS...). [ask]
     * is the app's own way to ask (e.g. DefaultAppGuide), which explains the steps when Android won't ask.
     */
    fun role(id: String, title: String, whyText: String, role: String, ask: (Activity) -> Unit): Need = Need(
        id, title, why[id] ?: whyText,
        { c ->
            if (Build.VERSION.SDK_INT < 29) true else {
                val rm = c.getSystemService(android.app.role.RoleManager::class.java)
                rm == null || !rm.isRoleAvailable(role) || rm.isRoleHeld(role)
            }
        },
        ask,
    )

    /** Opens one of Android's permission pages for this app ([action]), or the app's page if it can't. */
    private fun open(activity: Activity, action: String?, withPackage: Boolean) {
        if (action != null) {
            val i = Intent(action).apply { if (withPackage) data = Uri.fromParts("package", activity.packageName, null) }
            try {
                activity.startActivity(i)
                return
            } catch (_: Exception) {
            }
        }
        SharedPages.openAppDetails(activity)
    }

    /**
     * Everything the app's manifest asks for that the person can allow or not: runtime groups (those that apply on
     * this Android version), then exact alarms, full-screen alerts, all files and battery when declared.
     */
    fun declared(context: Context): List<Need> {
        val asked = requested(context)
        val out = ArrayList<Need>()
        for ((id, perms, words) in GROUPS) {
            val mine = perms.filter { it in asked && applies(it) }
            if (mine.isEmpty()) {
                // notifications: before Android 13 there's no permission, but the app's switch still counts
                if (id == NOTIFICATIONS && "android.permission.POST_NOTIFICATIONS" in asked) out.add(notifications(context))
                continue
            }
            out.add(if (id == NOTIFICATIONS) notifications(context) else runtime(context, id, mine, context.getString(words.first), context.getString(words.second)))
        }
        if ("android.permission.SCHEDULE_EXACT_ALARM" in asked || "android.permission.USE_EXACT_ALARM" in asked) {
            // USE_EXACT_ALARM is granted at install: only SCHEDULE_EXACT_ALARM can be turned off
            if ("android.permission.USE_EXACT_ALARM" !in asked) out.add(exactAlarms(context))
        }
        if ("android.permission.USE_FULL_SCREEN_INTENT" in asked && Build.VERSION.SDK_INT >= 34) out.add(fullScreen(context))
        if ("android.permission.MANAGE_EXTERNAL_STORAGE" in asked && Build.VERSION.SDK_INT >= 30) out.add(allFiles(context))
        if ("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in asked) out.add(battery(context))
        return out
    }

    /**
     * The Permissions page: each of [needs] (what it's for behind its ⓘ, Allowed or Not allowed on the right, a tap to
     * ask), [more] rows an app still passes the old way, then Android's page for the app.
     */
    fun page(context: Context, needs: List<Need>, more: List<SettingsRow> = emptyList(), id: String = SharedPages.PERMISSIONS): SettingsPage {
        val s = { r: Int -> context.getString(r) }
        val rows = needs.map { n ->
            SettingsRow.Action(n.title, n.why, value = {
                s(if (try { n.allowed(context) } catch (_: Exception) { false }) R.string.plenty_perm_allowed else R.string.plenty_perm_not_allowed)
            }) { a -> n.ask(a) }
        }
        return SettingsPage(
            id, s(R.string.plenty_section_permissions), R.drawable.plenty_ic_shield, s(R.string.plenty_perm_desc),
            listOfNotNull(
                if (rows.isEmpty() && more.isEmpty()) SettingsSection(null, listOf(SettingsRow.Note(s(R.string.plenty_perm_none)))) else null,
                if (rows.isNotEmpty()) SettingsSection(null, rows) else null,
                if (more.isNotEmpty()) SettingsSection(null, more) else null,
                SettingsSection(
                    s(R.string.plenty_notifications_android_label), listOf(
                        SettingsRow.Action(s(R.string.plenty_permissions_system), s(R.string.plenty_permissions_system_info), icon = R.drawable.plenty_ic_shield) { a ->
                            SharedPages.openAppDetails(a)
                        },
                    )
                ),
            ),
        )
    }
}
