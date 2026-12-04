package org.plentysoftware.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.plentysoftware.theme.PlentyTheme

/**
 * For the screen checks (tools/screens.py): settings a check needs that live inside the app. Only the shell (adb) can
 * send to it: it needs android.permission.DUMP, which no app on a phone is given.
 *
 *   adb shell am broadcast -a org.plentysoftware.CHECK -p <package> --ez true_black false
 */
class PlentyCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        if (intent.hasExtra("true_black")) PlentyTheme.setTrueBlack(context, intent.getBooleanExtra("true_black", true))
        resultCode = 1
    }

    companion object {
        const val ACTION = "org.plentysoftware.CHECK"
    }
}
