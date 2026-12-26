package com.mybuds.quick

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mybuds.R
import com.mybuds.hub
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Each tap moves to the next noise mode: ANC, off, transparency. */
class NoiseModeTile : TileService() {
    private val scope = MainScope()
    private var showing: Job? = null

    override fun onStartListening() {
        showing?.cancel()
        showing = scope.launch { combine(hub.state, hub.quickMode.state, hub.headphones, BudsStatus::of).distinctUntilChanged().collect(::show) }
    }

    override fun onStopListening() {
        showing?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        // Runs in the app, because Android lets go of the tile when the panel closes.
        hub.quickMode.to(hub.quickMode.next())
    }

    private fun show(status: BudsStatus) {
        val tile = qsTile ?: return
        val on = status.mode == ANC_MODE || status.mode == TRANSPARENCY_MODE
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        // Some phones show only the label, so the mode goes there.
        tile.label = modeName(status.mode)
        tile.subtitle = status.line
        tile.stateDescription = status.line
        tile.icon = Icon.createWithResource(this, modeIcon(status.mode))
        tile.updateTile()
    }
}

internal fun modeIcon(code: Int?) = when (code) {
    ANC_MODE -> R.drawable.ic_mode_anc
    TRANSPARENCY_MODE -> R.drawable.ic_mode_transparency
    else -> R.drawable.ic_mode_off
}
