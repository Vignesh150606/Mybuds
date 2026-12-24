package com.mybuds.automation

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mybuds.hub

/** Starts the automation when the chosen buds connect to the phone. */
class BudsConnectedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val hub = context.hub
        if (!AutomationService.hasPermission(context) || AutomationService.gaveUpRecently(hub)) return
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (device.address != hub.savedAddress || !hub.rule.value.switchOnPause) return
        try {
            AutomationService.start(context, budsJustConnected = true)
        } catch (e: IllegalStateException) {
            hub.log("Automation could not start in the background: ${e.message}")
        }
    }
}
