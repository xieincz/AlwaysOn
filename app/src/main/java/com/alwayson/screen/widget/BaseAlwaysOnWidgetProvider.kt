package com.alwayson.screen.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.alwayson.screen.R
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.LocaleHelper
import com.alwayson.screen.receiver.AlwaysOnActionReceiver

abstract class BaseAlwaysOnWidgetProvider : AppWidgetProvider() {

    protected abstract val isWide: Boolean

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, widgetId, isWide)
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx) ?: return
            val smallIds = manager.getAppWidgetIds(ComponentName(appCtx, AlwaysOnWidgetSmall::class.java))
            for (id in smallIds) {
                updateSingleWidget(appCtx, manager, id, isWide = false)
            }
            val wideIds = manager.getAppWidgetIds(ComponentName(appCtx, AlwaysOnWidgetWide::class.java))
            for (id in wideIds) {
                updateSingleWidget(appCtx, manager, id, isWide = true)
            }
        }

        private fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            isWide: Boolean
        ) {
            val localized = LocaleHelper.wrap(context)
            val active = AlwaysOnController.isActive(context)
            val remainMin = AlwaysOnController.getRemainingMinutes(context)

            val toggleIntent = Intent(context, AlwaysOnActionReceiver::class.java).apply {
                action = AlwaysOnActionReceiver.ACTION_TOGGLE
            }
            val pi = PendingIntent.getBroadcast(
                context,
                if (isWide) 202 else 201,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val layoutId = if (isWide) R.layout.widget_wide else R.layout.widget_small
            val views = RemoteViews(context.packageName, layoutId)
            views.setOnClickPendingIntent(R.id.widget_root, pi)

            val bgRes = if (active) R.drawable.bg_widget_active else R.drawable.bg_widget_inactive
            views.setInt(R.id.widget_root, "setBackgroundResource", bgRes)

            val iconRes = if (active) R.drawable.ic_widget_sun_on else R.drawable.ic_widget_sun_off
            views.setImageViewResource(R.id.widget_icon, iconRes)

            if (isWide) {
                views.setTextViewText(R.id.widget_title, localized.getString(R.string.app_name))
                val statusText = when {
                    active && remainMin > 0 -> localized.getString(R.string.tile_subtitle_timer, remainMin)
                    active -> localized.getString(R.string.status_on)
                    else -> localized.getString(R.string.status_off)
                }
                views.setTextViewText(R.id.widget_status, statusText)
                val titleColor = localized.getColor(
                    if (active) R.color.widget_text_active else R.color.widget_text_inactive
                )
                val subColor = localized.getColor(
                    if (active) R.color.widget_subtext_active else R.color.widget_subtext_inactive
                )
                views.setTextColor(R.id.widget_title, titleColor)
                views.setTextColor(R.id.widget_status, subColor)
            }

            runCatching {
                manager.updateAppWidget(widgetId, views)
            }
        }
    }
}

class AlwaysOnWidgetSmall : BaseAlwaysOnWidgetProvider() {
    override val isWide: Boolean = false
}

class AlwaysOnWidgetWide : BaseAlwaysOnWidgetProvider() {
    override val isWide: Boolean = true
}
