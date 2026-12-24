package com.mybuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.protocol.Gesture
import com.mybuds.protocol.SwitchId
import com.mybuds.protocol.TouchAction
import com.mybuds.protocol.TouchControl

private val ACTION_NAMES = mapOf(
    TouchAction.NONE to "Nothing",
    TouchAction.PLAY_PAUSE to "Play or pause",
    TouchAction.PREVIOUS to "Previous track",
    TouchAction.NEXT to "Next track",
    TouchAction.ASSISTANT to "Voice assistant",
    TouchAction.GAME_MODE to "Game mode",
    TouchAction.VOLUME_UP to "Volume up",
    TouchAction.VOLUME_DOWN to "Volume down",
    TouchAction.NOISE_MODE to "Change noise mode",
)

private val TAPS = listOf(
    TouchAction.NONE,
    TouchAction.PLAY_PAUSE,
    TouchAction.PREVIOUS,
    TouchAction.NEXT,
    TouchAction.ASSISTANT,
    TouchAction.GAME_MODE,
)

/** The choices the buds offer for each gesture, in the order the gestures are shown. */
private val GESTURES = linkedMapOf(
    Gesture.SINGLE_TAP to ("Tap once" to listOf(TouchAction.NONE, TouchAction.PLAY_PAUSE)),
    Gesture.DOUBLE_TAP to ("Tap twice" to TAPS),
    Gesture.TRIPLE_TAP to ("Tap three times" to TAPS - TouchAction.PLAY_PAUSE),
    Gesture.LONG_HOLD to ("Hold until three beeps" to listOf(TouchAction.NONE, TouchAction.VOLUME_UP, TouchAction.VOLUME_DOWN)),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TouchScreen(buds: BudsState, actions: BudsActions, read: () -> Unit, back: () -> Unit) {
    var bud by rememberSaveable { mutableIntStateOf(1) }
    var changing by rememberSaveable { mutableStateOf<Int?>(null) }
    var changingHold by rememberSaveable { mutableStateOf(false) }
    val settings = buds.settings
    val controls = settings.touch.orEmpty().filter { it.bud == bud }.associateBy { it.gesture }

    controls[changing]?.let { control ->
        ActionDialog(control, { changing = null }) { actions.setTouch(control.copy(action = it)) }
    }
    if (changingHold && settings.holdModes != null) {
        HoldDialog(settings.holdModes, { changingHold = false }, actions.setHoldModes)
    }

    BudsPage("Touch controls", buds, read, back) {
        if (settings.touch != null) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp)) {
                    listOf("Left bud", "Right bud").forEachIndexed { index, name ->
                        SegmentedButton(bud == index + 1, { bud = index + 1 }, SegmentedButtonDefaults.itemShape(index, 2)) {
                            Text(name)
                        }
                    }
                }
            }
            items(GESTURES.entries.filter { it.key in controls }, key = { it.key }) { (gesture, about) ->
                val action = controls.getValue(gesture).action
                LinkRow(about.first, ACTION_NAMES[action] ?: "Something Mybuds doesn't know (%02X)".format(action)) {
                    changing = gesture
                }
            }
        }
        if (settings.holdModes != null) {
            item { SectionTitle("Both buds") }
            item {
                val names = NOISE_MODES.filter { settings.holdModes and it.first != 0 }.joinToString { it.second }
                LinkRow("Touch and hold", "Goes through $names") { changingHold = true }
            }
        }
        val photos = settings.switches[SwitchId.TAP_FOR_PHOTO]
        if (photos != null) {
            item { SectionTitle("Camera") }
            item {
                SwitchRow("Take photos with a double tap", "Works while the camera is open", photos) {
                    actions.setSwitch(SwitchId.TAP_FOR_PHOTO, it)
                }
            }
        }
    }
}

@Composable
private fun ActionDialog(control: TouchControl, close: () -> Unit, onPick: (Int) -> Unit) {
    val (title, choices) = GESTURES.getValue(control.gesture)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { action ->
                    RadioRow(ACTION_NAMES.getValue(action), null, control.action == action, edge = false) {
                        close()
                        if (action != control.action) onPick(action)
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
private fun HoldDialog(modes: Int, close: () -> Unit, onSave: (Int) -> Unit) {
    var picked by rememberSaveable { mutableIntStateOf(modes) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Touch and hold") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Supporting("Pick at least two modes to switch between.")
                NOISE_MODES.forEach { (mode, name) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(picked and mode != 0, role = Role.Checkbox) { picked = picked xor mode }
                            .heightIn(min = 56.dp),
                        Arrangement.spacedBy(16.dp),
                        Alignment.CenterVertically,
                    ) {
                        Checkbox(picked and mode != 0, onCheckedChange = null)
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    close()
                    if (picked != modes) onSave(picked)
                },
                enabled = Integer.bitCount(picked) >= 2,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
