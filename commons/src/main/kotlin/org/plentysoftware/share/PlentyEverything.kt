package org.plentysoftware.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.plentysoftware.connect.Connect
import org.plentysoftware.settings.PlentySettingsFile
import org.fossify.commons.R
import org.plentysoftware.ui.showPlenty
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Export everything: one file with absolutely everything about the app, to keep or to move to a new phone.
 *
 * Inside (a zip, ending .plenty): what's in it (manifest.json), the app's data (its own export, the same as Move
 * your data), every setting (how it looks, its colours, its layout and the app's own settings, as typed values),
 * and the Plenty Connect details (which server, its addresses, who you are, what to sync, how often).
 *
 * Exporting and importing both let you tick exactly what goes in or comes back. Passwords and app-lock codes
 * never go in the file, and neither does this phone's Plenty Connect key: that never leaves the phone, so a new
 * phone joins again with one scan (or a tap, if another Plenty app on it is already joined).
 */
object PlentyEverything {
    const val VERSION = 1
    const val DATA = "data"
    const val SETTINGS = "settings"
    const val CONNECT = "connect"

    /**
     * Settings files never written from a file, whatever it says: the Plenty Connect key and device, what's in step
     * with the server, Android's own, crash reports. (Only the shared settings file and the app's own added ones are
     * used at all, see [PlentySettingsFile.sources]; this is a second guard.)
     */
    private val SKIP_FILES = Regex("(?i)^(plenty_connect.*|plenty_calendar_household|plenty_family_contacts|.*_sync|androidx.*|WorkManager.*|com\\.google.*|_has_set_default.*|.*crash.*)$")

    /** An app's own part in the file's parts list: "data:calls". */
    const val PART = "data:"

    /**
     * What can go in, in words: the app's own parts (one tick box each, or one for all its data), then settings and
     * Plenty Connect.
     */
    fun parts(context: Context): List<Pair<String, String>> {
        val app = PlentyData.app
        val own = app?.parts(context).orEmpty()
        val data = when {
            app == null -> emptyList()
            own.isEmpty() -> listOf(DATA to context.getString(R.string.plenty_everything_part_data, app.appName))
            else -> own.map { (id, name) -> PART + id to name }
        }
        return data + listOf(
            SETTINGS to context.getString(R.string.plenty_everything_part_settings),
            CONNECT to context.getString(R.string.plenty_everything_part_connect),
        )
    }

    /**
     * The cards for "Choose what to export": each part with a plain line (how many or how big) and its size when
     * known. Reads settings and asks the app, so call it away from the main thread.
     */
    fun exportChoices(context: Context): List<PlentyPartPick.Part> {
        val app = PlentyData.app
        return parts(context).map { (id, name) ->
            when {
                id == SETTINGS -> {
                    val json = try {
                        settingsJson(context)
                    } catch (_: Exception) {
                        null
                    }
                    val count = json?.let { j -> j.keys().asSequence().sumOf { j.optJSONObject(it)?.length() ?: 0 } } ?: 0
                    PlentyPartPick.Part(id, name, context.resources.getQuantityString(R.plurals.plenty_pick_settings_count, count, count), json?.toString()?.length?.toLong() ?: -1)
                }
                id == CONNECT -> {
                    val c = Connect.client(context)
                    val line = if (c.isJoined) context.getString(R.string.plenty_pick_joined, c.serverName ?: c.serverId ?: "") else context.getString(R.string.plenty_pick_not_joined)
                    PlentyPartPick.Part(id, name, line, 1024)
                }
                else -> {
                    val own = if (id == DATA) "" else id.removePrefix(PART)
                    val line = try {
                        app?.partLine(context, own)
                    } catch (_: Exception) {
                        null
                    }
                    val size = try {
                        app?.partSize(context, own) ?: -1
                    } catch (_: Exception) {
                        -1L
                    }
                    PlentyPartPick.Part(id, name, line ?: size.takeIf { it >= 0 }?.let { context.getString(R.string.plenty_pick_about_size, PlentyPartPick.size(it)) }, size)
                }
            }
        }
    }

    /** The cards for "Choose what to bring back": the parts in [opened] with what the file says about each. */
    fun importChoices(context: Context, opened: Opened, shown: List<Pair<String, String>>): List<PlentyPartPick.Part> {
        val dataParts = shown.count { it.first == DATA || it.first.startsWith(PART) }
        val dataSize = opened.data?.second?.length() ?: -1L
        return shown.map { (id, name) ->
            when (id) {
                SETTINGS -> {
                    val count = try {
                        opened.files["settings.json"]?.let { JSONObject(String(it)) }?.let { j -> j.keys().asSequence().sumOf { j.optJSONObject(it)?.length() ?: 0 } }
                    } catch (_: Exception) {
                        null
                    }
                    PlentyPartPick.Part(id, name, count?.let { context.resources.getQuantityString(R.plurals.plenty_pick_settings_count, it, it) }, opened.files["settings.json"]?.size?.toLong() ?: -1)
                }
                CONNECT -> {
                    val house = try {
                        opened.files["connect.json"]?.let { JSONObject(String(it)) }?.optString("house")?.takeIf { it.isNotBlank() && it != "null" }
                    } catch (_: Exception) {
                        null
                    }
                    PlentyPartPick.Part(id, name, house?.let { context.getString(R.string.plenty_pick_joined, it) }, opened.files["connect.json"]?.size?.toLong() ?: -1)
                }
                // the app's data is one file inside: its size belongs to the data card when there's only one
                else -> if (dataParts == 1 && dataSize >= 0) {
                    PlentyPartPick.Part(id, name, context.getString(R.string.plenty_pick_about_size, PlentyPartPick.size(dataSize)), dataSize)
                } else {
                    PlentyPartPick.Part(id, name)
                }
            }
        }
    }

    /** The app's own part ids among ticked [parts] (empty: none of the app's data). */
    private fun appParts(parts: Set<String>): Set<String> = parts.filter { it.startsWith(PART) }.map { it.removePrefix(PART) }.toSet()

    /** Does a tick list ask for any of the app's data? */
    private fun wantsData(parts: Set<String>) = DATA in parts || parts.any { it.startsWith(PART) }

    /**
     * Every setting, typed, so a new phone gets exactly the same: the shared settings file and the app's own added
     * ones ([PlentySettingsFile.sources]), never anything secret or about this phone only (folders, storage paths,
     * what happened last on it).
     */
    fun settingsJson(context: Context): JSONObject {
        val root = JSONObject()
        PlentySettingsFile.sources().forEach { src ->
            if (SKIP_FILES.containsMatchIn(src.name)) return@forEach
            val out = JSONObject()
            val all = try {
                src.open(context).all
            } catch (_: Exception) {
                return@forEach
            }
            all.toSortedMap().forEach { (k, v) ->
                if (v == null || PlentySettingsFile.isSecret(k) || PlentySettingsFile.isThisPhoneOnly(k)) return@forEach
                val typed = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                    else -> null
                }
                if (typed != null) out.put(k, typed)
            }
            if (out.length() > 0) root.put(src.name, out)
        }
        return root
    }

    /**
     * Puts settings back. Returns how many. Each setting goes through the same rules as a settings file
     * ([PlentySettingsRules]): only settings the app already has (or shared ones it knows), as the same kind of value,
     * with values it can use; secrets, this phone's own settings and the Plenty Connect files are never written. A bad
     * value is skipped, never a crash.
     */
    fun applySettings(context: Context, json: JSONObject): Int {
        var n = 0
        // only the settings files this app has said are settings: anything else in the file is ignored
        PlentySettingsFile.sources().forEach { src ->
            if (SKIP_FILES.containsMatchIn(src.name)) return@forEach
            val values = json.optJSONObject(src.name) ?: return@forEach
            val incoming = LinkedHashMap<String, org.plentysoftware.settings.PlentySettingsRules.Value>()
            values.keys().forEach { k -> PlentySettingsFile.typedValue(values.optJSONObject(k))?.let { incoming[k] = it } }
            n += try {
                PlentySettingsFile.applyTo(src.open(context), incoming, src)
            } catch (_: Exception) {
                0
            }
        }
        if (n > 0) PlentySettingsFile.afterImport(context)
        return n
    }

    private fun connectJson(context: Context): JSONObject {
        val c = Connect.client(context)
        return JSONObject()
            .put("joined", c.isJoined)
            .put("server", c.serverId)
            .put("house", c.serverName)
            .put("person", c.personName)
            .put("home", c.home)
            .put("away", c.away)
            .put("device", c.deviceName)
            .put("interval", Connect.syncMinutes(context))
    }

    /** The file: [parts] of what [parts] lists. Called away from the main thread. See [exportChecked]. */
    fun export(context: Context, parts: Set<String>): PlentyExport = exportChecked(context, parts).export

    /** An Export everything file, and the parts that had to be left out (empty when everything went in). */
    class Result(val export: PlentyExport, val skipped: List<PlentyEverythingZip.Skipped>) {
        /** What was left out, in words for the person ("Your Plenty Notes data: it couldn't be read"), or null. */
        fun skippedText(context: Context): String? {
            if (skipped.isEmpty()) return null
            val names = parts(context).toMap()
            val app = PlentyData.app?.appName ?: appLabel(context)
            val lines = skipped.joinToString("\n") { k ->
                val name = names[k.id] ?: if (k.id == DATA) context.getString(R.string.plenty_everything_part_data, app) else k.id
                context.getString(R.string.plenty_everything_skipped_line, name, k.problem)
            }
            return context.getString(R.string.plenty_everything_skipped, lines)
        }
    }

    /**
     * The file: [parts] of what [parts] lists, made one part at a time. If the app's own data can't be made, it's left
     * out and the rest (settings, Plenty Connect details) still goes in: [Result.skipped] says what and why, for the
     * person. Throws only when nothing asked for could go in, or the file itself couldn't be written (no room).
     * Called away from the main thread.
     */
    fun exportChecked(context: Context, parts: Set<String>): Result {
        val app = PlentyData.app
        // made in a work file, the app's data copied in a piece at a time: any size
        val file = PlentyFiles.temp(context, ".plenty")
        val list = ArrayList<PlentyEverythingZip.Part>()
        if (wantsData(parts) && app != null) {
            val own = appParts(parts)
            list.add(PlentyEverythingZip.Part(DATA, listOf(DATA) + own.map { PART + it }) {
                val e = if (own.isEmpty()) app.export(context) else app.export(context, own)
                PlentyEverythingZip.Entry("data/" + e.fileName.substringAfterLast('/').ifEmpty { "data" }, { out -> e.writeTo(out) }) {
                    e.file?.takeIf { it.parentFile == PlentyFiles.workDir(context) }?.delete()
                }
            })
        }
        if (SETTINGS in parts) list.add(PlentyEverythingZip.Part(SETTINGS, listOf(SETTINGS)) {
            val bytes = settingsJson(context).toString(1).toByteArray()
            PlentyEverythingZip.Entry("settings.json", { it.write(bytes) })
        })
        if (CONNECT in parts) list.add(PlentyEverythingZip.Part(CONNECT, listOf(CONNECT)) {
            val bytes = connectJson(context).toString(1).toByteArray()
            PlentyEverythingZip.Entry("connect.json", { it.write(bytes) })
        })
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
        val skipped = try {
            PlentyEverythingZip.write(file.outputStream().buffered(256 * 1024), list) { included, skipped ->
                JSONObject()
                    .put("plenty_everything", VERSION)
                    .put("app", context.packageName.removeSuffix(".debug"))
                    .put("appName", app?.appName ?: appLabel(context))
                    .put("version", version)
                    .put("made", System.currentTimeMillis())
                    .put("parts", JSONArray(included))
                    .put("skipped", JSONArray(skipped.map { JSONObject().put("part", it.id).put("problem", it.problem) }))
                    .toString(1).toByteArray()
            }
        } catch (e: Exception) {
            file.delete()
            if (PlentyFiles.isFull(e)) throw java.io.IOException("There isn't room on this phone to make the file.")
            throw e
        }
        val result = Result(PlentyExport(fileName(context), "application/zip", file), skipped)
        if (list.isNotEmpty() && skipped.size == list.size) {
            // nothing that was asked for could go in: there's no file worth saving
            file.delete()
            throw java.io.IOException(result.skippedText(context) ?: context.getString(R.string.plenty_move_failed))
        }
        return result
    }

    /**
     * If [result] left a part out, says which and why, then [then] (Carry on) or [onCancel]; otherwise [then] at once.
     * The file is still worth having: everything else is in it.
     */
    fun tellSkipped(activity: Activity, result: Result, onCancel: () -> Unit = {}, then: () -> Unit) {
        val text = result.skippedText(activity) ?: return then()
        if (activity.isFinishing || activity.isDestroyed) return
        org.plentysoftware.ui.PlentyDialogs.show(activity, activity.getString(R.string.plenty_everything_skipped_title), text,
            activity.getString(R.string.plenty_everything_carry_on), then, activity.getString(R.string.cancel), onCancel)
            ?.setOnCancelListener { onCancel() }
    }

    private fun fileName(context: Context): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val slug = (PlentyData.app?.kind ?: context.packageName.substringAfterLast('.'))
        return "plenty-$slug-everything-$day.plenty"
    }

    private fun appLabel(context: Context) = try {
        context.applicationInfo.loadLabel(context.packageManager).toString()
    } catch (_: Exception) {
        "Plenty app"
    }

    /**
     * An opened Export everything file: the small parts in [files]; the app's data in [data] (a work file, any size)
     * when it was opened from storage, or in [files] under "data/…" when it was opened from memory.
     */
    class Opened(val manifest: JSONObject, val files: Map<String, ByteArray>, val data: Pair<String, File>? = null) {
        val parts: List<String> get() = manifest.optJSONArray("parts")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

        fun close() {
            data?.second?.delete()
        }
    }

    /** Reads an Export everything file in storage, or null if it isn't one. The app's data comes out into a work file. */
    fun open(context: Context, file: File): Opened? {
        val files = HashMap<String, ByteArray>()
        var data: Pair<String, File>? = null
        try {
            java.util.zip.ZipFile(file).use { zip ->
                val m = zip.getEntry("manifest.json") ?: return null
                for (e in zip.entries()) {
                    if (e.isDirectory || e.name.contains("..")) continue
                    if (e.name.startsWith("data/")) {
                        if (data != null) continue
                        val out = PlentyFiles.temp(context)
                        data = e.name to out
                        zip.getInputStream(e).use { i -> out.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
                    } else if (e.name == m.name || e.name == "settings.json" || e.name == "connect.json") {
                        files[e.name] = zip.getInputStream(e).use { PlentyFiles.readLimited(it, 16L * 1024 * 1024) }
                    }
                }
            }
        } catch (e: Exception) {
            data?.second?.delete()
            if (PlentyFiles.isFull(e)) throw java.io.IOException("There isn't room on this phone to open that file.")
            return null
        }
        val m = try {
            files["manifest.json"]?.let { JSONObject(String(it)) }
        } catch (_: Exception) {
            null
        }
        if (m != null && m.optInt("plenty_everything", 0) > VERSION) {
            // made by a newer version of the app: say so, rather than "not a file this app can open"
            data?.second?.delete()
            throw java.io.IOException(context.getString(R.string.plenty_everything_newer))
        }
        if (m == null || m.optInt("plenty_everything", 0) !in 1..VERSION) {
            data?.second?.delete()
            return null
        }
        return Opened(m, files, data)
    }

    /** Reads an Export everything file, or null if it isn't one. */
    fun open(bytes: ByteArray): Opened? {
        val files = HashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                val max = 512L * 1024 * 1024
                var total = 0L
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory || e.name.contains("..")) continue
                    // read only as much as is left of the limit: one huge entry can't run the phone out of memory first
                    val b = PlentyFiles.readLimited(zip, max - total)
                    total += b.size
                    files[e.name] = b
                }
            }
        } catch (_: Exception) {
            return null
        }
        val m = files["manifest.json"]?.let { JSONObject(String(it)) } ?: return null
        if (m.optInt("plenty_everything", 0) !in 1..VERSION) return null
        return Opened(m, files)
    }

    /**
     * Puts back the ticked [parts]. Returns what happened, in words. One part going wrong doesn't stop the others:
     * its problem is said with the rest. Called away from the main thread.
     */
    fun import(context: Context, opened: Opened, parts: Set<String>): String {
        val said = ArrayList<String>()
        val app = PlentyData.app
        if (SETTINGS in parts) opened.files["settings.json"]?.let {
            try {
                val n = applySettings(context, JSONObject(String(it)))
                said.add(context.getString(R.string.plenty_everything_did_settings, n))
            } catch (e: Exception) {
                said.add(context.getString(R.string.plenty_everything_part_failed, context.getString(R.string.plenty_everything_part_settings), PlentyEverythingZip.problem(e)))
            }
        }
        if (wantsData(parts) && app != null) {
            try {
                importData(context, app, opened, appParts(parts))?.let { said.add(it) }
            } catch (e: Exception) {
                said.add(context.getString(R.string.plenty_everything_part_failed, context.getString(R.string.plenty_everything_part_data, app.appName), PlentyEverythingZip.problem(e)))
            }
        }
        if (CONNECT in parts) opened.files["connect.json"]?.let {
            try {
                val o = JSONObject(String(it))
                o.optInt("interval", 0).takeIf { m -> m in Connect.INTERVALS }?.let { m -> Connect.setSyncMinutes(context, m) }
                if (!Connect.client(context).isJoined && o.optBoolean("joined")) {
                    said.add(context.getString(R.string.plenty_everything_did_connect, o.optString("house").take(80).ifEmpty { "Plenty Connect" }))
                }
            } catch (e: Exception) {
                said.add(context.getString(R.string.plenty_everything_part_failed, context.getString(R.string.plenty_everything_part_connect), PlentyEverythingZip.problem(e)))
            }
        }
        // parts the other phone couldn't put in the file
        val left = opened.manifest.optJSONArray("skipped")
        if (left != null && left.length() > 0) said.add(context.getString(R.string.plenty_everything_was_skipped))
        return said.joinToString("\n").ifEmpty { context.getString(R.string.plenty_everything_nothing) }
    }

    private fun importData(context: Context, app: PlentyDataSource, opened: Opened, own: Set<String>): String? {
        val data = opened.data
        if (data != null) {
            val name = data.first.removePrefix("data/")
            return if (own.isEmpty()) app.importFile(context, data.second, name) else app.importFile(context, data.second, name, own)
        }
        val (name, bytes) = opened.files.entries.firstOrNull { it.key.startsWith("data/") } ?: return null
        val n = name.removePrefix("data/")
        if (own.isEmpty()) return app.import(context, bytes, n)
        val f = PlentyFiles.temp(context)
        try {
            f.writeBytes(bytes)
            return app.importFile(context, f, n, own)
        } finally {
            f.delete()
        }
    }
}

