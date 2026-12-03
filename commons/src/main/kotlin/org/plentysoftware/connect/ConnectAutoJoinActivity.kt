package org.plentysoftware.connect

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import org.plentysoftware.PlentyApps
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Join once (the older way, still used by Plenty Connect 0.2): a Plenty app, having joined the server, asks the server for a code for each other Plenty
 * app on the phone and hands each its code here. The app joins with its own key, as the same person, without
 * anyone scanning again. Only another Plenty app may ask (it has to be signed with the same key as this app,
 * and has to wait for an answer, so Android says who's asking); anything else is refused without a word.
 *
 * Answers: RESULT_OK, or RESULT_CANCELED with [EXTRA_PROBLEM] in words. An app that's already joined says so.
 */
class ConnectAutoJoinActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val caller = callingActivity?.packageName
        if (caller == null || !trusted(caller)) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        val link = intent.getStringExtra(EXTRA_LINK)?.let { ConnectProtocol.parseJoinLink(it) }
        val client = Connect.client(this)
        if (link == null) return done(false, "bad-link")
        if (client.isJoined) return done(true, null, already = true)
        val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME)?.take(60) ?: Connect.deviceName()
        ensureBackgroundThread {
            val problem = try {
                client.join(link, deviceName, null)
                Connect.setLastSync(this, 0)
                ConnectSync.schedule(this)
                null
            } catch (e: Exception) {
                e.message ?: "failed"
            }
            runOnUiThread { done(problem == null, problem) }
        }
    }

    private fun trusted(caller: String): Boolean {
        if (!PlentyApps.id(caller).startsWith("org.plentysoftware.")) return false
        // a debug build of Connect only for debug builds of the apps, and the release one for release ones
        if (caller.endsWith(".debug") != packageName.endsWith(".debug")) return false
        return packageManager.checkSignatures(caller, packageName) == PackageManager.SIGNATURE_MATCH
    }

    private fun done(ok: Boolean, problem: String?, already: Boolean = false) {
        setResult(if (ok) RESULT_OK else RESULT_CANCELED, Intent().putExtra(EXTRA_PROBLEM, problem).putExtra(EXTRA_ALREADY, already))
        finish()
    }

    companion object {
        const val ACTION = "org.plentysoftware.connect.JOIN_ONCE"
        const val EXTRA_LINK = "plenty_connect_link"
        const val EXTRA_DEVICE_NAME = "plenty_connect_device_name"
        const val EXTRA_PROBLEM = "plenty_connect_problem"
        const val EXTRA_ALREADY = "plenty_connect_already"
    }
}
