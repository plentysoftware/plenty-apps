package org.plentysoftware.connect

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import org.plentysoftware.ui.PlentyDialogs
import org.fossify.commons.R
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * "Welcome back, Declan": when this app opens (installed later, or updated) and isn't joined, but another Plenty
 * app on this phone is, it asks once: Connect this app, or No, leave separate. Leave separate is never asked
 * again; the app stays on its own until it's joined by hand (scanning the server's QR code in its Plenty
 * Connect page). Asked on the app's main screen only, after its first-start welcome (which asks the same).
 */
object ConnectWelcomeBack {
    private const val PREFS = "plenty_connect_app"
    private const val NEVER = "welcome_back_never"
    @Volatile
    private var asked = false
    @Volatile
    private var watching = false

    fun never(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(NEVER, false)
    fun setNever(c: Context, on: Boolean) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(NEVER, on).apply()

    fun watch(app: Application) {
        if (watching) return
        watching = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = maybeAsk(activity)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun isMain(activity: Activity): Boolean {
        val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName)?.component ?: return false
        return activity.componentName == launch || activity.intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true
    }

    fun maybeAsk(activity: Activity) {
        if (asked || never(activity) || !isMain(activity)) return
        if (!org.plentysoftware.welcome.PlentyWelcome.done(activity)) return // the first-start welcome asks this itself
        if (Connect.client(activity).isJoined) return
        asked = true
        ensureBackgroundThread {
            val st = ConnectFamily.joinedHere(activity) ?: return@ensureBackgroundThread
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || Connect.client(activity).isJoined) return@runOnUiThread
                PlentyDialogs.show(
                    activity,
                    activity.getString(R.string.plenty_connect_welcome_back, st.person ?: ""),
                    activity.getString(R.string.plenty_connect_welcome_back_ask, st.house ?: ""),
                    activity.getString(R.string.plenty_connect_connect_this), { connect(activity, st) },
                    activity.getString(R.string.plenty_connect_leave_separate), { setNever(activity, true) },
                )
            }
        }
    }

    private fun connect(activity: Activity, st: ConnectFamily.Status) {
        activity.toast(R.string.plenty_connect_connecting)
        ensureBackgroundThread {
            val problem = try {
                ConnectFamily.joinThrough(activity, st)
                ConnectSync.soon(activity, 2)
                null
            } catch (e: Exception) {
                e.message ?: activity.getString(R.string.plenty_connect_failed)
            }
            activity.runOnUiThread {
                activity.toast(problem ?: activity.getString(R.string.plenty_connect_joined, st.house ?: ""))
            }
        }
    }
}
