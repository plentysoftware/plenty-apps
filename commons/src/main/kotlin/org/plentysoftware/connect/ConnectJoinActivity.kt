package org.plentysoftware.connect

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.PlentyUi
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.databinding.PlentyActivitySettingsBinding
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Joins a Plenty Connect server. Opened by the link in the server's QR code (point the phone's camera at
 * it), or with a link pasted in this app's Plenty Connect settings.
 *
 * It first asks the server who the code is for: a code made for someone shows their name, filled in and locked;
 * any other code asks for a name. It shows both addresses on their own lines, and the other Plenty apps on this
 * phone, ticked, so they join too (as the same person, without scanning again; see [ConnectFamily]).
 */
class ConnectJoinActivity : BaseSimpleActivity() {
    private lateinit var binding: PlentyActivitySettingsBinding
    private var drawn = false

    override fun getAppIconIDs() = arrayListOf<Int>()
    override fun getAppLauncherName() = ""
    override fun getRepositoryName() = null

    private fun dp(v: Int) = PlentyUi.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = PlentyActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.plentySettingsScroll))
        binding.plentySettingsToolbar.title = getString(R.string.plenty_connect)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.plentySettingsAppbar, NavigationIcon.Arrow)
        if (!drawn) draw() // once: joining must not be undone by coming back to the screen
        drawn = true
    }

    private fun line(value: String, scale: Float = 1f, bold: Boolean = false, faint: Boolean = false) = PlentyUi.text(this, value, scale, bold = bold).apply {
        setPadding(0, dp(4), 0, dp(4))
        if (faint) alpha = 0.8f
    }

    private fun draw() {
        val holder = binding.plentySettingsHolder
        holder.removeAllViews()
        binding.root.setBackgroundColor(getProperBackgroundColor())
        val link = (intent.dataString ?: intent.getStringExtra(EXTRA_LINK))?.let { ConnectProtocol.parseJoinLink(it) }
        val client = Connect.client(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            PlentyUi.card(this, 20)
        }
        holder.addView(card)

        when {
            link == null -> card.addView(line(getString(R.string.plenty_connect_bad_link)))
            // joined, unless it joined before encryption and must join again (then the form shows)
            client.isJoined && !client.needsRejoin -> {
                card.addView(line(getString(R.string.plenty_connect_already, client.serverName ?: ""), 1.1f, true))
                card.addView(line(getString(R.string.plenty_connect_already_text)))
            }

            else -> joinForm(card, link, client)
        }
    }

    private fun joinForm(card: LinearLayout, link: ConnectProtocol.JoinLink, client: ConnectClient) {
        card.addView(line(getString(R.string.plenty_connect_join_title), 1.25f, true).apply { ViewCompat.setAccessibilityHeading(this, true) })
        val house = line(getString(R.string.plenty_connect_checking), 1f, bold = true).apply { setTextColor(PlentyTheme.textAccent(this@ConnectJoinActivity)) }
        card.addView(house)
        card.addView(line(getString(R.string.plenty_connect_join_text), faint = true))

        // Where this phone would send its data, each address on its own line, so a link from elsewhere can't hide it
        val where = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = PlentyUi.rounded(context, PlentyTheme.mix(getProperTextColor(), getProperBackgroundColor(), 0.92f), 14)
        }
        fun addressRows(home: String?, away: String?) {
            where.removeAllViews()
            fun row(label: String, value: String) {
                where.addView(line(label, 0.85f, bold = true).apply { setPadding(0, dp(2), 0, 0) })
                where.addView(line(value, 0.95f, faint = true).apply { setPadding(0, 0, 0, dp(4)) })
            }
            row(getString(R.string.plenty_connect_local), home?.let(::host) ?: getString(R.string.plenty_connect_none))
            row(getString(R.string.plenty_connect_public), away?.let(::host) ?: getString(R.string.plenty_connect_public_none))
        }
        addressRows(link.home, link.away)
        card.addView(where, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8); bottomMargin = dp(4) })
        card.addView(line(getString(if (link.keyFingerprint != null) R.string.plenty_connect_join_verified else R.string.plenty_connect_join_unverified), 0.85f, faint = true))

        val name = EditText(this).apply {
            hint = getString(R.string.plenty_connect_your_name)
            contentDescription = getString(R.string.plenty_connect_your_name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setTextColor(getProperTextColor())
            minHeight = dp(56)
            PlentyUi.readableHint(this)
        }
        val nameNote = line(getString(R.string.plenty_connect_name_note), 0.8f, faint = true)
        card.addView(name)
        card.addView(nameNote)

        // The other Plenty apps on this phone, ticked: they join too
        val others = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(others)
        val picks = LinkedHashMap<String, CheckBox>()

        val status = line("").apply { beGone() }
        val progress = ProgressBar(this).apply { beGone() }
        val button = MaterialButton(this).apply {
            text = getString(R.string.plenty_connect_join)
            minHeight = dp(56)
            backgroundTintList = ColorStateList.valueOf(getProperPrimaryColor())
            setTextColor(PlentyTheme.onColor(getProperPrimaryColor()))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) }
        }
        card.addView(button)
        card.addView(progress.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) } })
        card.addView(status)

        var locked: String? = null
        // A link opened from a web page or another app: nothing is sent to its server until you ask (checking would
        // already tell that server this phone's address). Scanned in the app or pasted here: checked at once.
        val inside = org.plentysoftware.security.PlentyInside.isMarked(intent) && intent.data == null
        var appsShown = false
        // [ask]: ask the server who the code is for (sends nothing but the code); the other apps here are asked always
        fun check(ask: Boolean) = ensureBackgroundThread {
            val preview = if (!ask) null else try {
                client.preview(link)
            } catch (e: Exception) {
                null // the join itself says what's wrong
            }
            val apps = if (appsShown) emptyList() else ConnectFamily.others(this).map { it to ConnectFamily.status(this, it) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (ask) house.text = preview?.house?.takeIf { it.isNotEmpty() }?.let { getString(R.string.plenty_connect_join_house, it) } ?: getString(R.string.plenty_connect)
                if (preview != null) addressRows(preview.home, preview.away)
                preview?.person?.let { who ->
                    locked = who
                    name.setText(who)
                    name.isEnabled = false
                    name.alpha = 0.7f
                    name.contentDescription = getString(R.string.plenty_connect_join_as, who)
                    nameNote.text = getString(R.string.plenty_connect_name_locked, who)
                }
                if (apps.isNotEmpty() && !appsShown) {
                    appsShown = true
                    others.addView(line(getString(R.string.plenty_connect_others_title), 1.05f, bold = true).apply { setPadding(0, dp(18), 0, dp(2)) })
                    others.addView(line(getString(R.string.plenty_connect_others_text), 0.85f, faint = true))
                    for ((pkg, st) in apps) {
                        val already = st?.joined == true
                        val box = CheckBox(this).apply {
                            text = ConnectFamily.appName(context, pkg)
                            setTextColor(getProperTextColor())
                            isChecked = !already && st != null
                            isEnabled = !already && st != null
                            minHeight = dp(48)
                            buttonTintList = ColorStateList.valueOf(getProperPrimaryColor())
                        }
                        val sub = line(
                            when {
                                already -> getString(R.string.plenty_connect_already_joined)
                                st == null -> getString(R.string.plenty_connect_needs_update)
                                else -> ConnectFamily.whatItSyncs(this, pkg)
                            }, 0.8f, faint = true,
                        ).apply { setPadding(dp(32), 0, 0, dp(6)) }
                        others.addView(box)
                        others.addView(sub)
                        if (!already && st != null) picks[pkg] = box
                    }
                }
            }
        }

        if (inside) {
            check(true)
        } else {
            check(false)
            house.text = getString(R.string.plenty_connect_join_not_checked)
            card.addView(line(getString(R.string.plenty_connect_join_from_outside), 0.85f, faint = true), card.indexOfChild(house) + 1)
            val ask = MaterialButton(this).apply {
                text = getString(R.string.plenty_connect_join_check)
                minHeight = dp(48)
                setTextColor(PlentyTheme.readableAccent(getProperPrimaryColor(), PlentyUi.cardColor(this@ConnectJoinActivity), true))
                backgroundTintList = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
                strokeColor = ColorStateList.valueOf(PlentyTheme.readableAccent(getProperPrimaryColor(), PlentyUi.cardColor(this@ConnectJoinActivity), true))
                strokeWidth = dp(1)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            }
            ask.setOnClickListener {
                ask.beGone()
                house.text = getString(R.string.plenty_connect_checking)
                check(true)
            }
            card.addView(ask, card.indexOfChild(where) + 1)
        }

        button.setOnClickListener {
            button.isEnabled = false
            progress.beVisible()
            status.beGone()
            val given = if (locked != null) null else name.text.toString().trim().ifEmpty { null }
            val want = picks.filter { it.value.isChecked }.keys.toList()
            ensureBackgroundThread {
                var problem: String? = null
                var also: Map<String, String?> = emptyMap()
                try {
                    client.join(link, Connect.deviceName(), given)
                    Connect.setLastSync(this, 0)
                    ConnectSync.schedule(this)
                    ConnectSync.soon(this, 2)
                    also = ConnectFamily.joinOthers(this, client, want)
                } catch (e: Exception) {
                    problem = e.message ?: getString(R.string.plenty_connect_failed)
                }
                runOnUiThread {
                    progress.beGone()
                    if (problem == null) {
                        val ok = also.filter { it.value == null }.keys.map { ConnectFamily.appName(this, it) }
                        val bad = also.filter { it.value != null }.map { getString(R.string.plenty_connect_joined_problem, ConnectFamily.appName(this, it.key), it.value) }
                        status.text = listOfNotNull(
                            getString(R.string.plenty_connect_joined, client.serverName ?: ""),
                            ok.takeIf { it.isNotEmpty() }?.let { getString(R.string.plenty_connect_joined_too, it.joinToString(", ")) },
                            bad.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                        ).joinToString("\n\n")
                        status.announceForAccessibility(status.text)
                        others.visibility = View.GONE
                        // joined: the name box is done with, and what happened reads before the button that closes it
                        name.beGone()
                        nameNote.beGone()
                        card.removeView(status)
                        card.addView(status, card.indexOfChild(button))
                        status.setPadding(0, dp(8), 0, dp(12))
                        button.text = getString(R.string.plenty_got_it)
                        button.isEnabled = true
                        button.setOnClickListener { finish() }
                    } else {
                        status.text = problem
                        status.announceForAccessibility(problem)
                        button.isEnabled = true
                    }
                    status.beVisible()
                }
            }
        }
    }

    private fun host(url: String) = try {
        val u = java.net.URI(url)
        (u.host ?: url) + if (u.port > 0) ":${u.port}" else ""
    } catch (_: Exception) {
        url
    }

    companion object {
        const val EXTRA_LINK = "plenty_connect_link"
    }
}
