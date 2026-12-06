package org.plentysoftware.bin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import org.plentysoftware.ui.PlentyDialogs
import org.plentysoftware.ui.showPlenty
import org.plentysoftware.ui.PlentyTopBar
import org.plentysoftware.ui.PlentyUi
import org.fossify.commons.R
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getProperBackgroundColor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/**
 * The recycle bin every Plenty app shares. Deleting something puts a copy here first; it's kept for 30 days
 * (unless you delete it from the bin yourself) and can be put back. The first time anything is deleted, the app
 * says so once. Each app tells the bin how to put its things back with [restorer].
 */
object PlentyBin {
    const val DAYS = 30
    private const val FILE = "plenty_recycle_bin.json"
    private const val TOLD = "plenty_bin_told"
    private const val PENDING = "plenty_bin_tell_pending"
    private const val MAX_ENTRIES = 5000

    /** How each kind of thing is put back (the app's own code), by [Entry.kind]: true if it worked. */
    val restorers = HashMap<String, (Context, Entry) -> Boolean>()

    /** For kinds without their own entry in [restorers]. */
    var restorer: ((Context, Entry) -> Boolean)? = null

    data class Entry(val id: String, val kind: String, val title: String, val detail: String, val deletedAt: Long, val data: String)

    private val lock = Any()

    private fun file(c: Context) = File(c.filesDir, FILE)

    /** The bin's file as text, on this phone (for the home app of Talk, Phone, Messages and Contacts). */
    internal fun readLocalText(c: Context): String = synchronized(lock) {
        val f = file(c)
        if (f.exists()) f.readText() else "[]"
    }

    internal fun writeLocalText(c: Context, text: String) = synchronized(lock) {
        JSONArray(text) // only a real bin goes in
        val tmp = File(c.filesDir, "$FILE.tmp")
        tmp.writeText(text)
        tmp.renameTo(file(c))
    }

    /** Talk, Phone, Messages and Contacts share one bin, kept by the home app (see PlentyFamily). */
    private fun readText(c: Context): String {
        val home = org.plentysoftware.family.PlentyFamily.remoteHome(c) ?: return readLocalText(c)
        return try {
            org.plentysoftware.family.PlentyFamily.readStream(c, home, "bin")
        } catch (_: Exception) {
            readLocalText(c)
        }
    }

    private fun writeText(c: Context, text: String) {
        val home = org.plentysoftware.family.PlentyFamily.remoteHome(c)
        if (home != null) {
            try {
                org.plentysoftware.family.PlentyFamily.writeStream(c, home, "bin", text)
                return
            } catch (_: Exception) {
            }
        }
        writeLocalText(c, text)
    }

    /** What this app kept in its own bin, moved into the home app's (once it isn't the home any more). */
    internal fun moveToHome(c: Context, home: String) {
        val mine = parse(readLocalText(c))
        if (mine.isEmpty()) return
        val theirs = parse(org.plentysoftware.family.PlentyFamily.readStream(c, home, "bin"))
        val all = (theirs + mine).distinctBy { it.id }
        org.plentysoftware.family.PlentyFamily.writeStream(c, home, "bin", serialise(all))
        writeLocalText(c, "[]")
    }

