package org.plentysoftware.connect

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Why the server didn't keep one record a phone sent ([ConnectPush.Result.problems]), so an app can say what went
 * wrong instead of only "3 couldn't be sent". [code] is the server's: "private-only" (it can only be yours, like Mail's
 * settings backup), "too-big", "full" (your storage on the server is full), "taken" (that name belongs to someone
 * else's record), "view-only", "not-owner", "bad", "no-data", or another the server adds later. [message] is the
 * server's own words when it gave some.
 *
 * Plain Kotlin (no Android), so it's tested on its own (ConnectProblemTest).
 */
data class ConnectProblem(
    /** The record's collection ("notes"). */
    val collection: String,
    /** The record's id on the server ("<this phone's id>.<the app's own id>"). */
    val id: String,
    /** The app's own id for it (the server id without this phone's part), as the app passed it to push. */
    val localId: String,
    val code: String,
    val message: String?,
) {
    /** Words for the person: the server's, or plain ones for the codes the server leaves without. */
    val words: String get() = message?.takeIf { it.isNotBlank() } ?: wordsFor(code)

    companion object {
        const val PRIVATE_ONLY = "private-only"
        const val TOO_BIG = "too-big"
        const val FULL = "full"
        const val TAKEN = "taken"
        const val VIEW_ONLY = "view-only"
        const val NOT_OWNER = "not-owner"

        /** Plain words for a server code. */
        fun wordsFor(code: String): String = when (code) {
            PRIVATE_ONLY -> "This can only be kept just for you, so it wasn't shared."
            TOO_BIG -> "This is too big to keep on your Plenty Connect server."
            FULL -> "Your space on your Plenty Connect server is full. Make room, or ask an admin for more."
            TAKEN -> "Something else on the server already has this name, so it wasn't kept."
            VIEW_ONLY -> "You can see this, but not change it."
            NOT_OWNER -> "Only the person it belongs to can change this."
            "name-taken" -> "Something else on the server already has this name, so it wasn't kept."
            "too-long", "note-too-long" -> "This is too long to keep on your Plenty Connect server."
            "app-off" -> "This app is turned off on your Plenty Connect server. An admin can turn it on."
            "bad", "no-data" -> "Your Plenty Connect server couldn't take this one."
            // a reason this phone doesn't know yet (a newer server's): plain words, never the code itself
            else -> "Your Plenty Connect server didn't keep this."
        }

        /**
         * The problem in one of the server's per-record answers to POST /api/v1/sync, or null when it was kept (ok)
         * or is a conflict (handled by sending again). [prefix]: this phone's part of record ids ("<device>.").
         */
        fun of(result: JsonObject, sentId: String, collection: String, prefix: String): ConnectProblem? {
            fun str(k: String) = (result[k] as? JsonPrimitive)?.contentOrNull
            if (str("ok") == "true" || str("conflict") == "true") return null
            val code = str("error")?.takeIf { it.isNotBlank() } ?: "unknown"
            val id = str("id") ?: sentId
            return ConnectProblem(str("c") ?: collection, id, id.removePrefix(prefix), code, str("message"))
        }

        /** The same as [wordsFor]: one shared place for a server code in plain words, so apps don't each invent their own. */
        fun words(code: String): String = wordsFor(code)

        /** How many of each kind ("too-big" to 2), for a short summary. */
        fun counts(problems: List<ConnectProblem>): Map<String, Int> = problems.groupingBy { it.code }.eachCount()
    }
}
