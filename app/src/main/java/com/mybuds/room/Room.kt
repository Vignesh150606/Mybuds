package com.mybuds.room

import android.content.SharedPreferences
import androidx.core.content.edit
import com.mybuds.BudsSession
import com.mybuds.Connection
import com.mybuds.protocol.Gesture
import com.mybuds.protocol.TouchAction
import com.mybuds.protocol.TouchControl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class RoomSettings(
    /** How much quiet voices are raised, 0 to 10. */
    val boost: Int = 6,
    val stopAfterMinutes: Int = 60,
    /** Blocks the room itself, so voices aren't heard twice. */
    val useAnc: Boolean = true,
    /** Three taps on a bud start and stop it. */
    val tapShortcut: Boolean = false,
)

data class RoomState(val listening: Boolean = false, val resting: Boolean = false, val problem: String? = null)

/** Room Listener's settings and what it is doing. No sound is ever kept. */
class Room(private val prefs: SharedPreferences) {
    private val _settings = MutableStateFlow(
        RoomSettings().let {
            RoomSettings(
                prefs.getInt(KEY_BOOST, it.boost),
                prefs.getInt(KEY_MINUTES, it.stopAfterMinutes),
                prefs.getBoolean(KEY_ANC, it.useAnc),
                prefs.getBoolean(KEY_TAP, it.tapShortcut),
            )
        },
    )
    val settings: StateFlow<RoomSettings> = _settings
    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state

    fun update(settings: RoomSettings) {
        prefs.edit {
            putInt(KEY_BOOST, settings.boost)
            putInt(KEY_MINUTES, settings.stopAfterMinutes)
            putBoolean(KEY_ANC, settings.useAnc)
            putBoolean(KEY_TAP, settings.tapShortcut)
        }
        _settings.value = settings
    }

    internal fun show(state: RoomState) {
        _state.value = state
    }

    /**
     * Three taps can't send anything of our own, but they can ask for the voice assistant, and an app may answer that.
     * What the taps did before is remembered and put back. False if the buds aren't there to be changed.
     */
    fun setTapShortcut(on: Boolean, session: BudsSession): Boolean {
        val taps = session.state.value.settings.touch.orEmpty().filter { it.gesture == Gesture.TRIPLE_TAP }
        if (taps.isEmpty() || session.state.value.connection !is Connection.Ready) return false
        if (on) {
            // Already set taps aren't what was there before.
            val before = taps.filter { !_settings.value.tapShortcut || it.action != TouchAction.ASSISTANT }
            prefs.edit { before.forEach { putInt(KEY_OLD_TAP + it.bud, it.action) } }
            taps.filter { it.action != TouchAction.ASSISTANT }.forEach { session.setTouch(it.copy(action = TouchAction.ASSISTANT)) }
        } else {
            // Left alone if it was changed on the Touch page meanwhile.
            taps.filter { it.action == TouchAction.ASSISTANT }.forEach {
                session.setTouch(it.copy(action = prefs.getInt(KEY_OLD_TAP + it.bud, TouchAction.PREVIOUS)))
            }
        }
        update(_settings.value.copy(tapShortcut = on))
        return true
    }

    companion object {
        /** Whether three taps on both buds really ask for it, as the buds report it. */
        fun tapsSet(touch: List<TouchControl>?) =
            touch.orEmpty().filter { it.gesture == Gesture.TRIPLE_TAP }.let { taps -> taps.isNotEmpty() && taps.all { it.action == TouchAction.ASSISTANT } }

        private const val KEY_BOOST = "room_boost"
        private const val KEY_MINUTES = "room_minutes"
        private const val KEY_ANC = "room_anc"
        private const val KEY_TAP = "room_tap"
        private const val KEY_OLD_TAP = "room_old_tap_"
    }
}
