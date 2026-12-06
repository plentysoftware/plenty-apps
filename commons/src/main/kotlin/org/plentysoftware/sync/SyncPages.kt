package org.plentysoftware.sync

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.R
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.plentysoftware.connect.Connect
import org.plentysoftware.settings.PlentyOtherSync
import org.plentysoftware.settings.PlentySettingsScreen
import org.plentysoftware.settings.SettingsPage
import org.plentysoftware.settings.SettingsRow
import org.plentysoftware.settings.SettingsSection
import org.plentysoftware.share.PlentyBackupLock
import org.plentysoftware.ui.PlentyDialogs
import org.plentysoftware.ui.choose
import org.plentysoftware.ui.PlentyUi
import org.plentysoftware.ui.showPlenty

/**
 * The rows and pages on Settings > Other ways to sync: "Sync with your other phone" and "Sync through a folder", each
 * only when the app's source offers it ([PlentySyncSource.ways]).
 */
internal object SyncPages {
    const val PHONE = "plenty_other_sync_phone"
    const val FOLDER = "plenty_other_sync_folder"

    fun register(context: Context, source: PlentySyncSource) {
        if (PlentySync.Way.PHONE in source.ways) {
            PlentyOtherSync.register(
                PlentyOtherSync.Way(
                    id = "phone",
                    title = { it.getString(R.string.plenty_sync_phone) },
                    info = { it.getString(R.string.plenty_sync_phone_info) },
                    value = { c -> SyncStore.pairs(c).size.takeIf { it > 0 }?.let { c.getString(R.string.plenty_sync_phones_count, it) } ?: c.getString(R.string.plenty_sync_off) },
                    open = { a -> PlentySettingsScreen.open(a, a.javaClass, PHONE) },
                )
            )
            PlentyOtherSync.registerPage(PHONE) { c, redraw -> phonePage(c, redraw) }
        } else {
            PlentyOtherSync.unregister("phone")
        }
        if (PlentySync.Way.FOLDER in source.ways) {
            PlentyOtherSync.register(
                PlentyOtherSync.Way(
                    id = "folder",
                    title = { it.getString(R.string.plenty_sync_folder) },
                    info = { it.getString(R.string.plenty_sync_folder_info) },
                    value = { c -> c.getString(if (FolderSync.folder(c) != null) R.string.plenty_sync_on else R.string.plenty_sync_off) },
                    open = { a -> PlentySettingsScreen.open(a, a.javaClass, FOLDER) },
                )
            )
            PlentyOtherSync.registerPage(FOLDER) { c, redraw -> folderPage(c, redraw) }
        } else {
            PlentyOtherSync.unregister("folder")
        }
    }

    fun appName(c: Context): String = try {
        c.applicationInfo.loadLabel(c.packageManager).toString()
    } catch (_: Exception) {
        ""
    }

    private fun status(c: Context, lastSync: Long, problem: String?): String = when {
        PlentySync.running -> c.getString(R.string.plenty_sync_syncing)
        problem != null -> problem
        lastSync > 0 -> c.getString(R.string.plenty_sync_last, PlentyUi.ago(c, lastSync))
        else -> c.getString(R.string.plenty_sync_never)
    }

