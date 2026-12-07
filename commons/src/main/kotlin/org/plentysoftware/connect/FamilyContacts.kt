package org.plentysoftware.connect

import android.content.Context
import org.plentysoftware.share.Sharing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.fossify.commons.extensions.contactsDB
import org.fossify.commons.extensions.groupsDB
import org.fossify.commons.extensions.normalizePhoneNumber
import org.fossify.commons.helpers.getEmptyLocalContact
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.contacts.Email
import org.fossify.commons.models.contacts.Group
import org.fossify.commons.models.contacts.LocalContact
import org.json.JSONObject
import java.util.UUID

/**
 * Contacts shared with you: the household's (made on the Plenty Connect web page, or by an admin), kept in a
 * "Family" group, and the contact groups people share with you ("Footy · Sarah"), kept as private contacts on this
 * phone, in Plenty Talk and Plenty Contacts.
 *
 * Change one you can edit and the change goes back to the server, and from there to everyone it's shared with; the
 * last change wins. Add a contact to a group shared with you that you can edit and it's added for everyone. One
 * shared view only can be seen and called here, and a change made to it anyway is put back to the server's copy.
 * Contacts people add to your own shared groups come here too, in that group.
 *
 * Call [sync] from a background thread.
 */
object FamilyContacts {
    const val CONTACTS = "contacts"
    private const val PREFS = "plenty_family_contacts"
    private const val MAP = "map"
    private const val GROUPS = "groups"
    private const val PULL = "shared-contacts-v07"
    private const val GROUP = "Family"
    private val json = Json { ignoreUnknownKeys = true }

    /** record id → { local id, rev, fingerprint, can edit, share, whose, the group record it's in, the server's copy } */
    private class Known(
        val local: Int, val rev: Long, val print: String, val edit: Boolean, val share: String,
        val owner: String = "household", val group: String? = null, val data: String = "",
    )

