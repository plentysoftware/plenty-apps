package org.plentysoftware.connect

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import org.plentysoftware.PlentyApps

/**
 * Join once for the whole phone. Every Plenty app has a small, private door ([ConnectFamilyProvider]) that only
 * other apps signed with the same key can use (Android checks the "signature" permission, and the door checks the
 * caller's signature again). Through it an app can ask another:
 *
 *  - "status": are you joined, to which server, as whom, and what's this phone called there?
 *  - "code": you're joined: ask the server for a one-time code for me (the asking app only), so I join as the same
 *    person without scanning. This is how an app installed later says "Welcome back, Declan".
 *  - "join": here's a one-time code: join with it (the first app joining hands codes to the others it ticked).
 *  - "leave": the whole phone left the server: forget it.
 *  - "interval": how often to sync in the background (the same for every Plenty app on the phone).
 *  - "sync" (0.22): sync now. "resync" (0.22): fetch everything for this app again and send everything it has,
 *    matched by id so nothing doubles; nothing is deleted. Both answer straight away with "ok" (the sync runs on)
 *    or "problem" in plain words. "status" lists them under "can", so an older app's page hides those buttons.
 *
 * Restock has its own signing key: [ConnectTrust] lets it in by name and pinned key, both ways.
 *
 * Call these from a background thread: "code" and "join" talk to the server.
 */
object ConnectFamily {
    class Status(
        val pkg: String, val joined: Boolean, val serverId: String?, val house: String?, val person: String?, val deviceName: String?,
        /** 0.22: when it last synced (0: never, or an app too old to say), its last problem, and the methods it has. */
        val lastSync: Long = 0, val problem: String? = null, val can: Set<String> = emptySet(),
    )

    /** 0.22: the door methods an app's page offers as buttons. */
    const val SYNC = "sync"
    const val RESYNC = "resync"

    private fun suffix(context: Context) = if (context.packageName.endsWith(".debug")) ".debug" else ""

