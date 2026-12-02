package com.alwayson.screen.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.XposedKeys

class AlwaysOnActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TOGGLE -> AlwaysOnController.toggle(context)
            ACTION_TURN_ON -> AlwaysOnController.turnOn(context, reason = "broadcast_on")
            ACTION_TURN_OFF -> AlwaysOnController.turnOff(context, reason = "broadcast_off")
            ACTION_WATCHDOG_CHECK -> AlwaysOnController.reapplyIfActive(context, isRecovery = true)
            ACTION_TIMER_EXPIRED -> AlwaysOnController.turnOff(context, reason = "alarm_timer_expired")
            XposedKeys.ACTION_SYSTEM_SCREEN_OFF -> AlwaysOnController.onManualScreenOff(context, fromSystemServer = true)
        }
    }

    companion object {
        const val ACTION_TOGGLE = "com.alwayson.screen.ACTION_TOGGLE"
        const val ACTION_TURN_ON = "com.alwayson.screen.ACTION_TURN_ON"
        const val ACTION_TURN_OFF = "com.alwayson.screen.ACTION_TURN_OFF"
        const val ACTION_WATCHDOG_CHECK = "com.alwayson.screen.ACTION_WATCHDOG_CHECK"
        const val ACTION_TIMER_EXPIRED = "com.alwayson.screen.ACTION_TIMER_EXPIRED"
    }
}
