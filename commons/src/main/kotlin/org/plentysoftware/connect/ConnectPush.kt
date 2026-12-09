package org.plentysoftware.connect

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * Sends what's on this phone (contacts, calls, texts...) to Plenty Connect, sending only what changed since
 * last time, and telling the server about things deleted on the phone.
 *
 * The phone is the source for these, so on a conflict the phone's copy wins: it's sent again on top of the
 * server's. Records are named "<this phone's id>.<the phone's own id>" so two phones never overwrite each
 * other's call logs. Call from a background thread.
 */
class ConnectPush(context: Context, private val client: ConnectClient?) {
    private val dir = File(context.applicationContext.filesDir, "plenty_connect").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * What a push did. [failed] records the server didn't keep, and [problems] why, one each, with the server's
     * reason ([ConnectProblem.code]: "private-only", "too-big", "full", "taken"...) and words to show
     * ([ConnectProblem.words]). A whole batch the server didn't answer counts as failed with no problem listed.
     */
    class Result(val sent: Int, val deleted: Int, val failed: Int, val problems: List<ConnectProblem> = emptyList()) {
        /** How many of each reason ("too-big" to 2). */
        val reasons: Map<String, Int> get() = ConnectProblem.counts(problems)
    }

    enum class Deletes { SEND, HOLD }

    companion object {
        /** A delete this big waits for a second look: more than half of what was sent, and more than [SMALL] things. */
        const val SMALL = 20
        /** How long a held big delete waits before a sync that still sees it sends it. */
        const val CONFIRM_MS = 60 * 60 * 1000L
        private const val BATCH = 500

        /**
         * Whether to send the deletes of [deleting] of the [known] things this phone sent before. Small ones go
         * straight away. A big one (or everything at once) is held, then sent by a sync at least [CONFIRM_MS]
         * after it was first seen ([heldSince]).
         */
        fun deletes(known: Int, deleting: Int, heldSince: Long?, now: Long): Deletes {
            if (deleting == 0) return Deletes.SEND
            val big = deleting > SMALL && deleting * 2 > known
            if (!big) return Deletes.SEND
            return if (heldSince != null && now - heldSince >= CONFIRM_MS) Deletes.SEND else Deletes.HOLD
        }

        private fun stateFile(context: Context, collection: String) = File(File(context.applicationContext.filesDir, "plenty_connect").apply { mkdirs() }, "$collection.json")

        /** The server ids this app has sent in [collection] (and not deleted since). */
        fun sentIds(context: Context, collection: String): Set<String> =
            ConnectPush(context, null).load(stateFile(context, collection)).keys

        /**
         * Notes that [id] is on the server at [rev] as this app's own (ConnectRestore moved it here), so the next push
         * sends it on top of that rev instead of as new. Its data is sent once more then (the phone's copy of it).
         */
        @Synchronized
        fun remember(context: Context, collection: String, id: String, rev: Long, share: String) {
            val push = ConnectPush(context, null)
            val f = stateFile(context, collection)
            val state = push.load(f)
            state[id] = Known(rev, "", share)
            push.save(f, state)
        }

        /**
         * What this phone sent before ([sent], the server's ids) that's gone from the phone now: not in [present] (the
         * phone's own ids sent this time) and not in [stillThere] (ones still on the phone but left out this time, such
         * as texts older than the newest 20,000).
         */
        fun gone(sent: Collection<String>, prefix: String, present: Collection<String>, stillThere: Collection<String> = emptyList()): List<String> {
            val keep = HashSet<String>()
            present.forEach { keep.add(prefix + it.take(110)) }
            stillThere.forEach { keep.add(prefix + it.take(110)) }
            return sent.filter { it.startsWith(prefix) && it !in keep }
        }
    }

    /** [records]: the phone's own id → the record's data. [share]: who in the household can see them. */
    fun push(collection: String, records: Map<String, JsonObject>, share: String = "private"): Result =
        push(collection, records) { share }

    /** As above, with each record's sharing picked by [shareOf] (the phone's own id → "private", "household"...). */
    fun push(collection: String, records: Map<String, JsonObject>, shareOf: (String) -> String): Result =
        push(collection, records, emptySet(), shareOf)