    /** The other Plenty apps on this phone that sync (and the Plenty Connect app) that this app trusts ([ConnectTrust]). */
    fun others(context: Context): List<String> {
        val pm = context.packageManager
        val debug = suffix(context)
        return (PlentyApps.SYNCING + PlentyApps.CONNECT).map { it + debug }.filter { pkg ->
            pkg != context.packageName && try {
                pm.getPackageInfo(pkg, 0)
                ConnectTrust.trusts(context, pkg)
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    private fun ask(context: Context, pkg: String, method: String, arg: String? = null, extras: Bundle? = null): Bundle? = try {
        context.contentResolver.call(Uri.parse("content://$pkg.plentyconnect"), method, arg, extras)
    } catch (_: Exception) {
        null // an older version without the door, or it isn't there any more
    }

    fun status(context: Context, pkg: String): Status? = ask(context, pkg, "status")?.let {
        Status(
            pkg, it.getBoolean("joined"), it.getString("server"), it.getString("house"), it.getString("person"), it.getString("device"),
            lastSync = it.getLong("lastSync", 0), problem = it.getString("problem"), can = it.getStringArrayList("can")?.toSet().orEmpty(),
        )
    }

    /** 0.22: asks [pkg] to sync now ([SYNC]) or resync ([RESYNC]). Null when it started, or what went wrong in words. */
    fun syncThrough(context: Context, pkg: String, method: String): String? {
        val b = ask(context, pkg, method) ?: return "This app needs updating first."
        return if (b.getBoolean("ok")) null else b.getString("problem") ?: "That didn't work. Try again in a moment."
    }

    /** 0.22: hands [pkg] a one-time [link] to join with, through its door. Null when it joined (or already was). */
    fun joinThroughDoor(context: Context, pkg: String, link: String, device: String, interval: Int): String? {
        val b = ask(context, pkg, "join", null, Bundle().apply {
            putString("link", link)
            putString("device", device)
            putInt("interval", interval)
            putString("group", Connect.group(context))
        }) ?: return "This app needs updating first."
        return if (b.getBoolean("ok")) null else b.getString("problem") ?: "Couldn't join."
    }

    /** Another Plenty app on this phone that's joined, to join through ("Welcome back"). Null if none is. */
    fun joinedHere(context: Context): Status? = others(context).firstNotNullOfOrNull { pkg -> status(context, pkg)?.takeIf { it.joined } }

    /** Asks [from] (joined) for a one-time code for this app. Returns the join link, or throws with what went wrong. */
    fun codeFrom(context: Context, from: String): String {
        val b = ask(context, from, "code") ?: throw ConnectClient.ConnectException("family", "Couldn't ask the other Plenty app. Update it, or scan the QR code instead.")
        return b.getString("link") ?: throw ConnectClient.ConnectException("family", b.getString("problem") ?: "Couldn't get a code. Scan the QR code instead.")
    }

    /** Joins this app through another one that's joined (no QR code). */
    fun joinThrough(context: Context, from: Status): ConnectClient {
        val link = ConnectProtocol.parseJoinLink(codeFrom(context, from.pkg)) ?: throw ConnectClient.ConnectException("bad-link", "That code didn't work. Scan the QR code instead.")
        val client = Connect.client(context)
        client.join(link, from.deviceName ?: Connect.deviceName(), null)
        Connect.setLastSync(context, 0)
        ConnectSync.schedule(context)
        return client
    }

    /**
     * This app just joined: join [pkgs] too, each with its own one-time code, as the same person. Returns, for each,
     * null when it joined (or already was) or what went wrong.
     */
    fun joinOthers(context: Context, client: ConnectClient, pkgs: List<String>): Map<String, String?> {
        if (pkgs.isEmpty()) return emptyMap()
        val codes = try {
            client.joinCodes(pkgs.map { PlentyApps.id(it) })
        } catch (e: Exception) {
            return pkgs.associateWith { e.message ?: "failed" }
        }
        return pkgs.associateWith { pkg ->
            val link = codes[PlentyApps.id(pkg)] ?: return@associateWith "no code"
            val b = ask(context, pkg, "join", null, Bundle().apply {
                putString("link", link)
                putString("device", client.deviceName ?: Connect.deviceName())
                putInt("interval", Connect.syncMinutes(context))
                putString("group", Connect.group(context))
            })
            when {
                b == null -> "This app needs updating first."
                b.getBoolean("ok") -> null
                else -> b.getString("problem") ?: "failed"
            }
        }
    }

    /** Every Plenty app on this phone leaves (the server has already been told, by [ConnectClient.leave] with all). */
    fun leaveAll(context: Context, serverId: String?) {
        for (pkg in others(context)) {
            val st = status(context, pkg) ?: continue
            if (st.joined && (serverId == null || st.serverId == serverId)) ask(context, pkg, "leave")
        }
    }

    fun spreadInterval(context: Context, minutes: Int) {
        for (pkg in others(context)) ask(context, pkg, "interval", minutes.toString())
    }

    /** What an app sends, in words, for the join screen's tick list. */
    fun whatItSyncs(context: Context, pkg: String): String {
        val id = when (PlentyApps.id(pkg)) {
            PlentyApps.TALK -> org.fossify.commons.R.string.plenty_connect_syncs_talk
            PlentyApps.PHONE -> org.fossify.commons.R.string.plenty_connect_syncs_phone
            PlentyApps.MESSAGES -> org.fossify.commons.R.string.plenty_connect_syncs_messages
            PlentyApps.CONTACTS -> org.fossify.commons.R.string.plenty_connect_syncs_contacts
            PlentyApps.CALENDAR -> org.fossify.commons.R.string.plenty_connect_syncs_calendar
            PlentyApps.NOTES -> org.fossify.commons.R.string.plenty_connect_syncs_notes
            PlentyApps.TODO -> org.fossify.commons.R.string.plenty_connect_syncs_todo
            PlentyApps.CONNECT -> org.fossify.commons.R.string.plenty_connect_syncs_connect
            PlentyApps.CLOCK -> org.fossify.commons.R.string.plenty_connect_syncs_clock
            PlentyApps.RECORDER -> org.fossify.commons.R.string.plenty_connect_syncs_recorder
            PlentyApps.WALLET -> org.fossify.commons.R.string.plenty_connect_syncs_wallet
            PlentyApps.MUSIC -> org.fossify.commons.R.string.plenty_connect_syncs_music
            PlentyApps.RECIPES -> org.fossify.commons.R.string.plenty_connect_syncs_recipes
            PlentyApps.FILES -> org.fossify.commons.R.string.plenty_connect_syncs_files
            PlentyApps.WARRANTY -> org.fossify.commons.R.string.plenty_connect_syncs_warranty
            PlentyApps.GALLERY -> org.fossify.commons.R.string.plenty_connect_syncs_gallery
            PlentyApps.PLANTS -> org.fossify.commons.R.string.plenty_connect_syncs_plants
            PlentyApps.MAIL -> org.fossify.commons.R.string.plenty_connect_syncs_mail
            PlentyApps.WEATHER -> org.fossify.commons.R.string.plenty_connect_syncs_weather
            PlentyApps.PRICE_TRACKER -> org.fossify.commons.R.string.plenty_connect_syncs_pricetracker
            PlentyApps.BUDGET -> org.fossify.commons.R.string.plenty_connect_syncs_budget
            PlentyApps.RESTOCK -> org.fossify.commons.R.string.plenty_connect_syncs_restock
            else -> org.fossify.commons.R.string.plenty_connect_syncs_maps
        }
        return context.getString(id)
    }

    fun appName(context: Context, pkg: String): String = try {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
}

/** The door other Plenty apps use (see [ConnectFamily]). Only apps [ConnectTrust] trusts get in. */
class ConnectFamilyProvider : ContentProvider() {
    override fun onCreate() = true

    /**
     * The caller's package, if it may use the door. 0.22: the provider no longer needs the "signature" permission
     * (Restock can't hold it: its key is its own), so this is the whole check: a Plenty app signed with this app's
     * key, or a pinned one ([ConnectTrust]). The caller's package is Android's own (checked against its uid).
     */
    private fun trusted(): String? {
        val ctx = context ?: return null
        val caller = callingPackage ?: return null
        val uid = Binder.getCallingUid()
        if (ctx.packageManager.getPackagesForUid(uid)?.contains(caller) != true) return null
        return if (ConnectTrust.trusts(ctx, caller)) caller else null
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val caller = trusted() ?: return null
        val ctx = context!!
        val id = Binder.clearCallingIdentity()
        try {
            val client = Connect.client(ctx)
            return when (method) {
                "status" -> Bundle().apply {
                    putBoolean("joined", client.isJoined)
                    putString("server", client.serverId)
                    putString("house", client.serverName)
                    putString("person", client.personName)
                    putString("device", client.deviceName)
                    // 0.22: for the Plenty Connect app's page for this app
                    putLong("lastSync", Connect.lastSync(ctx))
                    putString("problem", Connect.lastProblem(ctx))
                    putStringArrayList("can", if (ConnectSync.canSyncNow) arrayListOf(ConnectFamily.SYNC, ConnectFamily.RESYNC) else arrayListOf())
                    // 0.22: this phone's group, so an app with another signing key (Restock) shows on the server as
                    // the same phone as the Plenty apps (its own Android ID differs)
                    putString("group", Connect.group(ctx))
                }

                ConnectFamily.SYNC, ConnectFamily.RESYNC -> Bundle().apply {
                    when {
                        !client.isJoined -> putString("problem", "This app isn't on Plenty Connect.")
                        !ConnectSync.canSyncNow -> putString("problem", "This app can't sync from here. Open it and sync from its settings.")
                        else -> {
                            if (method == ConnectFamily.RESYNC) resync(ctx)
                            ConnectSync.syncNow(ctx) { problem -> Connect.setLastProblem(ctx, problem) }
                            putBoolean("ok", true)
                        }
                    }
                }

                "code" -> Bundle().apply {
                    if (!client.isJoined) putString("problem", "not joined")
                    else try {
                        val app = PlentyApps.id(caller)
                        val link = client.joinCodes(listOf(app))[app]
                        if (link != null) putString("link", link) else putString("problem", "The server didn't give a code.")
                    } catch (e: Exception) {
                        putString("problem", e.message ?: "failed")
                    }
                }

                "join" -> Bundle().apply {
                    if (client.isJoined) {
                        putBoolean("ok", true)
                        putBoolean("already", true)
                        return@apply
                    }
                    val link = extras?.getString("link")?.let { ConnectProtocol.parseJoinLink(it) }
                    if (link == null) {
                        putString("problem", "bad link")
                        return@apply
                    }
                    try {
                        client.join(link, extras.getString("device")?.take(60) ?: Connect.deviceName(), null)
                        Connect.setLastSync(ctx, 0)
                        extras.getInt("interval", 0).takeIf { it in Connect.INTERVALS }?.let { Connect.setSyncMinutes(ctx, it) }
                        ConnectSync.schedule(ctx)
                        ConnectSync.soon(ctx, 2)
                        putBoolean("ok", true)
                    } catch (e: Exception) {
                        putString("problem", e.message ?: "failed")
                    }
                }

                "leave" -> {
                    if (client.isJoined) forget(ctx, client)
                    Bundle().apply { putBoolean("ok", true) }
                }

                "interval" -> {
                    arg?.toIntOrNull()?.let { ConnectSync.setInterval(ctx, it, spread = false) }
                    Bundle().apply { putBoolean("ok", true) }
                }

                else -> null
            }
        } finally {
            Binder.restoreCallingIdentity(id)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val PERMISSION = "org.plentysoftware.permission.FAMILY"

        /**
         * 0.22: a forced resync. The next sync fetches everything for this app from the server again and sends
         * everything this phone has. Records keep their ids and the server's revisions, so nothing doubles, and
         * nothing is deleted on either side.
         */
        fun resync(context: Context) {
            ConnectPull.resetAll(context)
            ConnectPush(context, null).resendAll()
        }

        /** Forgets the server on this phone (it already knows this app left). */
        fun forget(context: Context, client: ConnectClient) {
            try {
                client.leave()
            } catch (_: Exception) {
            }
            ConnectPush(context, client).forget()
            ConnectRestore.reset(context)
            ConnectSettingsCopy.forget(context)
            Connect.setLastSync(context, 0)
            Connect.setLastProblem(context, null)
            ConnectSync.schedule(context)
            Connect.onLeft?.invoke(context)
        }
    }
}