/** Export everything and Import: picks the file, asks what to put in or bring back (tick boxes), and does it. */
class PlentyEverythingActivity : androidx.appcompat.app.AppCompatActivity() {
    private var pending: PlentyExport? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        when (intent.getStringExtra(MODE)) {
            EVERYTHING -> exportParts(PlentyEverything.parts(this).map { it.first }.toSet())
            PICK -> ensureBackgroundThread {
                val choices = PlentyEverything.exportChoices(this)
                runOnUiThread { if (!isDestroyed) pickParts(choices, getString(R.string.plenty_everything_pick_title), export = true) { exportParts(it) } }
            }
            IMPORT -> try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN)
            } catch (_: Exception) {
                toast(R.string.system_service_disabled)
                finish()
            }
            else -> finish()
        }
    }

    /**
     * "Choose what to export" / "Choose what to bring back": one card per kind (its name, a plain line with how many
     * or how big, a big tick), Select all and Select none at the top, and one main button that says what will happen
     * ("Save 3 kinds, 42 MB"). Everything starts ticked.
     */
    private fun pickParts(parts: List<PlentyPartPick.Part>, title: String, export: Boolean, onCancel: () -> Unit = {}, then: (Set<String>) -> Unit) {
        val pick = PlentyPartPick(parts)
        val dp = { v: Int -> org.plentysoftware.ui.PlentyUi.dp(this, v) }
        val text = getProperTextColor()
        val card = org.plentysoftware.ui.PlentyUi.cardColor(this)
        val hc = org.plentysoftware.theme.PlentyTheme.highContrast(this)
        val accent = org.plentysoftware.theme.PlentyTheme.readableAccent(org.plentysoftware.theme.PlentyTheme.buttonColor(this), card, hc)
        val soft = org.plentysoftware.theme.PlentyTheme.mix(card, text, if (org.plentysoftware.theme.PlentyTheme.isDark(this)) 0.07f else 0.04f)
        val secondary = org.plentysoftware.theme.PlentyTheme.readableHint(text, soft)
        val edge = org.plentysoftware.theme.PlentyTheme.readableHint(text, soft, needed = 3.0)
        var dialog: androidx.appcompat.app.AlertDialog? = null
        val redraws = ArrayList<() -> Unit>()

        fun mainLabel(): String {
            if (pick.noneTicked) return getString(R.string.plenty_pick_nothing)
            val n = pick.count
            val bytes = pick.bytes
            return if (bytes > 0) {
                resources.getQuantityString(if (export) R.plurals.plenty_pick_save_size else R.plurals.plenty_pick_import_size, n, n, PlentyPartPick.size(bytes))
            } else {
                resources.getQuantityString(if (export) R.plurals.plenty_pick_save else R.plurals.plenty_pick_import, n, n)
            }
        }

        fun refresh() {
            redraws.forEach { it() }
            dialog?.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.apply {
                this.text = mainLabel()
                isEnabled = !pick.noneTicked
                alpha = if (pick.noneTicked) 0.5f else 1f
            }
        }

        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }
        box.addView(org.plentysoftware.ui.PlentyUi.text(this, getString(if (export) R.string.plenty_pick_export_intro else R.string.plenty_pick_import_intro), 0.95f).apply {
            setPadding(dp(4), 0, dp(4), dp(4))
        })

        // Select all, Select none: text buttons in the accent, 48dp to tap
        val quick = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fun quickButton(label: String, onClick: () -> Unit) = org.plentysoftware.ui.PlentyUi.text(this, label, 0.95f, color = accent, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
            background = org.plentysoftware.ui.PlentyUi.rounded(this@PlentyEverythingActivity, android.graphics.Color.TRANSPARENT, 20)
            val ripple = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            foreground = getDrawable(ripple.resourceId)
            androidx.core.view.ViewCompat.setAccessibilityDelegate(this, object : androidx.core.view.AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: android.view.View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            })
            setOnClickListener { onClick(); refresh() }
        }
        val all = quickButton(getString(R.string.plenty_pick_all)) { pick.selectAll() }
        val none = quickButton(getString(R.string.plenty_pick_none)) { pick.selectNone() }
        if (parts.size > 1) {
            quick.addView(all)
            quick.addView(none)
            box.addView(quick)
            redraws.add {
                all.isEnabled = !pick.allTicked
                all.alpha = if (pick.allTicked) 0.5f else 1f
                none.isEnabled = !pick.noneTicked
                none.alpha = if (pick.noneTicked) 0.5f else 1f
            }
        }

        parts.forEach { part ->
            val tick = android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_check_vector)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(5), dp(5), dp(5), dp(5))
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val row = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(if (org.plentysoftware.theme.PlentyTheme.bigTouch(this@PlentyEverythingActivity)) 80 else 72)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                isClickable = true
                isFocusable = true
                contentDescription = listOfNotNull(part.name, part.line).joinToString(". ")
            }
            row.addView(tick, android.widget.LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(14) })
            row.addView(android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                addView(org.plentysoftware.ui.PlentyUi.text(this@PlentyEverythingActivity, part.name, 1f, bold = true))
                if (!part.line.isNullOrBlank()) addView(org.plentysoftware.ui.PlentyUi.text(this@PlentyEverythingActivity, part.line, 0.85f, color = secondary).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val ripple = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            row.foreground = getDrawable(ripple.resourceId)
            androidx.core.view.ViewCompat.setAccessibilityDelegate(row, object : androidx.core.view.AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: android.view.View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.CheckBox::class.java.name
                    info.isCheckable = true
                    info.isChecked = pick.isTicked(part.id)
                }
            })
            row.setOnClickListener {
                pick.toggle(part.id)
                refresh()
            }
            val paint = {
                val on = pick.isTicked(part.id)
                row.background = org.plentysoftware.ui.PlentyUi.rounded(this, soft, 18, stroke = if (on) accent else if (hc) edge else 0)
                tick.background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(if (on) accent else android.graphics.Color.TRANSPARENT)
                    setStroke(dp(2), if (on) accent else edge)
                }
                tick.imageTintList = android.content.res.ColorStateList.valueOf(org.plentysoftware.theme.PlentyTheme.onColor(accent))
                tick.visibility = android.view.View.VISIBLE
                tick.imageAlpha = if (on) 255 else 0
            }
            redraws.add(paint)
            box.addView(row, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        redraws.forEach { it() }

        dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(android.widget.ScrollView(this).apply { addView(box) })
            .setPositiveButton(mainLabel()) { _, _ ->
                val chosen = pick.chosen
                if (chosen.isEmpty()) {
                    onCancel()
                    finish()
                } else then(chosen)
            }
            .setNegativeButton(R.string.cancel) { _, _ -> onCancel(); finish() }
            .setOnCancelListener { onCancel(); finish() }
            .showPlenty(this)
        refresh()
    }

    private fun exportParts(parts: Set<String>) {
        toast(R.string.plenty_move_preparing)
        ensureBackgroundThread {
            val result = try {
                PlentyEverything.exportChecked(this, parts)
            } catch (ex: Exception) {
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    org.plentysoftware.ui.PlentyDialogs.show(this, getString(R.string.plenty_everything_export), ex.message ?: getString(R.string.plenty_move_failed), getString(R.string.plenty_got_it), { finish() })
                        ?.setOnCancelListener { finish() }
                }
                return@ensureBackgroundThread
            }
            val e = result.export
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                // a part that couldn't go in: say which, then carry on with the rest
                PlentyEverything.tellSkipped(this, result, onCancel = { e.file?.delete(); finish() }) {
                PlentyProtect.askExport(this, e) { locked ->
                    pending = locked
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, locked.fileName), SAVE)
                    } catch (_: Exception) {
                        toast(R.string.system_service_disabled)
                        finish()
                    }
                }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) return finish()
        when (requestCode) {
            SAVE -> save(uri)
            OPEN -> read(uri)
        }
    }

    private fun save(uri: Uri) {
        val e = pending ?: return finish()
        ensureBackgroundThread {
            val ok = try {
                contentResolver.openOutputStream(uri, "wt")?.use { e.writeTo(it) } != null
            } catch (_: Exception) {
                false
            }
            runOnUiThread {
                toast(if (ok) R.string.plenty_everything_saved else R.string.plenty_move_failed)
                finish()
            }
        }
    }

    private fun read(uri: Uri) {
        ensureBackgroundThread {
            // copied in a piece at a time (any size), never read whole into memory
            val raw = try {
                PlentyFiles.copyIn(this, uri)
            } catch (e: Exception) {
                runOnUiThread {
                    toast(e.message ?: getString(R.string.plenty_move_failed))
                    finish()
                }
                return@ensureBackgroundThread
            }
            runOnUiThread {
                if (isDestroyed) {
                    raw.delete()
                    return@runOnUiThread
                }
                // locked with a password? (the same as Move your data's files)
                PlentyProtect.openImportFile(this, raw, uri.lastPathSegment) { plain, _ ->
                    if (plain != raw) raw.delete()
                    chooseImport(plain, uri)
                }
            }
        }
    }

    private fun chooseImport(file: File, uri: Uri) {
        ensureBackgroundThread {
            val opened = try {
                PlentyEverything.open(this, file)
            } catch (e: Exception) {
                file.delete()
                runOnUiThread { toast(e.message ?: getString(R.string.plenty_move_failed)); finish() }
                return@ensureBackgroundThread
            }
            if (opened != null) file.delete()
            runOnUiThread {
                if (isDestroyed) {
                    file.delete()
                    opened?.close()
                    return@runOnUiThread
                }
                if (opened == null) importOther(file, uri) else chooseParts(opened)
            }
        }
    }

    /** Not an Export everything file: hand it to the app's own import (Move your data's files, .vcf, .ics...). */
    private fun importOther(file: File, uri: Uri) {
        // a settings file saved before 0.12 (plain JSON, "Save my settings to a file"): its settings come back
        val settings = try {
            if (file.length() in 1..4L * 1024 * 1024) JSONObject(file.readText()).takeIf { it.has("plenty_settings") } else null
        } catch (_: Exception) {
            null
        }
        if (settings != null) {
            file.delete()
            val n = try {
                PlentySettingsFile.fromJson(this, settings)
            } catch (_: Exception) {
                -1
            }
            if (n < 0) {
                toast(R.string.plenty_everything_not_ours)
                return finish()
            }
            org.plentysoftware.ui.PlentyDialogs.show(this, getString(R.string.plenty_everything_import_title), getString(R.string.plenty_everything_did_settings, n), getString(R.string.plenty_got_it), {
                packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(Intent.makeRestartActivityTask(it.component)) }
                finish()
            })
            return
        }
        val app = PlentyData.app ?: return finish().also { file.delete(); toast(R.string.plenty_everything_not_ours) }
        ensureBackgroundThread {
            val said = try {
                app.importFile(this, file, uri.lastPathSegment)
            } catch (e: Exception) {
                e.message ?: getString(R.string.plenty_move_failed)
            } finally {
                file.delete()
            }
            runOnUiThread { said?.let { toast(it) }; finish() }
        }
    }

    private fun chooseParts(opened: PlentyEverything.Opened) {
        if (opened.manifest.optString("app") != packageName.removeSuffix(".debug")) {
            opened.close()
            toast(getString(R.string.plenty_everything_other_app, opened.manifest.optString("appName")))
            return finish()
        }
        val names = PlentyEverything.parts(this).toMap()
        val listed = opened.parts
        // a file with the app's own parts ticks each one; an older file (or an app without parts) has one "data" tick
        val own = listed.filter { it.startsWith(PlentyEverything.PART) }
        val shown = if (own.isNotEmpty()) listed.filter { it != PlentyEverything.DATA } else listed
        val inFile = shown.mapNotNull { p ->
            names[p]?.let { p to it } ?: if (p == PlentyEverything.DATA) PlentyData.app?.let { p to getString(R.string.plenty_everything_part_data, it.appName) } else null
        }
        pickParts(PlentyEverything.importChoices(this, opened, inFile), getString(R.string.plenty_everything_import_title), export = false, onCancel = { opened.close() }) { chosen ->
            ensureBackgroundThread {
                val said = try {
                    PlentyEverything.import(this, opened, chosen)
                } catch (e: Exception) {
                    e.message ?: getString(R.string.plenty_move_failed)
                } finally {
                    opened.close()
                }
                runOnUiThread {
                    org.plentysoftware.ui.PlentyDialogs.show(this, getString(R.string.plenty_everything_import_title), said, getString(R.string.plenty_got_it), {
                        // settings take effect when the app starts again
                        if (PlentyEverything.SETTINGS in chosen) {
                            packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(Intent.makeRestartActivityTask(it.component)) }
                        }
                        finish()
                    })
                }
            }
        }
    }

    companion object {
        private const val MODE = "mode"
        const val EVERYTHING = "everything"
        const val PICK = "pick"
        const val IMPORT = "import"
        private const val SAVE = 41
        private const val OPEN = 42

        fun start(activity: Activity, mode: String) = activity.startActivity(Intent(activity, PlentyEverythingActivity::class.java).putExtra(MODE, mode))
    }
}
