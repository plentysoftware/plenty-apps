package org.plentysoftware.connect

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class PlentyCalendarBridgeTest {
    private val me = "per_sam"
    private fun cal(id: String, owner: String = me, share: String = "private", kind: String? = "own", name: String = id, deleted: Boolean = false, readOnly: Boolean = false) =
        PlentyCalendarBridge.Calendar(id, owner, share, deleted, kind, name, readOnly)

    @Test
    fun thePersonsFirstPlentyCalendarIsTheDefault() {
        val all = listOf(cal("dev_aaaaaaaa.7", name = "Work"), cal("dev_aaaaaaaa.1", name = "Zed"), cal("dev_aaaaaaaa.3", name = "Home"))
        assertEquals("dev_aaaaaaaa.1", PlentyCalendarBridge.pickCalendar(all, me))
        assertEquals("dev_aaaaaaaa.3", PlentyCalendarBridge.pickCalendar(all.drop(1).filter { it.id != "dev_aaaaaaaa.1" } + cal("dev_aaaaaaaa.7", name = "Work"), me))
    }

    @Test
    fun neverAFamilyOrSomeoneElsesCalendar() {
        val all = listOf(
            cal("household.cal", owner = "household", share = "household:edit"),
            cal("dev_bbbbbbbb.1", owner = "per_dad"),
            cal("dev_aaaaaaaa.1", share = "household:view"),
            cal("dev_aaaaaaaa.2", share = "people:per_dad=edit"),
            cal("link_x", kind = "link"),
            cal("ha.family", owner = "ha", kind = "ha"),
            cal("dev_aaaaaaaa.4", deleted = true),
            cal("dev_aaaaaaaa.5", readOnly = true),
        )
        assertNull(PlentyCalendarBridge.pickCalendar(all, me))
        assertEquals("dev_aaaaaaaa.9", PlentyCalendarBridge.pickCalendar(all + cal("dev_aaaaaaaa.9"), me))
    }

    @Test
    fun theRecordIdIsThisPhones() {
        val id = PlentyCalendarBridge.recordId("dev_12345678abcdef", "0b8c-11ef-aa")
        assertEquals("dev_12345678.ev-0b8c11efaa", id)
    }

    @Test
    fun aTimedEventKeepsItsTimesAndOneReminder() {
        val d = PlentyCalendarBridge.eventData("dev_a.1", "Concert", 1_000_000, 8_200_000, false, "Townsville", null, 30, ZoneId.of("Australia/Brisbane"))
        assertEquals(1_000_000L, d["start"]!!.jsonPrimitive.long)
        assertEquals(8_200_000L, d["end"]!!.jsonPrimitive.long)
        assertEquals(false, d["allDay"]!!.jsonPrimitive.boolean)
        assertEquals("Australia/Brisbane", d["tz"]!!.jsonPrimitive.content)
        assertEquals("Townsville", d["location"]!!.jsonPrimitive.content)
        assertEquals("", d["notes"]!!.jsonPrimitive.content)
        assertEquals(listOf(30), d["reminders"]!!.jsonArray.map { it.jsonPrimitive.int })
    }

    @Test
    fun noReminderIsAnEmptyList() {
        val d = PlentyCalendarBridge.eventData("dev_a.1", "Pass", 0, 0, false, null, null, null, ZoneId.of("UTC"))
        assertTrue(d["reminders"]!!.jsonArray.isEmpty())
    }

    @Test
    fun allDayDaysAreMidnightUtcLastDayIncluded() {
        val bne = ZoneId.of("Australia/Brisbane")
        // 5 Dec 2026, 9 am in Brisbane (4 Dec 23:00 UTC): the 5th
        val nineAm = java.time.ZonedDateTime.of(2026, 12, 5, 9, 0, 0, 0, bne).toInstant().toEpochMilli()
        val d = PlentyCalendarBridge.eventData("dev_a.1", "Card expires", nineAm, nineAm, true, null, null, 20160, bne)
        assertEquals(java.time.Instant.parse("2026-12-05T00:00:00Z").toEpochMilli(), d["start"]!!.jsonPrimitive.long)
        assertEquals(java.time.Instant.parse("2026-12-05T00:00:00Z").toEpochMilli(), d["end"]!!.jsonPrimitive.long)
        assertEquals(listOf(20160), d["reminders"]!!.jsonArray.map { it.jsonPrimitive.int })
        // "until midnight on the 7th" is the 5th and 6th
        val midnight7 = java.time.ZonedDateTime.of(2026, 12, 7, 0, 0, 0, 0, bne).toInstant().toEpochMilli()
        val two = PlentyCalendarBridge.eventData("dev_a.1", "Away", nineAm, midnight7, true, null, null, null, bne)
        assertEquals(java.time.Instant.parse("2026-12-06T00:00:00Z").toEpochMilli(), two["end"]!!.jsonPrimitive.long)
    }

    @Test
    fun aDayBehindUtcStaysOnItsOwnDay() {
        val la = ZoneId.of("America/Los_Angeles")
        val evening = java.time.ZonedDateTime.of(2026, 12, 5, 20, 0, 0, 0, la).toInstant().toEpochMilli()
        assertEquals(java.time.Instant.parse("2026-12-05T00:00:00Z").toEpochMilli(), PlentyCalendarBridge.wireDay(evening, la))
    }
}
