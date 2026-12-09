package org.plentysoftware.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.fossify.commons.R
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.plentysoftware.connect.Connect
import org.plentysoftware.settings.SettingsRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Scheduled backups, the same in every app that keeps people's things (standard §8): the app's whole export
 * ([PlentyData.app], the same file as Your data's), daily or weekly, to a folder the person picks, locked with the
 * backup password when one is set, the newest [KEEP] kept. A locked copy can also go to Plenty Connect (when it's small
 * enough to send whole). Bringing one back is Your data › Choose what to import.
 *
 * An app turns it on with `backupRows = PlentyBackups.rows(activity, redraw)` in [org.plentysoftware.settings.SharedPages.main]
 * and [schedule] when it starts. Apps with backups of their own (Calendar, Mail, Notes, Talk, To Do) keep theirs.
 */
object PlentyBackups {
    const val KEEP = 8
    private const val DAY = 24 * 60 * 60 * 1000L
    private const val WORK = "plenty-backups"
    private val running = AtomicBoolean(false)

    enum class Every(val days: Int) { OFF(0), DAILY(1), WEEKLY(7) }

    /** This phone's own (a folder is this phone's): never in a settings file. */
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("plenty_backups_here", Context.MODE_PRIVATE)

    fun folder(c: Context): Uri? = prefs(c).getString("folder", null)?.let(Uri::parse)
    fun folderName(c: Context): String? = folder(c)?.let { DocumentFile.fromTreeUri(c, it)?.name }
    fun every(c: Context): Every = Every.values().firstOrNull { it.name == prefs(c).getString("every", null) } ?: Every.OFF
    fun toConnect(c: Context) = prefs(c).getBoolean("to_connect", false)
    fun last(c: Context) = prefs(c).getLong("last", 0)
    fun problem(c: Context): String? = prefs(c).getString("problem", null)

    internal fun setFolder(c: Context, uri: Uri) = prefs(c).edit().putString("folder", uri.toString()).apply()

    /** Whether a scheduled backup is due ([last] and [every]): pure, so it's tested. */
    fun due(every: Every, last: Long, now: Long): Boolean = every != Every.OFF && now - last >= every.days * DAY - 60 * 60 * 1000L

    /** A backup's name: "plenty-budget-2026-12-09-0400.json" (the export's own ending). */
    fun nameFor(kind: String, exportName: String, at: Long): String {
        val ending = exportName.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 8 }?.let { ".$it" } ?: ""
        return "plenty-$kind-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(at)) + ending
    }

    /** Starts (or stops) the daily check. Call when the app starts and when the schedule changes. */
    fun schedule(c: Context) {
        val wm = try {
            WorkManager.getInstance(c.applicationContext)
        } catch (_: Exception) {
            return
        }
        if (every(c) == Every.OFF || PlentyData.app == null) {
            wm.cancelUniqueWork(WORK)
            return
        }
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<PlentyBackupWorker>(12, TimeUnit.HOURS).build())
    }

    internal fun maybe(c: Context) {
        if (due(every(c), last(c), System.currentTimeMillis())) backUpNow(c)
    }

    /** Makes a backup now (from a background thread). Returns the problem in plain words, or null. */
    fun backUpNow(context: Context): String? {
        val c = context.applicationContext
        val source = PlentyData.app ?: return null
        if (!running.compareAndSet(false, true)) return null
        var work: java.io.File? = null
        val problem = try {
            val tree = folder(c)
            val server = toConnect(c) && Connect.client(c).isJoined
            if (tree == null && !server) throw IllegalStateException(c.getString(R.string.plenty_backups_nowhere))
            val export = source.export(c)
            val now = System.currentTimeMillis()
            var name = nameFor(source.kind, export.fileName, now)
            // locked with the backup password when there is one, a piece at a time (any size)
            val password = PlentyBackupLock.password(c)
            val file = PlentyFiles.temp(c, ".backup").also { work = it }
            try {
                file.outputStream().buffered(256 * 1024).use { out ->
                    if (password != null) export.open().use { PlentyProtect.lockTo(it, out, password) } else export.writeTo(out)
                }
            } finally {
                password?.fill(' ')
                export.file?.delete()
            }
            if (password != null) name += PlentyProtect.SUFFIX
            val type = if (password != null) "application/octet-stream" else export.mimeType
            if (tree != null) {
                val dir = DocumentFile.fromTreeUri(c, tree) ?: throw IllegalStateException(c.getString(R.string.plenty_backups_folder_gone))
                val made = dir.createFile(type, name) ?: throw IllegalStateException(c.getString(R.string.plenty_backups_folder_gone))
                (c.contentResolver.openOutputStream(made.uri) ?: throw IllegalStateException(c.getString(R.string.plenty_backups_folder_gone))).use { out ->
                    file.inputStream().use { it.copyTo(out, 256 * 1024) }
                }
                // the newest few kept: older backups of this app made here go
                dir.listFiles().filter { it.name?.startsWith("plenty-${source.kind}-") == true }.sortedByDescending { it.name }.drop(KEEP).forEach {
                    try {
                        DocumentsContract.deleteDocument(c.contentResolver, it.uri)
                    } catch (_: Exception) {
                    }
                }
            }
            if (server) {
                // only locked, and only when small enough to send whole (bigger ones stay in the folder)
                if (password == null) {
                    if (tree == null) throw IllegalStateException(c.getString(R.string.plenty_backups_needs_password))
                } else if (file.length() <= PlentyFiles.BIG) {
                    Connect.client(c).upload("/api/v1/backups?app=" + Connect.appKey(c) + "&name=" + Uri.encode(name), file.readBytes(), type)
                } else if (tree == null) {
                    throw IllegalStateException(c.getString(R.string.plenty_backups_too_big))
                }
            }
            prefs(c).edit().putLong("last", now).remove("problem").apply()
            null
        } catch (e: Exception) {
            (e.message ?: e.javaClass.simpleName).also { prefs(c).edit().putString("problem", it).apply() }
        } catch (_: OutOfMemoryError) {
            c.getString(R.string.plenty_backups_too_big).also { prefs(c).edit().putString("problem", it).apply() }
        } finally {
            work?.delete()
            running.set(false)
        }
        return problem
    }

    private fun whenText(c: Context, at: Long): String =
        if (at == 0L) c.getString(R.string.plenty_backups_never)
        else android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()

    /** The Backups page's rows: where, how often, the password, a copy on Plenty Connect, back up now. */
    fun rows(activity: Activity, redraw: () -> Unit): List<SettingsRow> = listOf(
        SettingsRow.Action(activity.getString(R.string.plenty_backups_folder), activity.getString(R.string.plenty_backups_folder_info),
            value = { folderName(activity) ?: activity.getString(R.string.plenty_backups_folder_none) }) { a ->
            a.startActivity(Intent(a, PlentyBackupFolderActivity::class.java))
        },
        SettingsRow.Choice(
            title = activity.getString(R.string.plenty_backups_every),
            info = activity.getString(R.string.plenty_backups_every_info, KEEP),
            options = {
                listOf(
                    Every.OFF.name to activity.getString(R.string.plenty_backups_off),
                    Every.DAILY.name to activity.getString(R.string.plenty_backups_daily),
                    Every.WEEKLY.name to activity.getString(R.string.plenty_backups_weekly),
                )
            },
            get = { every(activity).name },
            set = {
                prefs(activity).edit().putString("every", it).apply()
                schedule(activity)
            },
        ),
        PlentyBackupLock.row(activity, redraw),
        SettingsRow.Toggle(
            title = activity.getString(R.string.plenty_backups_to_connect),
            info = activity.getString(R.string.plenty_backups_to_connect_info),
            visible = { Connect.client(activity).isJoined },
            get = { toConnect(activity) },
            set = { prefs(activity).edit().putBoolean("to_connect", it).apply() },
        ),
        SettingsRow.Action(activity.getString(R.string.plenty_backups_now), activity.getString(R.string.plenty_backups_now_info),
            value = { problem(activity) ?: whenText(activity, last(activity)) }) { a ->
            a.toast(R.string.plenty_backups_working)
            ensureBackgroundThread {
                val p = backUpNow(a)
                a.runOnUiThread {
                    if (a.isDestroyed) return@runOnUiThread
                    a.toast(p ?: a.getString(R.string.plenty_backups_done))
                    redraw()
                }
            }
        },
    )
}

/** The scheduled check (twice a day): makes a backup when one is due. */
class PlentyBackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        PlentyBackups.maybe(applicationContext)
        return Result.success()
    }
}

/** Android's folder picker for Backups; the folder is kept with a lasting permission. */
class PlentyBackupFolderActivity : AppCompatActivity() {
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                PlentyBackups.folder(this)?.takeIf { it != uri }?.let { old ->
                    try {
                        contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    } catch (_: Exception) {
                    }
                }
                PlentyBackups.setFolder(this, uri)
            } catch (_: Exception) {
                toast(R.string.system_service_disabled)
            }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        try {
            pick.launch(PlentyBackups.folder(this))
        } catch (_: Exception) {
            toast(R.string.system_service_disabled)
            finish()
        }
    }
}
