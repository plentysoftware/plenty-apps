package org.plentysoftware.settings

import android.app.Activity
import android.content.Intent
import android.text.format.DateUtils
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import org.plentysoftware.connect.Connect
import org.plentysoftware.connect.ConnectClient
import org.plentysoftware.connect.ConnectFamily
import org.plentysoftware.connect.ConnectFamilyProvider
import org.plentysoftware.connect.ConnectJoinActivity
import org.plentysoftware.connect.ConnectSync
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.PlentyUi
import org.plentysoftware.ui.choose
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.extensions.toast

/**
 * The Plenty Connect settings page, the same in every Plenty app. Each app says what it sends ([kinds]).
 *
 * Joined: a big status card at the top (connected or the problem, the server's full name, who you are, this
 * phone's name, the last sync), Sync now, how often to sync in the background (for every Plenty app on the phone),
 * the addresses, what this app sends, and leaving (this app, or every Plenty app on the phone).
 *
 * Not joined, on a phone where another Plenty app is: "Welcome back, Declan", and one tap connects this app too.
 */
object ConnectPage {
    const val ID = "plenty_connect"

    /** Another Plenty app on this phone that's joined, looked up once per visit (it asks the other apps). */
    @Volatile
    private var here: ConnectFamily.Status? = null
    @Volatile
    private var lookedUp = 0L

    /** "Sync now" on this page: what it's doing, shown on the page itself (the status card and the row). */
    private const val IDLE = 0
    private const val SYNCING = 1
    private const val SYNCED = 2
    private const val FAILED = 3

    @Volatile
    private var syncState = IDLE
    @Volatile
    private var syncProblem: String? = null
    @Volatile
    private var syncAt = 0L

    /** How long "Synced" or the problem stays on the page after a Sync now. */
    private const val SHOW_RESULT_MS = 2 * 60_000L

    /** What Sync now is doing now: a finished one shows for a little while, a stuck one is let go. */
    private fun syncNowState(): Int {
        val age = System.currentTimeMillis() - syncAt
        return when (syncState) {
            SYNCING -> if (age < 10 * 60_000L) SYNCING else IDLE
            SYNCED, FAILED -> if (age < SHOW_RESULT_MS) syncState else IDLE
            else -> IDLE
        }
    }

