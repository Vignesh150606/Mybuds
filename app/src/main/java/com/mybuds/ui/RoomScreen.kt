package com.mybuds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mybuds.BudsState
import com.mybuds.Connection
import com.mybuds.R
import com.mybuds.room.Room
import com.mybuds.room.RoomSettings
import com.mybuds.room.RoomState

private val STOP_AFTER = listOf(30, 60, 120, 180)

class RoomActions(
    val back: () -> Unit = {},
    /** Asks for the microphone first if needed. */
    val start: () -> Unit = {},
    val stop: () -> Unit = {},
    val update: (RoomSettings) -> Unit = {},
    val setTapShortcut: (Boolean) -> Unit = {},
    val tryShortcut: () -> Unit = {},
    val readTouch: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
)

/** Hears the room through the phone's microphone. */
@Composable
fun RoomScreen(buds: BudsState, settings: RoomSettings, state: RoomState, micRefused: Boolean, actions: RoomActions) {
    val ready = buds.connection is Connection.Ready
    LaunchedEffect(ready) { if (ready && buds.settings.touch == null) actions.readTouch() }
    Page("Room Listener", actions.back) {
        if (micRefused) {
            item {
                Notice(
                    "Mybuds can't use the microphone", "In app settings, open Permissions, Microphone, and allow it while using the app.",
                    "Open app settings", actions.openAppSettings, Modifier.padding(bottom = 12.dp),
                )
            }
        }
        item { ListenCard(state, settings, actions) }
        item { Spacer(Modifier.height(12.dp)) }
        item { Group { TapShortcutRow(buds, settings, actions.setTapShortcut, actions.tryShortcut) } }
        item { Spacer(Modifier.height(12.dp)) }
        item {
            Group {
                Boost(settings, enabled = !state.listening) { actions.update(settings.copy(boost = it)) }
                Setting("Stops by itself after", if (state.listening) "A change counts from the next start" else null) {
                    PillSelector(STOP_AFTER.map { if (it < 60) "$it min" else "${it / 60} h" }, STOP_AFTER.indexOf(settings.stopAfterMinutes)) {
                        actions.update(settings.copy(stopAfterMinutes = STOP_AFTER[it]))
                    }
                }
                SwitchRow("Use noise cancelling", "So you hear voices from your phone, and less of the room around you", settings.useAnc) {
                    actions.update(settings.copy(useAnc = it))
                }
            }
        }
        item {
            Note("Nothing is recorded, saved or sent. Tell the people around you before you listen this way.")
        }
    }
}

@Composable
private fun ListenCard(state: RoomState, settings: RoomSettings, actions: RoomActions) {
    Group {
        Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(4.dp)) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(
                    when {
                        state.resting -> "Waiting for someone to speak"
                        state.listening -> "Listening"
                        else -> "Hear from across the room"
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
                Supporting(
                    if (state.listening) "Put your phone near the speaker. You can lock it."
                    else "Your phone listens, and your buds play what it hears. It keeps going with the screen off.",
                )
                state.problem?.let {
                    Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
            val size = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 52.dp)
            if (state.listening) OutlinedButton(actions.stop, size) { Text("Stop listening") }
            else Button(actions.start, size) { Text("Start listening") }
        }
    }
}

@Composable
private fun Boost(settings: RoomSettings, enabled: Boolean, onBoost: (Int) -> Unit) {
    var level by remember(settings.boost) { mutableIntStateOf(settings.boost) }
    Setting("Voice boost", if (enabled) "How much quiet voices are raised" else "Stop listening to change this") {
        LevelSlider("Voice boost", "$level of 10", level, 0..10, enabled, Modifier.fillMaxWidth(), { level = it }) { onBoost(level) }
    }
}

/** On only while the buds themselves say that three taps are set to it. */
@Composable
internal fun TapShortcutRow(buds: BudsState, settings: RoomSettings, onChange: (Boolean) -> Unit, onTry: (() -> Unit)? = null) {
    if (buds.settings.touch == null) {
        RowBody("Tap three times to start or stop", "Connect your buds to set this up", icon = R.drawable.ic_touch)
        return
    }
    val on = settings.tapShortcut && Room.tapsSet(buds.settings.touch)
    SwitchRow(
        "Tap three times to start or stop",
        if (on) "Three taps turn Room Listener on and off. Wait 5 seconds before tapping again." else "Three taps on either bud turn Room Listener on and off",
        on, R.drawable.ic_touch, onChange,
    )
    if (on && onTry != null) {
        LinkRow("Set up the taps", "If your phone asks which app to use, tick Don't ask again and pick Room Listener. This starts listening.", R.drawable.ic_room, onClick = onTry)
    }
}
