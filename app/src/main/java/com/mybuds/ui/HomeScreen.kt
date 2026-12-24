package com.mybuds.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.Connection
import com.mybuds.Failure
import com.mybuds.PairedDevice
import com.mybuds.R
import com.mybuds.ScreenState
import com.mybuds.automation.RuleSettings
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE

internal val NOISE_MODES = listOf(ANC_MODE to "ANC", OFF_MODE to "Off", TRANSPARENCY_MODE to "Transparency")
private val DELAYS = listOf(1_000L, 2_000L, 5_000L, 10_000L)
private val BATTERY_LEVELS = listOf(0, 10, 20, 30)

class HomeActions(
    val select: (PairedDevice?) -> Unit = {},
    val updateRule: (RuleSettings) -> Unit = {},
    val setMode: (Int) -> Unit = {},
    val retry: () -> Unit = {},
    val openApps: () -> Unit = {},
    val openAppSounds: () -> Unit = {},
    val openSound: () -> Unit = {},
    val openTouch: () -> Unit = {},
    val openDual: () -> Unit = {},
    val openFind: () -> Unit = {},
    val openDiagnostics: () -> Unit = {},
    val openBluetoothSettings: () -> Unit = {},
    val openBatterySettings: () -> Unit = {},
    val openNotificationSettings: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: ScreenState, unrestricted: Boolean, notificationsOn: Boolean, actions: HomeActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.selected?.name ?: "Mybuds") },
                actions = {
                    if (state.selected != null && state.devices.size > 1) {
                        TextButton(onClick = { actions.select(null) }) { Text("Change") }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (state.selected == null) {
                devicePicker(state, TestScreenActions(select = actions.select, openBluetoothSettings = actions.openBluetoothSettings))
                return@LazyColumn
            }
            item { BudsStatus(state, actions.retry) }
            if (state.buds.reportedMode != null) item { NoiseMode(state.buds, actions.setMode) }
            item { SectionTitle("When media pauses") }
            item { PauseSettings(state.rule, actions.updateRule, actions.openApps) }
            item { SectionTitle("During calls") }
            item {
                SwitchRow(
                    "Switch to transparency",
                    "Lets you hear yourself, then goes back when the call ends",
                    state.rule.duringCalls,
                ) { actions.updateRule(state.rule.copy(duringCalls = it)) }
            }
            item { SectionTitle("When your buds connect") }
            item { ConnectSettings(state.rule, actions.updateRule) }
            item { SectionTitle("When an app plays") }
            item {
                val count = state.rule.appSounds.size
                LinkRow(
                    "Sound for each app",
                    when {
                        count == 1 -> "1 app has its own equaliser"
                        count > 1 -> "$count apps have their own equaliser"
                        else -> "Give music and videos their own equaliser"
                    },
                    actions.openAppSounds,
                )
            }
            item { SectionTitle("Low battery") }
            item { LowBatterySettings(state.rule, actions.updateRule, notificationsOn, actions.openNotificationSettings) }
            if (state.rule.anyOn && !unrestricted) item { BatteryAdvice(actions.openBatterySettings) }
            item { SectionTitle("Your buds") }
            item { LinkRow("Sound", "Equaliser, bass and game mode", actions.openSound) }
            item { LinkRow("Touch controls", "What taps and holds do, and taking photos", actions.openTouch) }
            item { LinkRow("Dual connection", "Stay connected to two devices", actions.openDual) }
            item { LinkRow("Find my buds", "Play a loud sound from them", actions.openFind) }
            item {
                HorizontalDivider(Modifier.padding(horizontal = Edge, vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                LinkRow("Diagnostics", "Test mode codes and share the connection log", actions.openDiagnostics)
            }
        }
    }
}

@Composable
private fun BudsStatus(state: ScreenState, retry: () -> Unit) {
    val connection = state.buds.connection
    val failed = connection is Connection.Failed && connection.why != Failure.REFUSED
    val text = when (connection) {
        Connection.Idle -> if (state.rule.anyOn) "Waiting for your buds to connect" else "Not connected"
        is Connection.Trying -> "Connecting"
        is Connection.Ready -> "Connected"
        is Connection.Failed -> when (connection.why) {
            Failure.REFUSED -> "Couldn't reach the buds. Take them out of the case, and close HeyMelody if it's open."
            Failure.SILENT -> "The buds didn't answer. Open Diagnostics and share the log."
            Failure.DROPPED ->
                if (state.rule.anyOn) "The connection dropped. Trying again shortly." else "The connection dropped."
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp), Arrangement.spacedBy(12.dp)) {
        Text(
            text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (connection is Connection.Trying) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.battery?.let { BatteryRow(it) }
        if (connection is Connection.Idle || connection is Connection.Failed) {
            FilledTonalButton(retry) { Text("Connect now") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PauseSettings(rule: RuleSettings, update: (RuleSettings) -> Unit, openApps: () -> Unit) {
    Column {
        SwitchRow(
            "Switch to transparency",
            "Works with any app that plays audio or video",
            rule.switchOnPause,
        ) { update(rule.copy(switchOnPause = it)) }
        AnimatedVisibility(rule.switchOnPause) {
            Column {
                SwitchRow(
                    "Go back when it resumes",
                    "Returns to the mode you were in, unless you changed it yourself",
                    rule.restoreOnResume,
                ) { update(rule.copy(restoreOnResume = it)) }
                Column(Modifier.padding(horizontal = Edge, vertical = 12.dp)) {
                    Text("Wait before switching", style = MaterialTheme.typography.bodyLarge)
                    Supporting("Stops track changes from counting as a pause")
                    FlowRow(
                        Modifier.padding(top = 4.dp).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DELAYS.forEach { delay ->
                            FilterChip(
                                selected = rule.pauseDelayMs == delay,
                                onClick = { update(rule.copy(pauseDelayMs = delay)) },
                                label = { Text("${delay / 1000} s") },
                            )
                        }
                    }
                }
                val ignored = rule.ignoredApps.size
                LinkRow(
                    "Choose apps",
                    when (ignored) {
                        0 -> "Every app counts"
                        1 -> "1 app ignored"
                        else -> "$ignored apps ignored"
                    },
                    openApps,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LowBatterySettings(
    rule: RuleSettings,
    update: (RuleSettings) -> Unit,
    notificationsOn: Boolean,
    openNotificationSettings: () -> Unit,
) {
    Column(Modifier.padding(horizontal = Edge)) {
        Text("Notify me when a bud drops to", style = MaterialTheme.typography.bodyLarge)
        FlowRow(
            Modifier.padding(top = 4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BATTERY_LEVELS.forEach { percent ->
                FilterChip(
                    selected = rule.lowBatteryPercent == percent,
                    onClick = { update(rule.copy(lowBatteryPercent = percent)) },
                    label = { Text(if (percent == 0) "Off" else "$percent%") },
                )
            }
        }
        if (rule.lowBatteryPercent > 0 && !notificationsOn) {
            Text(
                "Notifications are off for Mybuds, so this can't warn you.",
                Modifier.padding(top = 8.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            FilledTonalButton(openNotificationSettings) { Text("Open notification settings") }
        }
    }
}

@Composable
internal fun LinkRow(title: String, supporting: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = Edge, vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Supporting(supporting)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectSettings(rule: RuleSettings, update: (RuleSettings) -> Unit) {
    Column(Modifier.padding(horizontal = Edge)) {
        Text("Start in", style = MaterialTheme.typography.bodyLarge)
        FlowRow(
            Modifier.padding(top = 4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (listOf(null to "The last mode") + NOISE_MODES).forEach { (mode, name) ->
                FilterChip(
                    selected = rule.modeOnConnect == mode,
                    onClick = { update(rule.copy(modeOnConnect = mode)) },
                    label = { Text(name) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoiseMode(buds: BudsState, setMode: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = Edge, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            NOISE_MODES.forEachIndexed { index, (mode, name) ->
                SegmentedButton(
                    buds.reportedMode == mode,
                    { setMode(mode) },
                    SegmentedButtonDefaults.itemShape(index, NOISE_MODES.size),
                    icon = {}, // The names need the room.
                ) { Text(name, maxLines = 1) }
            }
        }
        if (buds.refusedMode != null) {
            Text(
                "The buds didn't change mode. Try it again.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
internal fun SwitchRow(title: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = Edge, vertical = 12.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Supporting(supporting)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun BatteryAdvice(open: () -> Unit) {
    Column(Modifier.padding(horizontal = Edge, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        Text("Keep it running", style = MaterialTheme.typography.bodyLarge)
        Supporting("Your phone may stop this in the background. In app settings, open Battery and allow background activity.")
        FilledTonalButton(open) { Text("Open app settings") }
    }
}

@Composable
internal fun Supporting(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back") }
}
