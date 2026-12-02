package com.alwayson.screen.xposed

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.util.Log
import com.alwayson.screen.core.XposedKeys
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Hooks com.android.server.power.PowerManagerService in system_server across Android 11 - 16.
 *
 * - Bright mode (allowDim == false): overrides getScreenOffTimeoutLocked -> 30 days AND
 *   isBeingKeptAwakeLocked / isBeingKeptFromInattentiveSleepLocked -> true.
 * - Dim mode (allowDim == true): lets normal screen dim timeout proceed while
 *   isBeingKeptAwakeLocked / isBeingKeptFromInattentiveSleepLocked -> true prevents sleep.
 * - Manual screen-off (power button, lid, etc.): detected in sleepPowerGroupLocked /
 *   dozePowerGroupLocked / goToSleepNoUpdateLocked -> suppresses keep-awake immediately and
 *   notifies the app to synchronize Tile/Widget/UI.
 */
object PowerManagerHook {

    private const val TAG = "AlwaysOnPowerHook"
    private const val EXTENDED_TIMEOUT_MS = 30L * 24L * 60L * 60L * 1000L // 30 days, safe from long overflow

    // PowerManager.GO_TO_SLEEP_REASON_TIMEOUT = 2, GO_TO_SLEEP_REASON_INATTENTIVE = 9
    private const val SLEEP_REASON_TIMEOUT = 2
    private const val SLEEP_REASON_INATTENTIVE = 9

    @Volatile
    private var hookEnabled: Boolean = true

    @Volatile
    private var active: Boolean = false

    @Volatile
    private var allowDim: Boolean = false

    @Volatile
    private var autoDisableOnScreenOff: Boolean = true

    @Volatile
    private var toggleNonce: Long = 0L

    @Volatile
    private var suppressedAtNonce: Long = -1L

    @Volatile
    private var pmsRef: WeakReference<Any>? = null

    @Volatile
    private var lockField: Field? = null

    @Volatile
    private var dirtyField: Field? = null

    @Volatile
    private var contextField: Field? = null

    @Volatile
    private var updatePowerStateMethod: Method? = null

    fun updateConfig(
        enabled: Boolean,
        active: Boolean,
        allowDim: Boolean,
        autoDisableOnScreenOff: Boolean,
        toggleNonce: Long
    ) {
        this.hookEnabled = enabled
        this.active = active
        this.allowDim = allowDim
        this.autoDisableOnScreenOff = autoDisableOnScreenOff
        if (toggleNonce != this.toggleNonce) {
            this.toggleNonce = toggleNonce
            if (active) {
                // Fresh activation clears any previous manual-sleep suppression
                this.suppressedAtNonce = -1L
            }
        }
    }

    fun isEffectivelyActive(): Boolean {
        return hookEnabled && active && suppressedAtNonce != toggleNonce
    }

    fun clearReferences() {
        pmsRef = null
        lockField = null
        dirtyField = null
        contextField = null
        updatePowerStateMethod = null
    }

    fun install(xposed: XposedInterface, classLoader: ClassLoader): Set<String> {
        val installedIds = LinkedHashSet<String>()
        val pmsClass = loadClassOrNull(classLoader, "com.android.server.power.PowerManagerService")
        if (pmsClass == null) {
            xposed.log(Log.ERROR, TAG, "PowerManagerService class not found")
            return installedIds
        }

        lockField = findFieldRecursive(pmsClass, "mLock")?.apply { isAccessible = true }
        dirtyField = findFieldRecursive(pmsClass, "mDirty")?.apply { isAccessible = true }
        contextField = findFieldRecursive(pmsClass, "mContext")?.apply { isAccessible = true }
        updatePowerStateMethod = pmsClass.declaredMethods.firstOrNull {
            it.name == "updatePowerStateLocked" && it.parameterCount == 0
        }?.apply { isAccessible = true }

        // 1. Hook getScreenOffTimeoutLocked (Bright mode prevents dim + timeout)
        val timeoutMethods = pmsClass.declaredMethods.filter {
            it.name == "getScreenOffTimeoutLocked" && it.returnType == Long::class.javaPrimitiveType
        }
        timeoutMethods.forEachIndexed { idx, method ->
            val id = "pms_timeout_$idx"
            runCatching {
                xposed.hook(method)
                    .setId(id)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        captureInstance(chain.thisObject)
                        if (isEffectivelyActive() && !allowDim) {
                            EXTENDED_TIMEOUT_MS
                        } else {
                            chain.proceed()
                        }
                    }
                installedIds += id
            }.onFailure {
                xposed.log(Log.WARN, TAG, "Failed hooking $method", it)
            }
        }

