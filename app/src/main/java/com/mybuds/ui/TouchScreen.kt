package com.mybuds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.R
import com.mybuds.protocol.Gesture
import com.mybuds.protocol.SwitchId
import com.mybuds.protocol.TouchAction
import com.mybuds.protocol.TouchControl
import com.mybuds.room.RoomSettings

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

private val SHAPES = mapOf(
    Gesture.SINGLE_TAP to GestureShape(1),
    Gesture.DOUBLE_TAP to GestureShape(2),
    Gesture.TRIPLE_TAP to GestureShape(3),
    Gesture.LONG_HOLD to GestureShape(1, hold = true),
)

@Composable
fun TouchScreen(buds: BudsState, side: Side, showSide: (Side) -> Unit, actions: BudsActions, read: () -> Unit, back: (() -> Unit)? = null, room: RoomSettings = RoomSettings(), setRoomTap: (Boolean) -> Unit = {}) {
    var changing by rememberSaveable { mutableStateOf<Int?>(null) }
    var changingHold by rememberSaveable { mutableStateOf(false) }
    val settings = buds.settings
    // The buds only know it as the voice assistant, but Mybuds is what answers.
    val names = if (room.tapShortcut) ACTION_NAMES + (TouchAction.ASSISTANT to "Room Listener") else ACTION_NAMES
    val controls = settings.touch.orEmpty().filter { it.bud == side.bud }.associateBy { it.gesture }

    controls[changing]?.let { control ->
        val (title, choices) = GESTURES.getValue(control.gesture)
        ChoiceSheet(
            title, choices.map { it to names.getValue(it) }, control.action, { changing = null },
            { GestureArt(side, control.gesture) },
        ) { actions.setTouch(control.copy(action = it)) }
    }
    if (changingHold && settings.holdModes != null) {
        HoldDialog(settings.holdModes, { changingHold = false }, actions.setHoldModes)
    }

    BudsPage("Touch", buds, read, back) {
        if (settings.touch != null) {
            item { SideStage(side, showSide) }
            item { Spacer(Modifier.height(12.dp)) }
            item {
                Group {
                    GESTURES.filter { it.key in controls }.forEach { (gesture, about) ->
                        val action = controls.getValue(gesture).action
                        LinkRow(
                            about.first,
                            names[action] ?: "Something Mybuds doesn't know (%02X)".format(action),
                            leading = { GestureMark(SHAPES.getValue(gesture), LocalSides.current.of(side)) },
                        ) { changing = gesture }
                    }
                }
            }
        }
        if (settings.touch != null) {
            item { SectionTitle("Shortcut") }
            item { Group { TapShortcutRow(buds, room, setRoomTap) } }
        }
        val photos = settings.switches[SwitchId.TAP_FOR_PHOTO]
        if (settings.holdModes != null || photos != null) {
            item { SectionTitle("Both buds") }
            item {
                Group {
                    if (settings.holdModes != null) {
                        val modes = NOISE_MODES.filter { settings.holdModes and it.first != 0 }.joinToString { it.second }
                        LinkRow("Touch and hold", "Goes through $modes", R.drawable.ic_touch) { changingHold = true }
                    }
                    if (photos != null) {
                        SwitchRow("Take photos with a double tap", "Works while the camera is open", photos, R.drawable.ic_camera) {
                            actions.setSwitch(SwitchId.TAP_FOR_PHOTO, it)
                        }
                    }
                }
            }
        }
    }
}

/** The bud being set up, seen from the side you tap, over the choice between the two. */
@Composable
private fun SideStage(side: Side, showSide: (Side) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Edge).clip(MaterialTheme.shapes.extraLarge).background(ground(null)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 20.dp), Alignment.Center) {
            TouchBud(side, SHAPES.getValue(Gesture.SINGLE_TAP), 158.dp)
        }
        PillSelector(
            Side.entries.map { "${it.label} bud" }, side.ordinal,
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), MaterialTheme.colorScheme.surfaceContainer,
        ) { showSide(Side.entries[it]) }
    }
}

/** As many dots as taps, or a bar for a hold. */
@Composable
private fun GestureMark(shape: GestureShape, color: Color) {
    Row(Modifier.width(32.dp), Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally)) {
        if (shape.hold) Box(Modifier.size(26.dp, 8.dp).clip(CircleShape).background(color))
        else repeat(shape.taps) { Box(Modifier.size(8.dp).clip(CircleShape).background(color)) }
    }
}

/** Plays the gesture on the bud it is made on. */
@Composable
internal fun GestureArt(side: Side, gesture: Int) = TouchBud(side, SHAPES.getValue(gesture), 104.dp)

/** For drawing the sheet by itself. */
@Composable
internal fun GestureChoices(side: Side, gesture: Int, current: Int) {
    val (title, choices) = GESTURES.getValue(gesture)
    ChoiceList(title, choices.map { it to ACTION_NAMES.getValue(it) }, current, { GestureArt(side, gesture) }) {}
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
