package org.plentysoftware.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.plentysoftware.connect.Connect
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Other ways to sync, the engine (see sync-engine.md): sync with your other phone (paired by QR code, encrypted,
 * straight over the Wi-Fi) and sync through a folder (a locked file per phone in a folder another app keeps in step).
 * Both work with or without Plenty Connect.
 *
 * An app opts in with one call when it starts (its Application's onCreate), giving its [PlentySyncSource]:
 * ```
 * PlentySync.register(this, NotesSyncSource)
 * ```
 * That adds "Sync with your other phone" and "Sync through a folder" to Settings > Other ways to sync (only the ways
 * the source offers), and syncs in the background at Plenty Connect's interval. Apps with only settings to sync
 * (Weather, Files, Gallery) can use [settingsSource].
 */
object PlentySync {
    enum class Way { PHONE, FOLDER }

    @Volatile
    var source: PlentySyncSource? = null
        private set

    /** One sync at a time (background, Sync now, pairing's first sync). */
    internal val lock = ReentrantLock()

    @Volatile
    internal var running = false
        private set

    /** How long a round looks and listens for the other phone: in the background, after a change, and for Sync now. */
    internal const val BACKGROUND_MS = 45_000L
    internal const val QUICK_MS = 10_000L
    internal const val NOW_MS = 120_000L

    /** How long files may carry on after a round stops looking (the rest goes next time). */
    internal fun filesMs(listenMs: Long) = when {
        listenMs >= NOW_MS -> 20 * 60_000L
        listenMs >= BACKGROUND_MS -> 6 * 60_000L
        else -> 2 * 60_000L
    }

    /** Registers the app's source (once, when the app starts): the settings rows appear, background sync starts. */
    fun register(context: Context, source: PlentySyncSource) {
        this.source = source
        val app = context.applicationContext
        SyncPages.register(app, source)
        PlentySyncWorker.schedule(app)
    }

    /** Whether anything is set up: a paired phone or a folder. */
    fun isSetUp(context: Context): Boolean =
        SyncStore.pairs(context).isNotEmpty() || SyncStore.unpaired(context).isNotEmpty() || FolderSync.folder(context) != null

    /** A paired phone, as the settings page shows it. */
    class Phone(val id: String, val name: String, val lastSync: Long, val problem: String?)

    fun phones(context: Context): List<Phone> {
        val p = SyncStore.prefs(context)
        return SyncStore.pairs(context).map { Phone(it.id, it.name, p.getLong("pair_sync_${it.id}", 0), p.getString("pair_problem_${it.id}", null)) }
    }

    /**
     * Stops syncing with a phone. Nothing is deleted on either phone. The other phone is told at the next contact (a
     * message sealed with the pair's key, so only this phone can say it), and stops looking for this one.
     * [everywhere]: in every other Plenty app on this phone that uses the same pairing too ([PairFamily]).
     */
    fun unpair(context: Context, id: String, everywhere: Boolean = false) {
        val gone = SyncStore.removePair(context, id)
        if (gone != null) try {
            val l = SyncStore.ledger(context)
            l.forget("p:${gone.id}")
            SyncStore.saveLedger(context, l)
        } catch (_: Exception) {
        }
        if (everywhere) PairFamily.unpairEverywhere(context, id)
        PlentySyncWorker.schedule(context)
    }

    /**
     * Something changed on this phone: a short round in a few seconds, in case the other phone is listening (it is
     * while its own round runs). Cheap: nothing happens unless something is set up.
     */
    fun soon(context: Context, seconds: Long = 10) {
        if (source == null || !isSetUp(context)) return
        try {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                PlentySyncWorker.SOON, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<PlentySyncWorker>().setInitialDelay(seconds, TimeUnit.SECONDS)
                    .setInputData(workDataOf(PlentySyncWorker.QUICK to true)).build(),
            )
        } catch (_: Exception) {
        }
    }

    /** Sync now: a longer round (so the other phone, if you tap Sync now there too, is found). [done] gets the problem. */
    fun syncNow(context: Context, done: (String?) -> Unit = {}) {
        val app = context.applicationContext
        Thread {
            val problem = run(app, NOW_MS, manual = true)
            done(problem)
        }.apply { isDaemon = true }.start()
    }

    /**
     * One sync: reads the app's things, syncs with paired phones (on Wi-Fi) and the folder. Returns a problem in
     * plain words, or null. Call from a background thread.
     */
    internal fun run(context: Context, listenMs: Long, manual: Boolean): String? {
        val src = source ?: return null
        if (!isSetUp(context)) return null
        val ready = try {
            src.ready(context)
        } catch (_: Exception) {
            false
        }
        if (!ready) return null
        if (!lock.tryLock(if (manual) 60 else 5, TimeUnit.SECONDS)) return if (manual) "A sync is already running. Try again in a minute." else null
        running = true
        val prefs = SyncStore.prefs(context)
        try {
            val app = Connect.appKey(context)
            val run = SyncRun(context, src, app)
            if (!run.scan()) {
                prefs.edit().putString("problem", run.problem).apply()
                return run.problem
            }
            val problems = ArrayList<String>()
            val now = System.currentTimeMillis()
            if (Way.PHONE in src.ways && (SyncStore.pairs(context).isNotEmpty() || SyncStore.unpaired(context).isNotEmpty())) {
                val o = PhoneSync.round(run, listenMs, filesMs(listenMs))
                val edit = prefs.edit()
                if (o.noWifi) {
                    if (manual) problems.add("This phone isn't on Wi-Fi. Syncing with your other phone needs both phones on the same Wi-Fi.")
                } else {
                    SyncStore.pairs(context).forEach { p ->
                        when {
                            p.id in o.synced -> edit.putLong("pair_sync_${p.id}", now).remove("pair_problem_${p.id}")
                            manual -> edit.putString("pair_problem_${p.id}", "Not found on this Wi-Fi. Open the app on that phone and tap Sync now there too.")
                        }
                    }
                    o.problem?.let { problems.add(it) }
                }
                edit.apply()
            }
            if (Way.FOLDER in src.ways) {
                FolderSync.round(run)?.let { f ->
                    val edit = prefs.edit()
                    if (f.problem == null) edit.putLong("folder_sync", now).remove("folder_problem") else edit.putString("folder_problem", f.problem)
                    edit.apply()
                    f.problem?.let { problems.add(it) }
                }
            }
            run.save()
            if (run.changed > 0) try {
                src.synced(context, run.changed)
            } catch (_: Exception) {
            }
            val problem = problems.firstOrNull()
            prefs.edit().putString("problem", problem).apply()
            return problem
        } catch (e: Exception) {
            val problem = e.message ?: "Syncing stopped part way. It tries again next time."
            prefs.edit().putString("problem", problem).apply()
            return problem
        } finally {
            running = false
            lock.unlock()
        }
    }

    /**
     * A source for apps that sync only their settings with other phones (Weather, Files, Gallery): one record, the
     * app's settings file ([org.plentysoftware.settings.PlentySettingsFile]), never anything secret or about this
     * phone only. Mail passes its own, locked with its passphrase.
     */
    fun settingsSource(): PlentySyncSource = SettingsSource
}

