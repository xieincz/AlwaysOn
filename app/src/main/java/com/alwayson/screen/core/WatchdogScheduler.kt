package com.alwayson.screen.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.alwayson.screen.receiver.AlwaysOnActionReceiver
import com.alwayson.screen.service.WatchdogJobService

object WatchdogScheduler {

    private const val WATCHDOG_JOB_ID = 4101
    private const val WATCHDOG_ALARM_REQ = 4102
    private const val TIMER_ALARM_REQ = 4103
    private const val WATCHDOG_INTERVAL_MS = 10L * 60L * 1000L // 10 min

    fun scheduleWatchdog(context: Context) {
        // 1. Inexact alarm for periodic self-check while active
        val am = context.getSystemService(AlarmManager::class.java)
        if (am != null) {
            val triggerAt = SystemClock.elapsedRealtime() + WATCHDOG_INTERVAL_MS
            val pi = watchdogPendingIntent(context)
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, triggerAt, pi)
            }
        }
        // 2. Periodic JobScheduler (15 min minimum interval)
        val js = context.getSystemService(JobScheduler::class.java)
        if (js != null && js.getPendingJob(WATCHDOG_JOB_ID) == null) {
            val job = JobInfo.Builder(
                WATCHDOG_JOB_ID,
                ComponentName(context, WatchdogJobService::class.java)
            )
                .setPeriodic(15L * 60L * 1000L)
                .setPersisted(false)
                .build()
            runCatching { js.schedule(job) }
        }
    }

    fun cancelWatchdog(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am?.cancel(watchdogPendingIntent(context))
        val js = context.getSystemService(JobScheduler::class.java)
        js?.cancel(WATCHDOG_JOB_ID)
    }

    fun scheduleTimerExpiration(context: Context, expireAtElapsed: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = timerPendingIntent(context)
        am.cancel(pi)
        if (expireAtElapsed > SystemClock.elapsedRealtime()) {
            runCatching {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, expireAtElapsed, pi)
            }
        }
    }

    fun cancelTimerExpiration(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(timerPendingIntent(context))
    }

    private fun watchdogPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, AlwaysOnActionReceiver::class.java).apply {
            action = AlwaysOnActionReceiver.ACTION_WATCHDOG_CHECK
        }
        return PendingIntent.getBroadcast(
            context,
            WATCHDOG_ALARM_REQ,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun timerPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, AlwaysOnActionReceiver::class.java).apply {
            action = AlwaysOnActionReceiver.ACTION_TIMER_EXPIRED
        }
        return PendingIntent.getBroadcast(
            context,
            TIMER_ALARM_REQ,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
