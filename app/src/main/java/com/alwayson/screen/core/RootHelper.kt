package com.alwayson.screen.core

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

object RootHelper {

    data class CommandResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String
    ) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    data class WhitelistResult(
        val rootAvailable: Boolean,
        val appliedSteps: Int,
        val detail: String
    )

    fun runSuCommand(command: String, timeoutSec: Long = 5L): CommandResult {
        var process: java.lang.Process? = null
        return try {
            process = ProcessBuilder("su", "-c", command).start()
            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return CommandResult(-1, "", "timeout")
            }
            val out = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().trim() }
            val err = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText().trim() }
            CommandResult(process.exitValue(), out, err)
        } catch (t: Throwable) {
            CommandResult(-1, "", t.message ?: "error")
        } finally {
            runCatching { process?.destroy() }
        }
    }

    fun isRootAvailable(): Boolean {
        val res = runSuCommand("id", timeoutSec = 4L)
        return res.isSuccess && res.stdout.contains("uid=0")
    }

    fun applyBackgroundWhitelistAndPermissions(context: Context): WhitelistResult {
        if (!isRootAvailable()) {
            return WhitelistResult(false, 0, "su unavailable or denied")
        }
        val pkg = context.packageName
        val commands = mutableListOf(
            "dumpsys deviceidle whitelist +$pkg",
            "cmd appops set $pkg RUN_IN_BACKGROUND allow",
            "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow",
            "cmd appops set $pkg WRITE_SETTINGS allow",
            "cmd appops set $pkg SYSTEM_ALERT_WINDOW allow",
            "am set-standby-bucket $pkg active"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            commands.add("pm grant $pkg android.permission.POST_NOTIFICATIONS")
        }
        // Best-effort OEM ops (MIUI / ColorOS)
        val optionalCommands = listOf(
            "cmd appops set $pkg AUTO_START allow",
            "cmd appops set $pkg 10008 allow"
        )
        var ok = 0
        for (cmd in commands) {
            if (runSuCommand(cmd).isSuccess) ok++
        }
        for (cmd in optionalCommands) {
            runSuCommand(cmd)
        }
        return WhitelistResult(true, ok, "$ok/${commands.size}")
    }

    fun protectCurrentProcessOom(): Boolean {
        val pid = Process.myPid()
        val res = runSuCommand("echo -800 > /proc/$pid/oom_score_adj")
        return res.isSuccess
    }

    fun writeScreenOffTimeoutViaRoot(timeoutMs: Int): Boolean {
        return runSuCommand("settings put system screen_off_timeout $timeoutMs").isSuccess
    }

    fun readScreenOffTimeoutViaRoot(): Int? {
        val res = runSuCommand("settings get system screen_off_timeout")
        if (!res.isSuccess) return null
        return res.stdout.trim().toIntOrNull()
    }
}
