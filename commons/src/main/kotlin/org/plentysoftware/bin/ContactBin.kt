package org.plentysoftware.bin

import android.content.Context
import com.google.gson.Gson
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.models.contacts.Contact

/**
 * Deleted contacts go to the recycle bin with everything about them (names, numbers, emails, addresses, dates,
 * notes, groups, the account they were in, their photo), and come back into the same account.
 */
object ContactBin {
    const val KIND = "contact"

    /** Call on a background thread before deleting. Loads each contact in full first. */
    fun keep(context: Context, contacts: List<Contact>) {
        val helper = ContactsHelper(context)
        contacts.forEach { c ->
            try {
                val full = helper.getContactWithId(c.id, c.isPrivate()) ?: c
                val photo = photoOf(context, full)
                val o = com.google.gson.JsonParser.parseString(Gson().toJson(full.copy(photo = null, photoUri = "", thumbnailUri = ""))).asJsonObject
                if (photo != null) o.addProperty(PHOTO, android.util.Base64.encodeToString(photo, android.util.Base64.NO_WRAP))
                val data = o.toString()
                PlentyBin.put(context, KIND, full.getNameToDisplay(), full.phoneNumbers.firstOrNull()?.value ?: full.emails.firstOrNull()?.value ?: "", data)
            } catch (_: Exception) {
            }
        }
    }

    private const val PHOTO = "plentyPhoto"
    private const val MAX_PHOTO = 2 * 1024 * 1024

    /** The contact's photo as it is now (full size if there is one), before it's deleted with the contact. */
    private fun photoOf(context: Context, c: Contact): ByteArray? {
        val uri = c.photoUri.ifEmpty { c.thumbnailUri }.ifEmpty { null } ?: return null
        return try {
            context.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { org.plentysoftware.share.PlentyFiles.readLimited(it, MAX_PHOTO.toLong()) }
        } catch (_: Exception) {
            null
        }
    }

    fun restore(context: Context, e: PlentyBin.Entry): Boolean {
        val o = com.google.gson.JsonParser.parseString(e.data).asJsonObject
        val photo = o.remove(PHOTO)?.asString?.let { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }
        val read = Gson().fromJson(o, Contact::class.java) ?: return false
        // the photo goes back in from a file only this app can read, deleted straight after
        val file = photo?.let { java.io.File(context.cacheDir, "bin-photo-${System.nanoTime()}.jpg").apply { writeBytes(it) } }
        try {
            // copy() runs the constructor again, so the worked-out fields (name, birthdays) are filled in
            val contact = read.copy(id = 0, contactId = 0, photo = null, photoUri = file?.let { android.net.Uri.fromFile(it).toString() } ?: "", thumbnailUri = "")
            return ContactsHelper(context).insertContact(contact)
        } finally {
            file?.delete()
        }
    }
}
