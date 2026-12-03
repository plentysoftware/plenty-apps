package org.plentysoftware.share

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import java.io.File

/**
 * Send once: give one thing (a contact, a note, a place) to someone who isn't on your server. Shows it as a
 * QR code their phone's camera can read, and "Send another way" opens Android's share sheet (Bluetooth,
 * Quick Share / Nearby, LocalSend if installed, and so on). Nothing goes through any server.
 *
 * [text] is what the QR code holds (for a contact, a vCard). [file] is sent by the share sheet if given,
 * shared through [PlentyFileProvider] (make it with [PlentyFileProvider.file]).
 */
class SendOnce(
    private val activity: android.app.Activity,
    title: String,
    private val text: String,
    private val file: File? = null,
    private val mimeType: String = "text/plain",
    /** What "Bluetooth or another app" sends as text, if not [text] itself (a message with links, say). */
    private val shareText: String = text,
) {
    private var sender: PlentyLan.Sender? = null

    init {
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, 0)
        }
        val size = (260 * activity.resources.displayMetrics.density).toInt()
        // Small things go inside the QR code itself (any phone's camera reads a contact, an event or text).
        // Too big for that: the QR code holds a one-time link and key, and the other phone fetches it over Wi-Fi,
        // encrypted, straight from this one. With neither, Bluetooth or another app through Android's share sheet.
        var qr = qr(text, size)
        var hint = R.string.plenty_send_once_hint
        if (qr == null) {
            sender = PlentyLan.send(activity.packageName, title, text.toByteArray()) {}
            sender?.let {
                qr = qr(it.offer.link(), size)
                hint = R.string.plenty_send_once_wifi
            }
        }
        qr?.let { bitmap ->
            box.addView(ImageView(activity).apply {
                setImageBitmap(bitmap)
                contentDescription = activity.getString(R.string.plenty_send_once_qr, title)
                adjustViewBounds = true
            })
        }
        box.addView(TextView(activity).apply {
            setText(if (qr != null) hint else R.string.plenty_send_once_too_big)
            setTextColor(activity.getProperTextColor())
            setPadding(0, pad / 2, 0, 0)
        })
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.plenty_send_another_way) { _, _ -> shareSheet(title) }
            .setNegativeButton(R.string.plenty_done, null)
            .setOnDismissListener { sender?.stop() }
            .apply { activity.setupDialogStuff(box, this, titleText = activity.getString(R.string.plenty_send_once_title, title)) }
    }

    private fun shareSheet(title: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            if (file != null) {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, PlentyFileProvider.uri(activity, file))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        activity.startActivity(Intent.createChooser(intent, title))
    }

    companion object {
        /** A QR code for [content], or null if it's too long to fit in one. */
        fun qr(content: String, size: Int): Bitmap? = try {
            val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2)
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
            val pixels = IntArray(matrix.width * matrix.height) { i -> if (matrix.get(i % matrix.width, i / matrix.width)) Color.BLACK else Color.WHITE }
            Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        } catch (_: Exception) {
            null
        }
    }
}
