package org.plentysoftware.sync

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.plentysoftware.share.PlentyBackupLock

/**
 * Sync through a folder: a folder picked with Android's folder picker (one that Nextcloud, Syncthing, Google Drive
 * or the like keeps in step between phones). Each phone writes its own sync file there ([SyncFolderFile]), locked
 * with a password unless the person turned that off, and reads the other phones' files. The same records, ledger
 * and clash rule as syncing with your other phone.
 */
internal object FolderSync {
    /** How the files are locked: with the backup password, a password of their own, or not at all. */
    enum class Lock { BACKUP, OWN, NONE }

    fun folder(c: Context): Uri? = SyncStore.prefs(c).getString("folder_uri", null)?.let { Uri.parse(it) }

    fun lock(c: Context): Lock = when (SyncStore.prefs(c).getString("folder_lock", null)) {
        "none" -> Lock.NONE
        "own" -> Lock.OWN
        else -> Lock.BACKUP
    }

    fun setLock(c: Context, lock: Lock) {
        SyncStore.prefs(c).edit().putString("folder_lock", lock.name.lowercase()).apply()
        SyncStore.clearFolderKeys(c)
        if (lock != Lock.OWN) SyncStore.setFolderPassword(c, null)
    }

    fun setFolder(c: Context, uri: Uri?) {
        val p = SyncStore.prefs(c).edit()
        if (uri == null) p.remove("folder_uri") else p.putString("folder_uri", uri.toString())
        // a new folder: every file in it is read afresh, and this phone's written
        SyncStore.prefs(c).all.keys.filter { it.startsWith("folder_seen_") }.forEach { p.remove(it) }
        p.remove("folder_written").remove("folder_sync").remove("folder_problem").apply()
    }

    fun folderName(c: Context): String? {
        val uri = folder(c) ?: return null
        return try {
            DocumentFile.fromTreeUri(c, uri)?.name
        } catch (_: Exception) {
            null
        } ?: uri.lastPathSegment?.substringAfterLast(':')
    }

    /** The password for locked files now, or null if there isn't one (the problem then says so). */
    private fun password(c: Context): CharArray? = when (lock(c)) {
        Lock.NONE -> null
        Lock.OWN -> SyncStore.folderPassword(c)
        Lock.BACKUP -> PlentyBackupLock.password(c)
    }

    /** Whether files can be locked now (there's a password to lock them with). */
    fun hasPassword(c: Context): Boolean = lock(c) == Lock.NONE || password(c)?.also { it.fill(' ') } != null

    class Outcome(val read: Int, val wrote: Boolean, val problem: String?)

