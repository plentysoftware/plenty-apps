package org.plentysoftware.share

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.plentysoftware.connect.ConnectJoinActivity
import org.plentysoftware.connect.ConnectProtocol
import org.fossify.commons.R

/**
 * Scans a QR code with the camera and hands it on: a Plenty Connect join code goes to joining, anything
 * else (another phone sending something) goes to Move your data. Asks for the camera only when used.
 */
class PlentyScanActivity : AppCompatActivity() {
    private val scan = registerForActivityResult(ScanContract()) { result ->
        val text = result.contents
        if (text != null) handle(text)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            scan.launch(
                ScanOptions()
                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setPrompt(getString(when (purpose) {
                        JOIN -> R.string.plenty_scan_join_prompt
                        SIGNIN -> R.string.plenty_scan_signin_prompt
                        else -> R.string.plenty_scan_receive_prompt
                    }))
                    .setBeepEnabled(false)
                    .setOrientationLocked(false)
            )
        }
    }

    private val purpose get() = intent.getStringExtra(EXTRA_PURPOSE) ?: RECEIVE

    private fun handle(text: String) {
        val join = ConnectProtocol.parseJoinLink(text)
        when {
            // the Plenty Connect app: a web page's sign-in code (plentyconnect://signin) goes to its own screen for it
            purpose == SIGNIN -> if (text.startsWith("plentyconnect://signin")) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(text)).setPackage(packageName))
                } catch (_: Exception) {
                }
            } else {
                Toast.makeText(this, R.string.plenty_scan_not_signin, Toast.LENGTH_LONG).show()
            }
            join != null -> startActivity(org.plentysoftware.security.PlentyInside.mark(Intent(this, ConnectJoinActivity::class.java).putExtra(ConnectJoinActivity.EXTRA_LINK, text)))
            purpose == JOIN -> Toast.makeText(this, R.string.plenty_scan_not_join, Toast.LENGTH_LONG).show()
            else -> startActivity(Intent(this, PlentyTransferActivity::class.java).putExtra(PlentyTransferActivity.EXTRA_RECEIVED, text))
        }
    }

    companion object {
        const val EXTRA_PURPOSE = "plenty_scan_purpose"
        const val JOIN = "join"
        const val SIGNIN = "signin"
        const val RECEIVE = "receive"

        fun start(context: Context, purpose: String) =
            context.startActivity(Intent(context, PlentyScanActivity::class.java).putExtra(EXTRA_PURPOSE, purpose))
    }
}
