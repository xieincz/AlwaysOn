package com.alwayson.screen.core

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.alwayson.screen.service.AlwaysOnTileService
import com.alwayson.screen.service.KeepAliveService
import com.alwayson.screen.widget.BaseAlwaysOnWidgetProvider
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

object AlwaysOnController {

    private const val TAG = "AlwaysOnController"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "alwayson-io").apply { isDaemon = true }
    }
    private val stateListeners = CopyOnWriteArraySet<() -> Unit>()
    private var pendingLspBindFallback: Runnable? = null

    fun addStateListener(listener: () -> Unit) {
        stateListeners.add(listener)
    }

    fun removeStateListener(listener: () -> Unit) {
        stateListeners.remove(listener)
    }

    fun isActive(context: Context): Boolean = PrefsStore(context).isActive

    fun toggle(context: Context): Boolean {
        val appCtx = context.applicationContext
        return if (PrefsStore(appCtx).isActive) {
            turnOff(appCtx, reason = "user_toggle")
            false
        } else {
            turnOn(appCtx, reason = "user_toggle")
            true
        }
    }

    fun turnOn(context: Context, reason: String = "user"): Boolean {
        val appCtx = context.applicationContext
        val prefs = PrefsStore(appCtx)
        prefs.isActive = true
        prefs.bumpNonce()

        val minutes = prefs.timerMinutes
        val expireAt = if (minutes > 0) {
            SystemClock.elapsedRealtime() + minutes * 60_000L
        } else {
            0L
        }
        prefs.expireAtElapsed = expireAt

        applyActiveBackends(appCtx, prefs, isRecovery = false)

        if (expireAt > 0L) {
            WatchdogScheduler.scheduleTimerExpiration(appCtx, expireAt)
        } else {
            WatchdogScheduler.cancelTimerExpiration(appCtx)
        }

        if (prefs.keepAliveWatchdog) {
            WatchdogScheduler.scheduleWatchdog(appCtx)
        } else {
            WatchdogScheduler.cancelWatchdog(appCtx)
        }

        Log.i(TAG, "AlwaysOn turned ON (reason=$reason, mechanisms=${getActiveMechanismTags(appCtx)})")
        syncAllChannels(appCtx)
        return true
    }

    fun turnOff(context: Context, reason: String = "user") {
        val appCtx = context.applicationContext
        val prefs = PrefsStore(appCtx)
        val wasActive = prefs.isActive
        prefs.isActive = false
        prefs.expireAtElapsed = 0L
        prefs.bumpNonce()

        // 1. Sync OFF to LSPosed RemotePreferences immediately
        XposedBridgeManager.syncToRemotePreferences(appCtx)

        // 2. Stop Foreground Service if running
        runCatching {
            appCtx.stopService(Intent(appCtx, KeepAliveService::class.java))
        }

        // 3. Restore system screen_off_timeout if modified
        if (prefs.savedScreenTimeoutMs > 0) {
            if (SystemTimeoutHelper.canWriteNormally(appCtx)) {
                SystemTimeoutHelper.restoreOriginalTimeout(appCtx, prefs)
            } else if (prefs.useRootMode && prefs.rootTimeoutWrite) {
                ioExecutor.execute {
                    SystemTimeoutHelper.restoreOriginalTimeout(appCtx, prefs)
                }
            }
        }

        // 4. Cancel watchdog, timer alarms & pending LSPosed cold-start fallback check
        cancelPendingLspFallback()
        WatchdogScheduler.cancelWatchdog(appCtx)
        WatchdogScheduler.cancelTimerExpiration(appCtx)

        if (wasActive) {
            Log.i(TAG, "AlwaysOn turned OFF (reason=$reason)")
        }
        syncAllChannels(appCtx)
    }

    /**
     * Re-applies active mechanisms after a setting changed while ON, or when watchdog wakes up.
     */
    fun reapplyIfActive(context: Context, isRecovery: Boolean = false) {
        val appCtx = context.applicationContext
        val prefs = PrefsStore(appCtx)
        if (!prefs.isActive) {
            XposedBridgeManager.syncToRemotePreferences(appCtx)
            syncAllChannels(appCtx)
            return
        }

        // Check timer expiration
        val expireAt = prefs.expireAtElapsed
        if (expireAt > 0L && SystemClock.elapsedRealtime() >= expireAt) {
            turnOff(appCtx, reason = "timer_expired")
            return
        }

        applyActiveBackends(appCtx, prefs, isRecovery = isRecovery)

        if (prefs.keepAliveWatchdog) {
            WatchdogScheduler.scheduleWatchdog(appCtx)
        } else {
            WatchdogScheduler.cancelWatchdog(appCtx)
        }
        syncAllChannels(appCtx)
    }

    /**
     * Handles manual screen-off detected either by KeepAliveService or by LSPosed system_server hook.
     */
    fun onManualScreenOff(context: Context, fromSystemServer: Boolean) {
        val appCtx = context.applicationContext
        val prefs = PrefsStore(appCtx)
        if (!prefs.isActive) return
        if (prefs.autoDisableOnScreenOff) {
            turnOff(appCtx, reason = if (fromSystemServer) "system_screen_off" else "receiver_screen_off")
        }
    }

    /**
     * Called when XposedService finishes asynchronous binding (typically ~20ms after cold start).
     * Cancels any cold-start fallback check and reconciles active backends with actual LSPosed state.
     */
    fun onXposedServiceBound(context: Context) {
        val appCtx = context.applicationContext
        cancelPendingLspFallback()
        if (PrefsStore(appCtx).isActive) {
            reapplyIfActive(appCtx, isRecovery = false)
        }
    }

    private fun cancelPendingLspFallback() {
        pendingLspBindFallback?.let { mainHandler.removeCallbacks(it) }
        pendingLspBindFallback = null
    }

    private fun applyActiveBackends(appCtx: Context, prefs: PrefsStore, isRecovery: Boolean) {
        val lspBound = XposedBridgeManager.isBound()
        val lspReadyNow = prefs.useLspPowerHook && XposedBridgeManager.isSystemHookReady()
        val lspBindingExpected = prefs.useLspPowerHook && !lspBound && prefs.lastLspSystemReady
        val lspActive = lspReadyNow || lspBindingExpected
        XposedBridgeManager.syncToRemotePreferences(appCtx)

        if (lspBindingExpected) {
            cancelPendingLspFallback()
            val fallbackCheck = Runnable {
                pendingLspBindFallback = null
                if (!XposedBridgeManager.isBound()) {
                    Log.w(TAG, "XposedService did not bind within 600ms; falling back to standard backend")
                    PrefsStore(appCtx).lastLspSystemReady = false
                    reapplyIfActive(appCtx, isRecovery = true)
                }
            }
            pendingLspBindFallback = fallbackCheck
            mainHandler.postDelayed(fallbackCheck, 600L)
        } else {
            cancelPendingLspFallback()
        }

        var timeoutApplied = false
        if (prefs.useSystemTimeout) {
            if (SystemTimeoutHelper.canWriteNormally(appCtx)) {
                timeoutApplied = SystemTimeoutHelper.applyKeepOnTimeout(appCtx, prefs)
            } else if (prefs.useRootMode && prefs.rootTimeoutWrite) {
                timeoutApplied = true // Applied asynchronously below
                ioExecutor.execute {
                    SystemTimeoutHelper.applyKeepOnTimeout(appCtx, prefs)
                }
            }
        } else if (prefs.savedScreenTimeoutMs > 0) {
            // User turned off SystemTimeout setting while active -> restore original timeout
            if (SystemTimeoutHelper.canWriteNormally(appCtx)) {
                SystemTimeoutHelper.restoreOriginalTimeout(appCtx, prefs)
            } else if (prefs.useRootMode && prefs.rootTimeoutWrite) {
                ioExecutor.execute {
                    SystemTimeoutHelper.restoreOriginalTimeout(appCtx, prefs)
                }
            }
        }

        val overlayReady = prefs.useOverlayWindow && Settings.canDrawOverlays(appCtx)
        val wantsService = prefs.useWakeLockFgs || overlayReady
        val needFallbackService = !lspActive && !timeoutApplied && !wantsService
        val shouldRunService = wantsService || needFallbackService

        if (shouldRunService) {
            val svcIntent = Intent(appCtx, KeepAliveService::class.java).apply {
                action = KeepAliveService.ACTION_SYNC
            }
            try {
                appCtx.startForegroundService(svcIntent)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to start KeepAliveService (recovery=$isRecovery): ${t.message}")
            }
            if (prefs.useRootMode && prefs.rootOomProtect) {
                ioExecutor.execute {
                    RootHelper.protectCurrentProcessOom()
                }
            }
        } else {
            runCatching {
                appCtx.stopService(Intent(appCtx, KeepAliveService::class.java))
            }
        }
    }

    fun getActiveMechanismTags(context: Context): List<String> {
        val appCtx = context.applicationContext
        val prefs = PrefsStore(appCtx)
        val list = mutableListOf<String>()
        val lspActive = prefs.useLspPowerHook &&
            (XposedBridgeManager.isSystemHookReady() || (!XposedBridgeManager.isBound() && prefs.lastLspSystemReady))
        if (lspActive) list.add("LSPosed")
        val timeoutReady = prefs.useSystemTimeout &&
            (SystemTimeoutHelper.canWriteNormally(appCtx) || (prefs.useRootMode && prefs.rootTimeoutWrite))
        if (timeoutReady) list.add("Timeout")
        val overlayReady = prefs.useOverlayWindow && Settings.canDrawOverlays(appCtx)
        if (overlayReady) list.add("Overlay")
        val wakeLockRunning = prefs.useWakeLockFgs || (!lspActive && !timeoutReady && !overlayReady)
        if (wakeLockRunning) list.add(if (prefs.allowDim) "WakeLock(Dim)" else "WakeLock")
        if (prefs.useRootMode && prefs.rootOomProtect && (wakeLockRunning || overlayReady)) {
            list.add("Root-OOM")
        }
        return list
    }

    fun getRemainingMinutes(context: Context): Int {
        val expireAt = PrefsStore(context).expireAtElapsed
        if (expireAt <= 0L) return 0
        val remainMs = expireAt - SystemClock.elapsedRealtime()
        if (remainMs <= 0L) return 0
        return ((remainMs + 59_999L) / 60_000L).toInt()
    }

    fun syncAllChannels(context: Context) {
        val appCtx = context.applicationContext
        mainHandler.post {
            runCatching { AlwaysOnTileService.requestSync(appCtx) }
            runCatching { BaseAlwaysOnWidgetProvider.updateAllWidgets(appCtx) }
            stateListeners.forEach { runCatching { it() } }
        }
    }

    fun runOnIo(task: () -> Unit) {
        ioExecutor.execute(task)
    }
}
