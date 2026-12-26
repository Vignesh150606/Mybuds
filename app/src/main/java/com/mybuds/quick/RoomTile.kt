package com.mybuds.quick

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mybuds.hub
import com.mybuds.room.RoomListenerService
import com.mybuds.room.RoomSwitchActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Starts and stops Room Listener. */
class RoomTile : TileService() {
    private val scope = MainScope()
    private var showing: Job? = null

    override fun onStartListening() {
        showing?.cancel()
        showing = scope.launch { hub.room.state.collect { show(it.listening) } }
    }

    override fun onStopListening() {
        showing?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        if (hub.room.state.value.listening) {
            RoomListenerService.stop(this)
        } else {
            // Android gives the microphone only to something on screen, and a tile doesn't count.
            startAndClose(Intent(this, RoomSwitchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun show(listening: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (listening) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (listening) "Listening" else "Off"
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The replacement needs Android 14.
    private fun startAndClose(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
