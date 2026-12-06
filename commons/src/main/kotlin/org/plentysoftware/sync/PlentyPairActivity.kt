package org.plentysoftware.sync

import android.os.Bundle
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.toast
import org.plentysoftware.connect.Connect
import org.plentysoftware.settings.PlentySettingsScreen
import org.plentysoftware.settings.SettingsPage
import org.plentysoftware.settings.SettingsRow
import org.plentysoftware.settings.SettingsSection
import org.plentysoftware.share.PlentyLan
import org.plentysoftware.share.SendOnce
import org.plentysoftware.ui.PlentyDialogs
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * Pair a phone: one phone shows a QR code (its Wi-Fi address, a port, a one-time secret and a fresh public key), the
 * other scans it. The phones agree a key ([SyncWire.pairAnswer], [SyncWire.pairAsk]) and both show the same six
 * numbers; the pair is kept only when the people on both phones say they match. The code works for 5 minutes, for
 * one phone; a phone that didn't see it can't pair, and anything else that connects is turned away.
 */
class PlentyPairActivity : BaseSimpleActivity() {
    override fun getAppIconIDs() = arrayListOf<Int>()
    override fun getAppLauncherName() = ""
    override fun getRepositoryName() = null

    private lateinit var screen: PlentySettingsScreen
    private var server: ServerSocket? = null
    private var socket: Socket? = null
    private var qrDialog: AlertDialog? = null

    private val app by lazy { Connect.appKey(this) }
    private val appName by lazy { SyncPages.appName(this) }

