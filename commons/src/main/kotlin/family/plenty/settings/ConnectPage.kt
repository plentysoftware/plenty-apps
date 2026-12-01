package family.plenty.settings

import android.content.Intent
import android.text.format.DateUtils
import android.widget.EditText
import android.widget.LinearLayout
import family.plenty.connect.Connect
import family.plenty.connect.ConnectJoinActivity
import family.plenty.connect.ConnectPush
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.ensureBackgroundThread

/** The Plenty Connect settings page, the same in every Plenty app. Each app says what it sends ([kinds]). */
object ConnectPage {
    const val ID = "plenty_connect"

    fun page(
        activity: BaseSimpleActivity,
        kinds: List<Pair<String, String>>,
        syncNow: () -> Unit,
        redraw: () -> Unit,
    ): SettingsPage {
        val client = Connect.client(activity)
        val joined = client.isJoined
        val rows = ArrayList<SettingsRow>()
        val s = { id: Int -> activity.getString(id) }

        val sections = ArrayList<SettingsSection>()
        if (!joined) {
            sections.add(
                SettingsSection(
                    null, listOf(
                        SettingsRow.Note(s(R.string.plenty_connect_how)),
                        SettingsRow.Action(s(R.string.plenty_connect_scan), s(R.string.plenty_connect_scan_info)) {
                            family.plenty.share.PlentyScanActivity.start(activity, family.plenty.share.PlentyScanActivity.JOIN)
                        },
                        SettingsRow.Action(s(R.string.plenty_connect_paste)) { pasteLink(activity) },
                    )
                )
            )
        } else {
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_status), value = { activity.getString(R.string.plenty_connect_connected, client.serverName ?: "") }) {})
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_you), value = { client.personName ?: "" }) {})
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_encrypted), s(R.string.plenty_connect_encrypted_info), value = {
                s(if (client.isEncrypted) R.string.plenty_connect_encrypted_yes else R.string.plenty_connect_encrypted_no)
            }) {})
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_home), s(R.string.plenty_connect_home_info), value = { client.home ?: s(R.string.plenty_connect_none) }) {})
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_away), s(R.string.plenty_connect_away_info), value = { client.away ?: s(R.string.plenty_connect_none) }) {})
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_last_sync), value = {
                Connect.lastProblem(activity) ?: Connect.lastSync(activity).let {
                    if (it == 0L) s(R.string.plenty_connect_never)
                    else DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                }
            }) {})
            rows.add(SettingsRow.Action(s(R.string.plenty_connect_sync_now)) { syncNow() })
            sections.add(SettingsSection(null, rows))
            sections.add(SettingsSection(s(R.string.plenty_connect_what_label), kinds.map { (kind, title) ->
                SettingsRow.Toggle(title = title, get = { Connect.sends(activity, kind) }, set = { Connect.setSends(activity, kind, it) })
            }))
            sections.add(SettingsSection(null, listOf(
                SettingsRow.Action(s(R.string.plenty_connect_leave), danger = true) {
                    ConfirmationDialog(activity, activity.getString(R.string.plenty_connect_leave_confirm, client.serverName ?: ""), 0, R.string.plenty_connect_leave, R.string.cancel) {
                        ensureBackgroundThread {
                            client.leave()
                            ConnectPush(activity, client).forget()
                            Connect.setLastSync(activity, 0)
                            Connect.setLastProblem(activity, null)
                            activity.runOnUiThread { redraw() }
                        }
                    }
                },
            )))
        }

        return SettingsPage(ID, s(R.string.plenty_connect), R.drawable.plenty_ic_sync, s(R.string.plenty_connect_desc), sections)
    }

    private fun pasteLink(activity: BaseSimpleActivity) {
        val field = EditText(activity).apply {
            hint = "plentyconnect://join?…"
            contentDescription = activity.getString(R.string.plenty_connect_paste)
            setTextColor(activity.getProperTextColor())
        }
        val box = LinearLayout(activity).apply {
            val pad = (20 * activity.resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.ok) { _, _ ->
                activity.startActivity(Intent(activity, ConnectJoinActivity::class.java).putExtra(ConnectJoinActivity.EXTRA_LINK, field.text.toString().trim()))
            }
            .setNegativeButton(R.string.cancel, null)
            .apply { activity.setupDialogStuff(box, this, titleText = activity.getString(R.string.plenty_connect_paste)) }
    }
}
