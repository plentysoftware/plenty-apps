package org.fossify.commons

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import org.fossify.commons.extensions.appLockManager
import org.fossify.commons.extensions.checkUseEnglish

open class FossifyApp : Application() {

    // Plenty: every app can be locked (Settings, Privacy and security, App lock).
    open val isAppLockFeatureAvailable = true

    override fun onCreate() {
        super.onCreate()
        checkUseEnglish()
        setupAppLockManager()
        // Plenty Talk, Phone, Messages and Contacts: what this app kept itself goes to the shared store, if another holds it
        if (org.plentysoftware.family.PlentyFamily.isMember(this)) {
            org.fossify.commons.helpers.ensureBackgroundThread { org.plentysoftware.family.PlentyFamily.moveToHome(this) }
        }
    }

    private fun setupAppLockManager() {
        if (isAppLockFeatureAvailable) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(appLockManager)
        }
    }
}
