package com.alwayson.screen.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.XposedKeys

/**
 * Dedicated broadcast receiver guarded by android.permission.DEVICE_POWER (signature|privileged),
 * allowing only system_server (UID 1000) to notify AlwaysOn of manual screen-off in 0-RAM LSPosed mode.
 */
class SystemScreenOffReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == XposedKeys.ACTION_SYSTEM_SCREEN_OFF) {
            AlwaysOnController.onManualScreenOff(context, fromSystemServer = true)
        }
    }
}