    /** A contact group shared with you: its record, the local group it's kept in, whose it is, its name there. */
    private class Mirror(val id: String, val local: Long, val title: String, val owner: String, val name: String, val edit: Boolean)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * What the server didn't keep in the last [sync] (a Family group change that was refused, say), with its reason,
     * so an app can tell the person. Empty when everything was kept.
     */
    fun problems(context: Context): List<ConnectProblem> = try {
        (json.parseToJsonElement(prefs(context).getString("problems", "[]") ?: "[]") as? JsonArray).orEmpty().map { e ->
            val o = e.jsonObject
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: ""
            ConnectProblem(CONTACTS, id, id, o["code"]?.jsonPrimitive?.contentOrNull ?: "unknown", o["message"]?.jsonPrimitive?.contentOrNull)
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun saveProblems(context: Context, list: List<ConnectProblem>) {
        val arr = buildJsonArray {
            list.forEach { p ->
                add(buildJsonObject { put("id", p.id); put("code", p.code); p.message?.let { put("message", it) } })
            }
        }
        prefs(context).edit().putString("problems", arr.toString()).apply()
    }

    private fun load(c: Context): MutableMap<String, Known> {
        val o = try {
            JSONObject(prefs(c).getString(MAP, "{}")!!)
        } catch (_: Exception) {
            JSONObject()
        }
        return o.keys().asSequence().associateWith { k ->
            val v = o.getJSONObject(k)
            Known(
                v.optInt("l"), v.optLong("r"), v.optString("p"), v.optBoolean("e"), v.optString("s", "household:view"),
                v.optString("o", "household"), v.optString("g").ifEmpty { null }, v.optString("d"),
            )
        }.toMutableMap()
    }

    private fun save(c: Context, m: Map<String, Known>) {
        val o = JSONObject()
        m.forEach { (k, v) ->
            o.put(k, JSONObject().put("l", v.local).put("r", v.rev).put("p", v.print).put("e", v.edit).put("s", v.share)
                .put("o", v.owner).put("g", v.group ?: "").put("d", v.data))
        }
        prefs(c).edit().putString(MAP, o.toString()).apply()
    }

    private fun loadGroups(c: Context): MutableMap<String, Mirror> {
        val o = try {
            JSONObject(prefs(c).getString(GROUPS, "{}")!!)
        } catch (_: Exception) {
            JSONObject()
        }
        return o.keys().asSequence().associateWith { k ->
            val v = o.getJSONObject(k)
            Mirror(k, v.optLong("l"), v.optString("t"), v.optString("o"), v.optString("n"), v.optBoolean("e"))
        }.toMutableMap()
    }

    private fun saveGroups(c: Context, m: Map<String, Mirror>) {
        val o = JSONObject()
        m.values.forEach { g -> o.put(g.id, JSONObject().put("l", g.local).put("t", g.title).put("o", g.owner).put("n", g.name).put("e", g.edit)) }
        prefs(c).edit().putString(GROUPS, o.toString()).apply()
    }

    /** This phone's private contacts that are shared contacts (not sent again as your own). */
    fun localIds(c: Context): Set<Int> = load(c).values.map { it.local }.filter { it >= 0 }.toSet()

    /** This phone's groups that are someone else's (shared with you): their contacts aren't sent as yours. */
    fun mirrorGroupIds(c: Context): Set<Long> = loadGroups(c).values.map { it.local }.toSet()

    /** Is this private contact a shared contact you can't change (shared view only)? */
    fun viewOnly(c: Context, localId: Int) = load(c).values.any { it.local == localId && !it.edit }

    private fun print(l: LocalContact) = listOf(l.firstName, l.surname, l.phoneNumbers.joinToString { it.value }, l.emails.joinToString { it.value }, l.notes).joinToString("\u0000").hashCode().toString()

    private fun localGroup(c: Context, title: String): Long {
        c.groupsDB.getGroups().firstOrNull { it.title == title }?.id?.let { return it }
        return c.groupsDB.insertOrUpdate(Group(null, title))
    }

    private fun ownerName(client: ConnectClient, owner: String) = client.people.toMap()[owner] ?: "?"

    private fun obj(s: String): JsonObject? = try {
        if (s.isEmpty()) null else json.parseToJsonElement(s).jsonObject
    } catch (_: Exception) {
        null
    }

    fun sync(context: Context, client: ConnectClient) {
        val me = client.personId
        val prefix = client.deviceId?.take(12)?.plus(".")
        val admin = try {
            ((client.hello()["you"] as? JsonObject)?.get("person") as? JsonObject)?.get("admin")?.jsonPrimitive?.booleanOrNull == true
        } catch (_: Exception) {
            prefs(context).getBoolean("admin", false)
        }
        prefs(context).edit().putBoolean("admin", admin).apply()
        val known = load(context)
        val groups = loadGroups(context)
        val db = context.contactsDB

        // 1. up: shared contacts changed or deleted here (that you can edit), and new ones in groups shared with you
        val changes = ArrayList<JsonObject>()
        val after = ArrayList<(JsonObject) -> Unit>()
        for ((id, k) in known.toList()) {
            val local = db.getContactWithId(k.local)
            if (local == null) {
                if (k.edit) {
                    changes.add(buildJsonObject { put("c", CONTACTS); put("id", id); put("base", k.rev); put("deleted", true) })
                    after.add { r -> if (r.ok()) known.remove(id) else known[id] = Known(-1, 0, "", k.edit, k.share, k.owner, k.group, k.data) }
                }
                continue
            }
            if (print(local) == k.print) continue
            if (!k.edit) {
                // view only: back to the server's copy below
                known[id] = Known(k.local, 0, "", false, k.share, k.owner, k.group, k.data)
                ConnectPull(context, client, PULL).reset()
                continue
            }
            val data = dataOf(local, obj(k.data), k.owner == "household")
            changes.add(buildJsonObject {
                put("c", CONTACTS)
                put("id", id)
                put("base", k.rev)
                if (k.owner == "household") put("owner", "household")
                put("data", data)
            })
            after.add { r -> if (r.ok()) known[id] = Known(k.local, r.rev(), print(local), k.edit, k.share, k.owner, k.group, data.toString()) }
        }
        val knownLocal = known.values.map { it.local }.toSet()
        for (g in groups.values.filter { it.edit }) {
            for (l in db.getContacts().filter { g.local in it.groups && (it.id ?: -1) !in knownLocal }) {
                val id = "ct_" + UUID.randomUUID().toString().replace("-", "").take(16)
                val data = buildJsonObject {
                    dataOf(l, null, false).forEach { (k, v) -> put(k, v) }
                    put("group", g.id)
                    put("groupName", g.name)
                }
                changes.add(buildJsonObject { put("c", CONTACTS); put("id", id); put("data", data) })
                val lid = l.id ?: continue
                after.add { r -> if (r.ok()) known[id] = Known(lid, r.rev(), print(l), true, r.str("share") ?: "private", g.owner, g.id, data.toString()) }
            }
        }
        if (changes.isNotEmpty()) {
            val answer = client.call("POST", "/api/v1/sync", buildJsonObject {
                put("lastWins", true)
                put("changes", JsonArray(changes))
            }) as JsonObject
            val refused = ArrayList<ConnectProblem>()
            (answer["results"] as? JsonArray)?.forEachIndexed { i, r ->
                after.getOrNull(i)?.invoke(r as JsonObject)
                // why the server didn't keep one (0.20.3): the person can be told, not left guessing
                ConnectProblem.of(r as JsonObject, changes.getOrNull(i)?.get("id")?.jsonPrimitive?.contentOrNull ?: "", CONTACTS, "")?.let { refused.add(it) }
            }
            saveProblems(context, refused)
            save(context, known)
        } else {
            saveProblems(context, emptyList())
        }

        // 2. down: the household's contacts, groups shared with you and their contacts, and contacts added to yours
        val sent = loadSent(context)
        ConnectPull(context, client, PULL).pull(listOf(CONTACTS)) { list ->
            for (ch in list) {
                val d = ch.data
                val k = known[ch.id]
                if (d?.get("kind")?.jsonPrimitive?.contentOrNull == "group" || (ch.deleted && groups[ch.id] != null)) {
                    if (ch.owner == me) continue // your own groups
                    val g = groups[ch.id]
                    if (ch.deleted || d == null) {
                        if (g != null) {
                            groups.remove(ch.id)
                            if (db.getContacts().none { g.local in it.groups }) context.groupsDB.deleteGroupId(g.local)
                        }
                        continue
                    }
                    val name = d["name"]?.jsonPrimitive?.contentOrNull ?: "Group"
                    val title = "$name · " + (if (ch.owner == "household") GROUP else ownerName(client, ch.owner))
                    val local = g?.local ?: localGroup(context, title)
                    if (g != null && g.title != title) context.groupsDB.insertOrUpdate(Group(g.local, title))
                    groups[ch.id] = Mirror(ch.id, local, title, ch.owner, name, Sharing.canEdit(ch.share, ch.owner, me) || (ch.owner == "household" && admin))
                    continue
                }
                if (ch.owner == me && k == null) {
                    if (prefix != null && ch.id.startsWith(prefix)) {
                        theirChangeToYours(context, ch, prefix, sent)
                        continue
                    }
                    // added to one of your shared groups by someone you shared it with: here, in that group
                    val parent = d?.get("group")?.jsonPrimitive?.contentOrNull
                    if (ch.deleted || d == null || prefix == null || parent == null || !parent.startsWith(prefix)) continue
                    val group = localGroup(context, d["groupName"]?.jsonPrimitive?.contentOrNull ?: GROUP)
                    val contact = getEmptyLocalContact().apply { fill(this, d, group) }
                    val localId = context.contactsDB.insertOrUpdate(contact).toInt()
                    known[ch.id] = Known(localId, ch.rev, print(contact.apply { id = localId }), true, ch.share, ch.owner, parent, d.toString())
                    continue
                }
                if (ch.deleted || d == null) {
                    if (k != null) {
                        if (k.local >= 0) db.deleteContactId(k.local)
                        known.remove(ch.id)
                    }
                    continue
                }
                val parent = d["group"]?.jsonPrimitive?.contentOrNull
                val inGroups = ((d["groupIds"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty() + listOfNotNull(parent))
                    .mapNotNull { groups[it] }
                val group = when {
                    inGroups.isNotEmpty() -> inGroups.first().local
                    ch.owner == "household" || d["family"]?.jsonPrimitive?.booleanOrNull == true -> localGroup(context, GROUP)
                    ch.owner == me -> localGroup(context, d["groupName"]?.jsonPrimitive?.contentOrNull ?: GROUP)
                    else -> localGroup(context, "$GROUP · " + ownerName(client, ch.owner))
                }
                val edit = Sharing.canEdit(ch.share, ch.owner, me) || (ch.owner == "household" && admin)
                val existing = k?.local?.takeIf { it >= 0 }?.let { db.getContactWithId(it) }
                val contact = (existing ?: getEmptyLocalContact()).apply { fill(this, d, group) }
                val localId = db.insertOrUpdate(contact).toInt()
                known[ch.id] = Known(localId, ch.rev, print(contact.apply { id = localId }), edit, ch.share, ch.owner, parent ?: inGroups.firstOrNull()?.id, d.toString())
            }
            save(context, known)
            saveGroups(context, groups)
        }
        saveSent(context, sent)
    }

    // ------------------------------------------------------------------ your own private contacts, changed by others

    private fun sentFile(c: Context) = java.io.File(c.filesDir, "plenty_connect_contacts_sent.json")

    private fun loadSent(c: Context): MutableMap<String, String> = try {
        val o = JSONObject(sentFile(c).readText())
        o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
    } catch (_: Exception) {
        HashMap()
    }

    private fun saveSent(c: Context, m: Map<String, String>) {
        try {
            sentFile(c).writeText(JSONObject(m as Map<*, *>).toString())
        } catch (_: Exception) {
        }
    }

    /**
     * After your own contacts go up: what each private one (kept on this phone, not in an account) said, so a change
     * someone you shared its group with makes can come back to it. [records]: the phone's id → what was sent.
     */
    fun sentOwn(context: Context, client: ConnectClient, records: Map<String, JsonObject>) {
        val prefix = client.deviceId?.take(12)?.plus(".") ?: return
        val db = context.contactsDB
        val m = HashMap<String, String>()
        records.keys.mapNotNull { it.toIntOrNull() }.filter { it >= org.fossify.commons.helpers.FIRST_CONTACT_ID }.forEach { id ->
            db.getContactWithId(id)?.let { m[prefix + id] = print(it) }
        }
        saveSent(context, m)
    }

    private fun theirChangeToYours(context: Context, ch: ConnectPull.Change, prefix: String, sent: MutableMap<String, String>) {
        val localId = ch.id.removePrefix(prefix).toIntOrNull() ?: return
        if (localId < org.fossify.commons.helpers.FIRST_CONTACT_ID) return // in an account: changed there, not here
        val db = context.contactsDB
        val l = db.getContactWithId(localId) ?: return
        val was = sent[ch.id] ?: return
        if (print(l) != was) return // changed here since: yours goes up and wins
        if (ch.deleted || ch.data == null) {
            db.deleteContactId(localId)
            sent.remove(ch.id)
            return
        }
        fill(l, ch.data!!, null)
        db.insertOrUpdate(l)
        sent[ch.id] = print(l)
    }

    private fun fill(l: LocalContact, d: JsonObject, group: Long?) {
        val name = d["name"]
        val (first, last) = when (name) {
            is JsonPrimitive -> name.contentOrNull.orEmpty().trim().let { n -> n.substringBeforeLast(' ', n) to (if (' ' in n) n.substringAfterLast(' ') else "") }
            is JsonObject -> (name["given"]?.jsonPrimitive?.contentOrNull.orEmpty()) to (name["family"]?.jsonPrimitive?.contentOrNull.orEmpty())
            else -> "" to ""
        }
        l.firstName = first
        l.surname = last
        fun strings(key: String, field: String) = (d[key] as? JsonArray)?.mapNotNull { e -> (e as? JsonPrimitive)?.contentOrNull ?: (e as? JsonObject)?.get(field)?.jsonPrimitive?.contentOrNull }.orEmpty()
        l.phoneNumbers = ArrayList(strings("phones", "number").map { PhoneNumber(it, android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, "", it.normalizePhoneNumber()) })
        l.emails = ArrayList(strings("emails", "address").map { Email(it, android.provider.ContactsContract.CommonDataKinds.Email.TYPE_HOME, "") })
        l.notes = d["notes"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (group != null && group !in l.groups) l.groups = ArrayList(l.groups + group)
    }

    /** What to send: the server's copy (so what this phone doesn't show, like addresses, is kept) with what changed. */
    private fun dataOf(l: LocalContact, theirs: JsonObject?, family: Boolean) = buildJsonObject {
        theirs?.forEach { (k, v) -> if (k !in setOf("name", "phones", "emails", "notes")) put(k, v) }
        put("name", buildJsonObject {
            put("given", l.firstName)
            put("family", l.surname)
            put("display", listOf(l.firstName, l.surname).filter { it.isNotBlank() }.joinToString(" "))
        })
        put("phones", buildJsonArray { l.phoneNumbers.forEach { add(buildJsonObject { put("type", "mobile"); put("number", it.value) }) } })
        put("emails", buildJsonArray { l.emails.forEach { add(buildJsonObject { put("type", "home"); put("address", it.value) }) } })
        put("notes", l.notes)
        if (family) put("family", true)
    }

    private fun JsonObject.ok() = this["ok"]?.jsonPrimitive?.booleanOrNull == true
    private fun JsonObject.rev() = this["rev"]?.jsonPrimitive?.longOrNull ?: 0
    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull

    /** Left the server: shared contacts stay on this phone as ordinary contacts; nothing is in step any more. */
    fun forget(context: Context, client: ConnectClient) {
        prefs(context).edit().clear().apply()
        sentFile(context).delete()
        ConnectPull(context, client, PULL).reset()
    }
}
