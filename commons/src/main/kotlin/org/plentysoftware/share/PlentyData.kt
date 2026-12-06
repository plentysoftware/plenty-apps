package org.plentysoftware.share

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * What an app can move in and out: everything at once (export, import) and, if it likes, one item that
 * came as text from another phone's Send once code (a vCard, a note). Each app sets [PlentyData.app] when it
 * starts (its Application's onCreate), and Move your data does the rest the same way in every app.
 */
interface PlentyDataSource {
    /** "Plenty Notes": shown in messages. */
    val appName: String

    /** "notes": what's in the file, also used in the file name. */
    val kind: String

    /**
     * Everything, as one file: name, type and bytes. Called away from the main thread. An app with big things in it
     * (recordings) makes the file in [PlentyFiles.temp] and returns `PlentyExport(name, type, file)`, so it's never
     * all in memory.
     */
    fun export(context: Context): PlentyExport

    /** Adds what's in a file this app exported (or another app's file it understands). Returns a message
     *  like "Added 12 notes", or null if the app carries on itself (opening its own import screen). Throws
     *  with a plain-words message if it can't. Called away from the main thread. */
    fun import(context: Context, bytes: ByteArray, name: String?): String?

    /**
     * The same, from a file in storage: how Move your data and Import hand files over. Apps with big files override
     * it to read [file] a piece at a time; the rest get it read whole (up to [PlentyFiles.MAX_BYTES]) into [import].
     * The file is the shared code's own copy: read it, don't keep it.
     */
    fun importFile(context: Context, file: File, name: String?): String? =
        import(context, file.inputStream().use { PlentyFiles.readLimited(it) }, name)

    /** One item that arrived as text (scanned from another phone's Send once code). Null if not understood. */
    fun importText(context: Context, text: String): String? = null

    /**
     * The app's own kinds of data, each its own tick box in Your data's "Choose what to export" and "Choose what to
     * import" (Talk: call history, texts, contacts). Id to name, in the order shown. Empty (the default): one tick
     * box for all the app's data.
     */
    fun parts(context: Context): List<Pair<String, String>> = emptyList()

    /**
     * A plain line for a part's card in "Choose what to export": how many or how big ("124 notes", "3 folders").
     * [part] is an id from [parts], or "" for all the app's data (apps without parts). Null (the default): no line.
     * Called away from the main thread.
     */
    fun partLine(context: Context, part: String): String? = null

    /** About how many bytes [part] adds to the file, for the main button ("Save 3 kinds, 42 MB"). -1 (the default): not known. */
    fun partSize(context: Context, part: String): Long = -1

    /** Only the ticked [parts] (ids from [parts]). Apps without parts get everything. Called away from the main thread. */
    fun export(context: Context, parts: Set<String>): PlentyExport = export(context)

    /** Brings back only the ticked [parts] of a file. Apps without parts bring back everything. */
    fun importFile(context: Context, file: File, name: String?, parts: Set<String>): String? = importFile(context, file, name)

    /**
     * "Choose what to export", the app's own way (Wallet's picker: file type, each card, settings, Plenty Connect
     * details). Return true if it opened its own screen; false (the default) shows the shared tick boxes.
     */
    fun pickExport(activity: android.app.Activity): Boolean = false
}

/** A file on its way out: in memory (small) or in storage (made with [PlentyFiles.temp]). */
class PlentyExport private constructor(val fileName: String, val mimeType: String, private val data: ByteArray?, val file: File?) {
    constructor(fileName: String, mimeType: String, bytes: ByteArray) : this(fileName, mimeType, bytes, null)
    constructor(fileName: String, mimeType: String, file: File) : this(fileName, mimeType, null, file)

    val size: Long get() = data?.size?.toLong() ?: file!!.length()

    /** All of it in memory: only for small files (up to [PlentyFiles.MAX_BYTES]). Use [open] or [writeTo] otherwise. */
    val bytes: ByteArray get() = data ?: file!!.inputStream().use { PlentyFiles.readLimited(it) }

    fun open(): InputStream = data?.let { ByteArrayInputStream(it) } ?: file!!.inputStream()

    fun writeTo(out: OutputStream) {
        if (data != null) out.write(data) else open().use { it.copyTo(out, 256 * 1024) }
    }

    /** The same file under another name. */
    fun named(fileName: String, mimeType: String = this.mimeType) = PlentyExport(fileName, mimeType, data, file)
}

object PlentyData {
    var app: PlentyDataSource? = null
}
