package com.mybuds.automation

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mybuds.hub
import com.mybuds.quick.BudsWidget

/** Starts the automation when the chosen buds connect to the phone, and corrects the widget when they go. */
class BudsConnectedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            // The app may have been closed since the widget last heard from the buds.
            BudsWidget.show(context)
            return
        }
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val hub = context.hub
        if (!AutomationService.hasPermission(context) || AutomationService.gaveUpRecently(hub)) return
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        if (device.address != hub.savedAddress || !hub.rule.value.anyOn) return
        try {
            AutomationService.start(context, budsJustConnected = true)
        } catch (e: IllegalStateException) {
            hub.log("Automation could not start in the background: ${e.message}")
        }
    }
}