    /** One round with the folder. Call from a background thread, holding [PlentySync]'s lock. */
    fun round(run: SyncRun): Outcome? {
        val c = run.context
        val uri = folder(c) ?: return null
        val tree = try {
            DocumentFile.fromTreeUri(c, uri)
        } catch (_: Exception) {
            null
        }
        if (tree == null || !tree.exists() || !tree.canWrite()) {
            return Outcome(0, false, "Android no longer lets this app use the sync folder. Choose the folder again.")
        }
        val locked = lock(c) != Lock.NONE
        val pw = password(c)
        if (locked && pw == null) {
            return Outcome(0, false, if (lock(c) == Lock.BACKUP) "The sync files are locked with the backup password, but it isn't set. Set it in Backups, or choose another password." else "The sync files need a password. Set one on this page.")
        }
        val keys = SyncFolderFile.Keys { salt, rounds ->
            SyncStore.folderKey(c, salt, rounds) ?: pw?.let { p ->
                SyncCrypto.passwordKey(p, salt, rounds).also { SyncStore.keepFolderKey(c, salt, rounds, it) }
            }
        }
        val prefs = SyncStore.prefs(c)
        var problem: String? = null
        var read = 0
        try {
            val me = run.ledger.me
            val ownName = SyncFolderFile.fileName(run.app, me)
            var own: DocumentFile? = null
            val files = try {
                tree.listFiles().toList()
            } catch (_: Exception) {
                return Outcome(0, false, "The sync folder couldn't be read.")
            }
            for (f in files) {
                val name = f.name ?: continue
                if (name == ownName) {
                    own = f
                    continue
                }
                val phone = SyncFolderFile.phoneOf(run.app, name) ?: continue
                // a file that hasn't changed since last time isn't read again
                val sig = "${f.lastModified()}:${f.length()}"
                if (prefs.getString("folder_seen_$phone", null) == sig) continue
                if (f.length() > SyncFolderFile.MAX_BYTES) {
                    problem = "A sync file in the folder is too big to read."
                    continue
                }
                try {
                    val bytes = c.contentResolver.openInputStream(f.uri)?.use { org.plentysoftware.share.PlentyFiles.readLimited(it, SyncFolderFile.MAX_BYTES) } ?: continue
                    val content = SyncFolderFile.decode(bytes, keys, allowPlain = !locked)
                    // the file must be what its name says: this app's, from that phone
                    if (content.app != run.app || content.phone != phone) continue
                    if (run.take(phone, content.items)) prefs.edit().putString("folder_seen_$phone", sig).apply()
                    read++
                } catch (_: SyncFolderFile.Locked) {
                    problem = "A sync file in the folder couldn't be opened. Use the same password on every phone."
                } catch (_: SyncFolderFile.NotOurs) {
                    // something else with a similar name: left alone
                } catch (e: Exception) {
                    problem = e.message ?: "A sync file in the folder couldn't be read."
                }
            }

            // this phone's own file, when something changed (or it isn't there)
            val mark = run.ledger.seq
            val wrote = if (own == null || prefs.getLong("folder_written", -1) != mark) {
                val salt = if (locked) ownSalt(c) else null
                val key = salt?.let { keys.key(it, SyncCrypto.FOLDER_ROUNDS) }
                if (locked && key == null) return Outcome(read, false, "The sync files couldn't be locked.")
                val bytes = SyncFolderFile.encode(
                    SyncFolderFile.Content(run.app, me, org.plentysoftware.connect.Connect.deviceName(), System.currentTimeMillis(), run.snapshot()),
                    key, salt,
                )
                val target = own ?: tree.createFile("application/octet-stream", ownName)
                    ?: return Outcome(read, false, "This phone's sync file couldn't be made in the folder.")
                c.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) }
                    ?: return Outcome(read, false, "This phone's sync file couldn't be written.")
                // some folder apps rename a new file ("name (1)"): it's found by its name next time either way
                prefs.edit().putLong("folder_written", mark).apply()
                true
            } else false
            return Outcome(read, wrote, problem ?: run.problem)
        } finally {
            pw?.fill(' ')
        }
    }

    /** This phone's salt for its own file: made once per password. */
    private fun ownSalt(c: Context): ByteArray {
        val p = SyncStore.prefs(c)
        p.getString("folder_salt", null)?.let { SyncCrypto.unb64u(it) }?.takeIf { it.size == 16 }?.let { return it }
        val salt = SyncCrypto.random(16)
        p.edit().putString("folder_salt", SyncCrypto.b64u(salt)).apply()
        return salt
    }

    /** Stops syncing through the folder: this phone's file is taken out of it, and Android's permission given back. */
    fun stop(c: Context) {
        val uri = folder(c)
        if (uri != null) {
            try {
                val tree = DocumentFile.fromTreeUri(c, uri)
                tree?.findFile(SyncFolderFile.fileName(org.plentysoftware.connect.Connect.appKey(c), SyncStore.me(c)))?.delete()
            } catch (_: Exception) {
            }
            try {
                c.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: Exception) {
            }
        }
        setFolder(c, null)
        SyncStore.clearFolderKeys(c)
    }
}
