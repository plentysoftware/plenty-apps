package family.plenty.connect

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import family.plenty.theme.PlentyTheme
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.databinding.PlentyActivitySettingsBinding
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getBottomNavigationBackgroundColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Joins a Plenty Connect server. Opened by the link in the server's QR code (point the phone's camera at
 * it), or with a link pasted in this app's Plenty Connect settings. Asks for your name if the code wasn't
 * made for someone already on the server, then joins.
 */
class ConnectJoinActivity : BaseSimpleActivity() {
    private lateinit var binding: PlentyActivitySettingsBinding

    override fun getAppIconIDs() = arrayListOf<Int>()
    override fun getAppLauncherName() = ""
    override fun getRepositoryName() = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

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
        draw()
    }

    private fun draw() {
        val holder = binding.plentySettingsHolder
        holder.removeAllViews()
        binding.root.setBackgroundColor(getProperBackgroundColor())
        val text = getProperTextColor()
        val size = getTextSize()
        val link = (intent.dataString ?: intent.getStringExtra(EXTRA_LINK))?.let { ConnectProtocol.parseJoinLink(it) }
        val client = Connect.client(this)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.plenty_card)
            backgroundTintList = ColorStateList.valueOf(getBottomNavigationBackgroundColor())
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        holder.addView(card)

        fun line(value: String, scale: Float = 1f, bold: Boolean = false) = TextView(this).apply {
            this.text = value
            setTextColor(text)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
        }

        when {
            link == null -> card.addView(line(getString(R.string.plenty_connect_bad_link)))
            client.isJoined -> {
                card.addView(line(getString(R.string.plenty_connect_already, client.serverName ?: ""), 1.1f, true))
                card.addView(line(getString(R.string.plenty_connect_already_text)))
            }

            else -> {
                card.addView(line(getString(R.string.plenty_connect_join_title), 1.25f, true).apply { ViewCompat.setAccessibilityHeading(this, true) })
                card.addView(line(getString(R.string.plenty_connect_join_text)).apply { alpha = 0.85f })
                // Say exactly where this phone would send its data, so a link from somewhere else can't hide it.
                val where = listOfNotNull(link.home, link.away).joinToString("\n") { java.net.URI(it).host ?: it }
                card.addView(line(getString(R.string.plenty_connect_join_where, where), 0.9f, true))
                card.addView(line(getString(if (link.keyFingerprint != null) R.string.plenty_connect_join_verified else R.string.plenty_connect_join_unverified), 0.85f).apply { alpha = 0.85f })
                val name = EditText(this).apply {
                    hint = getString(R.string.plenty_connect_your_name)
                    contentDescription = getString(R.string.plenty_connect_your_name)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                    setTextColor(text)
                    minHeight = dp(56)
                }
                card.addView(name)
                card.addView(line(getString(R.string.plenty_connect_name_note), 0.8f).apply { alpha = 0.75f })
                val status = line("").apply { beGone() }
                val progress = ProgressBar(this).apply { beGone() }
                val button = MaterialButton(this).apply {
                    this.text = getString(R.string.plenty_connect_join)
                    minHeight = dp(56)
                    backgroundTintList = ColorStateList.valueOf(getProperPrimaryColor())
                    setTextColor(PlentyTheme.onColor(getProperPrimaryColor()))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) }
                }
                card.addView(button)
                card.addView(progress.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) } })
                card.addView(status)
                button.setOnClickListener {
                    button.isEnabled = false
                    progress.beVisible()
                    status.beGone()
                    val given = name.text.toString().trim().ifEmpty { null }
                    ensureBackgroundThread {
                        val problem = try {
                            client.join(link, Connect.deviceName(), given)
                            null
                        } catch (e: Exception) {
                            e.message ?: getString(R.string.plenty_connect_failed)
                        }
                        runOnUiThread {
                            progress.beGone()
                            if (problem == null) {
                                Connect.setLastSync(this, 0)
                                status.text = getString(R.string.plenty_connect_joined, client.serverName ?: "")
                                status.announceForAccessibility(status.text)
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
        }
    }

    companion object {
        const val EXTRA_LINK = "plenty_connect_link"
    }
}
