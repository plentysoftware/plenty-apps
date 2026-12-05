package org.plentysoftware.security

import android.content.Intent

/**
 * Telling the app's own intents from other apps' on screens that have to be exported (the settings screen Android
 * opens, the Plenty Connect join screen a QR code opens). The app marks its own intents with a secret made for this
 * run of the app; other apps can't know it. After Android restarts the app the secret is new, so an old intent counts
 * as outside: screens must treat outside as "the safe, plain start", never as an error.
 */
object PlentyInside {
    private const val EXTRA = "plenty_inside_token"

    private val token: String by lazy {
        ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    }

    /** Marks [intent] as the app's own. */
    fun mark(intent: Intent): Intent = intent.putExtra(EXTRA, token)

    /** Whether [intent] carries this run's mark. Never throws (a bundle another app filled can fail to read). */
    fun isMarked(intent: Intent?): Boolean = try {
        intent?.getStringExtra(EXTRA) == token
    } catch (_: Exception) {
        false
    }
}
