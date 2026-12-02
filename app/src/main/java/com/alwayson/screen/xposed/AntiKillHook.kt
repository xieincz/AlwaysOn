package com.alwayson.screen.xposed

import android.content.pm.ApplicationInfo
import android.util.Log
import com.alwayson.screen.core.XposedKeys
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Optional system_server anti-kill & anti-freeze hook protecting ONLY com.alwayson.screen.
 * Never blocks explicit user force-stop or package install/upgrade.
 */
object AntiKillHook {

    private const val TAG = "AlwaysOnAntiKill"

    @Volatile
    var enabled: Boolean = false

    @Volatile
    private var processNameField: Field? = null

    @Volatile
    private var infoField: Field? = null

    fun clearReferences() {
        processNameField = null
        infoField = null
    }

    fun install(xposed: XposedInterface, classLoader: ClassLoader): Set<String> {
        val installedIds = LinkedHashSet<String>()

        // 1. AOSP CachedAppOptimizer freezer (Android 11 - 16)
        PowerManagerHook.loadClassOrNull(classLoader, "com.android.server.am.CachedAppOptimizer")?.let { clazz ->
            val internalFreeze = clazz.declaredMethods.filter { it.name == "freezeAppAsyncInternalLSP" }
            val targets = if (internalFreeze.isNotEmpty()) {
                internalFreeze
            } else {
                clazz.declaredMethods.filter { it.name == "freezeAppAsyncLSP" }
            }
            targets.forEachIndexed { idx, method ->
                val id = "ak_freeze_$idx"
                runCatching {
                    xposed.hook(method)
                        .setId(id)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            if (enabled && isTargetProcessRecord(chain.args.firstOrNull())) {
                                Log.d(TAG, "Blocked CachedAppOptimizer freeze for ${XposedKeys.TARGET_PACKAGE}")
                                null
                            } else {
                                chain.proceed()
                            }
                        }
                    installedIds += id
                }
            }
        }

        // 2. AOSP ActivityManagerService.killBackgroundProcesses (used by OEM cleaners / RAM boosters)
        PowerManagerHook.loadClassOrNull(classLoader, "com.android.server.am.ActivityManagerService")?.let { clazz ->
            val killBg = clazz.declaredMethods.filter {
                it.name == "killBackgroundProcesses" && it.parameterCount == 2
            }
            killBg.forEachIndexed { idx, method ->
                val id = "ak_kill_bg_$idx"
                runCatching {
                    xposed.hook(method)
                        .setId(id)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val pkg = chain.args.firstOrNull() as? String
                            if (enabled && pkg == XposedKeys.TARGET_PACKAGE) {
                                Log.d(TAG, "Blocked killBackgroundProcesses for ${XposedKeys.TARGET_PACKAGE}")
                                null
                            } else {
                                chain.proceed()
                            }
                        }
                    installedIds += id
                }
            }
        }

        // 3. MIUI / HyperOS ProcessKiller (best-effort; silently skipped on non-MIUI ROMs)
        PowerManagerHook.loadClassOrNull(classLoader, "com.android.server.am.ProcessKiller")?.let { clazz ->
            val methods = clazz.declaredMethods.filter { it.name == "killApplication" }
            methods.forEachIndexed { idx, method ->
                val id = "ak_miui_kill_$idx"
                runCatching {
                    xposed.hook(method)
                        .setId(id)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            if (enabled && chain.args.any { isTargetProcessRecord(it) || it == XposedKeys.TARGET_PACKAGE }) {
                                Log.d(TAG, "Blocked MIUI ProcessKiller for ${XposedKeys.TARGET_PACKAGE}")
                                val retType = (chain.executable as? Method)?.returnType
                                if (retType == Boolean::class.javaPrimitiveType) false else null
                            } else {
                                chain.proceed()
                            }
                        }
                    installedIds += id
                }
            }
        }

        // 4. ColorOS / Oplus Hans freezer (best-effort; silently skipped on non-ColorOS ROMs)
        val oplusCandidates = listOf(
            "com.android.server.am.OplusHansManager",
            "com.android.server.am.HansManager"
        )
        for ((cIdx, className) in oplusCandidates.withIndex()) {
            PowerManagerHook.loadClassOrNull(classLoader, className)?.let { clazz ->
                val freezeMethods = clazz.declaredMethods.filter { it.name.startsWith("freeze") }
                freezeMethods.forEachIndexed { idx, method ->
                    val id = "ak_hans_${cIdx}_$idx"
                    runCatching {
                        xposed.hook(method)
                            .setId(id)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                if (enabled && chain.args.any { isTargetProcessRecord(it) || it == XposedKeys.TARGET_PACKAGE }) {
                                    Log.d(TAG, "Blocked ColorOS Hans freeze for ${XposedKeys.TARGET_PACKAGE}")
                                    val retType = (chain.executable as? Method)?.returnType
                                    if (retType == Boolean::class.javaPrimitiveType) false else null
                                } else {
                                    chain.proceed()
                                }
                            }
                        installedIds += id
                    }
                }
            }
        }

        xposed.log(Log.INFO, TAG, "Installed AntiKill hooks: count=${installedIds.size}")
        return installedIds
    }

    private fun isTargetProcessRecord(obj: Any?): Boolean {
        if (obj == null) return false
        return try {
            val clazz = obj.javaClass
            if (clazz.name != "com.android.server.am.ProcessRecord") return false
            val pf = processNameField ?: PowerManagerHook.findFieldRecursive(clazz, "processName")
                ?.apply { isAccessible = true }
                ?.also { processNameField = it }
            val procName = pf?.get(obj) as? String
            if (procName == XposedKeys.TARGET_PACKAGE || procName?.startsWith("${XposedKeys.TARGET_PACKAGE}:") == true) {
                return true
            }
            val infF = infoField ?: PowerManagerHook.findFieldRecursive(clazz, "info")
                ?.apply { isAccessible = true }
                ?.also { infoField = it }
            val appInfo = infF?.get(obj) as? ApplicationInfo
            appInfo?.packageName == XposedKeys.TARGET_PACKAGE
        } catch (_: Throwable) {
            false
        }
    }
}
