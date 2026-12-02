package com.alwayson.screen.core

import android.content.Context
import android.provider.Settings

object SystemTimeoutHelper {

    /** ~24.85 days in ms — positive int32 max accepted by Settings.System.SCREEN_OFF_TIMEOUT */
    const val KEEP_ON_TIMEOUT_MS = Int.MAX_VALUE
    private const val FALLBACK_TIMEOUT_MS = 60_000

    fun canWriteNormally(context: Context): Boolean {
        return Settings.System.canWrite(context)
    }

    fun readCurrentTimeout(context: Context): Int {
        return try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_OFF_TIMEOUT,
                FALLBACK_TIMEOUT_MS
            )
        } catch (_: Throwable) {
            FALLBACK_TIMEOUT_MS
        }
    }

    /**
     * Applies long timeout, saving user's original timeout first if not already saved.
     * Returns true if applied via WRITE_SETTINGS or Root.
     */
    fun applyKeepOnTimeout(context: Context, prefs: PrefsStore): Boolean {
        val current = readCurrentTimeout(context)
        if (prefs.savedScreenTimeoutMs <= 0 && current in 1_000 until KEEP_ON_TIMEOUT_MS) {
            prefs.savedScreenTimeoutMs = current
        } else if (prefs.savedScreenTimeoutMs <= 0) {
            prefs.savedScreenTimeoutMs = FALLBACK_TIMEOUT_MS
        }

        if (canWriteNormally(context)) {
            val wrote = runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_OFF_TIMEOUT,
                    KEEP_ON_TIMEOUT_MS
                )
            }.getOrDefault(false)
            if (wrote) return true
        }

        if (prefs.useRootMode && prefs.rootTimeoutWrite) {
            return RootHelper.writeScreenOffTimeoutViaRoot(KEEP_ON_TIMEOUT_MS)
        }
        return false
    }

    /**
     * Restores original saved timeout if we modified it.
     */
    fun restoreOriginalTimeout(context: Context, prefs: PrefsStore): Boolean {
        val saved = prefs.savedScreenTimeoutMs
        if (saved <= 0) return false
        val target = if (saved in 5_000 until KEEP_ON_TIMEOUT_MS) saved else FALLBACK_TIMEOUT_MS

        var restored = false
        if (canWriteNormally(context)) {
            restored = runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_OFF_TIMEOUT,
                    target
                )
            }.getOrDefault(false)
        }
        if (!restored && prefs.useRootMode && prefs.rootTimeoutWrite) {
            restored = RootHelper.writeScreenOffTimeoutViaRoot(target)
        }
        if (restored) {
            prefs.savedScreenTimeoutMs = -1
        }
        return restored
    }
}
