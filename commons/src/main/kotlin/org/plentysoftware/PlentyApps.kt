package org.plentysoftware

import android.content.Context
import android.net.Uri

/**
 * Which Plenty app is which. Fossify's code checks app IDs like "org.fossify.phone" to decide things
 * (is this the dialer, may it read private contacts); Plenty apps have their own IDs, so those checks
 * come here instead. Fossify's own IDs are still accepted so the shared code behaves the same for them.
 */
object PlentyApps {
    const val TALK = "org.plentysoftware.talk"
    const val PHONE = "org.plentysoftware.phone"
    const val MESSAGES = "org.plentysoftware.messages"
    const val CONTACTS = "org.plentysoftware.contacts"
    const val CALENDAR = "org.plentysoftware.calendar"

    const val NOTES = "org.plentysoftware.notes"
    const val TODO = "org.plentysoftware.todo"
    const val CONNECT = "org.plentysoftware.connect"
    const val CLOCK = "org.plentysoftware.clock"
    const val RECORDER = "org.plentysoftware.recorder"
    const val CALCULATOR = "org.plentysoftware.calculator"
    const val WALLET = "org.plentysoftware.wallet"
    const val MUSIC = "org.plentysoftware.music"
    const val RECIPES = "org.plentysoftware.recipes"
    const val FILES = "org.plentysoftware.files"
    const val MAPS = "org.plentysoftware.maps"
    const val WARRANTY = "org.plentysoftware.warranty"
    const val GALLERY = "org.plentysoftware.gallery"
    const val PLANTS = "org.plentysoftware.plants"
    /** Plenty Budget: Plenty Connect keeps accounts, entries, plans, bills, goals and the items read off receipts (the `budget` collection), never a receipt photo. */
    const val BUDGET = "org.plentysoftware.budget"
    /** Plenty Mail: Plenty Connect keeps a locked backup of its settings (never mail, never passwords). */
    const val MAIL = "org.plentysoftware.mail"
    /** Plenty Weather: Plenty Connect keeps your places and settings (the `weather` collection), never the weather. */
    const val WEATHER = "org.plentysoftware.weather"
    /** Plenty Price Tracker: Plenty Connect keeps what you watch, its price history and settings. Its phones look prices up, never the server. */
    const val PRICE_TRACKER = "org.plentysoftware.pricetracker"
    /**
     * Restock (its own brand, signed with its own key): joins Plenty Connect with the family and syncs with the Restock
     * inside it. Trusted through [org.plentysoftware.connect.ConnectTrust]. Not a Plenty Apps family member anywhere
     * else (no private contacts, no calendar bridge, not on the apps website).
     */
    const val RESTOCK = "org.plentysoftware.restock"

    /** Every Plenty app that syncs with Plenty Connect, in the order the Connect app lists them. */
    val SYNCING = listOf(TALK, PHONE, MESSAGES, CONTACTS, CALENDAR, NOTES, TODO, RESTOCK, BUDGET, MAPS, CLOCK, RECORDER, WALLET, MUSIC, RECIPES, FILES, WARRANTY, GALLERY, PLANTS, MAIL, WEATHER, PRICE_TRACKER)

    fun id(packageName: String) = packageName.removeSuffix(".debug")

    /** A Plenty app (or a Fossify one, whose code this is): gets the full behaviour, no "modded app" warnings. */
    fun isOurs(packageName: String) = packageName.startsWith("org.plentysoftware.") || packageName.startsWith("org.fossify.")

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