    private val scan = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { scanned(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = PlentySettingsScreen(this, { page() })
        screen.onCreate()
    }

    override fun onResume() {
        super.onResume()
        screen.onResume()
    }

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private fun stop() {
        try {
            server?.close()
        } catch (_: IOException) {
        }
        try {
            socket?.close()
        } catch (_: IOException) {
        }
        server = null
        socket = null
    }

    private fun page() = SettingsPage(
        "pair", getString(R.string.plenty_sync_pair_title), R.drawable.plenty_ic_sync, getString(R.string.plenty_sync_pair_desc),
        listOf(
            SettingsSection(null, listOf(SettingsRow.Note(getString(R.string.plenty_sync_pair_intro, appName)))),
            SettingsSection(
                null, listOf(
                    SettingsRow.Action(getString(R.string.plenty_sync_show_code), getString(R.string.plenty_sync_show_code_info)) { show() },
                    SettingsRow.Action(getString(R.string.plenty_sync_scan_code), getString(R.string.plenty_sync_scan_code_info)) {
                        try {
                            scan.launch(
                                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(getString(R.string.plenty_sync_scan_prompt))
                                    .setBeepEnabled(false).setOrientationLocked(false)
                            )
                        } catch (_: Exception) {
                            toast(R.string.system_service_disabled)
                        }
                    },
                )
            ),
        ),
    )

    // ------------------------------------------------------------------ this phone shows the code

    private fun show() {
        stop()
        val host = PlentyLan.localAddress()
        if (host == null) {
            toast(R.string.plenty_sync_no_wifi)
            return
        }
        val keys = SyncCrypto.newKeyPair()
        val secret = SyncCrypto.random(SyncCrypto.SECRET_SIZE)
        val s = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(host, 0), 2)
                soTimeout = 1000
            }
        } catch (_: IOException) {
            toast(R.string.plenty_sync_no_wifi)
            return
        }
        server = s
        val me = SyncStore.me(this)
        val myName = Connect.deviceName()
        val offer = SyncWire.PairOffer(host, s.localPort, secret, keys.public.encoded, app, myName)

        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, 0)
        }
        box.addView(ImageView(this).apply {
            setImageBitmap(SendOnce.qr(offer.link(), (260 * resources.displayMetrics.density).toInt()))
            adjustViewBounds = true
            contentDescription = getString(R.string.plenty_sync_qr)
        })
        box.addView(TextView(this).apply {
            text = getString(R.string.plenty_sync_qr_hint, appName)
            setTextColor(getProperTextColor())
            setPadding(0, pad / 2, 0, 0)
        })
        getAlertDialogBuilder()
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener {
                // closed without pairing: nobody can use the code any more
                if (socket == null) stop()
                qrDialog = null
            }
            .apply { setupDialogStuff(box, this, titleText = getString(R.string.plenty_sync_show_code)) { qrDialog = it } }

        thread(name = "plenty-pair-listen", isDaemon = true) {
            val until = System.currentTimeMillis() + CODE_MS
            var strangers = 0
            while (!s.isClosed && System.currentTimeMillis() < until && strangers < MAX_STRANGERS) {
                val client = try {
                    s.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                if (!PhoneSync.isNearby(client.inetAddress)) {
                    strangers++
                    close(client)
                    continue
                }
                try {
                    client.soTimeout = 20_000
                    val pairing = SyncWire.pairAnswer(client.getInputStream().buffered(), client.getOutputStream().buffered(), offer, keys.private, me, myName)
                    if (pairing.peer == me) throw SyncWire.Refused("itself")
                    socket = client
                    // the code is used: nobody else can connect now
                    try {
                        s.close()
                    } catch (_: IOException) {
                    }
                    runOnUiThread {
                        qrDialog?.dismiss()
                        confirmCode(pairing, client)
                    }
                    return@thread
                } catch (_: Exception) {
                    strangers++
                    close(client)
                }
            }
            try {
                s.close()
            } catch (_: IOException) {
            }
            runOnUiThread { qrDialog?.dismiss() }
        }
    }

    // ------------------------------------------------------------------ this phone scans the code

    private fun scanned(text: String) {
        val offer = SyncWire.parseOffer(text) { PhoneSync.isNearby(it) }
        if (offer == null) {
            toast(R.string.plenty_sync_not_a_code, android.widget.Toast.LENGTH_LONG)
            return
        }
        if (offer.app != app) {
            toast(getString(R.string.plenty_sync_other_app, offer.app), android.widget.Toast.LENGTH_LONG)
            return
        }
        if (PlentyLan.localAddress() == null) {
            toast(R.string.plenty_sync_no_wifi)
            return
        }
        stop()
        toast(R.string.plenty_sync_connecting)
        val me = SyncStore.me(this)
        thread(name = "plenty-pair-ask", isDaemon = true) {
            val client = Socket()
            try {
                client.connect(InetSocketAddress(offer.host, offer.port), 6_000)
                client.soTimeout = 20_000
                socket = client
                val pairing = SyncWire.pairAsk(client.getInputStream().buffered(), client.getOutputStream().buffered(), offer, me, Connect.deviceName())
                if (pairing.peer == me) {
                    close(client)
                    runOnUiThread { toast(R.string.plenty_sync_itself) }
                    return@thread
                }
                runOnUiThread { confirmCode(pairing, client) }
            } catch (_: Exception) {
                close(client)
                runOnUiThread { toast(R.string.plenty_sync_cant_connect, android.widget.Toast.LENGTH_LONG) }
            }
        }
    }

    // ------------------------------------------------------------------ both: check the code

    private fun confirmCode(pairing: SyncWire.Pairing, client: Socket) {
        if (isFinishing || isDestroyed) {
            close(client)
            return
        }
        val name = pairing.peerName.ifEmpty { getString(R.string.plenty_sync_phone) }
        val code = pairing.code.substring(0, 3) + " " + pairing.code.substring(3)
        PlentyDialogs.show(
            this, getString(R.string.plenty_sync_check_title), getString(R.string.plenty_sync_check_body, name, code),
            getString(R.string.plenty_sync_matches), {
                toast(R.string.plenty_sync_waiting)
                thread(name = "plenty-pair-confirm", isDaemon = true) {
                    val ok = try {
                        // the other person may take a while to look
                        client.soTimeout = 3 * 60_000
                        pairing.confirm(true)
                    } catch (_: Exception) {
                        false
                    }
                    val address = client.inetAddress?.hostAddress
                    close(client)
                    if (ok) {
                        SyncStore.addPair(
                            applicationContext,
                            SyncStore.Paired(SyncCrypto.pairId(pairing.root), pairing.peer, name, pairing.root, System.currentTimeMillis(), address, pairing.side),
                        )
                        pairing.root.fill(0)
                        PlentySyncWorker.schedule(applicationContext)
                        // both phones are here and on the same Wi-Fi now: the first sync straight away
                        PlentySync.syncNow(applicationContext)
                    }
                    runOnUiThread {
                        if (ok) {
                            toast(getString(R.string.plenty_sync_paired_with, name), android.widget.Toast.LENGTH_LONG)
                            finish()
                        } else {
                            toast(R.string.plenty_sync_not_paired)
                        }
                    }
                }
            },
            getString(R.string.plenty_sync_differs), {
                close(client)
                toast(R.string.plenty_sync_not_paired)
            },
        )
    }

    private fun close(s: Socket) = try {
        s.close()
    } catch (_: IOException) {
    }

    private companion object {
        const val CODE_MS = 5 * 60 * 1000L
        const val MAX_STRANGERS = 10
    }
}