/** The background sync (see [PlentySync]): at the same times on every phone, so paired phones meet. */
class PlentySyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val quick = inputData.getBoolean(QUICK, false)
        PlentySync.run(applicationContext, if (quick) PlentySync.QUICK_MS else PlentySync.BACKGROUND_MS, manual = false)
        if (!quick) next(applicationContext)
        return Result.success()
    }

    companion object {
        internal const val WORK = "plenty-other-sync"
        internal const val SOON = "plenty-other-sync-soon"
        internal const val QUICK = "quick"

        /** Starts the background sync if something is set up (keeping one already waiting), or stops it. */
        fun schedule(context: Context) {
            val app = context.applicationContext
            val wm = try {
                WorkManager.getInstance(app)
            } catch (_: Exception) {
                return
            }
            if (PlentySync.source == null || !PlentySync.isSetUp(app)) {
                wm.cancelUniqueWork(WORK)
                return
            }
            wm.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request(app))
        }

        /** The next background sync, after this one. */
        internal fun next(context: Context) {
            if (PlentySync.source == null || !PlentySync.isSetUp(context)) return
            try {
                WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request(context))
            } catch (_: Exception) {
            }
        }

        /**
         * Waits until the next whole interval on the clock (every 15 minutes: :00, :15, :30, :45), so two phones with
         * the same interval run their rounds at the same time and find each other.
         */
        internal fun delayToSlot(now: Long, minutes: Int): Long {
            val ms = minutes * 60_000L
            var next = (now / ms + 1) * ms
            if (next - now < 30_000L) next += ms
            return next - now
        }

        private fun request(context: Context) = OneTimeWorkRequestBuilder<PlentySyncWorker>()
            .setInitialDelay(delayToSlot(System.currentTimeMillis(), Connect.syncMinutes(context)), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .addTag(WORK)
            .build()
    }
}
