package com.mybuds.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mybuds.BudsState
import com.mybuds.Connection
import com.mybuds.Failure
import com.mybuds.PairedDevice
import com.mybuds.R
import com.mybuds.ScreenState
import com.mybuds.automation.RuleSettings
import com.mybuds.automation.TimeLeft
import com.mybuds.automation.timeLeftText
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE

internal val NOISE_MODES = listOf(ANC_MODE to "ANC", OFF_MODE to "Off", TRANSPARENCY_MODE to "Transparency")

class HomeActions(
    val select: (PairedDevice?) -> Unit = {},
    val setMode: (Int) -> Unit = {},
    val retry: () -> Unit = {},
    val updateRule: (RuleSettings) -> Unit = {},
    /** Puts the starting suggestions away for good. */
    val doneStarting: () -> Unit = {},
    val openTouch: (Side) -> Unit = {},
    val openRoom: () -> Unit = {},
    val openStops: () -> Unit = {},
    val openFind: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val openBluetoothSettings: () -> Unit = {},
)

/** The buds themselves: how they are, their noise mode, and what is seldom needed. */
@Composable
fun HomeScreen(state: ScreenState, actions: HomeActions, starting: Boolean = false, onTheWayTo: String? = null, listening: Boolean = false) {
    val mode = state.buds.reportedMode.takeIf { state.buds.connection is Connection.Ready }
    val ground = ground(mode)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column {
            // Stays put while the page scrolls, so the clock is never drawn over text.
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(ground))
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                            .background(ground),
                    ) {
                        StageTitle(state, actions)
                        PairStage(state, mode, actions.openTouch)
                        if (state.buds.connection is Connection.Ready) state.timeLeft?.let { TimeLeftLine(it) }
                    }
                }
                if (state.selected == null) {
                    devicePicker(state, TestScreenActions(select = actions.select, openBluetoothSettings = actions.openBluetoothSettings))
                    item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
                    return@LazyColumn
                }
                item {
                    AnimatedVisibility(mode != null) { NoiseMode(state.buds, actions.setMode) }
                }
                item { Spacer(Modifier.height(16.dp)) }
                if (starting) item { StartHere(state.rule, actions) }
                item { SectionTitle("Tools", top = if (starting) 28 else 8) }
                item {
                    Group {
                        LinkRow(
                            "Room Listener", if (listening) "Listening now" else "Hear a lecture or a talk through your phone",
                            R.drawable.ic_room, onClick = actions.openRoom,
                        )
                        LinkRow(
                            "Wake me at my stop", if (onTheWayTo != null) "On the way to $onTheWayTo" else "Get told before your bus or train stop",
                            R.drawable.ic_place, onClick = actions.openStops,
                        )
                        LinkRow("Find my buds", "Play a loud sound from them", R.drawable.ic_find, onClick = actions.openFind)
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** The three that are useful to anyone, for someone who has just installed the app. */
@Composable
private fun StartHere(rule: RuleSettings, actions: HomeActions) {
    Column {
        SectionTitle("Start with these", top = 20)
        Group {
            SwitchRow("Hear around you when you pause", "Switches to transparency, then back when you play", rule.switchOnPause, R.drawable.ic_pause) {
                actions.updateRule(rule.copy(switchOnPause = it))
            }
            SwitchRow("Start at a safe volume", "Turns music down to ${rule.safeVolumePercent}% each time your buds connect", rule.safeVolume, R.drawable.ic_volume) {
                actions.updateRule(rule.copy(safeVolume = it))
            }
            SwitchRow("Know before they run out", "A notification at 20%", rule.lowBatteryPercent > 0, R.drawable.ic_battery) {
                actions.updateRule(rule.copy(lowBatteryPercent = if (it) 20 else 0))
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Supporting("Change these any time in Automations.", Modifier.weight(1f))
                TextButton(actions.doneStarting) { Text("Done") }
            }
        }
    }
}

@Composable
private fun StageTitle(state: ScreenState, actions: HomeActions) {
    val connection = state.buds.connection
    val failed = connection is Connection.Failed && connection.why != Failure.REFUSED
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 16.dp), Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.selected?.name ?: "Mybuds",
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                // Buds are often named after their owner, and a line with only a 3 on it looks broken.
                autoSize = TextAutoSize.StepBased(15.sp, 24.sp),
            )
            if (state.selected != null) {
                IconButton(actions.openSettings) { Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings") }
            }
        }
        if (state.selected == null) return@Column
        Text(
            when (connection) {
                Connection.Idle -> if (state.rule.anyOn) "Waiting for your buds to connect" else "Not connected"
                is Connection.Trying -> "Connecting"
                is Connection.Ready -> "Connected"
                is Connection.Failed -> when (connection.why) {
                    Failure.REFUSED -> "Couldn't reach the buds. Take them out of the case, and close HeyMelody if it's open."
                    Failure.SILENT -> "The buds didn't answer. Open Settings, then Diagnostics, and share the log."
                    Failure.DROPPED ->
                        if (state.rule.anyOn) "The connection dropped. Trying again shortly." else "The connection dropped."
                }
            },
            Modifier.padding(end = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (connection is Connection.Trying) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp, top = 8.dp))
        }
        if (connection is Connection.Idle || connection is Connection.Failed) {
            Button(actions.retry, Modifier.padding(top = 8.dp)) { Text("Connect now") }
        }
    }
}