    /**
     * The page. [description]: the app's own words under the title, and [note]: a first note in both states (apps
     * that sync only their settings say so: Weather, Mail, Files, Gallery). [waitingFor]: when the app can't send
     * anything yet, why, in a few words for the status card instead of "Synced" (Mail with no passphrase: "Set a
     * passphrase to back up"); null when nothing is in the way.
     */
    fun page(
        activity: BaseSimpleActivity,
        kinds: List<Pair<String, String>>,
        syncNow: () -> Unit,
        redraw: () -> Unit,
        description: String? = null,
        note: String? = null,
        waitingFor: (() -> String?)? = null,
    ): SettingsPage {
        val client = Connect.client(activity)
        val joined = client.isJoined
        val s = { id: Int -> activity.getString(id) }

        val sections = ArrayList<SettingsSection>()
        if (!note.isNullOrBlank()) sections.add(SettingsSection(null, listOf(SettingsRow.Note(note))))
        if (!joined) {
            if (System.currentTimeMillis() - lookedUp > 5_000) {
                lookedUp = System.currentTimeMillis()
                ensureBackgroundThread {
                    val found = ConnectFamily.joinedHere(activity)
                    val changed = found?.pkg != here?.pkg
                    here = found
                    if (changed) activity.runOnUiThread { redraw() }
                }
            }
            here?.let { st -> sections.add(welcomeBack(activity, st, kinds, redraw)) }
            sections.add(
                SettingsSection(
                    if (here != null) s(R.string.plenty_connect_or_scan) else null, listOf(
                        SettingsRow.Note(s(R.string.plenty_connect_how)),
                        SettingsRow.Action(s(R.string.plenty_connect_scan), s(R.string.plenty_connect_scan_info)) {
                            org.plentysoftware.share.PlentyScanActivity.start(activity, org.plentysoftware.share.PlentyScanActivity.JOIN)
                        },
                        SettingsRow.Action(s(R.string.plenty_connect_paste)) { pasteLink(activity) },
                    )
                )
            )
        } else {
            sections.add(SettingsSection(null, listOf(SettingsRow.Custom(s(R.string.plenty_connect_status)) { statusCard(it, client, try {
                waitingFor?.invoke()
            } catch (_: Exception) {
                null
            }) })))
            // joined before encryption, and the server's key couldn't be checked: it must join again to sync
            if (client.needsRejoin) sections.add(SettingsSection(null, listOf(
                SettingsRow.Note(activity.getString(R.string.plenty_connect_rejoin_note, client.serverName ?: s(R.string.plenty_connect))),
                SettingsRow.Action(s(R.string.plenty_connect_scan), s(R.string.plenty_connect_scan_info)) {
                    org.plentysoftware.share.PlentyScanActivity.start(activity, org.plentysoftware.share.PlentyScanActivity.JOIN)
                },
            )))
            sections.add(SettingsSection(null, listOf(
                SettingsRow.Action(s(R.string.plenty_connect_sync_now), value = {
                    when (syncNowState()) {
                        SYNCING -> s(R.string.plenty_connect_syncing)
                        SYNCED -> s(R.string.plenty_connect_sync_done)
                        FAILED -> s(R.string.plenty_connect_card_problem)
                        else -> null
                    }
                }) { startSync(activity, syncNow, redraw) },
                SettingsRow.Choice(
                    title = s(R.string.plenty_connect_every),
                    info = s(R.string.plenty_connect_every_info),
                    options = { Connect.INTERVALS.map { it to intervalName(activity, it) } },
                    get = { Connect.syncMinutes(activity) },
                    set = { ConnectSync.setInterval(activity, it) },
                ),
            )))
            sections.add(SettingsSection(null, listOf(
                // just a value: the ⓘ says what it means, a tap does nothing
                SettingsRow.Action(s(R.string.plenty_connect_encrypted), s(R.string.plenty_connect_encrypted_info), value = {
                    s(when {
                        client.needsRejoin -> R.string.plenty_connect_encrypted_rejoin
                        client.isKeyChecked -> R.string.plenty_connect_encrypted_yes
                        client.isEncrypted -> R.string.plenty_connect_encrypted_unchecked
                        else -> R.string.plenty_connect_encrypted_no
                    })
                }, tappable = false) {},
                // each address on its own lines, label above and the whole address below it (long ones wrap)
                SettingsRow.Custom(s(R.string.plenty_connect_local)) { a -> addressRow(a, a.getString(R.string.plenty_connect_local), client.home?.takeIf { it.isNotBlank() } ?: a.getString(R.string.plenty_connect_none)) },
                SettingsRow.Custom(s(R.string.plenty_connect_public)) { a -> addressRow(a, a.getString(R.string.plenty_connect_public), client.away?.takeIf { it.isNotBlank() } ?: a.getString(R.string.plenty_connect_public_none)) },
            )))
            sections.add(SettingsSection(s(R.string.plenty_connect_what_label), kinds.map { (kind, title) ->
                SettingsRow.Toggle(title = title, get = { Connect.sends(activity, kind) }, set = {
                    Connect.setSends(activity, kind, it)
                    if (it) ConnectSync.soon(activity)
                })
            }))
            sections.add(SettingsSection(null, listOf(
                SettingsRow.Action(s(R.string.plenty_connect_leave), danger = true) {
                    ConfirmationDialog(activity, activity.getString(R.string.plenty_connect_leave_one_confirm, client.serverName ?: ""), 0, R.string.plenty_connect_leave, R.string.cancel) {
                        ensureBackgroundThread {
                            ConnectFamilyProvider.forget(activity, client)
                            // left on purpose: don't ask "Welcome back" again (join by hand any time)
                            org.plentysoftware.connect.ConnectWelcomeBack.setNever(activity, true)
                            here = null
                            lookedUp = 0
                            activity.runOnUiThread { redraw() }
                        }
                    }
                },
                SettingsRow.Action(s(R.string.plenty_connect_leave_all), s(R.string.plenty_connect_leave_all_info), danger = true) {
                    leaveServer(activity, client, redraw)
                },
            )))
        }

        return SettingsPage(ID, s(R.string.plenty_connect), R.drawable.plenty_ic_sync, description ?: s(R.string.plenty_connect_desc), sections)
    }

