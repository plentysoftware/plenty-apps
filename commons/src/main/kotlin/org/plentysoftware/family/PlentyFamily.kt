package org.plentysoftware.family

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.plentysoftware.PlentyApps
import org.fossify.commons.databases.ContactsDatabase
import org.fossify.commons.interfaces.ContactsDao
import org.fossify.commons.interfaces.GroupsDao
import org.fossify.commons.models.contacts.Group
import org.fossify.commons.models.contacts.LocalContact

/**
 * Plenty Talk, Phone, Messages and Contacts act as one: the contacts kept only in the app ("private" contacts), their
 * groups and the recycle bin live in one of them (the "home": the first of Talk, Contacts, Phone, Messages that's
 * installed), and the others use it through [PlentyFamilyProvider]. So a private contact made in Phone shows in
 * Contacts, a star in one is a star in all, and deleting in one deletes in all and lands in one recycle bin.
 * Contacts in your phone's accounts (Google, DAVx⁵…) are shared by Android itself already.
 *
 * Only apps signed with the Plenty Apps key can reach it (a "signature" permission), and every call checks it.
 */
object PlentyFamily {
    const val PERMISSION = "org.plentysoftware.permission.FAMILY"
    private val ORDER = listOf(PlentyApps.TALK, PlentyApps.CONTACTS, PlentyApps.PHONE, PlentyApps.MESSAGES)

    fun isMember(context: Context) = PlentyApps.id(context.packageName) in ORDER

    @Volatile private var cachedHome: String? = null
    @Volatile private var cachedAt = 0L

