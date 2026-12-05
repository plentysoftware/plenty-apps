package org.plentysoftware.connect

import android.content.Context
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Your own things back on the phone after a reinstall, the new app ID or a new phone (Plenty Connect 0.11).
 *
 * Each app names the records it sends "<its device id>.<the phone's own id>" ([ConnectPush]). A reinstalled app is a
 * new install with its own device, and numbers its things from 1 again, so what the old install sent isn't its own
 * by name. The server says where this app can take things back from ([ConnectClient.restoreSources]: its old installs
 * on this phone, and your old phones that are off the server). This goes through everything of yours from there, has
 * the app make each thing again ([App.restore]), then moves the record onto this install's name on the server, with
 * its history, sharing and what's inside it.
 *
 * It also puts back things of this install's own name that aren't on the phone and that it never sent (a reinstall
 * that joined a 0.10 server was given the old install's device).
 *
 * Every app that syncs its own things calls [run] at the start of each sync, before sending anything: it does nothing
 * unless there's something to take back. Call from a background thread.
 */
object ConnectRestore {
    /** What an app does with its own things coming back. */
    interface App {
        /** The collections this app's own things are in, parents first ("calendars", "events"). */
        val collections: List<String>

        /**
         * Is this record of this install's own name on the phone already? Only asked for records named with this
         * install's own prefix (see the class notes); records from old installs and phones are always restored.
         */
        fun isHere(change: ConnectPull.Change, localId: String): Boolean

        /**
         * Make this thing again on the phone and return the phone's own id for it (what comes after the prefix in
         * its record id, the id [ConnectPush.push] is given), or null to leave it out. Return the id of something
         * already on the phone that is the same thing (the default "Local calendar" made at first start) and the two
         * become one. The data's references to its parent (a calendar, list, folder, group, recipe) already name the
         * parent's new record id: find its local id with [localIdOf].
         */
        fun restore(change: ConnectPull.Change): String?

        /** The server said no to moving it (another phone took it first): take back what [restore] made. */
        fun discard(change: ConnectPull.Change, localId: String) {}
    }

    class Result(val restored: Int, val failed: Int)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("plenty_connect_restore", Context.MODE_PRIVATE)

    /** The local id of a record this install owns by name ("dev_abcdefgh.12" -> "12"), or null. */
    fun localIdOf(client: ConnectClient, recordId: String): String? {
        val pre = client.prefix ?: return null
        return if (recordId.startsWith(pre)) recordId.removePrefix(pre) else null
    }

    /** Whether [run] has something to do: old installs or phones to take back from, or the one look at its own name. */
    fun needed(context: Context, client: ConnectClient, app: App): Boolean {
        if (!client.isJoined) return false
        if (!prefs(context).getBoolean(ownKey(client, app), false)) return true
        val done = prefs(context).getStringSet(doneKey(client, app), emptySet())!!
        return client.restoreSources.any { it.prefix !in done }
    }

    /** Takes your things back if there's anything to take (see the class notes). Returns what came back. */
    fun run(context: Context, client: ConnectClient, app: App): Result {
        if (!needed(context, client, app)) return Result(0, 0)
        val me = client.personId ?: return Result(0, 0)
        val own = client.prefix ?: return Result(0, 0)
        val sources = client.restoreSources.map { it.prefix }.toSet()
        val p = prefs(context)
        val checkOwn = !p.getBoolean(ownKey(client, app), false)

        // 1. everything of yours in this app's collections, from the start
        val all = ArrayList<ConnectPull.Change>()
        var since = 0L
        var pages = 0
        while (pages++ < 200) {
            val a = client.call("GET", "/api/v1/sync?c=${app.collections.joinToString(",")}&since=$since&limit=1000").jsonObject
            (a["changes"] as? JsonArray).orEmpty().forEach { e ->
                val c = e.jsonObject
                all.add(
                    ConnectPull.Change(
                        collection = c["c"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        id = c["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        owner = c["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        share = c["share"]?.jsonPrimitive?.contentOrNull ?: "private",
                        deleted = c["deleted"]?.jsonPrimitive?.booleanOrNull == true,
                        data = c["data"] as? JsonObject,
                        rev = c["rev"]?.jsonPrimitive?.longOrNull ?: 0,
                    ),
                )
            }
            val until = a["until"]?.jsonPrimitive?.longOrNull ?: since
            if (a["more"]?.jsonPrimitive?.booleanOrNull != true || until <= since) break
            since = until
        }
        // the newest of each record (a page can hold several changes to one)
        val latest = LinkedHashMap<Pair<String, String>, ConnectPull.Change>()
        all.forEach { latest[it.collection to it.id] = it }
        val sent = app.collections.associateWith { ConnectPush.sentIds(context, it) }
        val todo = latest.values.filter { c ->
            if (c.deleted || c.data == null || c.owner != me) return@filter false
            val pre = c.id.take(13)
            when {
                pre in sources -> true
                checkOwn && c.id.startsWith(own) -> c.id !in sent[c.collection].orEmpty() && !app.isHere(c, c.id.removePrefix(own))
                else -> false
            }
        }.sortedWith(compareBy({ order(app, it) }, { it.rev }))

        // 2. each made again on the phone (parents first), then moved onto this install's name
        val moved = HashMap<String, String>() // old record id -> new record id
        var restored = 0
        var failed = 0
        // where each failure came from (an old install's prefix, or OWN): that source is looked at again next time
        val failedFrom = HashSet<String>()
        fun sourceOf(c: ConnectPull.Change) = c.id.take(13).takeIf { it in sources } ?: OWN
        val batch = ArrayList<Triple<ConnectPull.Change, String, String>>() // change, local id, new record id
        fun flush() {
            if (batch.isEmpty()) return
            val body = buildJsonObject {
                put("moves", JsonArray(batch.map { (c, _, to) ->
                    buildJsonObject {
                        put("c", c.collection)
                        put("from", c.id)
                        put("to", to)
                    }
                }))
            }
            val results = try {
                (client.call("POST", "/api/v1/move", body).jsonObject["results"] as? JsonArray).orEmpty()
            } catch (_: Exception) {
                // the server couldn't be reached part way: every one of these is taken back and tried again next time
                JsonArray(emptyList())
            }
            batch.forEachIndexed { i, (c, local, to) ->
                val r = results.getOrNull(i) as? JsonObject
                if (r?.get("ok")?.jsonPrimitive?.booleanOrNull == true) {
                    moved[c.id] = to
                    ConnectPush.remember(context, c.collection, to, r["rev"]?.jsonPrimitive?.longOrNull ?: 0, c.share)
                    restored++
                } else {
                    failed++
                    failedFrom.add(sourceOf(c))
                    try {
                        app.discard(c, local)
                    } catch (_: Exception) {
                    }
                }
            }
            batch.clear()
        }
        var lastOrder = -1
        for (c0 in todo) {
            // a parent's things wait until the parent has moved, so they can name it
            val o = order(app, c0)
            if (o != lastOrder) flush()
            lastOrder = o
            val c = ConnectPull.Change(c0.collection, c0.id, c0.owner, c0.share, c0.deleted, c0.data?.let { renamed(it, moved) }, c0.rev)
            val local = try {
                app.restore(c)
            } catch (_: Exception) {
                failed++
                failedFrom.add(sourceOf(c0))
                null
            } ?: continue
            batch.add(Triple(c, local, own + local))
            if (batch.size >= 500) flush()
        }
        flush()

        // 3. done: each source once (a new one, a phone removed later, is looked at when it turns up). A source where
        //    something failed (the app couldn't make it, or the server said no) is looked at again at the next sync, up
        //    to MAX_TRIES times, so a lasting problem doesn't fetch everything on every sync for ever.
        val edit = p.edit()
        val done = HashSet(p.getStringSet(doneKey(client, app), emptySet())!!)
        for (src in sources + (if (checkOwn) listOf(OWN) else emptyList())) {
            val triesKey = "tries_${doneKey(client, app)}_$src"
            val finished = src !in failedFrom || p.getInt(triesKey, 0) + 1 >= MAX_TRIES
            if (finished) {
                if (src == OWN) edit.putBoolean(ownKey(client, app), true) else done.add(src)
                edit.remove(triesKey)
            } else {
                edit.putInt(triesKey, p.getInt(triesKey, 0) + 1)
            }
        }
        edit.putStringSet(doneKey(client, app), done).apply()
        if (restored > 0) {
            try {
                client.hello() // what's left to take back
            } catch (_: Exception) {
            }
        }
        return Result(restored, failed)
    }

    /** Forget what was done (after leaving the server): a server joined later is looked at afresh. */
    fun reset(context: Context) = prefs(context).edit().clear().apply()

    /** Parents before what's in them: the app's collections in its order, and in each, lists, folders and groups first. */
    internal fun order(app: App, c: ConnectPull.Change): Int {
        val k = (c.data?.get("kind") as? JsonPrimitive)?.contentOrNull
        val container = k == "list" || k == "folder" || k == "group"
        return app.collections.indexOf(c.collection).coerceAtLeast(0) * 2 + if (container) 0 else 1
    }

    /** The data with references to moved records (its calendar, list, folder, group, recipe, a plant's home and parent) naming their new ids. */
    internal fun renamed(data: JsonObject, moved: Map<String, String>): JsonObject {
        if (moved.isEmpty()) return data
        return JsonObject(data.mapValues { (k, v) ->
            val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (k in REFS && s != null && moved.containsKey(s)) JsonPrimitive(moved[s]) else v
        })
    }

    /** The fields that name another record: see the server's REFERS. */
    private val REFS = setOf("calendar", "listId", "folder", "group", "recipe", "homeId", "parentId")

    /** How many syncs a source with failures is looked at again before it's left. */
    const val MAX_TRIES = 5
    private const val OWN = "own"

    private fun ownKey(client: ConnectClient, app: App) = "own_${client.deviceId}_${app.collections.joinToString(",")}"
    private fun doneKey(client: ConnectClient, app: App) = "done_${client.deviceId}_${app.collections.joinToString(",")}"
}