    /**
     * As above. [stillThere]: the phone's ids of things still on the phone but not in [records] this time (only the
     * newest are sent): they're left as they are on the server, not deleted.
     */
    fun push(collection: String, records: Map<String, JsonObject>, stillThere: Set<String>, shareOf: (String) -> String): Result {
        val device = client?.deviceId ?: throw ConnectClient.ConnectException("not-joined", "This phone isn't connected to a Plenty Connect server.")
        val prefix = device.take(12) + "."
        val stateFile = File(dir, "$collection.json")
        val state = load(stateFile)

        val changes = ArrayList<JsonObject>()
        records.forEach { (localId, data) ->
            val share = shareOf(localId)
            val id = prefix + localId.take(110)
            val hash = ConnectProtocol.b64u(ConnectProtocol.sha256(data.toString().toByteArray()))
            val known = state[id]
            if (known == null || known.hash != hash || known.share != share) {
                changes.add(change(collection, id, known?.rev ?: 0, share, data, deleted = false, hash = hash))
            }
        }
        val gone = gone(state.keys, prefix, records.keys, stillThere)
        // A read that comes back empty, or with most things missing, is more often a hiccup (a permission just taken
        // away, a provider that didn't answer) than the person deleting them. The server keeps these as their backup,
        // so a big delete waits: it goes ahead only if the next sync, an hour or more later, still sees it.
        val known = state.keys.count { it.startsWith(prefix) }
        val heldFile = File(dir, "$collection.held")
        val heldSince = heldFile.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        val now = System.currentTimeMillis()
        when (deletes(known, gone.size, heldSince, now)) {
            Deletes.SEND -> {
                heldFile.delete()
                gone.forEach { id -> changes.add(change(collection, id, state[id]!!.rev, null, null, deleted = true, hash = "")) }
            }
            Deletes.HOLD -> if (heldSince == null) heldFile.writeText(now.toString())
        }

        var sent = 0
        var deleted = 0
        var failed = 0
        val problems = ArrayList<ConnectProblem>()
        changes.chunked(BATCH).forEach { batch ->
            val retry = ArrayList<JsonObject>()
            send(batch, state, retry, prefix, problems).let { sent += it.first; deleted += it.second; failed += it.third }
            if (retry.isNotEmpty()) {
                // the server had a newer copy: the phone's wins, sent again on top of it
                send(retry, state, ArrayList(), prefix, problems).let { sent += it.first; deleted += it.second; failed += it.third }
            }
            save(stateFile, state)
        }
        return Result(sent, deleted, failed, problems)
    }

    /**
     * 0.22 (a forced resync): send everything again on the next push. The revisions are kept, so each record goes
     * to the server as a change to the copy it already has (matched by id): nothing doubles.
     */
    fun resendAll() {
        dir.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
            val state = load(f)
            if (state.isNotEmpty()) save(f, state.mapValues { (_, k) -> Known(k.rev, "", k.share) })
        }
    }

    /** Forget what was sent (after leaving a server), so joining another sends everything again. */
    fun forget() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun send(
        batch: List<JsonObject>,
        state: MutableMap<String, Known>,
        retry: MutableList<JsonObject>,
        prefix: String,
        problems: MutableList<ConnectProblem>,
    ): Triple<Int, Int, Int> {
        val body = buildJsonObject {
            put("lastWins", true) // 0.6 servers: the phone's copy wins straight away (older ones answer with a conflict)
            put("changes", JsonArray(batch.map { it.withoutLocal() }))
        }
        val answer = client!!.call("POST", "/api/v1/sync", body).jsonObject
        val results = answer["results"] as? JsonArray ?: return Triple(0, 0, batch.size)
        var sent = 0
        var deleted = 0
        var failed = 0
        results.forEachIndexed { index, element ->
            val result = element.jsonObject
            val change = batch[index]
            val id = change["id"]!!.jsonPrimitive.content
            val isDelete = change["deleted"]?.jsonPrimitive?.booleanOrNull == true
            when {
                result["ok"]?.jsonPrimitive?.booleanOrNull == true -> {
                    val rev = result["rev"]?.jsonPrimitive?.longOrNull ?: 0
                    if (isDelete) {
                        state.remove(id)
                        deleted++
                    } else {
                        state[id] = Known(rev, change["_hash"]!!.jsonPrimitive.content, change["share"]?.jsonPrimitive?.contentOrNull ?: "private")
                        sent++
                    }
                }

                result["conflict"]?.jsonPrimitive?.booleanOrNull == true -> {
                    val current = result["current"] as? JsonObject
                    val rev = current?.get("rev")?.jsonPrimitive?.longOrNull ?: 0
                    if (isDelete && (current == null || current["deleted"]?.jsonPrimitive?.booleanOrNull == true)) {
                        state.remove(id) // already gone
                    } else {
                        retry.add(JsonObject(change + ("base" to kotlinx.serialization.json.JsonPrimitive(rev))))
                    }
                }

                else -> {
                    failed++
                    ConnectProblem.of(result, id, change["c"]?.jsonPrimitive?.contentOrNull ?: "", prefix)?.let { problems.add(it) }
                }
            }
        }
        return Triple(sent, deleted, failed)
    }

    private fun change(c: String, id: String, base: Long, share: String?, data: JsonObject?, deleted: Boolean, hash: String) = buildJsonObject {
        put("c", c)
        put("id", id)
        put("base", base)
        if (share != null) put("share", share)
        put("deleted", deleted)
        if (data != null) put("data", data)
        put("_hash", hash)
    }

    private fun JsonObject.withoutLocal() = JsonObject(this - "_hash")

    internal class Known(val rev: Long, val hash: String, val share: String)

    internal fun load(file: File): MutableMap<String, Known> {
        if (!file.exists()) return HashMap()
        return try {
            val o = json.parseToJsonElement(file.readText()).jsonObject
            o.mapValues { (_, v) ->
                val k = v.jsonObject
                Known(k["r"]?.jsonPrimitive?.longOrNull ?: 0, k["h"]?.jsonPrimitive?.contentOrNull ?: "", k["s"]?.jsonPrimitive?.contentOrNull ?: "private")
            }.toMutableMap()
        } catch (_: Exception) {
            HashMap()
        }
    }

    internal fun save(file: File, state: Map<String, Known>) {
        val o = buildJsonObject {
            state.forEach { (id, k) ->
                put(id, buildJsonObject {
                    put("r", k.rev)
                    put("h", k.hash)
                    put("s", k.share)
                })
            }
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }

}
