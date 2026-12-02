package com.alwayson.screen.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.LocaleHelper
import com.alwayson.screen.core.PrefsStore
import com.alwayson.screen.core.SystemTimeoutHelper
import com.alwayson.screen.core.WatchdogScheduler
import com.alwayson.screen.core.XposedBridgeManager

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                val prefs = PrefsStore(context)
                // Always reset active state and restore saved timeout after reboot
                prefs.isActive = false
                prefs.expireAtElapsed = 0L
                if (prefs.savedScreenTimeoutMs > 0) {
                    if (SystemTimeoutHelper.canWriteNormally(context)) {
                        SystemTimeoutHelper.restoreOriginalTimeout(context, prefs)
                    } else if (prefs.useRootMode && prefs.rootTimeoutWrite) {
                        AlwaysOnController.runOnIo {
                            SystemTimeoutHelper.restoreOriginalTimeout(context, prefs)
                        }
                    }
                }
                WatchdogScheduler.cancelWatchdog(context)
                WatchdogScheduler.cancelTimerExpiration(context)
                XposedBridgeManager.syncToRemotePreferences(context)
                AlwaysOnController.syncAllChannels(context)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                XposedBridgeManager.syncToRemotePreferences(context)
                AlwaysOnController.reapplyIfActive(context, isRecovery = true)
            }
        }
    }
}
