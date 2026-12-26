package com.mybuds.quick

import com.mybuds.BudsHub
import com.mybuds.Connection
import com.mybuds.ScreenState
import com.mybuds.automation.timeLeftText
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.BatteryLevel
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import com.mybuds.ui.NOISE_MODES

/** What the widget says. Small and exact, so it is redrawn only when a word on it changes. */
data class BudsStatus(
    val connected: Boolean,
    val mode: Int?,
    val left: BatteryLevel?,
    val right: BatteryLevel?,
    val line: String,
) {
    companion object {
        fun of(hub: BudsHub) = of(hub.state.value, hub.quickMode.state.value, hub.headphonesInUse)

        fun of(state: ScreenState, switching: Switching, headphonesInUse: Boolean): BudsStatus {
            val connection = state.buds.connection
            val ready = connection is Connection.Ready
            val time = state.timeLeft
            return BudsStatus(
                connected = ready,
                mode = state.buds.reportedMode.takeIf { ready },
                left = state.battery?.left.takeIf { ready },
                right = state.battery?.right.takeIf { ready },
                line = when {
                    switching.to != null && ready -> if (switching.to == OFF_MODE) "Turning noise modes off" else "Switching to ${modeName(switching.to)}"
                    switching.to != null || connection is Connection.Trying -> "Connecting"
                    switching.problem != null -> switching.problem
                    ready && time != null -> timeLeftText(time.minutes).replaceFirstChar(Char::uppercase)
                    ready -> "Connected"
                    headphonesInUse -> "Tap a mode to connect"
                    else -> "Not connected"
                },
            )
        }
    }
}

/** For sentences and labels where "Off" alone would sound like the buds are off. */
fun modeName(code: Int?) = when (code) {
    ANC_MODE, TRANSPARENCY_MODE -> NOISE_MODES.first { it.first == code }.second
    OFF_MODE -> "Noise modes off"
    else -> "Noise mode"
}