    /**
     * Sync now: runs the app's sync ([ConnectSync.syncNow]) and shows how it's going on the page: the status card
     * says "Syncing…", then "Synced" or the problem in plain words (and a screen reader says so too). An app that
     * hasn't registered a sync (the Plenty Connect app, which checks the server) gets its own [appSync] as before.
     */
    private fun startSync(activity: Activity, appSync: () -> Unit, redraw: () -> Unit) {
        if (syncNowState() == SYNCING) return
        if (!ConnectSync.canSyncNow) return appSync()
        syncState = SYNCING
        syncProblem = null
        syncAt = System.currentTimeMillis()
        redraw()
        announce(activity, activity.getString(R.string.plenty_connect_syncing))
        val started = ConnectSync.syncNow(activity) { problem ->
            syncProblem = problem?.let { plainProblem(activity, it) }
            syncState = if (problem == null) SYNCED else FAILED
            syncAt = System.currentTimeMillis()
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                redraw()
                val words = syncProblem ?: activity.getString(R.string.plenty_connect_sync_done)
                announce(activity, words)
                // something to see as well: a sync that finds nothing new is over before the row could change
                activity.toast(words)
            }
        }
        if (!started) {
            syncState = IDLE
            appSync()
        }
    }

    private fun announce(activity: Activity, words: String) = try {
        activity.window?.decorView?.announceForAccessibility(words)
    } catch (_: Exception) {
    }

    /** A sync's problem in plain words: the usual network troubles said simply, anything else as it came. */
    fun plainProblem(context: android.content.Context, problem: String): String {
        val p = problem.lowercase()
        return when {
            listOf("unknownhost", "unable to resolve host", "connectexception", "econnrefused", "failed to connect", "network is unreachable",
                "no route to host", "connection refused", "enetunreach").any { it in p } -> context.getString(R.string.plenty_connect_problem_offline)
            listOf("sockettimeout", "timed out", "timeout").any { it in p } -> context.getString(R.string.plenty_connect_problem_slow)
            listOf("sslhandshake", "sslexception", "certpath", "certificate").any { it in p } -> context.getString(R.string.plenty_connect_problem_secure)
            else -> problem.take(300)
        }
    }

    /**
     * Leaving the server altogether: keep your data on it, or have it deleted (in 30 days, with a last warning).
     * Every Plenty app on this phone leaves, and every other phone of yours comes off the server too.
     */
    private fun leaveServer(activity: Activity, client: ConnectClient, redraw: () -> Unit) {
        val server = client.serverName ?: ""
        fun go(deleteData: Boolean) = ensureBackgroundThread {
            val id = client.serverId
            val result = try {
                client.leaveServer(deleteData)
                null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            if (result == null) {
                ConnectFamilyProvider.forget(activity, client)
                ConnectFamily.leaveAll(activity, id)
                here = null
                lookedUp = 0
            }
            activity.runOnUiThread {
                if (result != null) {
                    org.plentysoftware.ui.PlentyDialogs.show(activity, activity.getString(R.string.plenty_connect_leave_all), activity.getString(R.string.plenty_connect_leave_failed, result), activity.getString(R.string.ok), {})
                } else {
                    activity.toast(if (deleteData) R.string.plenty_connect_left_delete else R.string.plenty_connect_left_keep)
                }
                redraw()
            }
        }
        org.plentysoftware.ui.PlentyDialogs.choose(activity, activity.getString(R.string.plenty_connect_leave_all_title, server), activity.getString(R.string.plenty_connect_leave_all_confirm, server), listOf(
            org.plentysoftware.ui.PlentyChoice(activity.getString(R.string.plenty_connect_leave_keep), activity.getString(R.string.plenty_connect_leave_keep_info)) { go(false) },
            org.plentysoftware.ui.PlentyChoice(activity.getString(R.string.plenty_connect_leave_delete), activity.getString(R.string.plenty_connect_leave_delete_info), danger = true) {
                org.plentysoftware.ui.PlentyDialogs.show(activity, activity.getString(R.string.plenty_connect_leave_sure_title),
                    activity.getString(R.string.plenty_connect_leave_sure, server), activity.getString(R.string.plenty_connect_leave_delete), { go(true) },
                    activity.getString(R.string.cancel))
            },
        ))
    }

    fun intervalName(activity: Activity, minutes: Int) = activity.getString(
        when (minutes) {
            30 -> R.string.plenty_connect_every_30
            60 -> R.string.plenty_connect_every_60
            360 -> R.string.plenty_connect_every_360
            720 -> R.string.plenty_connect_every_720
            1440 -> R.string.plenty_connect_every_1440
            else -> R.string.plenty_connect_every_15
        }
    )

    /** "Welcome back, Declan": this phone is already joined in another Plenty app, so this one joins with a tap. */
    private fun welcomeBack(activity: BaseSimpleActivity, st: ConnectFamily.Status, kinds: List<Pair<String, String>>, redraw: () -> Unit): SettingsSection {
        val s = { id: Int -> activity.getString(id) }
        val rows = ArrayList<SettingsRow>()
        rows.add(SettingsRow.Custom(s(R.string.plenty_connect_welcome_back)) { a ->
            LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                val pad = PlentyUi.dp(a, 16)
                setPadding(pad, pad, pad, pad / 2)
                addView(PlentyUi.text(a, a.getString(R.string.plenty_connect_welcome_back, st.person ?: ""), 1.25f, bold = true))
                addView(PlentyUi.text(a, a.getString(R.string.plenty_connect_welcome_back_text, st.house ?: ""), 0.95f).apply {
                    alpha = 0.85f
                    setPadding(0, PlentyUi.dp(a, 6), 0, 0)
                })
            }
        })
        rows.addAll(kinds.map { (kind, title) -> SettingsRow.Toggle(title = title, get = { Connect.sends(activity, kind) }, set = { Connect.setSends(activity, kind, it) }) })
        rows.add(SettingsRow.Action(s(R.string.plenty_connect_connect_this), icon = R.drawable.plenty_ic_sync) {
            Toast.makeText(activity, R.string.plenty_connect_connecting, Toast.LENGTH_SHORT).show()
            ensureBackgroundThread {
                val problem = try {
                    ConnectFamily.joinThrough(activity, st)
                    ConnectSync.soon(activity, 2)
                    null
                } catch (e: Exception) {
                    e.message ?: activity.getString(R.string.plenty_connect_failed)
                }
                activity.runOnUiThread {
                    if (problem != null) Toast.makeText(activity, problem, Toast.LENGTH_LONG).show()
                    redraw()
                }
            }
        })
        return SettingsSection(null, rows)
    }

    private fun addressRow(a: Activity, label: String, value: String): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        val pad = PlentyUi.dp(a, 16)
        setPadding(pad, PlentyUi.dp(a, 12), pad, PlentyUi.dp(a, 12))
        addView(PlentyUi.text(a, label, 1f))
        addView(PlentyUi.text(a, value, 0.9f, PlentyTheme.textAccent(a)).apply {
            setPadding(0, PlentyUi.dp(a, 2), 0, 0)
            setTextIsSelectable(true)
        })
        contentDescription = "$label: $value"
    }

    /** The big card at the top: all right or the problem, the server, who you are, this phone, the last sync. */
    private fun statusCard(a: Activity, client: ConnectClient, waitingFor: String? = null): View {
        val now = syncNowState()
        val syncing = now == SYNCING
        // while syncing, the last problem isn't shown (it may be about to go); after a Sync now, its own words
        val problem = when {
            syncing -> null
            now == FAILED -> syncProblem ?: Connect.lastProblem(a)?.let { plainProblem(a, it) }
            now == SYNCED -> null
            else -> Connect.lastProblem(a)?.let { plainProblem(a, it) }
        }
        val last = Connect.lastSync(a)
        val ok = problem == null && last > 0 && waitingFor == null
        val accent = when {
            problem != null -> PlentyTheme.readableAccent(a.getColor(R.color.md_red_700), a.getProperBackgroundColor(), true)
            syncing || ok -> PlentyTheme.textAccent(a)
            else -> a.getProperTextColor()
        }
        val headline = a.getString(
            when {
                syncing -> R.string.plenty_connect_syncing
                problem != null -> R.string.plenty_connect_card_problem
                // nothing could go yet (Mail without a passphrase), or nothing has ever synced: not "Synced"
                waitingFor != null -> R.string.plenty_connect_card_waiting
                now == SYNCED && last > 0 -> R.string.plenty_connect_sync_done
                ok -> R.string.plenty_connect_card_ok
                else -> R.string.plenty_connect_card_waiting
            }
        )
        val pad = PlentyUi.dp(a, 18)
        return LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(PlentyUi.text(a, headline, 1.45f, accent, bold = true).apply {
                // read out when it changes (Syncing…, Synced, Problem)
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            addView(PlentyUi.text(a, a.getString(R.string.plenty_connect_card_server, client.serverName ?: "Plenty Connect", client.personName ?: ""), 1.05f, bold = true).apply {
                setPadding(0, PlentyUi.dp(a, 6), 0, 0)
            })
            client.deviceName?.let { addView(PlentyUi.text(a, a.getString(R.string.plenty_connect_card_device, it), 0.95f).apply { alpha = 0.85f }) }
            val when_ = if (last == 0L) a.getString(R.string.plenty_connect_never)
            // under a minute ago reads "just now", not "0 minutes ago"
            else if (System.currentTimeMillis() - last < DateUtils.MINUTE_IN_MILLIS) a.getString(R.string.plenty_just_now)
            else DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            addView(PlentyUi.text(a, a.getString(R.string.plenty_connect_card_last, when_), 0.95f).apply { alpha = 0.85f })
            if (problem != null) addView(PlentyUi.text(a, problem, 0.95f, accent).apply { setPadding(0, PlentyUi.dp(a, 8), 0, 0) })
            if (problem == null && waitingFor != null) addView(PlentyUi.text(a, waitingFor, 0.95f, bold = true).apply { setPadding(0, PlentyUi.dp(a, 8), 0, 0) })
            contentDescription = listOfNotNull(headline, client.serverName, client.personName, client.deviceName, when_, problem, waitingFor.takeIf { problem == null }).joinToString(". ")
        }
    }

    private fun pasteLink(activity: BaseSimpleActivity) {
        val field = EditText(activity).apply {
            hint = "plentyconnect://join?…"
            contentDescription = activity.getString(R.string.plenty_connect_paste)
            setTextColor(activity.getProperTextColor())
            PlentyUi.readableHint(this)
        }
        val box = LinearLayout(activity).apply {
            val pad = (20 * activity.resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok) { _, _ ->
                activity.startActivity(org.plentysoftware.security.PlentyInside.mark(Intent(activity, ConnectJoinActivity::class.java).putExtra(ConnectJoinActivity.EXTRA_LINK, field.text.toString().trim())))
            }
            .setNegativeButton(R.string.cancel, null)
            .apply { activity.setupDialogStuff(box, this, titleText = activity.getString(R.string.plenty_connect_paste)) }
    }
}
