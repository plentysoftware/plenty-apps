package org.plentysoftware.welcome

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.plentysoftware.share.PlentyData
import org.plentysoftware.share.PlentyScanActivity
import org.plentysoftware.share.PlentyTransferActivity
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.PlentyUi
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

/**
 * The first time an app opens, Restock style: Welcome, our privacy promise, bring in a backup, and join your
 * household's Plenty Connect server. Each step can be skipped; nothing is asked twice. Apps call [maybeShow]
 * from their main screen's onCreate, and can add their own last step with [then].
 *
 * When another Plenty app on the phone (or the Plenty Connect app) is already joined, the first question after the
 * privacy promise is "Use Plenty Connect?": Yes joins this app as you, syncs everything of yours down (your things
 * from an old install or phone come back too, see ConnectRestore) and opens the app. No carries on as usual: start
 * fresh or bring in a backup, then scan a QR code.
 */
object PlentyWelcome {
    private const val DONE = "plenty_welcome_done"
    const val PRIVACY_URL = "https://apps.plentysoftware.org/privacy/"

    /** Shows the welcome screens if they haven't been seen yet. Returns true if they're showing. */
    fun maybeShow(activity: Activity): Boolean {
        if (done(activity)) return false
        activity.startActivity(Intent(activity, PlentyWelcomeActivity::class.java))
        return true
    }

    /**
     * An app's own "bring in a backup" step, instead of the usual one (Plenty Maps: maps and saved places from a
     * folder, or start by downloading the world map). [Restore.run] opens the app's own screen; the welcome moves
     * on to the next step when you come back.
     */
    class Restore(val title: String, val body: String, val fresh: String, val restore: String, val run: (Activity) -> Unit)

    var restore: Restore? = null

    /** Whether to offer joining Plenty Connect as the last step (apps that don't sync yet leave it out). */
    var offerJoin = true

    /** One more point on the privacy page, for what's particular to this app (title to words). */
    var privacyNote: Pair<String, String>? = null

    /** Where "Read the full privacy policy" goes, if the app has its own. */
    var privacyUrl: String = PRIVACY_URL

    /** What this app sends to Plenty Connect (kind to words), so "Welcome back" can ask what to sync. */
    var connectKinds: List<Pair<String, String>> = emptyList()

    /** Called when the welcome is done (Plenty Maps carries on to its own first start from here). */
    var then: ((Activity) -> Unit)? = null

    fun done(context: Context) = context.getSharedPreferences("Prefs", Context.MODE_PRIVATE).getBoolean(DONE, false)
    fun setDone(context: Context) = context.getSharedPreferences("Prefs", Context.MODE_PRIVATE).edit().putBoolean(DONE, true).apply()
}

class PlentyWelcomeActivity : BaseSimpleActivity() {
    override fun getAppIconIDs() = arrayListOf<Int>()
    override fun getAppLauncherName() = ""
    override fun getRepositoryName() = null

