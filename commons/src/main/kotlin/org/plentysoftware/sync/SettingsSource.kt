package org.plentysoftware.sync

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.plentysoftware.settings.PlentySettingsFile

/**
 * The app's settings as one record ("settings" / "settings"), for apps that sync only their settings with other
 * phones ([PlentySync.settingsSource]). The same settings a settings file carries: never anything secret or about
 * this phone only, and only settings the app has, as values it can use, are taken (see PlentySettingsRules).
 */
internal object SettingsSource : PlentySyncSource {
    private const val ID = "settings"
    private val json = Json { ignoreUnknownKeys = true }

    override val collections = listOf("settings")

    override fun records(context: Context, collection: String): Map<String, JsonObject> {
        val o = json.parseToJsonElement(PlentySettingsFile.toJson(context).toString()).jsonObject
        return mapOf(ID to o)
    }

    override fun write(context: Context, collection: String, localId: String?, data: JsonObject): String? {
        PlentySettingsFile.fromJson(context, org.json.JSONObject(data.toString()))
        return ID
    }

    /** One record with the same id on every phone, so each phone's settings are the same record (last change wins). */
    override fun sharedIdOf(context: Context, collection: String, localId: String, data: JsonObject): String = ID

    /** Settings are never deleted: the next change on either phone sends them again. */
    override fun delete(context: Context, collection: String, localId: String) {}
}
