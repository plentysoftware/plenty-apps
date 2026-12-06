package org.plentysoftware.sync

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.plentysoftware.connect.ConnectFamily

/**
 * Pair once for the whole phone, like Plenty Connect's join once. A pairing made in one Plenty app is offered to the
 * other Plenty apps on the phone: each asks the others through a small door ([PlentyPairProvider]) that only apps
 * signed with the Plenty key can use (the "signature" permission SHARE_PAIR, and the door checks the caller's
 * signature again). Each app still chooses whether to use it, and uses its own key made from the pairing's root key
 * (HKDF(root, "app:<app>")), so a phone paired for Notes can't read Wallet unless Wallet takes the pairing too.
 */
object PairFamily {
    const val PERMISSION = "org.plentysoftware.permission.SHARE_PAIR"
    private val json = Json { ignoreUnknownKeys = true }

    /** A pairing another Plenty app on this phone has, that this app could use. */
    class Offer(val id: String, val name: String, val root: ByteArray, val side: Int, val created: Long, val fromPkg: String, val fromApp: String)

    private fun ask(context: Context, pkg: String, method: String, arg: String? = null): Bundle? = try {
        context.contentResolver.call(Uri.parse("content://$pkg.plentypair"), method, arg, null)
    } catch (_: Exception) {
        null // an older version without the door, or not there any more
    }

    /** The pairings other Plenty apps here have and this app doesn't. Call from a background thread. */
    fun offers(context: Context): List<Offer> {
        val mine = (SyncStore.pairs(context) + SyncStore.unpaired(context)).map { it.id }.toSet()
        val out = LinkedHashMap<String, Offer>()
        for (pkg in ConnectFamily.others(context)) {
            val list = ask(context, pkg, "pairs")?.getString("pairs") ?: continue
            val arr = try {
                json.parseToJsonElement(list) as? JsonArray
            } catch (_: Exception) {
                null
            } ?: continue
            arr.forEach { e ->
                val o = e as? JsonObject ?: return@forEach
                val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
                val root = (o["root"] as? JsonPrimitive)?.contentOrNull?.let { SyncCrypto.unb64u(it) }?.takeIf { it.size == 32 } ?: return@forEach
                // the id is made from the root: a pairing that doesn't match its id isn't taken
                if (SyncCrypto.pairId(root) != id || id in mine || id in out) return@forEach
                out[id] = Offer(
                    id, (o["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(60), root,
                    ((o["side"] as? JsonPrimitive)?.longOrNull ?: 0L).toInt().coerceIn(0, 1),
                    (o["created"] as? JsonPrimitive)?.longOrNull ?: 0L, pkg, ConnectFamily.appName(context, pkg),
                )
            }
        }
        return out.values.toList()
    }

    /** Uses another app's pairing in this one. The other phone's app needs to take it too (on its own Pair page). */
    fun use(context: Context, offer: Offer) {
        SyncStore.addPair(context, SyncStore.Paired(offer.id, "", offer.name, offer.root, System.currentTimeMillis(), null, offer.side))
        PlentySyncWorker.schedule(context)
    }

    /** Which other Plenty apps here use the pairing [id]. Call from a background thread. */
    fun usedBy(context: Context, id: String): List<String> = ConnectFamily.others(context).filter { pkg ->
        ask(context, pkg, "has", id)?.getBoolean("has") == true
    }

    /** Unpairs [id] in every other Plenty app here too (each tells the other phone at the next contact). */
    fun unpairEverywhere(context: Context, id: String) {
        for (pkg in ConnectFamily.others(context)) ask(context, pkg, "unpair", id)
    }

    internal fun pairsJson(context: Context): String = JsonArray(SyncStore.pairs(context).map { p ->
        buildJsonObject {
            put("id", p.id)
            put("name", p.name)
            put("root", SyncCrypto.b64u(p.root))
            put("side", p.side)
            put("created", p.created)
        }
    }).toString()
}

/** The door other Plenty apps use to see and remove this app's pairings (see [PairFamily]). Plenty-signed apps only. */
class PlentyPairProvider : ContentProvider() {
    override fun onCreate() = true

    private fun trusted(): Boolean {
        val ctx = context ?: return false
        if (ctx.checkCallingPermission(PairFamily.PERMISSION) != PackageManager.PERMISSION_GRANTED) return false
        val caller = callingPackage ?: return false
        if (!caller.startsWith("org.plentysoftware.")) return false
        if (caller.endsWith(".debug") != ctx.packageName.endsWith(".debug")) return false
        return ctx.packageManager.checkSignatures(caller, ctx.packageName) == PackageManager.SIGNATURE_MATCH
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!trusted()) return null
        val ctx = context ?: return null
        val token = Binder.clearCallingIdentity()
        try {
            return when (method) {
                "pairs" -> Bundle().apply { putString("pairs", PairFamily.pairsJson(ctx)) }
                "has" -> Bundle().apply { putBoolean("has", arg != null && SyncStore.pairs(ctx).any { it.id == arg }) }
                "unpair" -> Bundle().apply {
                    val gone = arg?.let { SyncStore.removePair(ctx, it) }
                    if (gone != null) {
                        try {
                            val l = SyncStore.ledger(ctx)
                            l.forget("p:${gone.id}")
                            SyncStore.saveLedger(ctx, l)
                        } catch (_: Exception) {
                        }
                        PlentySyncWorker.schedule(ctx)
                    }
                    putBoolean("ok", gone != null)
                }
                else -> null
            }
        } catch (_: Exception) {
            return null
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
}
