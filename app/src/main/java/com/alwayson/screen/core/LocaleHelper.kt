package com.alwayson.screen.core

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

object LocaleHelper {

    fun wrap(base: Context): Context {
        val mode = PrefsStore(base).languageMode
        if (mode == PrefsStore.LANG_SYSTEM) return base
        val targetLocale = when (mode) {
            PrefsStore.LANG_ZH -> Locale.SIMPLIFIED_CHINESE
            PrefsStore.LANG_EN -> Locale.ENGLISH
            else -> return base
        }
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(targetLocale))
        return base.createConfigurationContext(config)
    }
}