    /** Sync now, from a page: says what happened, and redraws the page when it's done. */
    private fun syncNow(a: Activity, redraw: () -> Unit) {
        a.toast(R.string.plenty_sync_syncing)
        PlentySync.syncNow(a) { problem ->
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                a.toast(problem ?: a.getString(R.string.plenty_sync_done))
                redraw()
            }
        }
        // the rows say "Syncing…" straight away
        a.window?.decorView?.postDelayed({ if (!a.isDestroyed) redraw() }, 300)
    }

    // ------------------------------------------------------------------ your other phone

    fun phonePage(c: Context, redraw: () -> Unit): SettingsPage {
        val app = appName(c)
        val pairs = PlentySync.phones(c)
        val interval = c.getString(
            when (Connect.syncMinutes(c)) {
                30 -> R.string.plenty_connect_every_30
                60 -> R.string.plenty_connect_every_60
                360 -> R.string.plenty_connect_every_360
                720 -> R.string.plenty_connect_every_720
                1440 -> R.string.plenty_connect_every_1440
                else -> R.string.plenty_connect_every_15
            }
        ).replaceFirstChar { ch -> ch.lowercase() }
        val phoneRows: List<SettingsRow> = if (pairs.isEmpty()) {
            listOf(SettingsRow.Note(c.getString(R.string.plenty_sync_none_paired)))
        } else pairs.map { p ->
            SettingsRow.Action(p.name.ifEmpty { "?" }, value = { status(c, p.lastSync, p.problem) }) { a -> askUnpair(a, p, redraw) }
        }
        // pairings made in the other Plenty apps here, to use in this one too (looked up away from the screen)
        val offerRows: List<SettingsRow> = offers(c, redraw).map { o ->
            SettingsRow.Action(o.name.ifEmpty { "?" }, c.getString(R.string.plenty_sync_offer_info, o.fromApp), value = { c.getString(R.string.plenty_sync_offer_use) }) { a ->
                PlentyDialogs.show(
                    a, a.getString(R.string.plenty_sync_offer_title, o.name), a.getString(R.string.plenty_sync_offer_body, o.fromApp, app, o.name),
                    a.getString(R.string.plenty_sync_offer_use), {
                        PairFamily.use(a, o)
                        offerCache = offerCache?.let { (at, list) -> at to list.filter { it.id != o.id } }
                        PlentySync.syncNow(a.applicationContext)
                        redraw()
                    }, a.getString(R.string.cancel),
                )
            }
        }
        return SettingsPage(
            PHONE, c.getString(R.string.plenty_sync_phone), R.drawable.plenty_ic_sync, c.getString(R.string.plenty_sync_phone_desc, app),
            listOf(
                SettingsSection(null, listOf(SettingsRow.Note(c.getString(R.string.plenty_sync_phone_intro, interval)))),
                SettingsSection(c.getString(R.string.plenty_sync_paired), phoneRows),
            ) + listOfNotNull(
                if (offerRows.isNotEmpty()) SettingsSection(c.getString(R.string.plenty_sync_offers), offerRows) else null,
            ) + listOf(
                SettingsSection(
                    null, listOf(
                        SettingsRow.Action(c.getString(R.string.plenty_sync_pair), c.getString(R.string.plenty_sync_pair_info)) { a ->
                            a.startActivity(Intent(a, PlentyPairActivity::class.java))
                        },
                        SettingsRow.Action(
                            c.getString(R.string.plenty_sync_now), c.getString(R.string.plenty_sync_now_info),
                            value = { if (PlentySync.running) c.getString(R.string.plenty_sync_syncing) else null },
                            visible = { pairs.isNotEmpty() },
                        ) { a -> syncNow(a, redraw) },
                    )
                ),
                SettingsSection(null, listOf(SettingsRow.Note(c.getString(R.string.plenty_sync_keys_note)))),
            ),
        )
    }

    @Volatile
    private var offerCache: Pair<Long, List<PairFamily.Offer>>? = null
    @Volatile
    private var looking = false

    /** The other apps' pairings, as last looked up; looks again (away from the screen) when older than a few seconds. */
    private fun offers(c: Context, redraw: () -> Unit): List<PairFamily.Offer> {
        val cached = offerCache
        if ((cached == null || System.currentTimeMillis() - cached.first > 5_000) && !looking) {
            looking = true
            val app = c.applicationContext
            val act = c as? Activity
            Thread {
                val found = try {
                    PairFamily.offers(app)
                } catch (_: Exception) {
                    emptyList()
                }
                val changed = found.map { it.id } != cached?.second?.map { it.id }
                offerCache = System.currentTimeMillis() to found
                looking = false
                if (changed) act?.runOnUiThread { if (!act.isDestroyed) redraw() }
            }.apply { isDaemon = true }.start()
        }
        return cached?.second.orEmpty()
    }

    /** Unpair: in this app only, or (when other Plenty apps here use the same pairing) in every one of them. */
    private fun askUnpair(a: Activity, p: PlentySync.Phone, redraw: () -> Unit) {
        Thread {
            val others = try {
                PairFamily.usedBy(a.applicationContext, p.id)
            } catch (_: Exception) {
                emptyList()
            }
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                val title = a.getString(R.string.plenty_sync_unpair_title, p.name)
                val body = a.getString(R.string.plenty_sync_unpair_body, p.name)
                if (others.isEmpty()) {
                    PlentyDialogs.show(a, title, body, a.getString(R.string.plenty_sync_unpair), {
                        PlentySync.unpair(a, p.id)
                        redraw()
                    }, a.getString(R.string.cancel))
                } else {
                    PlentyDialogs.choose(
                        a, title, body, listOf(
                            org.plentysoftware.ui.PlentyChoice(a.getString(R.string.plenty_sync_unpair_everywhere), a.getString(R.string.plenty_sync_unpair_everywhere_info, others.size), danger = true) {
                                Thread {
                                    PlentySync.unpair(a.applicationContext, p.id, everywhere = true)
                                    a.runOnUiThread { if (!a.isDestroyed) redraw() }
                                }.start()
                            },
                            org.plentysoftware.ui.PlentyChoice(a.getString(R.string.plenty_sync_unpair_here, appName(a)), danger = true) {
                                PlentySync.unpair(a, p.id)
                                redraw()
                            },
                        ),
                    )
                }
            }
        }.apply { isDaemon = true }.start()
    }

    // ------------------------------------------------------------------ a folder

    private fun lockName(c: Context) = c.getString(
        when (FolderSync.lock(c)) {
            FolderSync.Lock.BACKUP -> R.string.plenty_sync_lock_backup
            FolderSync.Lock.OWN -> R.string.plenty_sync_lock_own
            FolderSync.Lock.NONE -> R.string.plenty_sync_lock_none
        }
    )

    fun folderPage(c: Context, redraw: () -> Unit): SettingsPage {
        val app = appName(c)
        val set = { FolderSync.folder(c) != null }
        val p = SyncStore.prefs(c)
        return SettingsPage(
            FOLDER, c.getString(R.string.plenty_sync_folder), R.drawable.plenty_ic_sync, c.getString(R.string.plenty_sync_folder_desc, app),
            listOf(
                SettingsSection(null, listOf(SettingsRow.Note(c.getString(R.string.plenty_sync_folder_intro)))),
                SettingsSection(
                    null, listOf(
                        SettingsRow.Action(
                            c.getString(R.string.plenty_sync_choose_folder), c.getString(R.string.plenty_sync_choose_folder_info),
                            value = { FolderSync.folderName(c) ?: c.getString(R.string.plenty_sync_no_folder) },
                        ) { a -> a.startActivity(Intent(a, PlentySyncFolderActivity::class.java)) },
                        SettingsRow.Action(c.getString(R.string.plenty_sync_lock), c.getString(R.string.plenty_sync_lock_info), value = { lockName(c) }) { a ->
                            chooseLock(a, redraw)
                        },
                        SettingsRow.Action(
                            c.getString(R.string.plenty_sync_status), value = {
                                status(c, p.getLong("folder_sync", 0), p.getString("folder_problem", null) ?: if (!FolderSync.hasPassword(c)) c.getString(R.string.plenty_sync_no_backup_password) else null)
                            }, visible = set,
                        ) { a -> syncNow(a, redraw) },
                        SettingsRow.Action(c.getString(R.string.plenty_sync_now), visible = set) { a -> syncNow(a, redraw) },
                        SettingsRow.Action(c.getString(R.string.plenty_sync_folder_stop), c.getString(R.string.plenty_sync_folder_stop_info), danger = true, visible = set) { a ->
                            PlentyDialogs.show(
                                a, a.getString(R.string.plenty_sync_folder_stop), a.getString(R.string.plenty_sync_folder_stop_body),
                                a.getString(R.string.plenty_sync_stop), {
                                    Thread {
                                        FolderSync.stop(a.applicationContext)
                                        PlentySyncWorker.schedule(a.applicationContext)
                                        a.runOnUiThread { if (!a.isDestroyed) redraw() }
                                    }.start()
                                }, a.getString(R.string.cancel),
                            )
                        },
                    )
                ),
            ),
        )
    }

    /** How the folder's files are locked: the backup password, one of their own, or (after a warning) not at all. */
    private fun chooseLock(a: Activity, redraw: () -> Unit) {
        val options = listOf(FolderSync.Lock.BACKUP, FolderSync.Lock.OWN, FolderSync.Lock.NONE)
        val names = arrayOf(a.getString(R.string.plenty_sync_lock_backup), a.getString(R.string.plenty_sync_lock_own), a.getString(R.string.plenty_sync_lock_none))
        AlertDialog.Builder(a).setTitle(R.string.plenty_sync_lock)
            .setSingleChoiceItems(names, options.indexOf(FolderSync.lock(a))) { d, which ->
                d.dismiss()
                when (options[which]) {
                    FolderSync.Lock.BACKUP -> if (PlentyBackupLock.isSet(a)) {
                        FolderSync.setLock(a, FolderSync.Lock.BACKUP)
                        redraw()
                    } else {
                        PlentyDialogs.show(a, a.getString(R.string.plenty_sync_lock), a.getString(R.string.plenty_sync_no_backup_password), a.getString(R.string.ok), {})
                    }
                    FolderSync.Lock.OWN -> askPassword(a) { pw ->
                        if (pw != null) {
                            FolderSync.setLock(a, FolderSync.Lock.OWN)
                            SyncStore.setFolderPassword(a, pw)
                            pw.fill(' ')
                            redraw()
                        }
                    }
                    FolderSync.Lock.NONE -> PlentyDialogs.show(
                        a, a.getString(R.string.plenty_sync_lock_none_title), a.getString(R.string.plenty_sync_lock_none_body),
                        a.getString(R.string.plenty_sync_lock_none_yes), {
                            FolderSync.setLock(a, FolderSync.Lock.NONE)
                            redraw()
                        }, a.getString(R.string.cancel),
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .showPlenty(a)
    }

    /** Asks for the folder's own password, twice. [then] gets it (the caller clears it), or null. */
    fun askPassword(a: Activity, then: (CharArray?) -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val dp = { v: Int -> PlentyUi.dp(a, v) }
        fun field(hint: Int) = EditText(a).apply {
            this.hint = a.getString(hint)
            contentDescription = this.hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            minHeight = dp(52)
            setTextColor(a.getProperTextColor())
        }
        val pass = field(R.string.plenty_protect_password)
        val again = field(R.string.plenty_protect_again)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), 0)
            addView(TextView(a).apply {
                text = a.getString(R.string.plenty_sync_password_body)
                setTextColor(a.getProperTextColor())
                setPadding(0, 0, 0, dp(8))
            })
            addView(pass)
            addView(again)
        }
        val dialog = AlertDialog.Builder(a).setTitle(R.string.plenty_sync_password_title).setView(box)
            .setPositiveButton(R.string.plenty_sync_password_set, null)
            .setNegativeButton(R.string.cancel) { _, _ -> then(null) }
            .showPlenty(a)
        dialog.setOnCancelListener { then(null) }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val p = pass.text.toString()
            when {
                p.length < org.plentysoftware.share.PlentyProtect.MIN_LENGTH ->
                    pass.error = a.getString(R.string.plenty_protect_too_short, org.plentysoftware.share.PlentyProtect.MIN_LENGTH)
                p != again.text.toString() -> again.error = a.getString(R.string.plenty_protect_mismatch)
                else -> {
                    pass.text?.clear()
                    again.text?.clear()
                    dialog.dismiss()
                    then(p.toCharArray())
                }
            }
        }
    }
}
