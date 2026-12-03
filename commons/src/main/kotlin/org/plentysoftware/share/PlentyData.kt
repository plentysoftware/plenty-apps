package org.plentysoftware.share

import android.content.Context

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

    /** Everything, as one file: name, type and bytes. Called away from the main thread. */
    fun export(context: Context): PlentyExport

    /** Adds what's in a file this app exported (or another app's file it understands). Returns a message
     *  like "Added 12 notes", or null if the app carries on itself (opening its own import screen). Throws
     *  with a plain-words message if it can't. Called away from the main thread. */
    fun import(context: Context, bytes: ByteArray, name: String?): String?

    /** One item that arrived as text (scanned from another phone's Send once code). Null if not understood. */
    fun importText(context: Context, text: String): String? = null
}

class PlentyExport(val fileName: String, val mimeType: String, val bytes: ByteArray)

object PlentyData {
    var app: PlentyDataSource? = null
}
