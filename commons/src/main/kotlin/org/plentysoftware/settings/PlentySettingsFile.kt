package org.plentysoftware.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.plentysoftware.theme.PlentyTheme
import org.plentysoftware.ui.PlentyDialogs
import org.fossify.commons.R
import org.json.JSONObject
import java.io.File

/**
 * Settings as a plain, readable JSON file, for people who like to tinker: take a copy, edit it, bring it back,
 * or set up a second phone the same way. Only settings go in it: never your data, never anything secret
 * (app lock PINs and patterns, Plenty Connect keys and addresses, Home Assistant tokens, passwords).
 */
object PlentySettingsFile {
    const val VERSION = 1

    /** Settings files that hold settings (not data, not secrets). */
    private val FILES = setOf("Prefs")

    /** Never written to the file, and never read from one, whatever it says. */
    private val SECRET = Regex("(?i)(password|passcode|pin|hash|pattern|token|secret|key|cookie|session|protection|server|address|url|lock_timestamp|retry|countdown)")

    fun isSecret(name: String) = SECRET.containsMatchIn(name)

    /**
     * Settings about this phone, not about how you like the app: folders and storage on it (SAF tree URIs, SD and USB
     * paths), root access, what happened last on it, and this app's Plenty Connect and first-time setup state. Never
     * written to a settings file or sent to another phone (Move your data, sync), and never taken from one. Apps with
     * more of their own (Files' columns) check those too.
     */
    private val THIS_PHONE_ONLY = Regex(
        "(?i)(root|(^|_)uri($|_)|(^|_)tree($|_)|otg|^sd_|sd_card|volume|internal_storage|external_storage|_path$|^path_|^was_|^last_|temporarily|^plenty_connect|^plenty_welcome)"
    )

    fun isThisPhoneOnly(name: String) = THIS_PHONE_ONLY.containsMatchIn(name)

    fun toJson(context: Context): JSONObject {
        val root = JSONObject().put("plenty_settings", VERSION).put("app", context.packageName)
        FILES.forEach { file ->
            val out = JSONObject()
            context.getSharedPreferences(file, Context.MODE_PRIVATE).all.toSortedMap().forEach { (k, v) ->
                if (!isSecret(k) && !isThisPhoneOnly(k) && v != null && v !is Set<*>) out.put(k, v)
            }
            root.put(file, out)
        }
        return root
    }

    /** Applies a settings file. Returns how many settings were changed; unknown or secret ones are skipped. */
    fun fromJson(context: Context, json: JSONObject): Int {
        require(json.optInt("plenty_settings", 0) in 1..VERSION) { "not a Plenty settings file" }
        var count = 0
        FILES.forEach { file ->
            val values = json.optJSONObject(file) ?: return@forEach
            val prefs = context.getSharedPreferences(file, Context.MODE_PRIVATE)
            val current = prefs.all
            val edit = prefs.edit()
            values.keys().forEach { k ->
                if (isSecret(k) || isThisPhoneOnly(k)) return@forEach
                val now = current[k]
                // Only settings this app already knows, and only as the same kind of value.
                when (now) {
                    is Boolean -> values.optBoolean(k).let { edit.putBoolean(k, it); count++ }
                    is Int -> (values.opt(k) as? Number)?.let { edit.putInt(k, clamp(k, it.toInt())); count++ }
                    is Long -> (values.opt(k) as? Number)?.let { edit.putLong(k, it.toLong()); count++ }
                    is Float -> (values.opt(k) as? Number)?.let { edit.putFloat(k, it.toFloat()); count++ }
                    // Text settings can break the app if they're wrong (a date format, say), so only known good values.
                    is String -> (values.opt(k) as? String)?.takeIf { okText(k, it) }?.let { edit.putString(k, it); count++ }
                    null -> if (k.startsWith("plenty_")) {
                        when (val v = values.opt(k)) {
                            is Boolean -> { edit.putBoolean(k, v); count++ }
                            is Int -> { edit.putInt(k, clamp(k, v)); count++ }
                        }
                    }
                }
            }
            edit.apply()
        }
        return count
    }

