package org.plentysoftware.connect

import android.content.Context
import android.os.Build
import org.plentysoftware.PlentyApps

/** The Plenty Connect client for this app, set up with the app's name and version. */
object Connect {
    fun appKey(context: Context) = PlentyApps.id(context.packageName).substringAfterLast('.')

    fun appVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }

    /** Runs when this app leaves the server (here or because the whole phone left): the app forgets what it pulled. */
    @Volatile
    var onLeft: ((Context) -> Unit)? = null

    fun client(context: Context) = ConnectClient(context, appKey(context), appVersion(context))

    /** "Pixel 8", "Galaxy S24" and so on: what the server calls this phone until it's renamed there. */
    fun deviceName(): String {
        val model = Build.MODEL ?: "Phone"
        val maker = Build.MANUFACTURER ?: ""
        return if (model.startsWith(maker, ignoreCase = true) || maker.isEmpty()) model else "${maker.replaceFirstChar { it.uppercase() }} $model"
    }

    /**
     * Which phone this is, for the server to show every Plenty app on it as one device: Android's ID for this app's
     * signing key (the same for every Plenty app on the phone, different for any other signer), hashed so the ID
     * itself never leaves the phone. Null if Android won't say.
     */
    fun group(context: Context): String? = try {
        val id = android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)
        if (id.isNullOrBlank()) null else ConnectProtocol.b64u(ConnectProtocol.sha256("plenty-connect-device\n$id".toByteArray())).take(32)
    } catch (_: Exception) {
        null
    }

    @Volatile
    private var installId: String? = null

    /**
     * Which install of this app this is (0.11): made once, kept until the app is uninstalled. It's kept in Android's
     * no-backup folder, so a reinstall that gets the app's settings back from a backup is still a new install: the
     * server then gives it a device of its own instead of the old install's (whose ids it would write over).
     */
    @Synchronized
    fun install(context: Context): String {
        installId?.let { return it }
        val f = java.io.File(context.applicationContext.noBackupFilesDir, "plenty_connect_install")
        try {
            f.readText().trim().takeIf { it.matches(Regex("[A-Za-z0-9_-]{16,64}")) }?.let {
                installId = it
                return it
            }
        } catch (_: Exception) {
        }
        val id = ConnectProtocol.b64u(ByteArray(16).also { java.security.SecureRandom().nextBytes(it) })
        try {
            f.writeText(id)
        } catch (_: Exception) {
        }
        installId = id
        return id
    }

    /** How often to sync in the background, in minutes: the same for every Plenty app on the phone. */
    val INTERVALS = listOf(15, 30, 60, 360, 720, 1440)
    fun syncMinutes(context: Context) = prefs(context).getInt("sync_minutes", 15).let { if (it in INTERVALS) it else 15 }
    fun setSyncMinutes(context: Context, minutes: Int) = prefs(context).edit().putInt("sync_minutes", minutes).apply()

    private fun prefs(context: Context) = context.getSharedPreferences("plenty_connect_app", Context.MODE_PRIVATE)

    /** When this app last finished sending to the server (ms), or 0. */
    fun lastSync(context: Context) = prefs(context).getLong("last_sync", 0)
    fun setLastSync(context: Context, at: Long) = prefs(context).edit().putLong("last_sync", at).apply()
    fun lastProblem(context: Context): String? = prefs(context).getString("last_problem", null)
    fun setLastProblem(context: Context, problem: String?) = prefs(context).edit().putString("last_problem", problem).apply()

    /** Which kinds of data this app sends (each app lists its own kinds). On unless turned off. */
    fun sends(context: Context, kind: String) = prefs(context).getBoolean("send_$kind", true)
    fun setSends(context: Context, kind: String, on: Boolean) = prefs(context).edit().putBoolean("send_$kind", on).apply()
}
