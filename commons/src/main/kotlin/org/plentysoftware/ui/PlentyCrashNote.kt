package org.plentysoftware.ui

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.startup.Initializer
import org.fossify.commons.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * "Calendar closed unexpectedly": when a Plenty app crashes, what went wrong (the stack trace, the app's version,
 * Android's version and the phone) is written to a file in the app's own storage. The next time the app opens, it
 * says so once and offers Copy details, to paste into a message or a GitHub issue. Nothing is sent anywhere.
 *
 * Every app gets this without doing anything: it starts with the app (androidx Startup, see the shared manifest),
 * before the app's own code runs.
 */
object PlentyCrashNote {
    private const val FILE = "plenty_crash.txt"
    private const val MAX = 60_000

    @Volatile
    private var installed = false

    @Volatile
    private var shown = false

    fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    /** Keeps what went wrong when the app crashes, then lets Android close it as usual. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                write(app, thread, error)
            } catch (_: Throwable) {
                // never get in the way of the crash itself
            }
            before?.uncaughtException(thread, error)
        }
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = maybeShow(activity)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** The words that go in the file (and on the clipboard). */
    fun details(context: Context, threadName: String, error: Throwable, at: Long = System.currentTimeMillis()): String {
        val pm = context.packageManager
        val version = try {
            pm.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
        val name = try {
            context.applicationInfo.loadLabel(pm).toString()
        } catch (_: Exception) {
            context.packageName
        }
        val maker = Build.MANUFACTURER ?: ""
        val model = Build.MODEL ?: ""
        val phone = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model".trim()
        val trace = trace(error)
        return buildString {
            append("$name ${version} (${context.packageName})\n")
            append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), $phone\n")
            append("When: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(Date(at))}\n")
            append("Thread: $threadName\n\n")
            append(if (trace.length > MAX) trace.take(MAX) + "\n…" else trace)
        }
    }

    /**
     * The stack trace with only the first error's message: the messages of errors that caused it can hold file names,
     * numbers or addresses, and the frames are what's needed to find the bug.
     */
    fun trace(error: Throwable): String {
        val lines = error.stackTraceToString().lines()
        return lines.mapIndexed { i, line ->
            val t = line.trimStart()
            if (i > 0 && (t.startsWith("Caused by: ") || t.startsWith("Suppressed: "))) {
                // "Caused by: java.io.IOException: /storage/…/Secret.pdf" -> "Caused by: java.io.IOException"
                val head = if (t.startsWith("Caused by: ")) "Caused by: " else "Suppressed: "
                line.substring(0, line.length - t.length) + head + t.removePrefix(head).substringBefore(':')
            } else {
                line
            }
        }.joinToString("\n")
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val f = file(context)
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeText(details(context, thread.name, error))
        tmp.renameTo(f)
    }

    /** Activities the note waits behind: the app lock (nothing shows before it's unlocked) and see-through helpers. */
    private fun quiet(activity: Activity): Boolean {
        val n = activity.javaClass.name
        return n.endsWith("AppLockActivity") || n.endsWith("ConnectAutoJoinActivity") || n.endsWith("PlentyScanActivity") ||
            n.endsWith("PlentySettingsFileActivity") || n.endsWith("PlentyEverythingActivity") || n.startsWith("com.journeyapps.")
    }

    fun maybeShow(activity: Activity) {
        if (shown || quiet(activity) || activity.isFinishing) return
        val f = file(activity)
        if (!f.exists()) return
        shown = true
        val text = try {
            f.readText()
        } catch (_: Exception) {
            ""
        }
        val name = activity.applicationInfo.loadLabel(activity.packageManager).toString()
        // shown once: the file goes whichever button is pressed (or if the dialog is dismissed)
        f.delete()
        if (text.isBlank()) return
        PlentyDialogs.show(
            activity,
            activity.getString(R.string.plenty_crash_title, name),
            activity.getString(R.string.plenty_crash_body),
            activity.getString(R.string.plenty_crash_copy), {
                try {
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText(activity.getString(R.string.plenty_crash_title, name), text)
                    // kept out of the clipboard's preview and history (Android 13 and later)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        clip.description.extras = android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
                    }
                    cm.setPrimaryClip(clip)
                    // Android 13 and later show their own "Copied" note
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) android.widget.Toast.makeText(activity, R.string.plenty_crash_copied, android.widget.Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            },
            activity.getString(R.string.ok),
        )
    }
}

/** Starts [PlentyCrashNote] with the app (androidx Startup). */
class PlentyCrashNoteInitializer : Initializer<Unit> {
    override fun create(context: Context) = PlentyCrashNote.install(context)
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