    private var step = 0
    private lateinit var root: LinearLayout
    /** Another Plenty app on this phone that's joined ("Welcome back"), looked up when the welcome opens. */
    @Volatile
    private var here: org.plentysoftware.connect.ConnectFamily.Status? = null
    /** Whether "Use Plenty Connect?" is one of the steps (found in time, before the backup step was reached). */
    private var offerConnect = false
    /** "No, set it up another way": the last step offers the QR code, not "Welcome back". */
    private var declined = false
    private var joining = false
    private val appName get() = applicationInfo.loadLabel(packageManager).toString()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        step = savedInstanceState?.getInt("step") ?: 0
        offerConnect = savedInstanceState?.getBoolean("offerConnect") ?: false
        declined = savedInstanceState?.getBoolean("declined") ?: false
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)
        if (PlentyWelcome.offerJoin && !org.plentysoftware.connect.Connect.client(this).isJoined) {
            org.fossify.commons.helpers.ensureBackgroundThread {
                val st = org.plentysoftware.connect.ConnectFamily.joinedHere(this)
                runOnUiThread {
                    here = st
                    if (st == null || isFinishing) return@runOnUiThread
                    // asked first, if the backup step hasn't been reached yet (steps don't move under someone's finger)
                    if (!offerConnect && step <= STEP_BACKUP) {
                        offerConnect = true
                        if (step == STEP_BACKUP) draw()
                    } else if (current() == Step.JOIN) draw()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", step)
        outState.putBoolean("offerConnect", offerConnect)
        outState.putBoolean("declined", declined)
    }

    @Deprecated("Back")
    override fun onBackPressed() {
        if (step > 0) {
            step--
            // past "Use Plenty Connect?" if there's nothing to use (draw would only skip forward again)
            if (step > 0 && current() == Step.CONNECT && (here == null || org.plentysoftware.connect.Connect.client(this).isJoined)) step--
            draw()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun dp(v: Int) = PlentyUi.dp(this, v)

    private fun draw() {
        root.removeAllViews()
        val bg = getProperBackgroundColor()
        root.setBackgroundColor(bg)
        // the status and navigation bars' icons dark on a light page, light on a dark one (they were white on white)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            val light = androidx.core.graphics.ColorUtils.calculateLuminance(bg) > 0.5
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(36), dp(28), dp(16))
        }
        scroll.addView(page)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(20))
        }
        root.addView(buttons)
        // "Use Plenty Connect?" with nothing to use any more (this app got joined meanwhile): on to the next step
        val joined = org.plentysoftware.connect.Connect.client(this).isJoined
        while (step < steps && ((current() == Step.CONNECT && (here == null || joined)) || (current() == Step.JOIN && joined))) step++
        if (step >= steps) {
            finishWelcome()
            return
        }
        when (current()) {
            Step.WELCOME -> welcome(page, buttons)
            Step.PRIVACY -> privacy(page, buttons)
            Step.CONNECT -> useConnect(page, buttons)
            Step.BACKUP -> backup(page, buttons)
            Step.JOIN -> join(page, buttons)
        }
        root.addView(dots(), 0)
    }

    private fun dots() = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        setPadding(0, dp(16), 0, 0)
        contentDescription = getString(R.string.plenty_welcome_step, step + 1, steps)
        repeat(steps) { i ->
            addView(View(this@PlentyWelcomeActivity).apply {
                background = PlentyUi.rounded(this@PlentyWelcomeActivity,
                    if (i == step) getProperPrimaryColor() else PlentyTheme.mix(getProperTextColor(), getProperBackgroundColor(), 0.8f), 4)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(if (i == step) 22 else 8), dp(8)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
    }

    private fun heading(page: LinearLayout, iconRes: Int?, title: String, body: String) {
        if (iconRes != null) {
            page.addView(ImageView(this).apply {
                setImageResource(iconRes)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(112), dp(112)).apply { bottomMargin = dp(20) })
        }
        page.addView(PlentyUi.text(this, title, 1.7f, bold = true).apply {
            gravity = Gravity.CENTER
            ViewCompat.setAccessibilityHeading(this, true)
        })
        page.addView(PlentyUi.text(this, body, 1.05f).apply {
            gravity = Gravity.CENTER
            alpha = 0.85f
            setPadding(0, dp(12), 0, dp(12))
        })
    }

    private fun point(page: LinearLayout, title: String, body: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            PlentyUi.card(this, 18)
        }
        card.addView(PlentyUi.text(this, title, 1f, bold = true))
        card.addView(PlentyUi.text(this, body, 0.92f).apply { alpha = 0.8f; setPadding(0, dp(4), 0, 0) })
        page.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
    }

    private fun button(holder: LinearLayout, label: String, main: Boolean, onClick: () -> Unit) {
        val accent = if (main) PlentyTheme.buttonColor(this) else PlentyTheme.textAccent(this)
        holder.addView(TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            textSize = 17f
            minHeight = dp(if (PlentyTheme.bigTouch(this@PlentyWelcomeActivity)) 60 else 52)
            setTextColor(if (main) PlentyTheme.onColor(accent) else accent)
            background = if (main) PlentyUi.rounded(this@PlentyWelcomeActivity, accent, 26) else null
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    private enum class Step { WELCOME, PRIVACY, CONNECT, BACKUP, JOIN }

    /** The steps, in order: "Use Plenty Connect?" only when another app here is joined; joining only for apps that sync. */
    private fun stepList(): List<Step> = buildList {
        add(Step.WELCOME)
        add(Step.PRIVACY)
        if (offerConnect && PlentyWelcome.offerJoin) add(Step.CONNECT)
        add(Step.BACKUP)
        if (PlentyWelcome.offerJoin) add(Step.JOIN)
    }

    private fun current() = stepList().getOrElse(step) { Step.JOIN }

    private val steps get() = stepList().size

    private companion object {
        /** Where the backup step is when "Use Plenty Connect?" isn't asked (it's asked in its place). */
        const val STEP_BACKUP = 2
    }

    private fun next() {
        step++
        if (step >= steps) finishWelcome() else draw()
    }

    private fun finishWelcome() {
        PlentyWelcome.setDone(this)
        PlentyWelcome.then?.invoke(this)
        finish()
    }

    private fun welcome(page: LinearLayout, buttons: LinearLayout) {
        heading(page, applicationInfo.icon, getString(R.string.plenty_welcome_title, appName), getString(R.string.plenty_welcome_body))
        page.addView(PlentyUi.text(this, getString(R.string.plenty_welcome_free), 0.9f, PlentyTheme.textAccent(this), bold = true).apply { gravity = Gravity.CENTER })
        button(buttons, getString(R.string.plenty_welcome_start), true) { next() }
    }

    private fun privacy(page: LinearLayout, buttons: LinearLayout) {
        heading(page, null, getString(R.string.plenty_welcome_privacy_title), getString(R.string.plenty_welcome_privacy_body))
        point(page, getString(R.string.plenty_welcome_p1_title), getString(R.string.plenty_welcome_p1))
        point(page, getString(R.string.plenty_welcome_p2_title), getString(R.string.plenty_welcome_p2))
        point(page, getString(R.string.plenty_welcome_p3_title), getString(R.string.plenty_welcome_p3))
        point(page, getString(R.string.plenty_welcome_p4_title), getString(R.string.plenty_welcome_p4))
        PlentyWelcome.privacyNote?.let { (t, b) -> point(page, t, b) }
        button(buttons, getString(R.string.plenty_welcome_agree), true) { next() }
        button(buttons, getString(R.string.plenty_welcome_read_more), false) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PlentyWelcome.privacyUrl)))
            } catch (_: Exception) {
            }
        }
    }

    private fun backup(page: LinearLayout, buttons: LinearLayout) {
        PlentyWelcome.restore?.let { r ->
            heading(page, null, r.title, r.body)
            button(buttons, r.fresh, true) { next() }
            button(buttons, r.restore, false) {
                step++
                r.run(this)
            }
            return
        }
        heading(page, null, getString(R.string.plenty_welcome_backup_title), getString(R.string.plenty_welcome_backup_body, appName))
        // Start fresh is the usual answer, so it's the main button; bringing in a backup is the other choice.
        button(buttons, getString(R.string.plenty_welcome_backup_no), true) { next() }
        if (PlentyData.app != null) {
            button(buttons, getString(R.string.plenty_welcome_backup_yes), false) {
                step++
                startActivity(Intent(this, PlentyTransferActivity::class.java))
            }
        }
    }

    /**
     * "Use Plenty Connect?": another Plenty app here is joined. Yes joins this one as the same person, syncs everything
     * down and opens the app. No goes on to start fresh, a backup or a QR code.
     */
    private fun useConnect(page: LinearLayout, buttons: LinearLayout) {
        val st = here ?: return
        val other = org.plentysoftware.connect.ConnectFamily.appName(this, st.pkg)
        heading(page, null, getString(R.string.plenty_welcome_use_connect_title), getString(R.string.plenty_welcome_use_connect_body, other, st.house ?: ""))
        st.person?.let { page.addView(PlentyUi.text(this, getString(R.string.plenty_welcome_use_connect_as, it), 0.95f, PlentyTheme.textAccent(this), bold = true).apply { gravity = Gravity.CENTER }) }
        for ((kind, title) in PlentyWelcome.connectKinds) page.addView(kindBox(kind, title), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val status = PlentyUi.text(this, "", 0.95f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
        page.addView(status)
        val progress = android.widget.ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        page.addView(progress, LinearLayout.LayoutParams(dp(40), dp(40)).apply { topMargin = dp(8) })
        button(buttons, getString(R.string.plenty_welcome_use_connect_yes), true) {
            if (joining) return@button
            joining = true
            progress.visibility = View.VISIBLE
            status.text = getString(R.string.plenty_connect_connecting)
            status.announceForAccessibility(status.text)
            org.fossify.commons.helpers.ensureBackgroundThread {
                val app = applicationContext
                var synced: String? = null
                val problem = try {
                    org.plentysoftware.connect.ConnectFamily.joinThrough(app, st)
                    runOnUiThread { status.text = getString(R.string.plenty_welcome_use_connect_getting, st.house ?: "") }
                    // everything comes down now (the app's own sync, with its things from an old install or phone)
                    synced = try {
                        org.plentysoftware.connect.ConnectSync.runNow(app)
                    } catch (e: Exception) {
                        e.message ?: e.javaClass.simpleName
                    }
                    null
                } catch (e: Exception) {
                    e.message ?: getString(R.string.plenty_connect_failed)
                }
                runOnUiThread {
                    joining = false
                    progress.visibility = View.GONE
                    if (problem != null) {
                        status.text = problem
                        status.announceForAccessibility(problem)
                        return@runOnUiThread
                    }
                    synced?.let { android.widget.Toast.makeText(app, getString(R.string.plenty_welcome_use_connect_later, it), android.widget.Toast.LENGTH_LONG).show() }
                    finishWelcome()
                }
            }
        }
        button(buttons, getString(R.string.plenty_welcome_use_connect_no), false) {
            if (joining) return@button
            declined = true
            next()
        }
    }

    private fun kindBox(kind: String, title: String) = android.widget.CheckBox(this).apply {
        val c = org.plentysoftware.connect.Connect
        text = title
        isChecked = c.sends(this@PlentyWelcomeActivity, kind)
        setTextColor(getProperTextColor())
        minHeight = dp(48)
        buttonTintList = android.content.res.ColorStateList.valueOf(getProperPrimaryColor())
        setOnCheckedChangeListener { _, on -> c.setSends(this@PlentyWelcomeActivity, kind, on) }
    }

    private fun join(page: LinearLayout, buttons: LinearLayout) {
        val st = here
        // "Use Plenty Connect?" was asked and the answer was no: the QR code (a different server), not "Welcome back"
        if (st != null && !declined && !offerConnect) return welcomeBack(page, buttons, st)
        heading(page, null, getString(R.string.plenty_welcome_join_title), getString(R.string.plenty_welcome_join_body))
        button(buttons, getString(R.string.plenty_welcome_join_no), true) { finishWelcome() }
        button(buttons, getString(R.string.plenty_welcome_join_yes), false) {
            PlentyWelcome.setDone(this)
            PlentyScanActivity.start(this, PlentyScanActivity.JOIN)
            finish()
        }
    }

    /** This phone's already joined in another Plenty app: "Welcome back, Declan", what to sync, and one tap. */
    private fun welcomeBack(page: LinearLayout, buttons: LinearLayout, st: org.plentysoftware.connect.ConnectFamily.Status) {
        heading(page, null, getString(R.string.plenty_connect_welcome_back, st.person ?: ""), getString(R.string.plenty_connect_welcome_back_text, st.house ?: ""))
        for ((kind, title) in PlentyWelcome.connectKinds) page.addView(kindBox(kind, title), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val status = PlentyUi.text(this, "", 0.95f).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
        page.addView(status)
        button(buttons, getString(R.string.plenty_connect_connect_this), true) {
            if (joining) return@button
            joining = true
            status.text = getString(R.string.plenty_connect_connecting)
            org.fossify.commons.helpers.ensureBackgroundThread {
                val problem = try {
                    org.plentysoftware.connect.ConnectFamily.joinThrough(this, st)
                    org.plentysoftware.connect.ConnectSync.soon(this, 2)
                    null
                } catch (e: Exception) {
                    e.message ?: getString(R.string.plenty_connect_failed)
                }
                runOnUiThread {
                    joining = false
                    if (problem == null) finishWelcome() else {
                        status.text = problem
                        status.announceForAccessibility(problem)
                    }
                }
            }
        }
        button(buttons, getString(R.string.plenty_connect_leave_separate), false) {
            org.plentysoftware.connect.ConnectWelcomeBack.setNever(this, true)
            finishWelcome()
        }
        button(buttons, getString(R.string.plenty_connect_or_scan), false) {
            PlentyWelcome.setDone(this)
            PlentyScanActivity.start(this, PlentyScanActivity.JOIN)
            finish()
        }
    }
}
