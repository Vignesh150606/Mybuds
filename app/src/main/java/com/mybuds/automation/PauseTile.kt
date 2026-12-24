package com.mybuds.automation

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mybuds.MainActivity
import com.mybuds.hub

/** Turns pause to transparency on and off from quick settings. */
class PauseTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        val hub = hub
        val turnOn = !hub.rule.value.switchOnPause
        if (turnOn && (!AutomationService.hasPermission(this) || hub.savedAddress == null)) {
            openApp()
            return
        }
        hub.updateRule(hub.rule.value.copy(switchOnPause = turnOn))
        if (turnOn) {
            try {
                AutomationService.start(this)
            } catch (e: IllegalStateException) {
                // The setting is saved, and opening the app is always allowed to start the service.
                hub.log("Tile could not start the automation: ${e.message}")
                openApp()
            }
        }
        show()
    }

    private fun show() {
        val tile = qsTile ?: return
        tile.state = if (hub.rule.value.switchOnPause) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The replacement needs Android 14.
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
