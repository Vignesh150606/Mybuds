package com.mybuds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mybuds.Connection
import com.mybuds.Failure
import com.mybuds.Heard
import com.mybuds.PairedDevice
import com.mybuds.ScreenState
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.Battery
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE

val MODES = listOf(TRANSPARENCY_MODE to "Transparency", ANC_MODE to "ANC", OFF_MODE to "Off")

class TestScreenActions(
    val select: (PairedDevice?) -> Unit = {},
    val connect: () -> Unit = {},
    val disconnect: () -> Unit = {},
    val sendMode: (Int) -> Unit = {},
    val recordHeard: (Int, Heard) -> Unit = { _, _ -> },
    val checkFeatures: () -> Unit = {},
    val shareLog: () -> Unit = {},
    val openBluetoothSettings: () -> Unit = {},
    val back: () -> Unit = {},
)

@Composable
fun TestScreen(state: ScreenState, actions: TestScreenActions) {
    val connection = state.buds.connection
    Page(
        "Diagnostics", actions.back,
        actions = {
            if (state.selected != null && connection !is Connection.Trying && state.devices.size > 1) {
                TextButton(onClick = { actions.select(null) }) { Text("Change") }
            }
        },
        bottomBar = { BottomActions(state, actions) },
    ) {
        if (state.selected == null) {
            devicePicker(state, actions)
        } else {
            item { Status(state) }
            if (connection is Connection.Ready) {
                modeTest(state, actions)
                item { FeatureCheck(actions.checkFeatures) }
            }
            if (state.log.isNotEmpty()) log(state.log)
        }
    }
}

