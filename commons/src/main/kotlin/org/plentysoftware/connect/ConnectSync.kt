package org.plentysoftware.connect

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Syncing in the background, the same in every Plenty app: every 15 minutes by default (30 minutes, 1, 6, 12 or
 * 24 hours instead, picked in any app's Plenty Connect page and used by every Plenty app on the phone), a few
 * seconds after something changes ([soon]), and straight away with Sync now.
 *
 * Each app registers how it syncs (its own maybeSync) once, when it starts: [register]. The work only runs while
 * the app is joined and the phone has a network.
 */
object ConnectSync {
    /** The app's sync: (context, force, done(problem or null)). */
    @Volatile
    private var syncer: ((Context, Boolean, (String?) -> Unit) -> Unit)? = null

    /**
     * Whether the app's data can be synced yet. An app whose data starts late (Maps' engine, a database opened by the
     * first screen) says no until it's up: a sync asked for before then (a background run at start, joining from
     * the welcome) waits and tries again instead of reaching into data that isn't there. The tries back off
     * (30 s, 1, 2, 4, 8, 16 minutes) and then stop until the next background sync, so an app that is only ready while
     * it's open (Maps) never keeps the phone awake: it calls [soon] once its data is up.
     */
    @Volatile
    var ready: () -> Boolean = { true }

    private val waits = java.util.concurrent.atomic.AtomicInteger(0)
    private const val MAX_WAITS = 6

    private const val PERIODIC = "plenty-connect-sync"
    private const val SOON = "plenty-connect-soon"

    fun register(context: Context, sync: (Context, Boolean, (String?) -> Unit) -> Unit) {
        syncer = sync
        schedule(context)
        (context.applicationContext as? android.app.Application)?.let { ConnectWelcomeBack.watch(it) }
    }

    /** (Re)schedules the background sync at the phone's interval, or stops it if this app isn't joined. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val wm = try {
            WorkManager.getInstance(app)
        } catch (_: Exception) {
            return
        }
        if (!Connect.client(app).isJoined || syncer == null) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val minutes = Connect.syncMinutes(app).toLong()
        val req = PeriodicWorkRequestBuilder<ConnectWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(PERIODIC)
            .build()
        // UPDATE keeps the timing when nothing changed; a new interval takes over at once
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Something changed on this phone: send it in a few seconds (changes made close together go as one). */
    fun soon(context: Context, seconds: Long = 5) {
        val app = context.applicationContext
        if (!Connect.client(app).isJoined) return
        try {
            WorkManager.getInstance(app).enqueueUniqueWork(
                SOON, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ConnectWorker>().setInitialDelay(seconds, TimeUnit.SECONDS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        } catch (_: Exception) {
        }
    }

    /** Picked in any Plenty app: used by this one, and handed to every other Plenty app on the phone. */
    fun setInterval(context: Context, minutes: Int, spread: Boolean = true) {
        if (minutes !in Connect.INTERVALS) return
        Connect.setSyncMinutes(context, minutes)
        schedule(context)
        if (spread) Thread { ConnectFamily.spreadInterval(context, minutes) }.start()
    }

    /** Whether the app has said how it syncs ([register]), so Settings' "Sync now" can run it and show how it went. */
    val canSyncNow: Boolean get() = syncer != null

    /**
     * Runs the app's sync now, away from the main thread, and calls [done] with the problem (null: all went well),
     * also away from the main thread. False if the app has no sync ([register]); then [done] isn't called.
     */
    fun syncNow(context: Context, done: (String?) -> Unit): Boolean {
        val s = syncer ?: return false
        val app = context.applicationContext
        val once = java.util.concurrent.atomic.AtomicBoolean(false)
        val finish = { problem: String? -> if (once.compareAndSet(false, true)) done(problem) }
        Thread {
            try {
                if (Connect.client(app).isJoined) {
                    try {
                        Connect.client(app).hello()
                    } catch (_: Exception) {
                        // the sync says what's wrong
                    }
                }
                s(app, true) { problem ->
                    // then the app's settings, kept on the server for your other phones and a new one (0.21.3)
                    if (problem == null) ConnectSettingsCopy.run(app)
                    finish(problem)
                }
            } catch (e: Exception) {
                finish(e.message ?: e.javaClass.simpleName)
            }
        }.start()
        return true
    }

    /** Runs the app's sync now and waits for it (from a background thread). Returns the problem, or null. */
    internal fun runNow(context: Context): String? {
        val s = syncer ?: return null
        val client = Connect.client(context)
        if (!client.isJoined) return null
        if (!ready()) {
            // the app's data isn't up yet: again in a little while, a little later each time, then leave it to the
            // next background sync (or the app's own soon() when it's up)
            val n = waits.getAndIncrement()
            if (n < MAX_WAITS) soon(context, 30L shl n)
            return null
        }
        waits.set(0)
        try {
            client.hello() // which phone this is, the household's name, the apps joined here
        } catch (_: Exception) {
            // the sync says what's wrong
        }
        var problem: String? = null
        val latch = CountDownLatch(1)
        s(context, true) {
            problem = it
            latch.countDown()
        }
        latch.await(10, TimeUnit.MINUTES)
        if (problem == null) ConnectSettingsCopy.run(context)
        return problem
    }
}

/** The background sync (see [ConnectSync]). */
class ConnectWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        ConnectSync.runNow(applicationContext)
        // problems are shown on the app's Plenty Connect page; the next run tries again either way
        return Result.success()
    }
}
