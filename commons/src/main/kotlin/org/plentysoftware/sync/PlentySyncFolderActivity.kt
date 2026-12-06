package org.plentysoftware.sync

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.fossify.commons.R
import org.fossify.commons.extensions.toast
import org.plentysoftware.share.PlentyBackupLock

/**
 * Choose folder (Sync through a folder): Android's folder picker, then the folder is kept with a lasting permission.
 * If the files are to be locked with the backup password and there isn't one, it asks for a password of their own
 * (the files are never left unlocked without the person choosing that, after a warning).
 */
class PlentySyncFolderActivity : AppCompatActivity() {
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> picked(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        try {
            pick.launch(FolderSync.folder(this))
        } catch (_: Exception) {
            toast(R.string.system_service_disabled)
            finish()
        }
    }

    private fun picked(uri: Uri?) {
        if (uri == null) {
            finish()
            return
        }
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: Exception) {
            toast(R.string.system_service_disabled)
            finish()
            return
        }
        // the folder used before: Android's permission for it given back
        FolderSync.folder(this)?.takeIf { it != uri }?.let { old ->
            try {
                contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        FolderSync.setFolder(this, uri)
        val needsPassword = FolderSync.lock(this) == FolderSync.Lock.OWN && !FolderSync.hasPassword(this) ||
            FolderSync.lock(this) == FolderSync.Lock.BACKUP && !PlentyBackupLock.isSet(this)
        if (!needsPassword) {
            started()
            return
        }
        SyncPages.askPassword(this) { pw ->
            if (pw != null) {
                FolderSync.setLock(this, FolderSync.Lock.OWN)
                SyncStore.setFolderPassword(this, pw)
                pw.fill(' ')
            }
            // without a password the page says what's missing, and nothing is written until there is one
            started()
        }
    }

    private fun started() {
        PlentySyncWorker.schedule(applicationContext)
        PlentySync.syncNow(applicationContext)
        finish()
    }
}
