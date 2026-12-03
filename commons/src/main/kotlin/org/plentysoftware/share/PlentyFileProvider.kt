package org.plentysoftware.share

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Shares files Plenty's shared code makes (exports, Send once) with other apps, from the cache folder. */
class PlentyFileProvider : FileProvider() {
    companion object {
        fun authority(context: Context) = "${context.packageName}.plentyfiles"

        /** A file in the shared folder, ready to be written and then shared with [uri]. */
        fun file(context: Context, name: String): File =
            File(context.cacheDir, "plenty").apply { mkdirs() }.let { File(it, name.replace(Regex("[^A-Za-z0-9._-]"), "_")) }

        fun uri(context: Context, file: File): Uri = getUriForFile(context, authority(context), file)
    }
}
