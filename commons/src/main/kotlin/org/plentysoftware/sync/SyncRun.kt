package org.plentysoftware.sync

import android.content.Context
import kotlinx.serialization.json.JsonObject

/** [SyncCore] on the phone: the app's [PlentySyncSource], and the ledger kept in [SyncStore]. */
internal class SyncRun(val context: Context, val source: PlentySyncSource, val app: String) {
    val ledger: SyncLedger = SyncStore.ledger(context)
    val core = SyncCore(ledger, source.collections, source.refs, object : SyncCore.Store {
        override fun records(collection: String) = source.records(context, collection)
        override fun include(collection: String, localId: String, data: JsonObject) = source.include(context, collection, localId, data)
        override fun changedOf(collection: String, data: JsonObject) = source.changedOf(collection, data)
        override fun sharedIdOf(collection: String, localId: String, data: JsonObject) = source.sharedIdOf(context, collection, localId, data)
        override fun write(collection: String, localId: String?, data: JsonObject) = source.write(context, collection, localId, data)
        override fun delete(collection: String, localId: String) = source.delete(context, collection, localId)
    })

    val changed get() = core.changed
    val problem get() = core.problem

    fun scan(): Boolean = core.scan(System.currentTimeMillis())

    fun outgoing(peer: String) = core.outgoing(peer)

    fun delivered(peer: String, mark: Long) {
        core.delivered(peer, mark)
        save()
    }

    fun take(origin: String, items: List<SyncLedger.Item>): Boolean = core.take(origin, items).also { save() }

    fun snapshot() = core.snapshot()

    fun save() {
        try {
            synchronized(core) { SyncStore.saveLedger(context, ledger) }
        } catch (_: Exception) {
        }
    }
}