    private fun parse(text: String): MutableList<Entry> = try {
        val a = JSONArray(text)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Entry(o.getString("id"), o.getString("kind"), o.optString("title"), o.optString("detail"), o.getLong("at"), o.optString("data"))
        }.toMutableList()
    } catch (_: Exception) {
        mutableListOf()
    }

    private fun serialise(list: List<Entry>): String {
        val a = JSONArray()
        list.takeLast(MAX_ENTRIES).forEach {
            a.put(JSONObject().put("id", it.id).put("kind", it.kind).put("title", it.title).put("detail", it.detail).put("at", it.deletedAt).put("data", it.data))
        }
        return a.toString()
    }

    private fun read(c: Context): MutableList<Entry> = parse(readText(c))

    private fun write(c: Context, list: List<Entry>) = writeText(c, serialise(list))

    /** Everything in the bin, newest first, after clearing out what's older than 30 days. */
    fun all(c: Context): List<Entry> {
        val cutoff = System.currentTimeMillis() - DAYS * 24 * 3600_000L
        val list = read(c)
        val kept = list.filter { it.deletedAt >= cutoff }
        if (kept.size != list.size) write(c, kept)
        return kept.sortedByDescending { it.deletedAt }
    }

    /** Keeps a copy of something that's being deleted. [data] is whatever the app needs to put it back. */
    fun put(c: Context, kind: String, title: String, detail: String, data: String) {
        val list = read(c)
        list.add(Entry(UUID.randomUUID().toString(), kind, title.take(200), detail.take(300), System.currentTimeMillis(), data))
        write(c, list)
        markDeleted(c)
    }

    /** For apps with a bin of their own (Messages, Notes): something went in, so the one-time notice is due. */
    fun markDeleted(c: Context) {
        val prefs = c.getSharedPreferences("Prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(TOLD, false)) prefs.edit().putBoolean(PENDING, true).apply()
    }

    /** Other bins in the same app (Talk's deleted texts), shown as a card at the top of the bin. */
    val otherBins = ArrayList<Pair<String, (Activity) -> Unit>>()

    /**
     * Shows the one-time notice if something has gone into the bin and the app hasn't said so yet. Every screen
     * calls this when it comes back to the front, and lists call it straight after a delete, so it shows whichever
     * way you deleted something. Must be called on the main thread.
     */
    fun tellIfPending(activity: Activity) {
        val prefs = activity.getSharedPreferences("Prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(PENDING, false)) return
        if (activity.isFinishing || activity.isDestroyed || activity is PlentyBinActivity) return
        prefs.edit().putBoolean(PENDING, false).apply()
        tellOnce(activity)
    }

    fun remove(c: Context, id: String) = write(c, read(c).filter { it.id != id })

    fun empty(c: Context) = write(c, emptyList())

    fun restore(c: Context, e: Entry): Boolean {
        val ok = try {
            when (e.kind) {
                ContactBin.KIND -> ContactBin.restore(c, e)
                else -> (restorers[e.kind] ?: restorer)?.invoke(c, e) == true
            }
        } catch (_: Exception) {
            false
        }
        if (ok) remove(c, e.id)
        return ok
    }

    /**
     * The first time something is deleted in this app, say where it went: in the bin for 30 days, put back or
     * deleted for good from there, or empty the bin now.
     */
    fun tellOnce(activity: Activity) {
        val prefs = activity.getSharedPreferences("Prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean(TOLD, false)) return
        prefs.edit().putBoolean(TOLD, true).apply()
        androidx.appcompat.app.AlertDialog.Builder(activity)
            .setTitle(R.string.plenty_bin_told_title)
            .setMessage(activity.getString(R.string.plenty_bin_told, DAYS))
            .setPositiveButton(R.string.plenty_got_it, null)
            .setNegativeButton(R.string.plenty_bin_open) { _, _ -> open(activity) }
            .setNeutralButton(R.string.plenty_bin_empty) { _, _ -> askEmpty(activity) {} }
            .showPlenty(activity)
    }

    /** Apps with a bin of their own (Notes keeps it in the notes folder) open and empty theirs instead. */
    var opener: ((Activity) -> Unit)? = null
    var emptier: ((Context) -> Unit)? = null

    fun open(activity: Activity) {
        opener?.let { return it(activity) }
        activity.startActivity(Intent(activity, PlentyBinActivity::class.java))
    }

    /** "Empty the bin? This can't be undone", then empties it (in the background). */
    fun askEmpty(activity: Activity, done: () -> Unit) {
        PlentyDialogs.show(activity, activity.getString(R.string.plenty_bin_empty), activity.getString(R.string.plenty_bin_empty_sure),
            activity.getString(R.string.plenty_bin_empty), {
                org.fossify.commons.helpers.ensureBackgroundThread {
                    emptier?.invoke(activity) ?: empty(activity)
                    activity.runOnUiThread { if (!activity.isDestroyed) done() }
                }
            }, activity.getString(R.string.cancel))
    }

    fun whenDeleted(c: Context, e: Entry): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.deletedAt))

    fun daysLeft(e: Entry): Int =
        (DAYS - ((System.currentTimeMillis() - e.deletedAt) / (24 * 3600_000L)).toInt()).coerceAtLeast(0)
}

/** The recycle bin: what's in it, put back, delete for good, or empty it. */
class PlentyBinActivity : BaseSimpleActivity() {
    override fun getAppIconIDs() = arrayListOf<Int>()
    override fun getAppLauncherName() = ""
    override fun getRepositoryName() = null