        // 2. Hook isBeingKeptAwakeLocked (0-arg on Android 11, 1-arg PowerGroup on Android 12-16)
        val keptAwakeMethods = pmsClass.declaredMethods.filter {
            it.name == "isBeingKeptAwakeLocked" && it.returnType == Boolean::class.javaPrimitiveType
        }
        keptAwakeMethods.forEachIndexed { idx, method ->
            val id = "pms_kept_awake_$idx"
            runCatching {
                xposed.hook(method)
                    .setId(id)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        captureInstance(chain.thisObject)
                        if (isEffectivelyActive()) {
                            true
                        } else {
                            chain.proceed()
                        }
                    }
                installedIds += id
            }.onFailure {
                xposed.log(Log.WARN, TAG, "Failed hooking $method", it)
            }
        }

        // 3. Hook isBeingKeptFromInattentiveSleepLocked (prevents inattentive timeout sleep)
        val inattentiveMethods = pmsClass.declaredMethods.filter {
            it.name == "isBeingKeptFromInattentiveSleepLocked" && it.returnType == Boolean::class.javaPrimitiveType
        }
        inattentiveMethods.forEachIndexed { idx, method ->
            val id = "pms_inattentive_$idx"
            runCatching {
                xposed.hook(method)
                    .setId(id)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        captureInstance(chain.thisObject)
                        if (isEffectivelyActive()) {
                            true
                        } else {
                            chain.proceed()
                        }
                    }
                installedIds += id
            }.onFailure {
                xposed.log(Log.WARN, TAG, "Failed hooking $method", it)
            }
        }

        // 4. Detect manual sleep (Android 12-16: sleepPowerGroupLocked / dozePowerGroupLocked)
        val groupSleepMethods = pmsClass.declaredMethods.filter {
            (it.name == "sleepPowerGroupLocked" || it.name == "dozePowerGroupLocked") && it.parameterCount == 4
        }
        groupSleepMethods.forEachIndexed { idx, method ->
            val id = "pms_group_sleep_$idx"
            runCatching {
                xposed.hook(method)
                    .setId(id)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        captureInstance(chain.thisObject)
                        val reason = chain.args.getOrNull(2) as? Int
                        if (reason != null) {
                            handlePossibleManualSleep(chain.thisObject, reason)
                        }
                        chain.proceed()
                    }
                installedIds += id
            }.onFailure {
                xposed.log(Log.WARN, TAG, "Failed hooking $method", it)
            }
        }

        // 4b. Detect manual sleep on Android 11: goToSleepNoUpdateLocked(long eventTime, int reason, int flags, int uid)
        val legacySleepMethods = pmsClass.declaredMethods.filter {
            it.name == "goToSleepNoUpdateLocked" && it.parameterCount == 4
        }
        legacySleepMethods.forEachIndexed { idx, method ->
            val id = "pms_legacy_sleep_$idx"
            runCatching {
                xposed.hook(method)
                    .setId(id)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        captureInstance(chain.thisObject)
                        val reason = chain.args.getOrNull(1) as? Int
                        if (reason != null) {
                            handlePossibleManualSleep(chain.thisObject, reason)
                        }
                        chain.proceed()
                    }
                installedIds += id
            }.onFailure {
                xposed.log(Log.WARN, TAG, "Failed hooking $method", it)
            }
        }

        // 5. Deoptimize callers so ART inlining of short final methods cannot bypass our hooks
        val callersToDeoptimize = setOf(
            "isItBedTimeYetLocked",
            "updateWakefulnessLocked",
            "updateUserActivitySummaryLocked",
            "updatePowerStateLocked",
            "canDreamLocked"
        )
        var deoptCount = 0
        for (m in pmsClass.declaredMethods) {
            if (m.name in callersToDeoptimize) {
                if (runCatching { xposed.deoptimize(m) }.getOrDefault(false)) {
                    deoptCount++
                }
            }
        }

        // 6. On Android 14+, ensure OEM broadcast skip policies (MIUI/ColorOS/MuMu) do not swallow
        //    system_server's own ACTION_SYSTEM_SCREEN_OFF sync broadcast to com.alwayson.screen.
        val skipPolicyHooked = installBroadcastSkipExemption(xposed, classLoader, installedIds)

        xposed.log(
            Log.INFO,
            TAG,
            "Hooked PowerManagerService: timeout=${timeoutMethods.size}, keptAwake=${keptAwakeMethods.size}, " +
                "inattentive=${inattentiveMethods.size}, sleep=${groupSleepMethods.size + legacySleepMethods.size}, " +
                "deopt=$deoptCount, skipPolicy=$skipPolicyHooked"
        )
        return installedIds
    }

    private fun installBroadcastSkipExemption(
        xposed: XposedInterface,
        classLoader: ClassLoader,
        installedIds: MutableSet<String>
    ): Int {
        val bspClass = loadClassOrNull(classLoader, "com.android.server.am.BroadcastSkipPolicy") ?: return 0
        val brClass = loadClassOrNull(classLoader, "com.android.server.am.BroadcastRecord") ?: return 0
        val intentField = findFieldRecursive(brClass, "intent")?.apply { isAccessible = true } ?: return 0
        val callingUidField = findFieldRecursive(brClass, "callingUid")?.apply { isAccessible = true } ?: return 0

        val targetMethod = bspClass.declaredMethods.firstOrNull {
            it.name == "shouldSkipMessage" &&
                it.parameterCount == 2 &&
                it.parameterTypes[1] == ResolveInfo::class.java
        } ?: return 0

        val id = "bsp_allow_screen_off_sync"
        var count = 0
        runCatching {
            xposed.hook(targetMethod)
                .setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val record = chain.args.getOrNull(0)
                    val resolveInfo = chain.args.getOrNull(1) as? ResolveInfo
                    if (record != null && resolveInfo != null) {
                        val pkg = resolveInfo.activityInfo?.packageName
                        if (pkg == XposedKeys.TARGET_PACKAGE) {
                            val uid = runCatching { callingUidField.getInt(record) }.getOrDefault(-1)
                            val intent = runCatching { intentField.get(record) as? Intent }.getOrNull()
                            if (uid == Process.SYSTEM_UID && intent?.action == XposedKeys.ACTION_SYSTEM_SCREEN_OFF) {
                                return@intercept null
                            }
                        }
                    }
                    chain.proceed()
                }
            installedIds += id
            count++
            // Deoptimize the (BroadcastRecord, Object) wrapper in case ART inlined the final ResolveInfo overload
            bspClass.declaredMethods
                .filter { it.name == "shouldSkipMessage" && it.parameterCount == 2 && it.parameterTypes[1] == Any::class.java }
                .forEach { wrapper -> runCatching { xposed.deoptimize(wrapper) } }
        }.onFailure {
            xposed.log(Log.WARN, TAG, "Failed hooking BroadcastSkipPolicy.shouldSkipMessage", it)
        }
        return count
    }

    private fun captureInstance(instance: Any?) {
        if (instance == null) return
        if (pmsRef?.get() !== instance) {
            pmsRef = WeakReference(instance)
        }
    }

    private fun handlePossibleManualSleep(pms: Any?, reason: Int) {
        if (!isEffectivelyActive()) return
        if (!autoDisableOnScreenOff) return
        if (reason == SLEEP_REASON_TIMEOUT || reason == SLEEP_REASON_INATTENTIVE) return

        Log.i(TAG, "Manual screen-off detected in system_server (reason=$reason), suppressing AlwaysOn")
        suppressedAtNonce = toggleNonce
        notifyAppManualScreenOff(pms)
    }

    private fun notifyAppManualScreenOff(pms: Any?) {
        val ctx = runCatching { contextField?.get(pms) as? Context }.getOrNull() ?: return
        // Post off PowerManagerService.mLock to avoid any PMS -> AMS lock-order contention
        Handler(Looper.getMainLooper()).post {
            val token = Binder.clearCallingIdentity()
            try {
                val intent = Intent(XposedKeys.ACTION_SYSTEM_SCREEN_OFF).apply {
                    component = ComponentName(XposedKeys.TARGET_PACKAGE, XposedKeys.SYSTEM_SCREEN_OFF_RECEIVER)
                    addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                }
                val sendAsUser = runCatching {
                    Context::class.java.getMethod("sendBroadcastAsUser", Intent::class.java, UserHandle::class.java)
                }.getOrNull()
                if (sendAsUser != null) {
                    val allUser = runCatching {
                        UserHandle::class.java.getDeclaredField("ALL")
                            .apply { isAccessible = true }
                            .get(null) as? UserHandle
                    }.getOrNull()
                    if (allUser != null) {
                        sendAsUser.invoke(ctx, intent, allUser)
                        return@post
                    }
                }
                ctx.sendBroadcast(intent)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to notify app about manual screen-off", t)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    /**
     * Immediately wakes PowerManagerService's state machine when the user toggles AlwaysOn
     * or changes brightness mode via RemotePreferences.
     */
    fun notifyConfigChanged() {
        val pms = pmsRef?.get() ?: return
        val lock = runCatching { lockField?.get(pms) }.getOrNull() ?: return
        val dirtyF = dirtyField ?: return
        val updateMethod = updatePowerStateMethod ?: return

        runCatching {
            synchronized(lock) {
                val currentDirty = dirtyF.getInt(pms)
                // Mark user activity, wake locks, stay-on, and settings dirty
                dirtyF.setInt(pms, currentDirty or 0x01AF)
                updateMethod.invoke(pms)
            }
        }.onFailure {
            Log.w(TAG, "Failed to trigger updatePowerStateLocked", it)
        }
    }

    internal fun loadClassOrNull(classLoader: ClassLoader, name: String): Class<*>? =
        runCatching { classLoader.loadClass(name) }.getOrNull()

    internal fun findFieldRecursive(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null) {
            runCatching { return cur.getDeclaredField(name) }
            cur = cur.superclass
        }
        return null
    }
}
