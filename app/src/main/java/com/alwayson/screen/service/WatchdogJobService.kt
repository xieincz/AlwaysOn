package com.alwayson.screen.service

import android.app.job.JobParameters
import android.app.job.JobService
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.PrefsStore
import com.alwayson.screen.core.WatchdogScheduler

class WatchdogJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        val prefs = PrefsStore(this)
        if (prefs.isActive && prefs.keepAliveWatchdog) {
            AlwaysOnController.reapplyIfActive(this, isRecovery = true)
        } else {
            WatchdogScheduler.cancelWatchdog(this)
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