    /** The package holding the shared store, or null when that's this app (or this app isn't one of the four). */
    fun remoteHome(context: Context): String? {
        if (!isMember(context)) return null
        val now = System.currentTimeMillis()
        if (now - cachedAt < 30_000) return cachedHome
        val debug = context.packageName.endsWith(".debug")
        val pm = context.packageManager
        val home = ORDER.map { if (debug) "$it.debug" else it }.firstOrNull { pkg ->
            pkg == context.packageName || try {
                pm.getPackageInfo(pkg, 0)
                pm.checkSignatures(pkg, context.packageName) == PackageManager.SIGNATURE_MATCH &&
                    pm.resolveContentProvider("$pkg.family", 0) != null
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
        cachedHome = home?.takeIf { it != context.packageName }
        cachedAt = now
        return cachedHome
    }

    fun forget() {
        cachedAt = 0
    }

    private fun uri(home: String, path: String) = Uri.parse("content://$home.family/$path")
    private val gson = Gson()

    // ---- calling the home app

    internal fun call(context: Context, home: String, method: String, json: String? = null): String? =
        context.contentResolver.call(uri(home, ""), method, json, null)?.getString("json")

    internal fun readStream(context: Context, home: String, path: String): String =
        context.contentResolver.openInputStream(uri(home, path))?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""

    internal fun writeStream(context: Context, home: String, path: String, text: String) {
        context.contentResolver.openOutputStream(uri(home, path), "wt")?.use { it.write(text.toByteArray()) }
    }

    fun contactsDao(context: Context, home: String): ContactsDao = RemoteContactsDao(context.applicationContext, home)
    fun groupsDao(context: Context, home: String): GroupsDao = RemoteGroupsDao(context.applicationContext, home)

    internal fun localContacts(context: Context) = ContactsDatabase.getInstance(context.applicationContext).ContactsDao()
    internal fun localGroups(context: Context) = ContactsDatabase.getInstance(context.applicationContext).GroupsDao()

    internal val contactList = object : TypeToken<List<LocalContact>>() {}.type
    internal val groupList = object : TypeToken<List<Group>>() {}.type
    internal fun toJson(any: Any?): String = gson.toJson(any)
    internal fun <T> fromJson(text: String?, type: java.lang.reflect.Type): T? = if (text.isNullOrEmpty()) null else gson.fromJson(text, type)

    /**
     * When this app isn't the home (say Plenty Contacts was installed after Phone), what it kept itself moves to
     * the home, once, so nothing is left behind. Call from a background thread at start.
     */
    fun moveToHome(context: Context) {
        val home = remoteHome(context) ?: return
        try {
            val local = localContacts(context)
            val contacts = local.getContacts()
            val groups = localGroups(context).getGroups()
            if (groups.isNotEmpty()) {
                val remote = groupsDao(context, home)
                groups.forEach { remote.insertOrUpdate(it) }
                groups.forEach { g -> g.id?.let { localGroups(context).deleteGroupId(it) } }
            }
            if (contacts.isNotEmpty()) {
                val remote = contactsDao(context, home)
                contacts.forEach { c -> remote.insertOrUpdate(c.copy(id = null)) }
                local.deleteContactIds(contacts.mapNotNull { it.id?.toLong() })
            }
            org.plentysoftware.bin.PlentyBin.moveToHome(context, home)
        } catch (_: Exception) {
            // the home app couldn't be reached: try again next time
        }
    }
}

/** The private contacts in the home app, used exactly like the app's own database. */
private class RemoteContactsDao(private val context: Context, private val home: String) : ContactsDao {
    private fun list(method: String, arg: String? = null): List<LocalContact> =
        PlentyFamily.fromJson(PlentyFamily.call(context, home, method, arg), PlentyFamily.contactList) ?: emptyList()

    override fun getContacts(): List<LocalContact> =
        PlentyFamily.fromJson(PlentyFamily.readStream(context, home, "contacts"), PlentyFamily.contactList) ?: emptyList()

    override fun getFavoriteContacts(): List<LocalContact> =
        PlentyFamily.fromJson(PlentyFamily.readStream(context, home, "contacts/starred"), PlentyFamily.contactList) ?: emptyList()

    override fun getContactWithId(id: Int): LocalContact? = list("contact.get", id.toString()).firstOrNull()
    override fun getContactWithNumber(number: String): LocalContact? = list("contact.number", number).firstOrNull()
    override fun updateStarred(isStarred: Int, id: Int) {
        PlentyFamily.call(context, home, "contact.star", "$id:$isStarred")
    }

    override fun updateRingtone(ringtone: String, id: Int) {
        PlentyFamily.call(context, home, "contact.ringtone", PlentyFamily.toJson(listOf(id.toString(), ringtone)))
    }

    override fun insertOrUpdate(contact: LocalContact): Long =
        PlentyFamily.call(context, home, "contact.put", PlentyFamily.toJson(contact))?.toLongOrNull() ?: -1

    override fun deleteContactId(id: Int) {
        PlentyFamily.call(context, home, "contact.delete", id.toString())
    }

    override fun deleteContactIds(ids: List<Long>) {
        PlentyFamily.call(context, home, "contact.delete", ids.joinToString(","))
    }
}

private class RemoteGroupsDao(private val context: Context, private val home: String) : GroupsDao {
    override fun getGroups(): List<Group> =
        PlentyFamily.fromJson(PlentyFamily.call(context, home, "groups"), PlentyFamily.groupList) ?: emptyList()

    override fun insertOrUpdate(group: Group): Long =
        PlentyFamily.call(context, home, "group.put", PlentyFamily.toJson(group))?.toLongOrNull() ?: -1

    override fun deleteGroupId(id: Long) {
        PlentyFamily.call(context, home, "group.delete", id.toString())
    }
}

/**
 * The home app's side: the other three call in here. Each call and file is checked for the Plenty Apps permission
 * (the framework doesn't check call() by itself), and only does what [RemoteContactsDao] and the recycle bin need.
 */
class PlentyFamilyProvider : ContentProvider() {
    override fun onCreate() = true

    private fun check() {
        val c = context ?: throw SecurityException()
        if (Binder.getCallingUid() == android.os.Process.myUid()) return
        if (c.checkCallingPermission(PlentyFamily.PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Only Plenty apps can use this.")
        }
        // and signed with the same key, checked here too (as ConnectFamilyProvider does), not only by the permission
        if (c.packageManager.checkSignatures(Binder.getCallingUid(), android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Only Plenty apps can use this.")
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        check()
        val c = context!!
        val contacts = PlentyFamily.localContacts(c)
        val groups = PlentyFamily.localGroups(c)
        val out: String? = when (method) {
            "contact.get" -> PlentyFamily.toJson(listOfNotNull(arg?.toIntOrNull()?.let { contacts.getContactWithId(it) }))
            "contact.number" -> PlentyFamily.toJson(listOfNotNull(arg?.let { contacts.getContactWithNumber(it) }))
            "contact.star" -> {
                val (id, star) = (arg ?: "").split(':').map { it.toIntOrNull() ?: 0 } + listOf(0, 0)
                contacts.updateStarred(if (star == 1) 1 else 0, id)
                null
            }
            "contact.ringtone" -> {
                val p: List<String>? = PlentyFamily.fromJson(arg, object : TypeToken<List<String>>() {}.type)
                if (p != null && p.size == 2) p[0].toIntOrNull()?.let { contacts.updateRingtone(p[1], it) }
                null
            }
            "contact.put" -> PlentyFamily.fromJson<LocalContact>(arg, LocalContact::class.java)?.let { contacts.insertOrUpdate(it).toString() }
            "contact.delete" -> {
                val ids = (arg ?: "").split(',').mapNotNull { it.trim().toLongOrNull() }
                if (ids.isNotEmpty()) contacts.deleteContactIds(ids)
                null
            }
            "groups" -> PlentyFamily.toJson(groups.getGroups())
            "group.put" -> PlentyFamily.fromJson<Group>(arg, Group::class.java)?.let { groups.insertOrUpdate(it).toString() }
            "group.delete" -> {
                arg?.toLongOrNull()?.let { groups.deleteGroupId(it) }
                null
            }
            else -> throw IllegalArgumentException("Unknown: $method")
        }
        return Bundle().apply { putString("json", out) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        check()
        val c = context!!
        val path = uri.path?.trim('/') ?: ""
        if (mode.startsWith("w")) {
            // the recycle bin, written whole by whichever of the four changed it
            if (path != "bin") throw SecurityException()
            val pipe = ParcelFileDescriptor.createReliablePipe()
            Thread {
                try {
                    ParcelFileDescriptor.AutoCloseInputStream(pipe[0]).use { input ->
                        val text = org.plentysoftware.share.PlentyFiles.readLimited(input, 64L * 1024 * 1024).toString(Charsets.UTF_8)
                        org.plentysoftware.bin.PlentyBin.writeLocalText(c, text)
                    }
                } catch (_: Exception) {
                }
            }.start()
            return pipe[1]
        }
        val text = when (path) {
            "contacts" -> PlentyFamily.toJson(PlentyFamily.localContacts(c).getContacts())
            "contacts/starred" -> PlentyFamily.toJson(PlentyFamily.localContacts(c).getFavoriteContacts())
            "bin" -> org.plentysoftware.bin.PlentyBin.readLocalText(c)
            else -> throw SecurityException()
        }
        val pipe = ParcelFileDescriptor.createReliablePipe()
        Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { it.write(text.toByteArray()) }
            } catch (_: Exception) {
            }
        }.start()
        return pipe[0]
    }

    // not used: everything goes through call() and openFile()
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

}
