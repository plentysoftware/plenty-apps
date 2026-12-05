package org.plentysoftware.share

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import org.plentysoftware.settings.PlentySettingsScreen
import org.plentysoftware.settings.SettingsPage
import org.plentysoftware.settings.SettingsRow
import org.plentysoftware.settings.SettingsSection
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Move your data, the same in every Plenty app: save everything to a folder or a cloud folder, share it to
 * another app (Signal, email, Drive...), send it to a phone nearby with a QR code, or bring it in from a
 * file or another phone's code. What's in "everything" comes from the app ([PlentyData.app]).
 */
class PlentyTransferActivity : BaseSimpleActivity() {
    /** Whether this app may use the network (Send to a phone nearby and Scan to receive need it). */
    private val hasInternet: Boolean by lazy {
        packageManager.checkPermission(android.Manifest.permission.INTERNET, packageName) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    override fun getAppIconIDs() = arrayListOf<Int>()
    override fun getAppLauncherName() = ""
    override fun getRepositoryName() = null

    private lateinit var screen: PlentySettingsScreen
    private val source get() = PlentyData.app
    private var pending: PlentyExport? = null
    private var sender: PlentyLan.Sender? = null

    private val saveTo = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val export = pending ?: return@registerForActivityResult
        pending = null
        if (uri == null) return@registerForActivityResult
        ensureBackgroundThread {
            val problem = try {
                contentResolver.openOutputStream(uri)!!.use { export.writeTo(it) }
                null
            } catch (e: Exception) {
                e.message ?: getString(R.string.plenty_move_failed)
            }
            runOnUiThread { toast(problem ?: getString(R.string.plenty_move_saved, export.fileName)) }
        }
    }

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = PlentySettingsScreen(this, { page() })
        screen.onCreate()
        if (savedInstanceState == null) intent.getStringExtra(EXTRA_RECEIVED)?.let { received(it) }
        // a file opened with this app from elsewhere (Files, an email)
        // (another app's link into this app's own files is refused: see PlentyInbound)
        if (savedInstanceState == null && intent.action == Intent.ACTION_VIEW) intent.data?.let {
            if (org.plentysoftware.security.PlentyInbound.allowed(this, it)) importFrom(it) else toast(R.string.plenty_move_failed)
        }
    }

    override fun onResume() {
        super.onResume()
        screen.onResume()
    }

    override fun onDestroy() {
        sender?.stop()
        super.onDestroy()
    }

    private fun s(id: Int) = getString(id)

    private fun page(): SettingsPage {
        val app = source?.appName ?: ""
        return SettingsPage(
            "move", s(R.string.plenty_move_data), R.drawable.plenty_ic_data, getString(R.string.plenty_move_desc, app), listOf(
                SettingsSection(null, listOf(
                    SettingsRow.Note(getString(R.string.plenty_move_warning, app)),
                    // a phone on an older version hands the file to the app's own import, which can't read it
                    SettingsRow.Note(s(R.string.plenty_move_same_version)),
                )),
                SettingsSection(
                    s(R.string.plenty_move_out), listOf(
                        SettingsRow.Action(s(R.string.plenty_move_save), s(R.string.plenty_move_save_info)) { withExport { e ->
                            pending = e
                            try {
                                saveTo.launch(e.fileName)
                            } catch (_: Exception) {
                                toast(R.string.system_service_disabled)
                            }
                        } },
                        SettingsRow.Action(s(R.string.plenty_move_share), s(R.string.plenty_move_share_info)) { withExport { e -> shareFile(e) } },
                        // phone to phone goes over the Wi-Fi: not in apps without internet (Calculator)
                        SettingsRow.Action(s(R.string.plenty_move_nearby), s(R.string.plenty_move_nearby_info), visible = { hasInternet }) { withPlainExport { e -> sendNearby(e) } },
                    )
                ),
                SettingsSection(
                    s(R.string.plenty_move_in), listOf(
                        SettingsRow.Action(s(R.string.plenty_move_from_file), s(R.string.plenty_move_from_file_info)) {
                            try {
                                openFile.launch(arrayOf("*/*"))
                            } catch (_: Exception) {
                                toast(R.string.system_service_disabled)
                            }
                        },
                        SettingsRow.Action(s(R.string.plenty_move_scan), s(R.string.plenty_move_scan_info), visible = { hasInternet }) {
                            PlentyScanActivity.start(this, PlentyScanActivity.RECEIVE)
                        },
                        SettingsRow.Note(s(R.string.plenty_move_note)),
                    )
                ),
            )
        )
    }

    /**
     * Moving is everything (agreed 6 Dec 2026): all the app's data, every setting and look, and the Plenty Connect
     * details, the same file as "Choose what to export" with every box ticked. The page says so plainly. If the app's
     * data can't be made, the rest still goes and the person is told what was left out (see [PlentyEverything.exportChecked]).
     */
    private fun everything(): PlentyEverything.Result =
        PlentyEverything.exportChecked(this, PlentyEverything.parts(this).map { it.first }.toSet())

    /** Makes the Move file away from the main thread, says if a part was left out, then hands it on. */
    private fun withEverything(then: (PlentyExport) -> Unit) {
        // (an app without data of its own still moves its settings and Plenty Connect details)
        toast(R.string.plenty_move_preparing)
        ensureBackgroundThread {
            val result = try {
                everything()
            } catch (e: Exception) {
                runOnUiThread { done(e.message ?: s(R.string.plenty_move_failed)) }
                return@ensureBackgroundThread
            }
            runOnUiThread {
                if (isDestroyed) {
                    result.export.file?.delete()
                    return@runOnUiThread
                }
                PlentyEverything.tellSkipped(this, result, onCancel = { result.export.file?.delete() }) { then(result.export) }
            }
        }
    }

    private fun withExport(then: (PlentyExport) -> Unit) = withEverything { e ->
        // before it leaves the app: lock it with a password? (sending to a phone nearby is already encrypted)
        PlentyProtect.askExport(this, e, then)
    }

    /** Sending nearby: encrypted with a one-time key already, so no password to ask for. */
    private fun withPlainExport(then: (PlentyExport) -> Unit) = withEverything(then)

    private fun shareFile(e: PlentyExport) {
        val file = PlentyFileProvider.file(this, e.fileName)
        try {
            file.outputStream().use { e.writeTo(it) }
        } catch (ex: Exception) {
            file.delete()
            toast(if (PlentyFiles.isFull(ex)) "There isn't room on this phone to make the file." else ex.message ?: s(R.string.plenty_move_failed))
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = e.mimeType
            putExtra(Intent.EXTRA_STREAM, PlentyFileProvider.uri(this@PlentyTransferActivity, file))
            putExtra(Intent.EXTRA_SUBJECT, e.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, e.fileName))
    }

    private val appName get() = source?.appName ?: try {
        applicationInfo.loadLabel(packageManager).toString()
    } catch (_: Exception) {
        ""
    }

    private fun sendNearby(e: PlentyExport) {
        var sent: PlentyLan.Sender? = null
        val s = PlentyLan.send(packageName, appName, e) {
            // which phone took it, and how much: so a code someone else scanned doesn't go unnoticed
            val who = sent?.fetchedBy
            val size = android.text.format.Formatter.formatShortFileSize(this, e.size)
            runOnUiThread {
                if (who != null) toast(getString(R.string.plenty_move_nearby_done_to, size, who), android.widget.Toast.LENGTH_LONG)
                else toast(R.string.plenty_move_nearby_done)
            }
        }
        sent = s
        if (s == null) {
            toast(R.string.plenty_move_no_wifi)
            return
        }
        sender = s
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, 0)
        }
        val qr: Bitmap? = SendOnce.qr(s.offer.link(), (260 * resources.displayMetrics.density).toInt())
        box.addView(ImageView(this).apply {
            setImageBitmap(qr)
            adjustViewBounds = true
            contentDescription = getString(R.string.plenty_move_nearby_qr)
        })
        box.addView(TextView(this).apply {
            text = getString(R.string.plenty_move_nearby_hint, appName)
            setTextColor(getProperTextColor())
            setPadding(0, pad / 2, 0, 0)
        })
        getAlertDialogBuilder()
            .setPositiveButton(R.string.plenty_done, null)
            .setOnDismissListener {
                s.stop()
                if (sender == s) sender = null
            }
            .apply { setupDialogStuff(box, this, titleText = getString(R.string.plenty_move_nearby)) }
    }

    private fun received(text: String) {
        val app = source
        val offer = PlentyLan.parse(text)
        if (offer != null) {
            if (offer.app.isNotEmpty() && offer.app != packageName) {
                toast(getString(R.string.plenty_move_other_app, offer.name.ifEmpty { offer.app }), android.widget.Toast.LENGTH_LONG)
                return
            }
            ConfirmationDialog(this, getString(R.string.plenty_move_receive_confirm, offer.name.ifEmpty { app?.appName ?: "" }), 0, R.string.plenty_move_add, R.string.cancel) {
                toast(R.string.plenty_move_receiving)
                ensureBackgroundThread {
                    if (app == null) return@ensureBackgroundThread runOnUiThread { done(s(R.string.plenty_move_failed)) }
                    val file = try {
                        PlentyLan.receive(this, offer)
                    } catch (e: Exception) {
                        return@ensureBackgroundThread runOnUiThread { done(e.message ?: s(R.string.plenty_move_failed)) }
                    }
                    // one thing sent with Send once (a contact, note, event or list as text), or a whole export
                    val head = PlentyFiles.head(file, 4)
                    val isFile = head.size >= 2 && ((head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) || head[0] == '{'.code.toByte() || head[0] == '['.code.toByte() || PlentyProtect.isLocked(file))
                    if (isFile) {
                        runOnUiThread { importWork(file, null) }
                    } else {
                        val message = try {
                            app.importText(this, file.readText()) ?: getString(R.string.plenty_move_not_understood, app.appName)
                        } catch (e: Exception) {
                            e.message ?: s(R.string.plenty_move_failed)
                        } finally {
                            file.delete()
                        }
                        runOnUiThread { done(message) }
                    }
                }
            }
            return
        }
        ensureBackgroundThread {
            val message = try {
                app?.importText(this, text)
            } catch (e: Exception) {
                e.message
            }
            runOnUiThread { done(message ?: getString(R.string.plenty_move_not_understood, app?.appName ?: "")) }
        }
    }

    private fun importFrom(uri: Uri) {
        toast(R.string.plenty_move_receiving)
        ensureBackgroundThread {
            // copied in a piece at a time: any size, never all in memory
            val read = try {
                val name = try {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                } catch (_: Exception) {
                    null
                }
                PlentyFiles.copyIn(this, uri) to name
            } catch (e: Exception) {
                runOnUiThread { done(e.message ?: s(R.string.plenty_move_failed)) }
                return@ensureBackgroundThread
            }
            runOnUiThread { importWork(read.first, read.second) }
        }
    }

    /** A work file that came in (picked, opened or sent nearby): asks for its password if it has one, then adds it. */
    private fun importWork(file: java.io.File, name: String?) {
        val app = source
        if (isDestroyed) {
            file.delete()
            return
        }
        PlentyProtect.openImportFile(this, file, name) { plain, plainName ->
            if (plain != file) file.delete()
            ensureBackgroundThread {
                var restart = false
                val message = try {
                    // a whole move (everything): every part in it comes back; anything else goes to the app's own import
                    val opened = PlentyEverything.open(this, plain)
                    if (opened == null) {
                        app?.importFile(this, plain, plainName) ?: getString(R.string.plenty_everything_not_ours)
                    } else try {
                        if (opened.manifest.optString("app") != packageName.removeSuffix(".debug")) {
                            getString(R.string.plenty_everything_other_app, opened.manifest.optString("appName"))
                        } else {
                            val parts = opened.parts.toSet()
                            restart = PlentyEverything.SETTINGS in parts
                            PlentyEverything.import(this, opened, parts)
                        }
                    } finally {
                        opened.close()
                    }
                } catch (e: Exception) {
                    e.message ?: s(R.string.plenty_move_failed)
                } finally {
                    plain.delete()
                }
                runOnUiThread {
                    if (restart && !isDestroyed && message != null) {
                        org.plentysoftware.ui.PlentyDialogs.show(this, getString(R.string.plenty_move_data), message, getString(R.string.plenty_got_it), {
                            // settings take effect when the app starts again
                            packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(Intent.makeRestartActivityTask(it.component)) }
                        })
                    } else {
                        done(message)
                    }
                }
            }
        }
    }

    private fun done(message: String?) {
        if (isDestroyed || message == null) return
        org.plentysoftware.ui.PlentyDialogs.show(this, getString(R.string.plenty_move_data), message, getString(R.string.plenty_got_it), {})
    }

    companion object {
        const val EXTRA_RECEIVED = "plenty_received"

        /** A row for an app's settings that opens Move your data. */
        fun row(activity: android.app.Activity) = SettingsRow.Action(
            activity.getString(R.string.plenty_move_data),
            activity.getString(R.string.plenty_move_row_info),
        ) { it.startActivity(Intent(it, PlentyTransferActivity::class.java)) }
    }
}
