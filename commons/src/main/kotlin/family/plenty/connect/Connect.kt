package family.plenty.connect

import android.content.Context
import android.os.Build
import family.plenty.PlentyApps

/** The Plenty Connect client for this app, set up with the app's name and version. */
object Connect {
    fun appKey(context: Context) = PlentyApps.id(context.packageName).substringAfterLast('.')

    fun appVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }

    fun client(context: Context) = ConnectClient(context, appKey(context), appVersion(context))

    /** "Pixel 8", "Galaxy S24" and so on: what the server calls this phone until it's renamed there. */
    fun deviceName(): String {
        val model = Build.MODEL ?: "Phone"
        val maker = Build.MANUFACTURER ?: ""
        return if (model.startsWith(maker, ignoreCase = true) || maker.isEmpty()) model else "${maker.replaceFirstChar { it.uppercase() }} $model"
    }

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
