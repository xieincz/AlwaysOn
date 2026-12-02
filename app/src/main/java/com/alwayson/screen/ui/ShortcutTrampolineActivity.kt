package com.alwayson.screen.ui

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.alwayson.screen.R
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.LocaleHelper

/**
 * Zero-flicker transparent trampoline for Launcher App Shortcuts (Toggle / Turn On / Turn Off).
 */
class ShortcutTrampolineActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val localized = LocaleHelper.wrap(this)
        val nowActive = when (intent?.action) {
            ACTION_SHORTCUT_ON -> AlwaysOnController.turnOn(this, reason = "shortcut_on")
            ACTION_SHORTCUT_OFF -> {
                AlwaysOnController.turnOff(this, reason = "shortcut_off")
                false
            }
            else -> AlwaysOnController.toggle(this)
        }
        val msg = localized.getString(if (nowActive) R.string.toast_on else R.string.toast_off)
        Toast.makeText(localized, msg, Toast.LENGTH_SHORT).show()
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        const val ACTION_SHORTCUT_TOGGLE = "com.alwayson.screen.SHORTCUT_TOGGLE"
        const val ACTION_SHORTCUT_ON = "com.alwayson.screen.SHORTCUT_ON"
        const val ACTION_SHORTCUT_OFF = "com.alwayson.screen.SHORTCUT_OFF"
    }
}
