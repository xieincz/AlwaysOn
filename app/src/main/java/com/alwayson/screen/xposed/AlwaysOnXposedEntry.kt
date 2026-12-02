package com.alwayson.screen.xposed

import android.content.SharedPreferences
import android.util.Log
import com.alwayson.screen.core.XposedKeys
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

class AlwaysOnXposedEntry : XposedModule() {

    private var isSystemServerProcess = false
    private var systemClassLoader: ClassLoader? = null
    private var remotePrefs: SharedPreferences? = null
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        isSystemServerProcess = param.isSystemServer
        log(Log.INFO, TAG, "onModuleLoaded: process=${param.processName}, systemServer=$isSystemServerProcess, api=$apiVersion")
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        isSystemServerProcess = true
        systemClassLoader = param.classLoader
        installSystemHooks(param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        detachRemotePrefsListener()
        PowerManagerHook.clearReferences()
        AntiKillHook.clearReferences()
        // Save the system_server ClassLoader (belongs to system, not module classloader)
        systemClassLoader?.let { cl ->
            runCatching { param.setSavedInstanceState(cl) }
        }
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        isSystemServerProcess = param.isSystemServer
        if (!isSystemServerProcess) {
            param.oldHookHandles.forEach { runCatching { it.unhook() } }
            return
        }
        val recoveredCl = (param.savedInstanceState as? ClassLoader)
            ?: param.oldHookHandles.firstOrNull()?.executable?.declaringClass?.classLoader
            ?: Thread.currentThread().contextClassLoader
            ?: ClassLoader.getSystemClassLoader()

        systemClassLoader = recoveredCl
        val replacedIds = installSystemHooks(recoveredCl)

        // Unhook any leftover old handles not atomically replaced by matching ID
        for (oldHandle in param.oldHookHandles) {
            val id = oldHandle.id
            if (id == null || id !in replacedIds) {
                runCatching { oldHandle.unhook() }
            }
        }
        log(Log.INFO, TAG, "onHotReloaded complete: activeHookIds=${replacedIds.size}")
    }

    private fun installSystemHooks(classLoader: ClassLoader): Set<String> {
        log(Log.INFO, TAG, "Installing AlwaysOn system_server hooks (API $apiVersion)")
        bindRemotePrefs()
        val ids = LinkedHashSet<String>()
        ids += PowerManagerHook.install(this, classLoader)
        ids += AntiKillHook.install(this, classLoader)
        return ids
    }

    private fun bindRemotePrefs() {
        detachRemotePrefsListener()
        runCatching {
            val prefs = getRemotePreferences(XposedKeys.PREFS_GROUP)
            applyPrefsSnapshot(prefs)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
                applyPrefsSnapshot(sp)
                PowerManagerHook.notifyConfigChanged()
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            remotePrefs = prefs
            prefListener = listener
        }.onFailure {
            log(Log.ERROR, TAG, "Failed to bind RemotePreferences in system_server", it)
        }
    }

    private fun detachRemotePrefsListener() {
        val prefs = remotePrefs
        val listener = prefListener
        if (prefs != null && listener != null) {
            runCatching { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        remotePrefs = null
        prefListener = null
    }

    private fun applyPrefsSnapshot(prefs: SharedPreferences) {
        PowerManagerHook.updateConfig(
            enabled = prefs.getBoolean(XposedKeys.KEY_POWER_HOOK_ENABLED, true),
            active = prefs.getBoolean(XposedKeys.KEY_ACTIVE, false),
            allowDim = prefs.getBoolean(XposedKeys.KEY_ALLOW_DIM, false),
            autoDisableOnScreenOff = prefs.getBoolean(XposedKeys.KEY_AUTO_DISABLE_ON_SCREEN_OFF, true),
            toggleNonce = prefs.getLong(XposedKeys.KEY_TOGGLE_NONCE, 0L)
        )
        AntiKillHook.enabled = prefs.getBoolean(XposedKeys.KEY_ANTI_KILL_ENABLED, false)
    }

    companion object {
        private const val TAG = "AlwaysOnXposed"
    }
}
