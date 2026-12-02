package com.alwayson.screen.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet

object XposedBridgeManager {

    private const val TAG = "AlwaysOnXposedBridge"

    @Volatile
    private var service: XposedService? = null

    @Volatile
    private var initialized = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    data class Status(
        val connected: Boolean,
        val frameworkName: String,
        val frameworkVersion: String,
        val apiVersion: Int,
        val systemScoped: Boolean,
        val scopeList: List<String>
    )

    fun init(appContext: Context) {
        if (initialized) return
        initialized = true
        runCatching {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(bound: XposedService) {
                    service = bound
                    val ready = isSystemHookReady()
                    PrefsStore(appContext).lastLspSystemReady = ready
                    Log.i(TAG, "XposedService bound: ${bound.frameworkName} ${bound.frameworkVersion} API ${bound.apiVersion} (systemScoped=$ready)")
                    syncToRemotePreferences(appContext)
                    AlwaysOnController.onXposedServiceBound(appContext)
                    notifyListeners()
                }

                override fun onServiceDied(dead: XposedService) {
                    if (service === dead) {
                        service = null
                    }
                    Log.w(TAG, "XposedService died")
                    notifyListeners()
                }
            })
        }.onFailure {
            Log.w(TAG, "Failed to register XposedService listener", it)
        }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post {
            listeners.forEach { runCatching { it() } }
        }
    }

    fun getStatus(): Status {
        val svc = service ?: return Status(false, "", "", 0, false, emptyList())
        return try {
            val scopes = svc.scope
            val hasSystem = scopes.any { it == "system" || it == "android" }
            Status(
                connected = true,
                frameworkName = svc.frameworkName,
                frameworkVersion = svc.frameworkVersion,
                apiVersion = svc.apiVersion,
                systemScoped = hasSystem,
                scopeList = scopes
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to query XposedService status", t)
            Status(false, "", "", 0, false, emptyList())
        }
    }

    fun isBound(): Boolean = service != null

    fun isSystemHookReady(): Boolean {
        val st = getStatus()
        return st.connected && st.systemScoped
    }

    fun requestSystemScope(onResult: (Boolean, String) -> Unit) {
        val svc = service
        if (svc == null) {
            onResult(false, "Xposed service not connected")
            return
        }
        try {
            svc.requestScope(listOf("system"), object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: MutableList<String>) {
                    notifyListeners()
                    mainHandler.post { onResult(true, approved.joinToString(", ")) }
                }

                override fun onScopeRequestFailed(message: String) {
                    notifyListeners()
                    mainHandler.post { onResult(false, message) }
                }
            })
        } catch (t: Throwable) {
            mainHandler.post { onResult(false, t.message ?: "error") }
        }
    }

    fun syncToRemotePreferences(context: Context): Boolean {
        val svc = service ?: return false
        val prefs = PrefsStore(context)
        return try {
            val remote = svc.getRemotePreferences(XposedKeys.PREFS_GROUP)
            remote.edit()
                .putBoolean(XposedKeys.KEY_ACTIVE, prefs.isActive)
                .putBoolean(XposedKeys.KEY_POWER_HOOK_ENABLED, prefs.useLspPowerHook)
                .putBoolean(XposedKeys.KEY_ANTI_KILL_ENABLED, prefs.useLspAntiKill)
                .putBoolean(XposedKeys.KEY_ALLOW_DIM, prefs.allowDim)
                .putBoolean(XposedKeys.KEY_AUTO_DISABLE_ON_SCREEN_OFF, prefs.autoDisableOnScreenOff)
                .putLong(XposedKeys.KEY_TOGGLE_NONCE, prefs.toggleNonce)
                .commit()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to sync RemotePreferences", t)
            false
        }
    }
}
