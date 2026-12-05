package org.plentysoftware.connect

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Taking things back after a reinstall: parents first, and what's inside them names the parent's new id. */
class ConnectRestoreTest {
    private val app = object : ConnectRestore.App {
        override val collections = listOf("calendars", "events")
        override fun isHere(change: ConnectPull.Change, localId: String) = false
        override fun restore(change: ConnectPull.Change): String? = null
    }

    private fun change(c: String, id: String, data: JsonObject) = ConnectPull.Change(c, id, "per_me", "private", false, data)

    @Test
    fun parentsComeFirst() {
        val event = change("events", "dev_old00000.10", buildJsonObject { put("calendar", "dev_old00000.2") })
        val calendar = change("calendars", "dev_old00000.2", buildJsonObject { put("name", "Work") })
        assertTrue(ConnectRestore.order(app, calendar) < ConnectRestore.order(app, event))
        // in one collection, a list (or folder, or group) before what's on it
        val todoApp = object : ConnectRestore.App by app {
            override val collections = listOf("todo")
        }
        val list = change("todo", "a", buildJsonObject { put("kind", "list") })
        val item = change("todo", "b", buildJsonObject { put("listId", "a") })
        assertTrue(ConnectRestore.order(todoApp, list) < ConnectRestore.order(todoApp, item))
    }

    @Test
    fun whatsInsideNamesTheMovedParent() {
        val data = buildJsonObject {
            put("calendar", "dev_old00000.2")
            put("title", "dev_old00000.2") // not a reference: left alone
        }
        val out = ConnectRestore.renamed(data, mapOf("dev_old00000.2" to "dev_new00000.7"))
        assertEquals(JsonPrimitive("dev_new00000.7"), out["calendar"])
        assertEquals(JsonPrimitive("dev_old00000.2"), out["title"])
        assertEquals(data, ConnectRestore.renamed(data, emptyMap()))
    }

    @Test
    fun aPlantNamesItsMovedHomeAndParent() {
        val data = buildJsonObject {
            put("homeId", "dev_old00000.h1")
            put("parentId", "dev_old00000.p1")
            put("spotId", "dev_old00000.h1") // a spot inside the home, not a record: left alone
        }
        val out = ConnectRestore.renamed(data, mapOf("dev_old00000.h1" to "dev_new00000.h9", "dev_old00000.p1" to "dev_new00000.p9"))
        assertEquals(JsonPrimitive("dev_new00000.h9"), out["homeId"])
        assertEquals(JsonPrimitive("dev_new00000.p9"), out["parentId"])
        assertEquals(JsonPrimitive("dev_old00000.h1"), out["spotId"])
    }
}
