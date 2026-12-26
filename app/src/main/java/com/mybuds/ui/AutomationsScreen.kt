package com.mybuds.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mybuds.R
import com.mybuds.automation.RuleSettings
import com.mybuds.automation.StartingVolume
import com.mybuds.automation.TimeAlert
import com.mybuds.automation.timeLeftText
import kotlin.math.PI
import kotlin.math.sin

private val DELAYS = listOf(1_000L, 2_000L, 5_000L, 10_000L)
private val BATTERY_LEVELS = listOf(0, 10, 20, 30)
private val START_MODES = listOf(null to "The last mode") + NOISE_MODES

class AutomationActions(
    val updateRule: (RuleSettings) -> Unit = {},
    val openPause: () -> Unit = {},
    val openAppSounds: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
    val openNotificationSettings: () -> Unit = {},
)

/** What Mybuds does by itself, in the order it happens: put the buds in, listen, take them out. */
@Composable
fun AutomationsScreen(rule: RuleSettings, minutesLeft: Int?, unrestricted: Boolean, notificationsOn: Boolean, actions: AutomationActions) {
    var choosingStart by rememberSaveable { mutableStateOf(false) }
    if (choosingStart) {
        ChoiceSheet("Start in", START_MODES, rule.modeOnConnect, { choosingStart = false }) {
            actions.updateRule(rule.copy(modeOnConnect = it))
        }
    }
    Page("Automations", back = null) {
        item { Note(if (rule.anyOn) "Mybuds does these by itself while your buds are connected." else "Turn on what Mybuds should do by itself.") }
        if (rule.anyOn && !unrestricted) {
            item { KeepRunning(actions.openAppSettings, Modifier.padding(top = 12.dp)) }
        }
        item { SectionTitle("When your buds connect", top = 20) }
        item {
            Group {
                LinkRow("Noise mode", START_MODES.first { it.first == rule.modeOnConnect }.second, R.drawable.ic_connect) { choosingStart = true }
                SafeVolume(rule, actions)
            }
        }
        item { SectionTitle("While you listen") }
        item {
            Group {
                SwitchLinkRow(
                    "When media pauses",
                    if (rule.switchOnPause) "Transparency after ${rule.pauseDelayMs / 1000} s" + (if (rule.restoreOnResume) ", then back" else "")
                    else "Switch to transparency",
                    rule.switchOnPause, R.drawable.ic_pause, actions.openPause,
                ) { actions.updateRule(rule.copy(switchOnPause = it)) }
                SwitchRow("When you're in a call", "Transparency so you hear yourself, then back", rule.duringCalls, R.drawable.ic_call) {
                    actions.updateRule(rule.copy(duringCalls = it))
                }
                val count = rule.appSounds.size
                LinkRow(
                    "When an app plays",
                    when {
                        count == 1 -> "1 app has its own equaliser"
                        count > 1 -> "$count apps have their own equaliser"
                        else -> "Give music and videos their own equaliser"
                    },
                    R.drawable.ic_apps, onClick = actions.openAppSounds,
                )
            }
        }
        item { SectionTitle("When the battery runs low") }
        item { LowBatteryGroup(rule, minutesLeft, notificationsOn, actions) }
        item { SectionTitle("When your buds disconnect") }
        item {
            Group {
                SwitchRow(
                    "Silence the phone's speaker", "Media goes to zero. Alarms and calls still ring.",
                    rule.speakerGuard, R.drawable.ic_mute,
                ) { actions.updateRule(rule.copy(speakerGuard = it)) }
            }
        }
    }
}

@Composable
internal fun KeepRunning(openAppSettings: () -> Unit, modifier: Modifier = Modifier) = Notice(
    "Keep it running",
    "Your phone may stop Mybuds in the background. In app settings, open Battery and allow background activity.",
    "Open app settings", openAppSettings, modifier,
)

