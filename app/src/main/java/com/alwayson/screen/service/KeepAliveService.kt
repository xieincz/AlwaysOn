package com.alwayson.screen.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.alwayson.screen.R
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.LocaleHelper
import com.alwayson.screen.core.PrefsStore
import com.alwayson.screen.core.RootHelper
import com.alwayson.screen.receiver.AlwaysOnActionReceiver
import com.alwayson.screen.ui.MainActivity

class KeepAliveService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeLockIsDim: Boolean? = null
    private var overlayView: View? = null
    private var receiverRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timerTickScheduled = false

    private val timerTickRunnable = object : Runnable {
        override fun run() {
            timerTickScheduled = false
            val prefs = PrefsStore(this@KeepAliveService)
            if (!prefs.isActive) {
                stopSelf()
                return
            }
            val expireAt = prefs.expireAtElapsed
            if (expireAt > 0L) {
                if (android.os.SystemClock.elapsedRealtime() >= expireAt) {
                    AlwaysOnController.turnOff(this@KeepAliveService, reason = "service_timer_expired")
                    return
                }
                updateNotification()
                AlwaysOnController.syncAllChannels(this@KeepAliveService)
                scheduleNextTimerTick()
            }
        }
    }

    private val systemEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val prefs = PrefsStore(this@KeepAliveService)
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (!prefs.isActive) return
                    if (prefs.autoDisableOnScreenOff) {
                        AlwaysOnController.onManualScreenOff(this@KeepAliveService, fromSystemServer = false)
                    } else {
                        // Pause WakeLock & overlay while screen is intentionally off; resume on screen on
                        releaseWakeLock()
                        detachOverlay()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (prefs.isActive) {
                        syncWakeLockAndOverlay()
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    if (!prefs.isActive) return
                    val threshold = prefs.lowBatteryThreshold
                    if (threshold <= 0) return
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    if (plugged != 0) return
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level >= 0 && scale > 0) {
                        val pct = (level * 100) / scale
                        if (pct <= threshold) {
                            Log.i(TAG, "Low battery ($pct% <= $threshold%), disabling AlwaysOn")
                            AlwaysOnController.turnOff(this@KeepAliveService, reason = "low_battery")
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureNotificationChannel()
        registerSystemReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = PrefsStore(this)
        if (!prefs.isActive) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat(buildNotification())
        syncWakeLockAndOverlay()

        if (prefs.expireAtElapsed > 0L) {
            scheduleNextTimerTick()
        } else {
            cancelTimerTick()
        }

        if (prefs.useRootMode && prefs.rootOomProtect) {
            AlwaysOnController.runOnIo {
                RootHelper.protectCurrentProcessOom()
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val prefs = PrefsStore(this)
        if (prefs.isActive && prefs.keepAliveWatchdog) {
            // Re-affirm watchdog alarm so OEMs don't silently drop us after task swipe
            com.alwayson.screen.core.WatchdogScheduler.scheduleWatchdog(this)
        }
    }

    override fun onDestroy() {
        isRunning = false
        cancelTimerTick()
        unregisterSystemReceiver()
        releaseWakeLock()
        detachOverlay()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val localized = LocaleHelper.wrap(this)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = localized.getString(R.string.notif_channel_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val localized = LocaleHelper.wrap(this)
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AlwaysOnActionReceiver::class.java).apply {
            action = AlwaysOnActionReceiver.ACTION_TURN_OFF
        }
        val stopPi = PendingIntent.getBroadcast(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val tags = AlwaysOnController.getActiveMechanismTags(this).joinToString(" · ")
        val remainMin = AlwaysOnController.getRemainingMinutes(this)
        val text = if (remainMin > 0) {
            localized.getString(R.string.notif_text_timer, remainMin, tags)
        } else {
            localized.getString(R.string.notif_text_active, tags)
        }

        val stopAction = Notification.Action.Builder(
            null,
            localized.getString(R.string.action_turn_off),
            stopPi
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_sun)
            .setContentTitle(localized.getString(R.string.notif_title_active))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openPi)
            .addAction(stopAction)
            .build()
    }

    @Suppress("DEPRECATION")
    @SuppressLint("WakelockTimeout")
    private fun syncWakeLockAndOverlay() {
        val prefs = PrefsStore(this)
        val needWakeLock = prefs.useWakeLockFgs || !prefs.useOverlayWindow || !Settings.canDrawOverlays(this)
        if (needWakeLock) {
            val wantDim = prefs.allowDim
            if (wakeLock == null || wakeLock?.isHeld != true || wakeLockIsDim != wantDim) {
                releaseWakeLock()
                val pm = getSystemService(PowerManager::class.java)
                if (pm != null) {
                    val level = if (wantDim) {
                        PowerManager.SCREEN_DIM_WAKE_LOCK
                    } else {
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                    }
                    val wl = pm.newWakeLock(level or PowerManager.ON_AFTER_RELEASE, "AlwaysOn:KeepScreenOn")
                    wl.setReferenceCounted(false)
                    runCatching {
                        wl.acquire()
                        wakeLock = wl
                        wakeLockIsDim = wantDim
                    }.onFailure {
                        Log.w(TAG, "Failed to acquire WakeLock", it)
                    }
                }
            }
        } else {
            releaseWakeLock()
        }

        if (prefs.useOverlayWindow && Settings.canDrawOverlays(this)) {
            attachOverlay()
        } else {
            detachOverlay()
        }

        updateNotification()
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        }
        wakeLock = null
        wakeLockIsDim = null
    }

    private fun attachOverlay() {
        if (overlayView != null) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        val view = View(this)
        val params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            alpha = 0f
            title = "AlwaysOnKeepScreen"
        }
        runCatching {
            wm.addView(view, params)
            overlayView = view
        }.onFailure {
            Log.w(TAG, "Failed to attach overlay window", it)
        }
    }

    private fun detachOverlay() {
        val view = overlayView ?: return
        overlayView = null
        val wm = getSystemService(WindowManager::class.java) ?: return
        runCatching {
            wm.removeViewImmediate(view)
        }
    }

    private fun registerSystemReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemEventReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(systemEventReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun unregisterSystemReceiver() {
        if (!receiverRegistered) return
        receiverRegistered = false
        runCatching { unregisterReceiver(systemEventReceiver) }
    }

    private fun scheduleNextTimerTick() {
        if (timerTickScheduled) return
        timerTickScheduled = true
        mainHandler.postDelayed(timerTickRunnable, 30_000L)
    }

    private fun cancelTimerTick() {
        timerTickScheduled = false
        mainHandler.removeCallbacks(timerTickRunnable)
    }

    companion object {
        private const val TAG = "KeepAliveService"
        private const val CHANNEL_ID = "alwayson_keep_alive"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_SYNC = "com.alwayson.screen.SERVICE_SYNC"

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