    /** Choices kept in range, whatever a file says. */
    private val RANGES = mapOf(
        "font_size" to 0..3, "plenty_theme_mode" to 0..3, "plenty_style" to 0..1, "plenty_roundness" to 0..3,
        "plenty_density" to 0..2, "plenty_tab_labels" to 0..1,
    )

    fun clamp(key: String, v: Int) = RANGES[key]?.let { v.coerceIn(it) } ?: v

    private val DATE_FORMATS = setOf("dd.MM.yyyy", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy-MM-dd", "d MMMM yyyy", "MMMM d yyyy", "MM-dd-yyyy", "dd-MM-yyyy", "yyyyMMdd")

    fun okText(key: String, v: String) = when (key) {
        "date_format" -> v in DATE_FORMATS
        else -> false
    }

    fun export(activity: Activity) = activity.startActivity(Intent(activity, PlentySettingsFileActivity::class.java).putExtra("mode", "export"))
    fun import(activity: Activity) = activity.startActivity(Intent(activity, PlentySettingsFileActivity::class.java).putExtra("mode", "import"))

    /** Shows what this app keeps on the phone, and how big each part is. */
    fun showStored(activity: Activity) {
        fun size(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { size(it) } ?: 0 else f.length()
        fun nice(b: Long) = android.text.format.Formatter.formatShortFileSize(activity, b)
        val dataDir = File(activity.applicationInfo.dataDir)
        val lines = listOf(
            activity.getString(R.string.plenty_stored_databases) to File(dataDir, "databases"),
            activity.getString(R.string.plenty_stored_files) to activity.filesDir,
            activity.getString(R.string.plenty_stored_settings) to File(dataDir, "shared_prefs"),
            activity.getString(R.string.plenty_stored_cache) to activity.cacheDir,
        ).joinToString("\n") { (name, f) -> "$name: ${nice(size(f))}" }
        PlentyDialogs.show(activity, activity.getString(R.string.plenty_whats_stored),
            activity.getString(R.string.plenty_stored_intro) + "\n\n" + lines, activity.getString(R.string.plenty_got_it), {})
    }

    fun reset(activity: Activity) {
        PlentyDialogs.show(activity, activity.getString(R.string.plenty_reset_settings), activity.getString(R.string.plenty_reset_settings_sure),
            activity.getString(R.string.plenty_reset), {
                val prefs = activity.getSharedPreferences("Prefs", Context.MODE_PRIVATE)
                val edit = prefs.edit()
                prefs.all.keys.filter { !isSecret(it) }.forEach { edit.remove(it) }
                edit.apply()
                PlentyTheme.apply(activity)
                activity.recreate()
            }, activity.getString(R.string.cancel))
    }
}

/** Picks where to save, or which file to bring in, and does it. Not reachable from other apps. */
class PlentySettingsFileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val export = intent.getStringExtra("mode") == "export"
        val pick = if (export) {
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "${applicationInfo.loadLabel(packageManager)} settings.json")
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        }
        try {
            startActivityForResult(pick, if (export) 1 else 2)
        } catch (_: Exception) {
            finish()
        }
    }

    @Deprecated("Activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri? = data?.data
        if (resultCode == RESULT_OK && uri != null) {
            val message = try {
                if (requestCode == 1) {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(PlentySettingsFile.toJson(this).toString(2).toByteArray()) }
                    getString(R.string.plenty_settings_saved)
                } else {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes(MAX) } ?: ByteArray(0)
                    val n = PlentySettingsFile.fromJson(this, JSONObject(String(bytes)))
                    PlentyTheme.apply(this)
                    getString(R.string.plenty_settings_loaded, n)
                }
            } catch (_: Exception) {
                getString(R.string.plenty_settings_file_bad)
            }
            android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun java.io.InputStream.readBytes(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > limit) error("too big")
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX = 256 * 1024
    }
}
