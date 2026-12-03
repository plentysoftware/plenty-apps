package org.plentysoftware.share

import org.fossify.commons.models.contacts.Contact

/**
 * A contact as a small vCard 3.0 (names, numbers, emails, work, address, birthday, website, notes, no photo): what a
 * QR code holds when sharing a contact. Any phone's camera offers to save it.
 */
object PlentyVCard {
    private fun esc(v: String) = v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

    fun compact(contact: Contact) = buildString {
        append("BEGIN:VCARD\nVERSION:3.0\n")
        append("N:${esc(contact.surname)};${esc(contact.firstName)};${esc(contact.middleName)};${esc(contact.prefix)};${esc(contact.suffix)}\n")
        append("FN:${esc(contact.getNameToDisplay())}\n")
        if (contact.nickname.isNotEmpty()) append("NICKNAME:${esc(contact.nickname)}\n")
        contact.phoneNumbers.forEach { append("TEL:${it.value}\n") }
        contact.emails.forEach { append("EMAIL:${it.value}\n") }
        if (contact.organization.company.isNotEmpty() || contact.organization.jobPosition.isNotEmpty()) {
            append("ORG:${esc(contact.organization.company)}\n")
            if (contact.organization.jobPosition.isNotEmpty()) append("TITLE:${esc(contact.organization.jobPosition)}\n")
        }
        contact.addresses.forEach { append("ADR:;;${esc(it.value)};;;;\n") }
        contact.events.firstOrNull { it.type == android.provider.ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY }?.value?.let { append("BDAY:$it\n") }
        contact.websites.forEach { append("URL:$it\n") }
        if (contact.notes.isNotEmpty()) append("NOTE:${esc(contact.notes)}\n")
        append("END:VCARD")
    }
}