internal fun LazyListScope.devicePicker(state: ScreenState, actions: TestScreenActions) {
    if (state.devices.isEmpty()) {
        item {
            Column(Modifier.padding(horizontal = Edge + 8.dp, vertical = 24.dp), Arrangement.spacedBy(16.dp)) {
                Text(
                    if (state.bluetoothOn) "No paired devices. Pair your buds in Bluetooth settings, then come back."
                    else "Bluetooth is off. Turn it on to find your buds.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Button(onClick = actions.openBluetoothSettings) { Text("Open Bluetooth settings") }
            }
        }
        return
    }
    item { SectionTitle("Choose your buds") }
    item {
        Group {
            state.devices.forEach { device ->
                RowBody(device.name, null, Modifier.clickable(role = Role.Button) { actions.select(device) })
            }
        }
    }
}

@Composable
private fun Status(state: ScreenState) {
    val connection = state.buds.connection
    Column(Modifier.fillMaxWidth().padding(horizontal = Edge + 8.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        Text(
            when (connection) {
                Connection.Idle ->
                    "Not connected. Close HeyMelody and any earbud settings page first, because they can block this app."
                is Connection.Trying -> "Trying ${connection.label}. This can take up to a minute."
                is Connection.Ready -> "Connected. The buds are answering."
                is Connection.Failed -> when (connection.why) {
                    Failure.REFUSED ->
                        "Couldn't connect. Check that the buds are out of the case and playing sound from this phone, then try again."
                    Failure.SILENT ->
                        "Connected, but the buds didn't answer. Share the log so the next step can be worked out."
                    Failure.DROPPED -> "The connection dropped. Take the buds out of the case and connect again."
                }
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
            color = if (connection is Connection.Failed) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface,
        )
        if (connection is Connection.Trying) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.battery?.let { BatteryRow(it) }
    }
}

@Composable
private fun BatteryRow(battery: Battery) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        BatteryPart("Left", battery.left, Modifier.weight(1f))
        BatteryPart("Right", battery.right, Modifier.weight(1f))
        BatteryPart("Case", battery.case, Modifier.weight(1f))
    }
}

@Composable
private fun BatteryPart(name: String, level: BatteryLevel?, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(level?.let { "${it.percent}%" } ?: "Unknown", style = MaterialTheme.typography.titleMedium)
        if (level?.charging == true) {
            Text("Charging", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun LazyListScope.modeTest(state: ScreenState, actions: TestScreenActions) {
    item {
        SectionTitle("Test the modes")
        Text(
            "Wear both buds. Send a mode, listen, then pick what you hear.",
            Modifier.padding(horizontal = Edge + 8.dp).padding(bottom = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    item {
        Group { MODES.forEach { (code, name) -> ModeCodeRow(code, name, state, actions) } }
    }
    item {
        val mode = state.buds.reportedMode
        Text(
            "Then press and hold a bud to change modes yourself. " +
                if (mode == null) "The buds haven't reported a mode yet." else "The buds now report code ${code(mode)}.",
            Modifier.padding(horizontal = Edge + 8.dp, vertical = 16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun FeatureCheck(onCheck: () -> Unit) {
    SectionTitle("Features")
    Column(Modifier.padding(horizontal = Edge + 8.dp).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
        Text(
            "Asks the buds what they support and adds the answers to the log. This doesn't change any settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilledTonalButton(onCheck) { Text("Check features") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModeCodeRow(code: Int, name: String, state: ScreenState, actions: TestScreenActions) {
    val heard = state.heard[code]
    Column(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$name, code ${code(code)}", style = MaterialTheme.typography.titleMedium)
                val note = when {
                    state.buds.refusedMode == code -> "The buds didn't accept this code"
                    state.buds.reportedMode == code -> "Active, confirmed by the buds"
                    else -> null
                }
                if (note != null) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.buds.refusedMode == code) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FilledTonalButton(onClick = { actions.sendMode(code) }) { Text("Send") }
        }
        if (state.lastSent == code || heard != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Heard.entries.forEach { option ->
                    FilterChip(
                        selected = heard == option,
                        onClick = { actions.recordHeard(code, option) },
                        label = { Text(option.label) },
                    )
                }
            }
        }
    }
}

private fun LazyListScope.log(lines: List<String>) {
    item { SectionTitle("Log") }
    // Newest first, so progress shows without scrolling.
    items(lines.asReversed()) { line ->
        Text(
            line,
            Modifier.padding(horizontal = Edge + 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BottomActions(state: ScreenState, actions: TestScreenActions) {
    if (state.selected == null) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Edge, vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val wide = Modifier.weight(1f)
            if (state.log.isNotEmpty()) {
                OutlinedButton(actions.shareLog, wide) { Text("Share log") }
            }
            when (state.buds.connection) {
                Connection.Idle -> Button(actions.connect, wide) { Text("Connect") }
                is Connection.Trying -> OutlinedButton(actions.disconnect, wide) { Text("Cancel") }
                is Connection.Ready -> OutlinedButton(actions.disconnect, wide) { Text("Disconnect") }
                is Connection.Failed -> Button(actions.connect, wide) { Text("Try again") }
            }
        }
    }
}

@Composable
fun PermissionScreen(refused: Boolean, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            Arrangement.spacedBy(16.dp, Alignment.Bottom),
        ) {
            Box(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(ground(TRANSPARENCY_MODE)).padding(vertical = 48.dp),
                Alignment.Center,
            ) {
                SoundField(TRANSPARENCY_MODE, Modifier.matchParentSize())
                BudsPair(connected = true, Modifier.padding(horizontal = 24.dp))
            }
            Text("Let Mybuds reach your buds", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(
                "Mybuds needs the Nearby devices permission to connect over Bluetooth. It doesn't use your location.",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (refused) {
                Text(
                    "The permission is still off. If Android no longer asks, turn on Nearby devices in the app's settings.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onOpenSettings, Modifier.fillMaxWidth()) { Text("Open app settings") }
            }
            Button(onAllow, Modifier.fillMaxWidth()) { Text("Allow Bluetooth") }
        }
    }
}

private fun code(value: Int) = "%02X".format(value)
