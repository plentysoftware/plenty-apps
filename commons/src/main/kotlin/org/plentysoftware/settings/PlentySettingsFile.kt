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

    /**
     * A file of settings the app keeps: its name (the key in settings files and Move files) and how to open it.
     * [anyKeys]: it holds the app's own entries rather than fixed settings (Talk's call notes), so entries this phone
     * doesn't have yet are taken from a Move file too; such files go in Move and Export everything, not in a plain
     * settings file, and Reset all settings leaves them alone.
     */
    class Source(val name: String, val anyKeys: Boolean = false, val open: (Context) -> android.content.SharedPreferences) {
        /** Each setting's default (its kind), so a phone that hasn't set one yet still takes it. See [addDefaults]. */
        val defaults: Map<String, Any> get() = kinds[name].orEmpty()

        /** Settings a file may never turn off (key to its safe value). See [protect]. */
        val guarded: Map<String, Any?> get() = guards[name].orEmpty()

        /** The app's own settings in this file that stay on this phone. See [phoneOnly]. */
        val localOnly: Set<String> get() = locals[name].orEmpty()

        /** Whether [key] stays on this phone: about this phone (shared rules) or marked with [phoneOnly]. */
        fun staysHere(key: String) = PlentySettingsRules.isThisPhoneOnly(key, localOnly)
    }

    /** The shared settings file every app has (Fossify's and Plenty's settings). */
    const val MAIN_FILE = "Prefs"

    /**
     * Settings the app keeps in other files, added by the app when it starts (Application.onCreate), with [addFile].
     * Only these and [MAIN_FILE] go in settings files, Move and Export everything, and only these come back: any
     * other file in an incoming file is ignored.
     */
    @Volatile
    var extraFiles: List<Source> = emptyList()

    /** Each file's settings with their defaults; [MAIN_FILE] starts with the shared ones. */
    @Volatile
    private var kinds: Map<String, Map<String, Any>> = mapOf(MAIN_FILE to PlentySettingsRules.SHARED_KINDS)

    /** Each file's protected settings (key to the only value a file may set, or null for never). */
    @Volatile
    private var guards: Map<String, Map<String, Any?>> = emptyMap()

    /**
     * Adds a settings file of the app's own. [open] defaults to the app's normal settings storage; Clock passes its
     * device-protected one (`{ it.createDeviceProtectedStorageContext().getSharedPreferences("plenty_clock", 0) }`).
     */
    fun addFile(name: String, anyKeys: Boolean = false, open: ((Context) -> android.content.SharedPreferences)? = null) {
        require(name.isNotEmpty() && name != MAIN_FILE && !name.contains('/')) { "not a settings file name" }
        val source = Source(name, anyKeys, open ?: { c -> c.getSharedPreferences(name, Context.MODE_PRIVATE) })
        extraFiles = extraFiles.filter { it.name != name } + source
    }

    /**
     * Adds a settings file of the app's own, with every setting in it and its default:
     * `addFile("plenty_todo", defaults = mapOf("look" to "sticky", "grid" to true, "day_reminder_at" to 540))`.
     * The default says the setting's kind (Boolean, Int, Long, Float, String, or a Set of Strings; write 540L for a
     * Long), so Move your data, a settings file or phone sync gives a new phone every setting, not only the ones it
     * already has. Text still goes through the app's [PlentySettingsRules.appTextRules]. Clock:
     * `addFile("plenty_clock", defaults = ...) { Locked.prefs(it, "plenty_clock") }`.
     */
    fun addFile(
        name: String,
        defaults: Map<String, Any>,
        anyKeys: Boolean = false,
        open: ((Context) -> android.content.SharedPreferences)? = null,
    ) {
        addFile(name, anyKeys, open)
        addDefaults(name, defaults)
    }

    /**
     * Adds settings with their defaults to a file: one added with [addFile], or [MAIN_FILE] for an app whose own
     * settings live in the shared "Prefs" file (Fossify's Config). Adds to what's there. Defaults that can't be a
     * setting are left out.
     */
    fun addDefaults(name: String, defaults: Map<String, Any>) {
        val clean = defaults.mapNotNull { (k, v) -> PlentySettingsRules.kindOf(v)?.let { k to it } }.toMap()
        val all = kinds.toMutableMap()
        all[name] = all[name].orEmpty() + clean
        kinds = all
    }

    /**
     * Protects a setting that keeps you safe (Wallet's "Lock ID cards") from being changed by a file (settings file,
     * Move your data, phone sync). With [safeValue], a file may still set it to that value (turn protection on), never
     * to anything else; without one, a file never changes it. Wallet:
     * `PlentySettingsFile.protect(WalletPrefs.FILE, "lock_id_cards", safeValue = true)`.
     */
    fun protect(name: String, key: String, safeValue: Any? = null) {
        val all = guards.toMutableMap()
        all[name] = all[name].orEmpty() + (key to PlentySettingsRules.kindOf(safeValue))
        guards = all
    }

    /** Each file's this-phone-only settings the app marked (exact keys, or a prefix ending in "*"). */
    @Volatile
    private var locals: Map<String, Set<String>> = emptyMap()

    /**
     * Marks settings of the app's own as this phone's only (a folder on this phone, how this phone's screen is laid
     * out): they never go in a settings file, Move your data, Export everything or phone sync, and are never taken
     * from one. [name] is [MAIN_FILE] or a file added with [addFile]; a key ending in "*" marks every key starting
     * with the rest (`phoneOnly("plenty_files", "folder_view_*")`). Call when the app starts, with the other settings
     * calls. Fossify's counters and one-time markers (app_run_count, last_version, rate-us) are left out already.
     */
    fun phoneOnly(name: String, vararg keys: String) {
        val clean = keys.filter { it.isNotEmpty() && it != "*" }
        if (clean.isEmpty()) return
        val all = locals.toMutableMap()
        all[name] = all[name].orEmpty() + clean
        locals = all
    }

    /** Every settings file that may go out and come back, the shared one first. */
    fun sources(): List<Source> = listOf(Source(MAIN_FILE) { c -> c.getSharedPreferences(MAIN_FILE, Context.MODE_PRIVATE) }) + extraFiles

    /** Only the settings files (not the entries files), for the plain settings file and Reset. */
    private fun settingsSources() = sources().filter { !it.anyKeys }

    fun isSecret(name: String) = PlentySettingsRules.isSecret(name)

    /** See [PlentySettingsRules.isThisPhoneOnly]. Apps with more of their own (Files' columns) check those too. */
    fun isThisPhoneOnly(name: String) = PlentySettingsRules.isThisPhoneOnly(name)

    fun toJson(context: Context): JSONObject {
        val root = JSONObject().put("plenty_settings", VERSION).put("app", context.packageName)
        settingsSources().forEach { src ->
            val out = JSONObject()
            val all = try {
                src.open(context).all
            } catch (_: Exception) {
                emptyMap<String, Any?>()
            }
            all.toSortedMap().forEach { (k, v) ->
                if (isSecret(k) || src.staysHere(k) || v == null) return@forEach
                // a set of texts as a list, so it comes back too (phone sync uses this file)
                out.put(k, if (v is Set<*>) org.json.JSONArray(v.map { it.toString() }.sorted()) else v)
            }
            root.put(src.name, out)
        }
        return root
    }

    /**
     * Applies a settings file. Returns how many settings were changed. Only settings this app already has, each as
     * the same kind of value and a value it can use ([PlentySettingsRules]); secret and this-phone-only ones are
     * never taken. Throws only if it isn't a settings file at all.
     */
    fun fromJson(context: Context, json: JSONObject): Int {
        require(json.optInt("plenty_settings", 0) in 1..VERSION) { "not a Plenty settings file" }
        var count = 0
        settingsSources().forEach { src ->
            val values = json.optJSONObject(src.name) ?: return@forEach
            val incoming = LinkedHashMap<String, PlentySettingsRules.Value>()
            values.keys().forEach { k -> plainValue(values.opt(k))?.let { incoming[k] = it } }
            count += try {
                applyTo(src.open(context), incoming, src)
            } catch (_: Exception) {
                0
            }
        }
        if (count > 0) afterImport(context)
        return count
    }

    /**
     * After settings came in (a settings file, Move your data, phone sync): the colours, region and format that came
     * with them are put to use, and the app icon follows the colour. Never throws.
     */
    fun afterImport(context: Context) {
        try {
            PlentyTheme.apply(context)
        } catch (_: Exception) {
        }
        try {
            org.plentysoftware.theme.PlentyIcons.apply(context)
        } catch (_: Exception) {
        }
    }

    /** Writes what [PlentySettingsRules.accept] lets in, with [src]'s defaults and protected settings. */
    fun applyTo(prefs: android.content.SharedPreferences, incoming: Map<String, PlentySettingsRules.Value>, src: Source): Int =
        applyTo(prefs, incoming, src.anyKeys, src.defaults, src.guarded, src.localOnly)

    /** Writes what [PlentySettingsRules.accept] lets in. Returns how many. Never throws for a bad value. */
    fun applyTo(
        prefs: android.content.SharedPreferences,
        incoming: Map<String, PlentySettingsRules.Value>,
        anyKeys: Boolean = false,
        defaults: Map<String, Any> = emptyMap(),
        guarded: Map<String, Any?> = emptyMap(),
        phoneOnly: Set<String> = emptySet(),
    ): Int {
        val accepted = PlentySettingsRules.accept(prefs.all, incoming, anyKeys, defaults, guarded, phoneOnly)
        if (accepted.isEmpty()) return 0
        val edit = prefs.edit()
        accepted.forEach { (k, v) ->
            when (v) {
                is Boolean -> edit.putBoolean(k, v)
                is Int -> edit.putInt(k, v)
                is Long -> edit.putLong(k, v)
                is Float -> edit.putFloat(k, v)
                is String -> edit.putString(k, v)
                is Set<*> -> edit.putStringSet(k, v.map { it.toString() }.toSet())
            }
        }
        edit.apply()
        return accepted.size
    }

    /** A value from a plain settings file (JSON as it is). */
    fun plainValue(o: Any?): PlentySettingsRules.Value? = when (o) {
        is Boolean -> PlentySettingsRules.Value.Bool(o)
        is Int -> PlentySettingsRules.Value.Whole(o.toLong())
        is Long -> PlentySettingsRules.Value.Whole(o)
        is Float -> PlentySettingsRules.Value.Decimal(o.toDouble())
        is Double -> PlentySettingsRules.Value.Decimal(o)
        is String -> PlentySettingsRules.Value.Text(o)
        is org.json.JSONArray -> texts(o)
        else -> null
    }

    /** A value from Export everything's settings part ({"t": kind, "v": value}). */
    fun typedValue(o: JSONObject?): PlentySettingsRules.Value? {
        if (o == null) return null
        val v = o.opt("v")
        return when (o.optString("t")) {
            "b" -> (v as? Boolean)?.let { PlentySettingsRules.Value.Bool(it) }
            "i", "l" -> when (v) {
                is Int -> PlentySettingsRules.Value.Whole(v.toLong())
                is Long -> PlentySettingsRules.Value.Whole(v)
                is Double -> PlentySettingsRules.Value.Decimal(v)
                else -> null
            }
            "f" -> (v as? Number)?.let { PlentySettingsRules.Value.Decimal(it.toDouble()) }
            "s" -> (v as? String)?.let { PlentySettingsRules.Value.Text(it) }
            "set" -> (v as? org.json.JSONArray)?.let { texts(it) }
            else -> null
        }
    }

    private fun texts(a: org.json.JSONArray): PlentySettingsRules.Value? {
        if (a.length() > PlentySettingsRules.MAX_SET) return null
        val out = LinkedHashSet<String>()
        for (i in 0 until a.length()) out.add(a.opt(i) as? String ?: return null)
        return PlentySettingsRules.Value.Texts(out)
    }

    fun clamp(key: String, v: Int) = PlentySettingsRules.clamp(key, v)

    fun okText(key: String, v: String) = PlentySettingsRules.textOk(key, v)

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
                settingsSources().forEach { src ->
                    try {
                        val prefs = src.open(activity)
                        val edit = prefs.edit()
                        prefs.all.keys.filter { !isSecret(it) }.forEach { edit.remove(it) }
                        edit.apply()
                    } catch (_: Exception) {
                    }
                }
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