/** The settings of [RuleSettings.switchOnPause]. */
@Composable
fun PauseScreen(rule: RuleSettings, updateRule: (RuleSettings) -> Unit, openApps: () -> Unit, back: () -> Unit) {
    Page("When media pauses", back) {
        item {
            Group {
                SwitchRow("Switch to transparency", "So you hear the room as soon as your music or video stops", rule.switchOnPause, R.drawable.ic_pause) {
                    updateRule(rule.copy(switchOnPause = it))
                }
                AnimatedVisibility(rule.switchOnPause) { PauseTimeline(rule.pauseDelayMs, rule.restoreOnResume) }
            }
        }
        item {
            AnimatedVisibility(rule.switchOnPause) {
                Group(Modifier.padding(top = 12.dp)) {
                    Setting("Wait before switching", "Stops track changes from counting as a pause") {
                        PillSelector(DELAYS.map { "${it / 1000} s" }, DELAYS.indexOf(rule.pauseDelayMs)) {
                            updateRule(rule.copy(pauseDelayMs = DELAYS[it]))
                        }
                    }
                    SwitchRow("Go back when it resumes", "Returns to the mode you were in, unless you changed it yourself", rule.restoreOnResume) {
                        updateRule(rule.copy(restoreOnResume = it))
                    }
                    LinkRow(
                        "Choose apps",
                        when (val ignored = rule.ignoredApps.size) {
                            0 -> "Every app counts"
                            1 -> "1 app ignored"
                            else -> "$ignored apps ignored"
                        },
                        onClick = openApps,
                    )
                }
            }
        }
    }
}

/** Shows what the two settings under it do: how much sound gets in before, during and after a pause. */
@Composable
private fun PauseTimeline(delayMs: Long, goesBack: Boolean) {
    val onset by animateFloatAsState(1 / 3f + 0.02f + 0.024f * (delayMs / 1000f), tween(600, easing = Settle), label = "onset")
    val after by animateFloatAsState(if (goesBack) 0f else 1f, tween(600, easing = Settle), label = "after")
    val line = MaterialTheme.colorScheme.primary
    val band = MaterialTheme.colorScheme.surfaceContainerHighest
    val path = remember { Path() }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics {}, Arrangement.spacedBy(6.dp)) {
        Supporting("What you hear around you")
        Canvas(Modifier.fillMaxWidth().height(60.dp)) {
            val third = size.width / 3
            drawRoundRect(band, Offset(third, 0f), Size(third, size.height), CornerRadius(12.dp.toPx()))
            path.rewind()
            val step = 2.dp.toPx()
            val edge = 0.035f
            var x = 2.dp.toPx()
            path.moveTo(x, center.y)
            while (x < size.width - 2.dp.toPx()) {
                val at = x / size.width
                val rise = ((at - onset) / edge).coerceIn(0f, 1f)
                val fall = ((at - 2 / 3f) / edge).coerceIn(0f, 1f)
                val level = rise * (1 - fall * (1 - after))
                path.lineTo(x, center.y + level * size.height * 0.34f * sin(x / 15.dp.toPx() * 2 * PI.toFloat()))
                x += step
            }
            drawPath(path, line, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("Playing", "Paused", "Playing").forEach {
                Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SafeVolume(rule: RuleSettings, actions: AutomationActions) {
    SwitchRow(
        "Safe starting volume", "Turns music down each time they connect. Never turns it up.",
        rule.safeVolume, R.drawable.ic_volume,
    ) { actions.updateRule(rule.copy(safeVolume = it)) }
    AnimatedVisibility(rule.safeVolume) {
        var percent by remember(rule.safeVolumePercent) { mutableIntStateOf(rule.safeVolumePercent) }
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) {
                Text("Start at", style = MaterialTheme.typography.bodyLarge)
                Text("$percent%", style = MaterialTheme.typography.titleMedium)
            }
            LevelSlider("Start at", "$percent%", percent, StartingVolume.PERCENTS, true, Modifier.fillMaxWidth(), { percent = it }, step = 5) {
                actions.updateRule(rule.copy(safeVolumePercent = percent))
            }
        }
    }
}

@Composable
private fun LowBatteryGroup(rule: RuleSettings, minutesLeft: Int?, notificationsOn: Boolean, actions: AutomationActions) {
    Group {
        RowBody("Warn me at", "A notification when either bud drops this low", icon = R.drawable.ic_battery)
        PillSelector(
            BATTERY_LEVELS.map { if (it == 0) "Off" else "$it%" },
            BATTERY_LEVELS.indexOf(rule.lowBatteryPercent),
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
        ) { actions.updateRule(rule.copy(lowBatteryPercent = BATTERY_LEVELS[it])) }
        SwitchRow(
            "Warn me ${TimeAlert.WARN_AT} minutes before",
            if (minutesLeft != null) "Now " + timeLeftText(minutesLeft)
            else "Works out how long yours last. While connected, it needs to see the battery drop twice.",
            rule.warnTimeLeft,
        ) { actions.updateRule(rule.copy(warnTimeLeft = it)) }
        AnimatedVisibility(rule.sendsWarnings && !notificationsOn) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
                Text(
                    "Notifications are off for Mybuds, so this can't warn you.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                FilledTonalButton(actions.openNotificationSettings) { Text("Open notification settings") }
            }
        }
    }
}
