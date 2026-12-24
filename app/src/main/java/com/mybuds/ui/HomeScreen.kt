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
import com.mybuds.Connection
import com.mybuds.Failure
import com.mybuds.PairedDevice
import com.mybuds.R
import com.mybuds.ScreenState
import com.mybuds.automation.RuleSettings
import com.mybuds.protocol.TRANSPARENCY_MODE

private val DELAYS = listOf(1_000L, 2_000L, 5_000L, 10_000L)

class HomeActions(
    val select: (PairedDevice?) -> Unit = {},
    val updateRule: (RuleSettings) -> Unit = {},
    val retry: () -> Unit = {},
    val openDiagnostics: () -> Unit = {},
    val openBluetoothSettings: () -> Unit = {},
    val openBatterySettings: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: ScreenState, unrestricted: Boolean, actions: HomeActions) {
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
            item { SectionTitle("When media pauses") }
            item { PauseSettings(state.rule, actions.updateRule) }
            if (state.rule.switchOnPause && !unrestricted) item { BatteryAdvice(actions.openBatterySettings) }
            item {
                HorizontalDivider(Modifier.padding(horizontal = Edge, vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button, onClick = actions.openDiagnostics)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Edge, vertical = 12.dp),
                ) {
                    Text("Diagnostics", style = MaterialTheme.typography.bodyLarge)
                    Supporting("Test mode codes and share the connection log")
                }
            }
        }
    }
}

@Composable
private fun BudsStatus(state: ScreenState, retry: () -> Unit) {
    val connection = state.buds.connection
    val failed = connection is Connection.Failed && connection.why != Failure.REFUSED
    val text = when (connection) {
        Connection.Idle -> if (state.rule.switchOnPause) "Waiting for your buds to connect" else "Not connected"
        is Connection.Trying -> "Connecting"
        is Connection.Ready ->
            if (state.buds.reportedMode == TRANSPARENCY_MODE) "Connected, in transparency" else "Connected"
        is Connection.Failed -> when (connection.why) {
            Failure.REFUSED -> "Couldn't reach the buds. Take them out of the case, and close HeyMelody if it's open."
            Failure.SILENT -> "The buds didn't answer. Open Diagnostics and share the log."
            Failure.DROPPED ->
                if (state.rule.switchOnPause) "The connection dropped. Trying again shortly." else "The connection dropped."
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
private fun PauseSettings(rule: RuleSettings, update: (RuleSettings) -> Unit) {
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
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, supporting: String, checked: Boolean, onChange: (Boolean) -> Unit) {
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
            Supporting(supporting)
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
private fun Supporting(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun BackButton(onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back") }
}
