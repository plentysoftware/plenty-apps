package org.plentysoftware.connect

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.json.JSONObject
import org.plentysoftware.settings.PlentySettingsFile

/**
 * Every app's settings, kept on Plenty Connect (0.21.3): one private record per person per app in the server's
 * "settings" collection, "<app>-<person id>" (todo-per_…). It's the app's settings file ([PlentySettingsFile.toJson]),
 * so the same rules hold as for a settings file: secrets and this phone's own settings never go, and protected
 * settings can't be switched off by what comes back.
 *
 * It runs after the app's own sync ([ConnectSync]), only on a server that says "settings-copy" in its features (it
 * keeps these records private whatever a phone asks). A new phone takes the server's copy; after that the last change
 * wins: a change here goes up, a newer one from your other phone comes in.
 *
 * Apps that keep their settings on the server their own way (Clock, Music, Weather, Mail, Maps, Files, Gallery) turn
 * this off: [enabled] = false.
 */
object ConnectSettingsCopy {
    const val COLL = "settings"
    const val FEATURE = "settings-copy"

    @Volatile
    var enabled: Boolean = true

    private val json = Json { ignoreUnknownKeys = true }

    /** What to do this sync. */
    enum class Step { NOTHING, TAKE_THEIRS, SEND_OURS }

    /**
     * Decides, from hashes: [ours] the settings here now; [sent] the settings here right after this phone last sent or
     * took a copy (null: never, a new phone); [theirs] the server's copy now (null: none yet); [seen] the server's copy
     * the last time this phone looked. Pure, so it's tested.
     */
    fun plan(ours: String, sent: String?, theirs: String?, seen: String?): Step = when {
        theirs == null -> if (ours != sent) Step.SEND_OURS else Step.NOTHING
        // a new phone: what you had before comes back
        sent == null -> if (theirs == ours) Step.NOTHING else Step.TAKE_THEIRS
        // changed here: the newest change this phone knows of goes up (it wins over an older one from elsewhere)
        ours != sent -> Step.SEND_OURS
        // your other phone changed them since this phone last looked
        theirs != seen -> Step.TAKE_THEIRS
        else -> Step.NOTHING
    }

    /** A stable fingerprint of a settings file (its keys are already in order, file by file). */
    fun hash(settings: JSONObject): String {
        val copy = JSONObject(settings.toString()).apply { remove("app") }
        return ConnectProtocol.b64u(java.security.MessageDigest.getInstance("SHA-256").digest(copy.toString().toByteArray()))
    }

    private fun state(c: Context) = c.applicationContext.getSharedPreferences("plenty_settings_copy", Context.MODE_PRIVATE)

    fun idFor(c: Context, person: String) = "${Connect.appKey(c)}-$person"

    /** Called by [ConnectSync] after the app's sync. Never throws; a problem shows the next time round. */
    internal fun run(c: Context) {
        if (!enabled) return
        try {
            val client = Connect.client(c)
            if (!client.isJoined) return
            val hello = client.hello()
            val features = (hello["features"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            if (FEATURE !in features) return
            val me = client.personId ?: return
            val id = idFor(c, me)
            val st = state(c)
            // the server's copy of this app's settings, if it has one
            var theirs: JSONObject? = null
            var rev = st.getLong("rev", 0)
            ConnectPull(c, client, "settings-copy").pull(listOf(COLL)) { changes ->
                changes.filter { it.id == id && it.owner == me }.forEach { ch ->
                    rev = ch.rev
                    theirs = if (ch.deleted) null else (ch.data?.get("settings") as? JsonObject)?.let { JSONObject(it.toString()) }
                }
            }
            if (theirs == null && st.getString("theirs", null) != null) {
                // nothing new since last time: the copy last seen is still the server's
                theirs = JSONObject(st.getString("theirs", "{}")!!)
            }
            val oursJson = PlentySettingsFile.toJson(c)
            val ours = hash(oursJson)
            val theirsHash = theirs?.let { hash(it) }
            when (plan(ours, st.getString("sent", null), theirsHash, st.getString("seen", null))) {
                Step.NOTHING -> st.edit().putLong("rev", rev).putString("seen", theirsHash).putString("sent", st.getString("sent", null) ?: ours).apply()
                Step.TAKE_THEIRS -> {
                    val t = theirs ?: return
                    PlentySettingsFile.fromJson(c, t)
                    // what's here now (protected and this phone's own settings can differ from theirs) counts as sent
                    st.edit().putString("sent", hash(PlentySettingsFile.toJson(c))).putString("seen", theirsHash)
                        .putString("theirs", t.toString()).putLong("rev", rev).apply()
                }
                Step.SEND_OURS -> {
                    val body = buildJsonObject {
                        put("lastWins", true)
                        put("changes", JsonArray(listOf(buildJsonObject {
                            put("c", COLL)
                            put("id", id)
                            put("base", rev)
                            put("share", "private")
                            put("data", buildJsonObject {
                                put("kind", "settings")
                                put("app", Connect.appKey(c))
                                put("changed", System.currentTimeMillis())
                                put("settings", json.parseToJsonElement(oursJson.toString()))
                            })
                        })))
                    }
                    val r = client.call("POST", "/api/v1/sync", body).jsonObject["results"]?.jsonArray?.firstOrNull() as? JsonObject
                    if (r?.get("ok")?.jsonPrimitive?.booleanOrNull == true) {
                        st.edit().putString("sent", ours).putString("seen", ours).putString("theirs", oursJson.toString())
                            .putLong("rev", r["rev"]?.jsonPrimitive?.longOrNull ?: rev).apply()
                    }
                }
            }
        } catch (_: Exception) {
            // the app's own sync says what's wrong with the connection; this tries again next time
        }
    }

    /** After leaving a server: start again from nothing with the next one. */
    fun forget(c: Context) {
        state(c).edit().clear().apply()
        try {
            ConnectPull(c, Connect.client(c), "settings-copy").reset()
        } catch (_: Exception) {
        }
    }
}
