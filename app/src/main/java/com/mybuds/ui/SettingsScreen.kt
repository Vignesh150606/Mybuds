package com.mybuds.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mybuds.R

class SettingsActions(
    val addWidget: () -> Unit = {},
    val addNoiseTile: () -> Unit = {},
    val addRoomTile: () -> Unit = {},
    val addPauseTile: () -> Unit = {},
    val openDual: () -> Unit = {},
    val changeBuds: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
    val openDiagnostics: () -> Unit = {},
    val back: () -> Unit = {},
)

/** What is set up once and then left alone. */
@Composable
fun SettingsScreen(budsName: String, unrestricted: Boolean, actions: SettingsActions) {
    Page("Settings", actions.back) {
        if (!unrestricted) item { KeepRunning(actions.openAppSettings, Modifier.padding(bottom = 12.dp)) }
        item { SectionTitle("Your buds", top = 8) }
        item {
            Group {
                LinkRow("Dual connection", "Stay connected to two devices at once", R.drawable.ic_devices, onClick = actions.openDual)
                LinkRow("Use different buds", budsName, R.drawable.ic_buds, onClick = actions.changeBuds)
            }
        }
        item { SectionTitle("Add to your home screen") }
        item {
            Group {
                LinkRow("Buds widget", "Battery, time left and noise modes", R.drawable.ic_battery, onClick = actions.addWidget)
            }
        }
        item { SectionTitle("Add to quick settings") }
        item {
            Group {
                LinkRow("Noise mode", "Each tap moves to the next mode", R.drawable.ic_mode_anc, onClick = actions.addNoiseTile)
                LinkRow("Room Listener", "Tap to start or stop listening", R.drawable.ic_room, onClick = actions.addRoomTile)
                LinkRow("Pause to transparency", "Tap to turn that automation on or off", R.drawable.ic_pause, onClick = actions.addPauseTile)
            }
        }
        item { SectionTitle("Help") }
        item {
            Group {
                LinkRow("Diagnostics", "Check the connection and share a log", R.drawable.ic_diagnostics, onClick = actions.openDiagnostics)
            }
        }
    }
}
