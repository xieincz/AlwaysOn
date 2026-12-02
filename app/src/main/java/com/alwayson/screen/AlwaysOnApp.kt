package com.alwayson.screen

import android.app.Application
import com.alwayson.screen.core.XposedBridgeManager

class AlwaysOnApp : Application() {

    override fun onCreate() {
        super.onCreate()
        XposedBridgeManager.init(this)
    }
}
