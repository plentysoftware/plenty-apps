package org.plentysoftware.share

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.startup.Initializer
import java.io.File

/**
 * Shares files Plenty's shared code makes (exports, Send once) with other apps, from the cache folder. Those files
 * can be a full, unlocked copy of everything, so they don't stay: anything there for more than a day is removed when
 * the app starts and whenever a new one is made (the app it went to has had plenty of time to read it).
 */
class PlentyFileProvider : FileProvider() {
    companion object {
        /** How long a shared file is kept for the app it went to. */
        const val KEEP_MS = 24 * 60 * 60 * 1000L

        fun authority(context: Context) = "${context.packageName}.plentyfiles"

        private fun dir(context: Context) = File(context.cacheDir, "plenty")

        /** A file in the shared folder, ready to be written and then shared with [uri]. */
        fun file(context: Context, name: String): File {
            sweep(context)
            return dir(context).apply { mkdirs() }.let { File(it, name.replace(Regex("[^A-Za-z0-9._-]"), "_")) }
        }

        fun uri(context: Context, file: File): Uri = getUriForFile(context, authority(context), file)

        /** Removes shared files older than [keepMs]. Safe to call any time; never throws. */
        fun sweep(context: Context, keepMs: Long = KEEP_MS) {
            try {
                val old = System.currentTimeMillis() - keepMs
                dir(context).listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
            } catch (_: Exception) {
            }
        }
    }
}

/** Clears old shared files and work files when the app starts (androidx Startup), away from the main thread. */
class PlentyCacheSweepInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        val app = context.applicationContext
        kotlin.concurrent.thread(name = "plenty-cache-sweep", isDaemon = true) {
            PlentyFileProvider.sweep(app)
            PlentyFiles.workDir(app)
        }
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
