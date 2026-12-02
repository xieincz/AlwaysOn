package com.alwayson.screen.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.PrefsStore

/**
 * Optional ultra-lightweight zero-event AccessibilityService.
 * Does NOT inspect any window content or listen to UI events.
 * Sole purpose: keeps the process system-bound against aggressive OEM killers when enabled by user.
 */
class KeepAliveAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        isConnected = true
        if (PrefsStore(this).isActive) {
            AlwaysOnController.reapplyIfActive(this, isRecovery = true)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally unused (zero event types requested)
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        isConnected = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isConnected: Boolean = false
            private set
    }
}
