package family.plenty.bin

import android.content.Context
import com.google.gson.Gson
import org.fossify.commons.helpers.ContactsHelper
import org.fossify.commons.models.contacts.Contact

/**
 * Deleted contacts go to the recycle bin with everything about them (names, numbers, emails, addresses, dates,
 * notes, groups, the account they were in), and come back into the same account. Photos aren't kept.
 */
object ContactBin {
    const val KIND = "contact"

    /** Call on a background thread before deleting. Loads each contact in full first. */
    fun keep(context: Context, contacts: List<Contact>) {
        val helper = ContactsHelper(context)
        contacts.forEach { c ->
            try {
                val full = helper.getContactWithId(c.id, c.isPrivate()) ?: c
                val data = Gson().toJson(full.copy(photo = null, photoUri = "", thumbnailUri = ""))
                PlentyBin.put(context, KIND, full.getNameToDisplay(), full.phoneNumbers.firstOrNull()?.value ?: full.emails.firstOrNull()?.value ?: "", data)
            } catch (_: Exception) {
            }
        }
    }

    fun restore(context: Context, e: PlentyBin.Entry): Boolean {
        val read = Gson().fromJson(e.data, Contact::class.java) ?: return false
        // copy() runs the constructor again, so the worked-out fields (name, birthdays) are filled in
        val contact = read.copy(id = 0, contactId = 0, photo = null)
        return ContactsHelper(context).insertContact(contact)
    }
}