/** Under the case: how long until the first bud runs out. */
@Composable
private fun TimeLeftLine(left: TimeLeft) {
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(timeLeftText(left.minutes).replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            if (left.timed) "Timed from your own buds" else "A first guess. Mybuds is still timing yours.",
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        )
    }
}

/** Both buds and the case in the sound around them, each over its own battery level. */
@Composable
private fun PairStage(state: ScreenState, mode: Int?, openTouch: (Side) -> Unit) {
    val ready = state.buds.connection is Connection.Ready
    val battery = state.battery
    Box(Modifier.fillMaxWidth()) {
        SoundField(mode, Modifier.fillMaxWidth().height(220.dp).padding(top = 12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 16.dp, bottom = 20.dp)) {
            val known = battery != null
            BudColumn(Side.LEFT, ready, battery?.left, known, state.selected != null, openTouch)
            Column(Modifier.weight(0.8f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(190.dp), Alignment.BottomCenter) {
                    Case(battery?.case?.charging == true, Modifier.width(76.dp).padding(bottom = 6.dp))
                }
                // The buds give 0 when they are out of the case and can't ask it.
                if (known) Level("Case", battery.case?.takeIf { it.percent > 0 }, Modifier.semantics(mergeDescendants = true) {})
            }
            BudColumn(Side.RIGHT, ready, battery?.right, known, state.selected != null, openTouch)
        }
    }
}

@Composable
private fun RowScope.BudColumn(side: Side, ready: Boolean, level: BatteryLevel?, known: Boolean, selected: Boolean, openTouch: (Side) -> Unit) {
    Column(
        Modifier.weight(1.3f).clip(MaterialTheme.shapes.large)
            .clickable(enabled = selected, onClickLabel = "Open touch controls", role = Role.Button) { openTouch(side) }
            .semantics(mergeDescendants = true) { if (!known) contentDescription = "${side.label} bud" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LiftedBud(side, ready, Modifier.height(190.dp))
        if (known) Level(side.label, level)
    }
}

@Composable
private fun Level(name: String, level: BatteryLevel?, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(level?.let { "${it.percent}%" } ?: "Unknown", style = if (level == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
        Text(name, style = MaterialTheme.typography.bodyMedium)
        if (level?.charging == true) Text("Charging", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun NoiseMode(buds: BudsState, setMode: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = Edge).padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
        PillSelector(
            NOISE_MODES.map { it.second },
            NOISE_MODES.indexOfFirst { it.first == buds.reportedMode },
            ground = MaterialTheme.colorScheme.surfaceContainer,
            top = { ModeGlyph(NOISE_MODES[it].first, Modifier.size(52.dp, 22.dp)) },
        ) { setMode(NOISE_MODES[it].first) }
        if (buds.refusedMode != null) {
            Text(
                "The buds didn't change mode. Try it again.",
                Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
