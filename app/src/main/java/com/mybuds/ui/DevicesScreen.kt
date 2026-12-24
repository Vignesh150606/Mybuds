package com.mybuds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.mybuds.BudsState
import com.mybuds.R
import com.mybuds.protocol.SwitchId

/** Lets the buds stay connected to two devices, and shows which. */
@Composable
fun DualConnectionScreen(buds: BudsState, actions: BudsActions, read: () -> Unit, back: () -> Unit) {
    val settings = buds.settings
    BudsPage("Dual connection", buds, read, back) {
        val on = settings.switches[SwitchId.DUAL_CONNECTION]
        if (on != null) {
            item {
                Group {
                    SwitchRow("Connect to two devices", "The buds may disconnect for a moment when you change this", on, R.drawable.ic_devices) {
                        actions.setSwitch(SwitchId.DUAL_CONNECTION, it)
                    }
                }
            }
        }
        val devices = settings.linkedDevices.orEmpty()
        if (devices.isNotEmpty()) {
            item { SectionTitle("Devices your buds know") }
            item {
                Group {
                    devices.forEach { device ->
                        RowBody(
                            device.name.ifBlank { "Unnamed device" },
                            when {
                                device.thisPhone -> "This phone"
                                device.connected -> "Connected"
                                else -> "Not connected"
                            },
                            trailing = {
                                if (device.connected || device.thisPhone) Dot(MaterialTheme.colorScheme.primary)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Plays a loud sound from the buds. Always asks first, because it could hurt with a bud in the ear. */
@Composable
fun FindScreen(buds: BudsState, actions: BudsActions, back: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    // Leaving the page or the app stops the sound.
    LifecycleStartEffect(Unit) {
        onStopOrDispose { actions.stopFinding() }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Are both buds out of your ears?") },
            text = {
                Text(
                    (if (buds.inEar == true) "The buds say one is still in. " else "") +
                        "The sound is loud and could hurt your hearing.",
                )
            },
            confirmButton = {
                TextButton({
                    asking = false
                    actions.startFinding()
                }) { Text("Both are out, play it") }
            },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel") } },
        )
    }

    BudsPage("Find my buds", buds, read = {}, back) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = Edge), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(ground(null))
                        .padding(horizontal = 36.dp, vertical = 48.dp),
                ) { BudsPair(connected = true, ringing = buds.finding) }
                Text(
                    if (buds.finding) "Your buds are playing a sound. It stops after half a minute."
                    else "Play a loud sound from your buds to find them nearby. They need to be out of the case and connected.",
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (buds.finding) Button(actions.stopFinding, Modifier.fillMaxWidth()) { Text("Stop") }
                else Button({ asking = true }, Modifier.fillMaxWidth()) { Text("Play sound") }
            }
        }
    }
}
