package family.plenty

import android.content.Context
import android.net.Uri

/**
 * Which Plenty app is which. Fossify's code checks app IDs like "org.fossify.phone" to decide things
 * (is this the dialer, may it read private contacts); Plenty apps have their own IDs, so those checks
 * come here instead. Fossify's own IDs are still accepted so the shared code behaves the same for them.
 */
object PlentyApps {
    const val TALK = "family.plenty.talk"
    const val PHONE = "family.plenty.phone"
    const val MESSAGES = "family.plenty.messages"
    const val CONTACTS = "family.plenty.contacts"
    const val CALENDAR = "family.plenty.calendar"

    const val NOTES = "family.plenty.notes"
    const val TODO = "family.plenty.todo"
    const val CONNECT = "family.plenty.connect"
    const val CLOCK = "family.plenty.clock"
    const val RECORDER = "family.plenty.recorder"
    const val CALCULATOR = "family.plenty.calculator"
    const val WALLET = "family.plenty.wallet"
    const val MUSIC = "family.plenty.music"
    const val RECIPES = "family.plenty.recipes"

    /** Every Plenty app that syncs with Plenty Connect, in the order the Connect app lists them. */
    val SYNCING = listOf(TALK, PHONE, MESSAGES, CONTACTS, CALENDAR, NOTES, TODO, "family.plenty.maps", CLOCK, RECORDER, WALLET, MUSIC, RECIPES)

    fun id(packageName: String) = packageName.removeSuffix(".debug")

    /** A Plenty app (or a Fossify one, whose code this is): gets the full behaviour, no "modded app" warnings. */
    fun isOurs(packageName: String) = packageName.startsWith("family.plenty.") || packageName.startsWith("org.fossify.")

    /** Apps that can be the phone's default calling app. */
    fun isDialer(packageName: String) = id(packageName) in setOf(TALK, PHONE, "org.fossify.phone", "org.fossify.contacts")

    /** Apps that place and answer calls themselves (have the in-call screen). */
    fun hasCallScreen(packageName: String) = id(packageName) in setOf(TALK, PHONE, "org.fossify.phone")

    /** Apps that write and read text messages themselves. */
    fun hasMessages(packageName: String) = id(packageName) in setOf(TALK, MESSAGES)

    /** Apps that have the contact pages (view, edit, add) themselves. */
    fun hasContactPages(packageName: String) = id(packageName) in setOf(TALK, PHONE, MESSAGES, CONTACTS)

    /** Apps that show contacts saved only inside the app ("private contacts"). */
    fun readsPrivateContacts(packageName: String) =
        id(packageName) in setOf(TALK, PHONE, MESSAGES, CALENDAR, "org.fossify.phone", "org.fossify.messages", "org.fossify.calendar")

    /**
     * Where private contacts are read from: this app's own store when it has one (Plenty Talk keeps them
     * itself), otherwise Plenty Contacts on the same phone.
     */
    fun privateContactsUri(context: Context): Uri {
        val own = "${context.packageName}.contactsprovider"
        val pm = context.packageManager
        val debug = if (context.packageName.endsWith(".debug")) ".debug" else ""
        // this app's own, or the first of Talk, Contacts, Phone, Messages that's installed (they all share one store)
        val authority = if (pm.resolveContentProvider(own, 0) != null) own else
            listOf(TALK, CONTACTS, PHONE, MESSAGES).map { "$it$debug.contactsprovider" }.firstOrNull { pm.resolveContentProvider(it, 0) != null }
                ?: "$CONTACTS$debug.contactsprovider"
        return Uri.parse("content://$authority/contacts")
    }

}
