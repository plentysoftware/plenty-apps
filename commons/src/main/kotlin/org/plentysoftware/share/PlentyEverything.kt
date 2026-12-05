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
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
     * Settings files never put in the file: the Plenty Connect key and device, what's in step with the server (it
     * points at this phone's own records, so a new phone fetches it again), Android's own, crash reports.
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

    /** The app's own part ids among ticked [parts] (empty: none of the app's data). */
    private fun appParts(parts: Set<String>): Set<String> = parts.filter { it.startsWith(PART) }.map { it.removePrefix(PART) }.toSet()

    /** Does a tick list ask for any of the app's data? */
    private fun wantsData(parts: Set<String>) = DATA in parts || parts.any { it.startsWith(PART) }

    private fun prefsDir(context: Context) = File(context.applicationInfo.dataDir, "shared_prefs")

    /** Every setting, typed, so a new phone gets exactly the same. Secrets are left out. */
    fun settingsJson(context: Context): JSONObject {
        val root = JSONObject()
        prefsDir(context).listFiles()?.filter { it.name.endsWith(".xml") }?.forEach { f ->
            val name = f.name.removeSuffix(".xml")
            if (SKIP_FILES.containsMatchIn(name)) return@forEach
            val out = JSONObject()
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toSortedMap().forEach { (k, v) ->
                if (v == null || PlentySettingsFile.isSecret(k)) return@forEach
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
            if (out.length() > 0) root.put(name, out)
        }
        return root
    }

    /** Puts settings back. Returns how many. Secrets and the Plenty Connect files are never written. */
    fun applySettings(context: Context, json: JSONObject): Int {
        var n = 0
        json.keys().forEach { file ->
            if (SKIP_FILES.containsMatchIn(file) || file.contains('/') || file.contains("..")) return@forEach
            val values = json.optJSONObject(file) ?: return@forEach
            val edit = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
            values.keys().forEach { k ->
                if (PlentySettingsFile.isSecret(k)) return@forEach
                val o = values.optJSONObject(k) ?: return@forEach
                when (o.optString("t")) {
                    "b" -> edit.putBoolean(k, o.optBoolean("v"))
                    "i" -> edit.putInt(k, PlentySettingsFile.clamp(k, o.optInt("v")))
                    "l" -> edit.putLong(k, o.optLong("v"))
                    "f" -> edit.putFloat(k, o.optDouble("v").toFloat())
                    "s" -> edit.putString(k, o.optString("v"))
                    "set" -> edit.putStringSet(k, o.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet())
                    else -> return@forEach
                }
                n++
            }
            edit.apply()
        }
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

    /** The file: [parts] of what [parts] lists. Called away from the main thread. */
    fun export(context: Context, parts: Set<String>): PlentyExport {
        val app = PlentyData.app
        // made in a work file, the app's data copied in a piece at a time: any size
        val file = PlentyFiles.temp(context, ".plenty")
        val included = JSONArray()
        try {
        ZipOutputStream(file.outputStream().buffered(256 * 1024)).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            if (wantsData(parts) && app != null) {
                val own = appParts(parts)
                val e = if (own.isEmpty()) app.export(context) else app.export(context, own)
                zip.putNextEntry(ZipEntry("data/" + e.fileName.substringAfterLast('/')))
                e.writeTo(zip)
                zip.closeEntry()
                e.file?.takeIf { it.parentFile == PlentyFiles.workDir(context) }?.delete()
                included.put(DATA)
                own.forEach { included.put(PART + it) }
            }
            if (SETTINGS in parts) {
                put("settings.json", settingsJson(context).toString(1).toByteArray())
                included.put(SETTINGS)
            }
            if (CONNECT in parts) {
                put("connect.json", connectJson(context).toString(1).toByteArray())
                included.put(CONNECT)
            }
            val version = try {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            } catch (_: Exception) {
                null
            }
            put("manifest.json", JSONObject()
                .put("plenty_everything", VERSION)
                .put("app", context.packageName.removeSuffix(".debug"))
                .put("appName", app?.appName ?: context.applicationInfo.loadLabel(context.packageManager).toString())
                .put("version", version)
                .put("made", System.currentTimeMillis())
                .put("parts", included)
                .toString(1).toByteArray())
        }
        } catch (e: Exception) {
            file.delete()
            if (PlentyFiles.isFull(e)) throw java.io.IOException("There isn't room on this phone to make the file.")
            throw e
        }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val slug = (app?.kind ?: context.packageName.substringAfterLast('.'))
        return PlentyExport("plenty-$slug-everything-$day.plenty", "application/zip", file)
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

    /** Puts back the ticked [parts]. Returns what happened, in words. Called away from the main thread. */
    fun import(context: Context, opened: Opened, parts: Set<String>): String {
        val said = ArrayList<String>()
        val app = PlentyData.app
        if (SETTINGS in parts) opened.files["settings.json"]?.let {
            val n = applySettings(context, JSONObject(String(it)))
            said.add(context.getString(R.string.plenty_everything_did_settings, n))
        }
        if (wantsData(parts) && app != null) {
            val data = opened.data
            val own = appParts(parts)
            if (data != null) {
                val name = data.first.removePrefix("data/")
                (if (own.isEmpty()) app.importFile(context, data.second, name) else app.importFile(context, data.second, name, own))?.let { said.add(it) }
            } else {
                opened.files.entries.firstOrNull { it.key.startsWith("data/") }?.let { (name, bytes) ->
                    val n = name.removePrefix("data/")
                    if (own.isEmpty()) {
                        app.import(context, bytes, n)?.let { said.add(it) }
                    } else {
                        val f = PlentyFiles.temp(context)
                        try {
                            f.writeBytes(bytes)
                            app.importFile(context, f, n, own)?.let { said.add(it) }
                        } finally {
                            f.delete()
                        }
                    }
                }
            }
        }
        if (CONNECT in parts) opened.files["connect.json"]?.let {
            val o = JSONObject(String(it))
            o.optInt("interval", 0).takeIf { m -> m in Connect.INTERVALS }?.let { m -> Connect.setSyncMinutes(context, m) }
            if (!Connect.client(context).isJoined && o.optBoolean("joined")) {
                said.add(context.getString(R.string.plenty_everything_did_connect, o.optString("house").ifEmpty { "Plenty Connect" }))
            }
        }
        return said.joinToString("\n").ifEmpty { context.getString(R.string.plenty_everything_nothing) }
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
            PICK -> pickParts(PlentyEverything.parts(this), getString(R.string.plenty_everything_pick_title), getString(R.string.plenty_everything_export)) { exportParts(it) }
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

    private fun pickParts(parts: List<Pair<String, String>>, title: String, yes: String, then: (Set<String>) -> Unit) {
        val names = parts.map { it.second }.toTypedArray()
        val on = BooleanArray(parts.size) { true }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMultiChoiceItems(names, on) { _, i, c -> on[i] = c }
            .setPositiveButton(yes) { _, _ ->
                val chosen = parts.filterIndexed { i, _ -> on[i] }.map { it.first }.toSet()
                if (chosen.isEmpty()) finish() else then(chosen)
            }
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .showPlenty(this)
    }

    private fun exportParts(parts: Set<String>) {
        toast(R.string.plenty_move_preparing)
        ensureBackgroundThread {
            val e = try {
                PlentyEverything.export(this, parts)
            } catch (ex: Exception) {
                runOnUiThread { toast(ex.message ?: getString(R.string.plenty_move_failed)); finish() }
                return@ensureBackgroundThread
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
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
        pickParts(inFile, getString(R.string.plenty_everything_import_title), getString(R.string.plenty_everything_import)) { chosen ->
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
