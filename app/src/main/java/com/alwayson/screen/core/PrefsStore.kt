package com.alwayson.screen.core

import android.content.Context
import android.content.SharedPreferences

object XposedKeys {
    const val PREFS_GROUP = "alwayson_xposed"
    const val KEY_ACTIVE = "active"
    const val KEY_POWER_HOOK_ENABLED = "power_hook_enabled"
    const val KEY_ANTI_KILL_ENABLED = "anti_kill_enabled"
    const val KEY_ALLOW_DIM = "allow_dim"
    const val KEY_AUTO_DISABLE_ON_SCREEN_OFF = "auto_disable_on_screen_off"
    const val KEY_TOGGLE_NONCE = "toggle_nonce"
    const val ACTION_SYSTEM_SCREEN_OFF = "com.alwayson.screen.ACTION_SYSTEM_SCREEN_OFF"
    const val SYSTEM_SCREEN_OFF_RECEIVER = "com.alwayson.screen.receiver.SystemScreenOffReceiver"
    const val TARGET_PACKAGE = "com.alwayson.screen"
}

class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isActive: Boolean
        get() = prefs.getBoolean(KEY_ACTIVE, false)
        set(value) = prefs.edit().putBoolean(KEY_ACTIVE, value).apply()

    var toggleNonce: Long
        get() = prefs.getLong(KEY_TOGGLE_NONCE, 0L)
        set(value) = prefs.edit().putLong(KEY_TOGGLE_NONCE, value).apply()

    var expireAtElapsed: Long
        get() = prefs.getLong(KEY_EXPIRE_AT_ELAPSED, 0L)
        set(value) = prefs.edit().putLong(KEY_EXPIRE_AT_ELAPSED, value).apply()

    var savedScreenTimeoutMs: Int
        get() = prefs.getInt(KEY_SAVED_SCREEN_TIMEOUT, -1)
        set(value) = prefs.edit().putInt(KEY_SAVED_SCREEN_TIMEOUT, value).apply()

    // Basic behavior
    var autoDisableOnScreenOff: Boolean
        get() = prefs.getBoolean(KEY_AUTO_DISABLE_SCREEN_OFF, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_DISABLE_SCREEN_OFF, value).apply()

    var allowDim: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_DIM, false)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_DIM, value).apply()

    /** 0 = forever, otherwise minutes */
    var timerMinutes: Int
        get() = prefs.getInt(KEY_TIMER_MINUTES, 0)
        set(value) = prefs.edit().putInt(KEY_TIMER_MINUTES, value).apply()

    /** 0 = disabled, otherwise battery percent threshold */
    var lowBatteryThreshold: Int
        get() = prefs.getInt(KEY_LOW_BATTERY_THRESHOLD, 0)
        set(value) = prefs.edit().putInt(KEY_LOW_BATTERY_THRESHOLD, value).apply()

    /** "system", "zh", "en" */
    var languageMode: String
        get() = prefs.getString(KEY_LANGUAGE_MODE, LANG_SYSTEM) ?: LANG_SYSTEM
        set(value) = prefs.edit().putString(KEY_LANGUAGE_MODE, value).apply()

    // Keep-screen-on mechanisms
    var useWakeLockFgs: Boolean
        get() = prefs.getBoolean(KEY_USE_WAKELOCK_FGS, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_WAKELOCK_FGS, value).apply()

    var useSystemTimeout: Boolean
        get() = prefs.getBoolean(KEY_USE_SYSTEM_TIMEOUT, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_SYSTEM_TIMEOUT, value).apply()

    var useOverlayWindow: Boolean
        get() = prefs.getBoolean(KEY_USE_OVERLAY_WINDOW, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_OVERLAY_WINDOW, value).apply()

    var useLspPowerHook: Boolean
        get() = prefs.getBoolean(KEY_USE_LSP_POWER_HOOK, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_LSP_POWER_HOOK, value).apply()

    // Keep-alive strategies (non-root)
    var keepAliveWatchdog: Boolean
        get() = prefs.getBoolean(KEY_KEEP_ALIVE_WATCHDOG, false)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_ALIVE_WATCHDOG, value).apply()

    var excludeFromRecents: Boolean
        get() = prefs.getBoolean(KEY_EXCLUDE_FROM_RECENTS, false)
        set(value) = prefs.edit().putBoolean(KEY_EXCLUDE_FROM_RECENTS, value).apply()

    // Root options
    var useRootMode: Boolean
        get() = prefs.getBoolean(KEY_USE_ROOT_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_ROOT_MODE, value).apply()

    var rootOomProtect: Boolean
        get() = prefs.getBoolean(KEY_ROOT_OOM_PROTECT, false)
        set(value) = prefs.edit().putBoolean(KEY_ROOT_OOM_PROTECT, value).apply()

    var rootTimeoutWrite: Boolean
        get() = prefs.getBoolean(KEY_ROOT_TIMEOUT_WRITE, false)
        set(value) = prefs.edit().putBoolean(KEY_ROOT_TIMEOUT_WRITE, value).apply()

    // LSPosed anti-kill option
    var useLspAntiKill: Boolean
        get() = prefs.getBoolean(KEY_USE_LSP_ANTI_KILL, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_LSP_ANTI_KILL, value).apply()

    // Cached state so cold-start 0-RAM toggles do not flash a fallback FGS during async XposedService bind
    var lastLspSystemReady: Boolean
        get() = prefs.getBoolean(KEY_LAST_LSP_SYSTEM_READY, false)
        set(value) = prefs.edit().putBoolean(KEY_LAST_LSP_SYSTEM_READY, value).apply()

    fun bumpNonce(): Long {
        val next = System.currentTimeMillis().coerceAtLeast(toggleNonce + 1L)
        toggleNonce = next
        return next
    }

    companion object {
        private const val PREFS_NAME = "alwayson_state"
        const val LANG_SYSTEM = "system"
        const val LANG_ZH = "zh"
        const val LANG_EN = "en"

        private const val KEY_ACTIVE = "active"
        private const val KEY_TOGGLE_NONCE = "toggle_nonce"
        private const val KEY_EXPIRE_AT_ELAPSED = "expire_at_elapsed"
        private const val KEY_SAVED_SCREEN_TIMEOUT = "saved_screen_timeout"

        private const val KEY_AUTO_DISABLE_SCREEN_OFF = "auto_disable_screen_off"
        private const val KEY_ALLOW_DIM = "allow_dim"
        private const val KEY_TIMER_MINUTES = "timer_minutes"
        private const val KEY_LOW_BATTERY_THRESHOLD = "low_battery_threshold"
        private const val KEY_LANGUAGE_MODE = "language_mode"

        private const val KEY_USE_WAKELOCK_FGS = "use_wakelock_fgs"
        private const val KEY_USE_SYSTEM_TIMEOUT = "use_system_timeout"
        private const val KEY_USE_OVERLAY_WINDOW = "use_overlay_window"
        private const val KEY_USE_LSP_POWER_HOOK = "use_lsp_power_hook"

        private const val KEY_KEEP_ALIVE_WATCHDOG = "keep_alive_watchdog"
        private const val KEY_EXCLUDE_FROM_RECENTS = "exclude_from_recents"

        private const val KEY_USE_ROOT_MODE = "use_root_mode"
        private const val KEY_ROOT_OOM_PROTECT = "root_oom_protect"
        private const val KEY_ROOT_TIMEOUT_WRITE = "root_timeout_write"

        private const val KEY_USE_LSP_ANTI_KILL = "use_lsp_anti_kill"
        private const val KEY_LAST_LSP_SYSTEM_READY = "last_lsp_system_ready"
    }
}
