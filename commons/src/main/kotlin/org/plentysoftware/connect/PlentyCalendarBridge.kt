package org.plentysoftware.connect

import android.content.Context
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * "Add to calendar" straight onto the person's own calendar on Plenty Connect, so any Plenty app (Wallet's passes and
 * expiry dates, Warranty, Recipes' meal plans) can put an event there, reminder included, without Android's chooser.
 *
 * The event is written in Plenty Calendar's own record format (an `events` record: `{ calendar, title, start, end,
 * allDay, tz, location, notes, reminders }`, all-day days as midnight UTC with the last day included) to the person's
 * default calendar: one of their own Plenty Calendar calendars that is private (never one shared with the household
 * or other people, unless the app passes that calendar on purpose). Plenty Calendar picks it up on its next sync, on
 * every phone of theirs.
 *
 * [add] returns false when it can't (this app hasn't joined Plenty Connect, the person has no private Plenty Calendar
 * calendar on the server yet, or the server can't be reached): the app then falls back to Android's "add event"
 * chooser. Never put card numbers, barcodes or anything secret in the title or notes. Call away from the main thread.
 */
object PlentyCalendarBridge {
    const val EVENTS = "events"
    const val CALENDARS = "calendars"

    /** One calendar record as the server sends it, enough to choose one. */
    class Calendar(val id: String, val owner: String, val share: String, val deleted: Boolean, val kind: String?, val name: String?, val readOnly: Boolean = false)

    /**
     * Adds an event; true when it's on the server. [start]/[end] in ms. All-day: [start] and [end] are any time on
     * the first and last day (the last day included; an end at midnight counts as the day before), in this phone's
     * time zone. [reminderMinutes]: one reminder that many minutes before (20160 = 14 days), or null for none.
     * [calendar]: a calendar's record id to use instead of the person's default (only when the person picked it).
     */
    fun add(
        context: Context, title: String, start: Long, end: Long, allDay: Boolean,
        location: String? = null, notes: String? = null, reminderMinutes: Int? = null, calendar: String? = null,
    ): Boolean {
        val client = Connect.client(context)
        if (!client.isJoined) return false
        val me = client.personId ?: return false
        val device = client.deviceId ?: return false
        return try {
            val target = calendar ?: pickCalendar(calendars(client), me) ?: return false
            val id = recordId(device, java.util.UUID.randomUUID().toString())
            val data = eventData(target, title, start, end, allDay, location, notes, reminderMinutes, ZoneId.systemDefault())
            val change = buildJsonObject {
                put("c", EVENTS)
                put("id", id)
                put("base", 0)
                put("share", "private") // an event is shared the way its calendar is, whatever this says
                put("deleted", false)
                put("data", data)
            }
            val answer = client.call("POST", "/api/v1/sync", buildJsonObject { put("changes", JsonArray(listOf(change))) }).jsonObject
            val result = (answer["results"] as? JsonArray)?.firstOrNull()?.jsonObject
            result?.get("ok")?.jsonPrimitive?.booleanOrNull == true
        } catch (_: Exception) {
            false
        }
    }

    /** Whether [add] can work here: this app has joined Plenty Connect. (The calendar itself is only checked by [add].) */
    fun canAdd(context: Context) = Connect.client(context).isJoined

    /** Every calendar the server shows this person (theirs, shared with them, the household's). */
    private fun calendars(client: ConnectClient): List<Calendar> {
        val found = LinkedHashMap<String, Calendar>()
        var since = 0L
        repeat(20) {
            val answer = client.call("GET", "/api/v1/sync?c=$CALENDARS&since=$since&limit=1000").jsonObject
            (answer["changes"] as? JsonArray).orEmpty().map { it.jsonObject }.forEach { c ->
                if (c["c"]?.jsonPrimitive?.contentOrNull != CALENDARS) return@forEach
                val id = c["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val data = c["data"] as? JsonObject
                found[id] = Calendar(
                    id = id,
                    owner = c["owner"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    share = c["share"]?.jsonPrimitive?.contentOrNull ?: "private",
                    deleted = c["deleted"]?.jsonPrimitive?.booleanOrNull == true || data == null,
                    kind = data?.get("kind")?.jsonPrimitive?.contentOrNull,
                    name = data?.get("name")?.jsonPrimitive?.contentOrNull,
                    readOnly = data?.get("readOnly")?.jsonPrimitive?.booleanOrNull == true,
                )
            }
            since = answer["until"]?.jsonPrimitive?.longOrNull ?: since
            if (answer["more"]?.jsonPrimitive?.booleanOrNull != true) return found.values.toList()
        }
        return found.values.toList()
    }

    /**
     * The person's default calendar among [all]: their own (owner [me]), a Plenty Calendar calendar (kind "own"),
     * private, not deleted or read-only. Plenty Calendar's first calendar (its "<phone>.1", the one every new event
     * goes in) first, then the rest by name. Null when there's none: never a family or shared calendar.
     */
    fun pickCalendar(all: List<Calendar>, me: String): String? = all
        .filter { it.owner == me && !it.deleted && !it.readOnly && (it.kind == null || it.kind == "own") && it.share == "private" }
        .sortedWith(compareBy<Calendar>({ !it.id.endsWith(".1") }, { it.name?.lowercase() ?: "" }, { it.id }))
        .firstOrNull()?.id

    /** This app's own record id for a new event: "<this phone's id>.<…>", so the server knows it's this person's. */
    fun recordId(deviceId: String, unique: String) = deviceId.take(12) + ".ev-" + unique.filter { it.isLetterOrDigit() }.take(24)

    /** The event as Plenty Calendar keeps it on the server. */
    fun eventData(
        calendar: String, title: String, start: Long, end: Long, allDay: Boolean,
        location: String?, notes: String?, reminderMinutes: Int?, zone: ZoneId,
    ): JsonObject = buildJsonObject {
        put("calendar", calendar)
        put("title", title)
        if (allDay) {
            val first = wireDay(start, zone)
            // an end at midnight is the end of the day before (how "until the 6th" is often written)
            val endDay = if (end > start && isMidnight(end, zone)) end - 1 else end
            put("start", first)
            put("end", maxOf(first, wireDay(endDay, zone)))
        } else {
            put("start", start)
            put("end", maxOf(start, end))
        }
        put("allDay", allDay)
        put("tz", zone.id)
        put("location", location.orEmpty())
        put("notes", notes.orEmpty())
        put("reminders", buildJsonArray { reminderMinutes?.takeIf { it >= 0 }?.let { add(JsonPrimitive(it)) } })
    }

    /** The day [ms] falls on in [zone], as the server keeps all-day days: midnight UTC that day. */
    fun wireDay(ms: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun isMidnight(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().toSecondOfDay() == 0
}
