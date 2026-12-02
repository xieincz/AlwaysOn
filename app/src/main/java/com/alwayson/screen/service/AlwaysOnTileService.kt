package com.alwayson.screen.service

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.alwayson.screen.R
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.LocaleHelper

class AlwaysOnTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        AlwaysOnController.toggle(this)
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val localized = LocaleHelper.wrap(this)
        val active = AlwaysOnController.isActive(this)
        val remainMin = AlwaysOnController.getRemainingMinutes(this)

        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = localized.getString(R.string.tile_label)
        tile.subtitle = when {
            active && remainMin > 0 -> localized.getString(R.string.tile_subtitle_timer, remainMin)
            active -> localized.getString(R.string.status_on)
            else -> localized.getString(R.string.status_off)
        }
        tile.icon = Icon.createWithResource(
            this,
            if (active) R.drawable.ic_tile_sun else R.drawable.ic_tile_sun_off
        )
        tile.updateTile()
    }

    companion object {
        fun requestSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, AlwaysOnTileService::class.java)
                )
            }
        }
    }
}
