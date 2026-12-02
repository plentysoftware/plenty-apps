package family.plenty.connect

import android.content.Context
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

/**
 * Family contacts: the household's contacts (made on the Plenty Connect web page, or by an admin), kept on every
 * phone they're shared with as private contacts in a "Family" group, in Plenty Talk and Plenty Contacts.
 *
 * Change one here (if it's shared "can change", or you're an admin) and the change goes back to the server, and
 * from there to everyone; the last change wins. Delete one and it goes from everyone (if you can). One shared
 * view only can be seen and called here, and a change made to it anyway is put back to the server's copy.
 *
 * Call [sync] from a background thread.
 */
object FamilyContacts {
    const val CONTACTS = "contacts"
    private const val PREFS = "plenty_family_contacts"
    private const val MAP = "map"
    private const val GROUP = "Family"

    /** record id → { local id, rev, fingerprint, can change } */
    private class Known(val local: Int, val rev: Long, val print: String, val edit: Boolean, val share: String)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(c: Context): MutableMap<String, Known> {
        val o = try {
            JSONObject(prefs(c).getString(MAP, "{}")!!)
        } catch (_: Exception) {
            JSONObject()
        }
        return o.keys().asSequence().associateWith { k ->
            val v = o.getJSONObject(k)
            Known(v.optInt("l"), v.optLong("r"), v.optString("p"), v.optBoolean("e"), v.optString("s", "household:view"))
        }.toMutableMap()
    }

    private fun save(c: Context, m: Map<String, Known>) {
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONObject().put("l", v.local).put("r", v.rev).put("p", v.print).put("e", v.edit).put("s", v.share)) }
        prefs(c).edit().putString(MAP, o.toString()).apply()
    }

    /** This phone's private contacts that are family contacts (not sent again as your own). */
    fun localIds(c: Context): Set<Int> = load(c).values.map { it.local }.filter { it >= 0 }.toSet()

    /** Is this private contact a family contact you can't change (shared view only)? */
    fun viewOnly(c: Context, localId: Int) = load(c).values.any { it.local == localId && !it.edit }

    private fun print(l: LocalContact) = listOf(l.firstName, l.surname, l.phoneNumbers.joinToString { it.value }, l.emails.joinToString { it.value }, l.notes).joinToString("\u0000").hashCode().toString()

    private fun familyGroup(c: Context): Long {
        c.groupsDB.getGroups().firstOrNull { it.title == GROUP }?.id?.let { return it }
        return c.groupsDB.insertOrUpdate(Group(null, GROUP))
    }

    fun sync(context: Context, client: ConnectClient) {
        val me = client.personId
        val admin = try {
            ((client.hello()["you"] as? JsonObject)?.get("person") as? JsonObject)?.get("admin")?.jsonPrimitive?.booleanOrNull == true
        } catch (_: Exception) {
            prefs(context).getBoolean("admin", false)
        }
        prefs(context).edit().putBoolean("admin", admin).apply()
        val known = load(context)
        val db = context.contactsDB

        // 1. up: family contacts changed or deleted here (that you can change)
        val changes = ArrayList<JsonObject>()
        val after = ArrayList<(JsonObject) -> Unit>()
        for ((id, k) in known.toList()) {
            val local = db.getContactWithId(k.local)
            if (local == null) {
                if (k.edit) {
                    changes.add(buildJsonObject { put("c", CONTACTS); put("id", id); put("base", k.rev); put("deleted", true) })
                    after.add { r -> if (r.ok()) known.remove(id) else known[id] = Known(-1, 0, "", k.edit, k.share) }
                }
                continue
            }
            if (print(local) == k.print) continue
            if (!k.edit) {
                // view only: back to the server's copy below
                known[id] = Known(k.local, 0, "", false, k.share)
                ConnectPull(context, client, "family-contacts").reset()
                continue
            }
            changes.add(buildJsonObject {
                put("c", CONTACTS)
                put("id", id)
                put("base", k.rev)
                put("owner", "household")
                put("data", dataOf(local))
            })
            after.add { r -> if (r.ok()) known[id] = Known(k.local, r.rev(), print(local), k.edit, k.share) }
        }
        if (changes.isNotEmpty()) {
            val answer = client.call("POST", "/api/v1/sync", buildJsonObject {
                put("lastWins", true)
                put("changes", JsonArray(changes))
            }) as JsonObject
            (answer["results"] as? JsonArray)?.forEachIndexed { i, r -> after.getOrNull(i)?.invoke(r as JsonObject) }
            save(context, known)
        }

        // 2. down: the household's contacts (not people's own: those are on their own phones)
        val group = familyGroup(context)
        ConnectPull(context, client, "family-contacts").pull(listOf(CONTACTS)) { list ->
            for (ch in list) {
                if (ch.owner == me && known[ch.id] == null) continue
                val d = ch.data
                val isFamily = d?.get("family")?.jsonPrimitive?.booleanOrNull == true || ch.owner == "household"
                val k = known[ch.id]
                if (ch.deleted || d == null || !isFamily) {
                    if (k != null) {
                        if (k.local >= 0) db.deleteContactId(k.local)
                        known.remove(ch.id)
                    }
                    continue
                }
                val edit = !ch.share.endsWith(":view") || (ch.owner == "household" && admin)
                val existing = k?.local?.takeIf { it >= 0 }?.let { db.getContactWithId(it) }
                val contact = (existing ?: getEmptyLocalContact()).apply { fill(this, d, group) }
                val localId = db.insertOrUpdate(contact).toInt()
                known[ch.id] = Known(localId, ch.rev, print(contact.apply { id = localId }), edit, ch.share)
            }
            save(context, known)
        }
    }

    private fun fill(l: LocalContact, d: JsonObject, group: Long) {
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
        if (group !in l.groups) l.groups = ArrayList(l.groups + group)
    }

    private fun dataOf(l: LocalContact) = buildJsonObject {
        put("name", listOf(l.firstName, l.surname).filter { it.isNotBlank() }.joinToString(" "))
        put("phones", buildJsonArray { l.phoneNumbers.forEach { add(JsonPrimitive(it.value)) } })
        put("emails", buildJsonArray { l.emails.forEach { add(JsonPrimitive(it.value)) } })
        put("notes", l.notes)
        put("family", true)
    }

    private fun JsonObject.ok() = this["ok"]?.jsonPrimitive?.booleanOrNull == true
    private fun JsonObject.rev() = this["rev"]?.jsonPrimitive?.longOrNull ?: 0

    /** Left the server: family contacts stay on this phone as ordinary contacts; nothing is in step any more. */
    fun forget(context: Context, client: ConnectClient) {
        prefs(context).edit().clear().apply()
        ConnectPull(context, client, "family-contacts").reset()
    }
}