    private lateinit var list: LinearLayout
    private lateinit var top: PlentyTopBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        top = PlentyTopBar(this)
        top.setTitle(getString(R.string.plenty_bin))
        top.showBack { finish() }
        top.addAction(R.drawable.plenty_ic_bin, getString(R.string.plenty_bin_empty)) { emptyBin() }
        root.addView(top)
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(PlentyUi.dp(context, 16), PlentyUi.dp(context, 8), PlentyUi.dp(context, 16), PlentyUi.dp(context, 24))
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        // the last items clear of the navigation bar and a tablet's taskbar
        PlentyUi.padForBottomBar(scroll)
    }

    override fun onResume() {
        super.onResume()
        top.colour()
        draw()
    }

    /** Loads the bin in the background (it may be kept by another Plenty app), then shows it. */
    private fun draw() {
        org.fossify.commons.helpers.ensureBackgroundThread {
            val items = PlentyBin.all(this)
            runOnUiThread { if (!isDestroyed) show(items) }
        }
    }

    private fun show(items: List<PlentyBin.Entry>) {
        window.decorView.setBackgroundColor(getProperBackgroundColor())
        list.removeAllViews()
        list.addView(PlentyUi.text(this, getString(R.string.plenty_bin_explain, PlentyBin.DAYS), 0.92f).apply {
            alpha = 0.8f
            setPadding(PlentyUi.dp(context, 4), PlentyUi.dp(context, 8), PlentyUi.dp(context, 4), PlentyUi.dp(context, 12))
        })
        PlentyBin.otherBins.forEach { (label, open) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(PlentyUi.dp(context, 16), PlentyUi.dp(context, 14), PlentyUi.dp(context, 16), PlentyUi.dp(context, 14))
                PlentyUi.card(this, 16)
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { open(this@PlentyBinActivity) }
            }
            card.addView(PlentyUi.text(this, "$label  ›", 1f, bold = true))
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = PlentyUi.dp(this@PlentyBinActivity, 8) })
        }
        if (items.isEmpty()) {
            list.addView(PlentyUi.text(this, getString(R.string.plenty_bin_nothing), 1f).apply {
                gravity = Gravity.CENTER
                alpha = 0.7f
                setPadding(0, PlentyUi.dp(context, 48), 0, 0)
            })
            return
        }
        items.forEach { e ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(PlentyUi.dp(context, 16), PlentyUi.dp(context, 12), PlentyUi.dp(context, 16), PlentyUi.dp(context, 12))
                PlentyUi.card(this, 16)
                isClickable = true
                isFocusable = true
                contentDescription = "${e.title}. ${getString(R.string.plenty_bin_days_left, PlentyBin.daysLeft(e))}"
                setOnClickListener { choose(e) }
            }
            card.addView(PlentyUi.text(this, e.title.ifBlank { e.kind }, 1f, bold = true))
            if (e.detail.isNotBlank()) card.addView(PlentyUi.text(this, e.detail, 0.9f).apply { alpha = 0.8f; maxLines = 2 })
            card.addView(PlentyUi.text(this, PlentyBin.whenDeleted(this, e) + " · " + getString(R.string.plenty_bin_days_left, PlentyBin.daysLeft(e)), 0.8f).apply { alpha = 0.65f })
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = PlentyUi.dp(this@PlentyBinActivity, 8) })
        }
    }

    private fun choose(e: PlentyBin.Entry) {
        PlentyDialogs.show(this, e.title.ifBlank { e.kind }, getString(R.string.plenty_bin_choose),
            getString(R.string.plenty_bin_restore), {
                // putting things back touches the app's database and Android's contacts or call history
                org.fossify.commons.helpers.ensureBackgroundThread {
                    val ok = PlentyBin.restore(this, e)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (!ok) PlentyDialogs.show(this, getString(R.string.plenty_bin), getString(R.string.plenty_bin_restore_failed), getString(R.string.plenty_got_it), {})
                        draw()
                    }
                }
            },
            getString(R.string.plenty_bin_delete_forever), {
                PlentyBin.remove(this, e.id)
                draw()
            })
    }

    private fun emptyBin() = PlentyBin.askEmpty(this) { draw() }
}
