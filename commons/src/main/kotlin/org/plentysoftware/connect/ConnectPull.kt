package org.plentysoftware.connect

import android.content.Context
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Fetches what changed on the server since last time for some collections: other people's shared calendars,
 * a shared list. Remembers how far it got, per collection set. Call from a background thread.
 */
class ConnectPull(context: Context, private val client: ConnectClient, private val name: String) {
    private val prefs = context.applicationContext.getSharedPreferences("plenty_connect_pull", Context.MODE_PRIVATE)

    class Change(val collection: String, val id: String, val owner: String, val share: String, val deleted: Boolean, val data: JsonObject?, val rev: Long = 0)

    /** All changes since last time, oldest first. [handle] runs for each page before the position is saved. */
    fun pull(collections: List<String>, handle: (List<Change>) -> Unit) {
        var since = prefs.getLong(name, 0)
        repeat(MAX_PAGES) {
            val answer = client.call("GET", "/api/v1/sync?c=${collections.joinToString(",")}&since=$since&limit=1000").jsonObject
            val list = (answer["changes"] as? JsonArray).orEmpty().map { it.jsonObject }.map { c ->
                Change(
                    collection = c["c"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    id = c["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    owner = c["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    share = c["share"]?.jsonPrimitive?.contentOrNull ?: "private",
                    deleted = c["deleted"]?.jsonPrimitive?.booleanOrNull == true,
                    data = c["data"] as? JsonObject,
                    rev = c["rev"]?.jsonPrimitive?.longOrNull ?: 0,
                )
            }
            handle(list)
            since = answer["until"]?.jsonPrimitive?.longOrNull ?: since
            prefs.edit().putLong(name, since).apply()
            if (answer["more"]?.jsonPrimitive?.booleanOrNull != true) return
        }
    }

    /** Start from the beginning next time (after leaving a server). */
    fun reset() = prefs.edit().remove(name).apply()

    companion object {
        private const val MAX_PAGES = 50

        /** 0.22: every pull starts from the beginning next time (a forced resync). */
        fun resetAll(context: Context) = context.applicationContext.getSharedPreferences("plenty_connect_pull", Context.MODE_PRIVATE).edit().clear().apply()
    }
}
