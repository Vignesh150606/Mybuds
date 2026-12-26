package com.mybuds.room

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.mybuds.MainActivity
import com.mybuds.hub
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts or stops Room Listener.
 * It shows nothing, but has to be on screen for a moment, because Android gives the microphone to nothing else.
 */
open class RoomSwitchActivity : ComponentActivity() {
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        handled = savedInstanceState != null
    }

    override fun onResume() {
        super.onResume()
        if (handled) return
        handled = true
        hub.log("Switch: Room Listener")
        when {
            hub.room.state.value.listening -> {
                RoomListenerService.stop(this)
                finish()
            }
            !RoomListenerService.mayListen(this) -> {
                startActivity(MainActivity.openRoom(this))
                finish()
            }
            else -> {
                hub.room.show(RoomState())
                RoomListenerService.start(this)
                lifecycleScope.launch {
                    // Leaving before it has begun would take the microphone away again.
                    withTimeoutOrNull(START_WAIT_MS) { hub.room.state.first { it.listening || it.problem != null } }
                    hub.room.state.value.problem?.let { Toast.makeText(applicationContext, it, Toast.LENGTH_LONG).show() }
                    finish()
                }
            }
        }
    }

    private companion object {
        const val START_WAIT_MS = 3_000L
    }
}

/**
 * Answers the buds when three taps ask for the voice assistant.
 * It is switched off in the manifest, so the real assistant answers unless the shortcut is on.
 */
class TapActivity : RoomSwitchActivity() {
    companion object {
        /** Whether Mybuds offers to answer the buds' taps. */
        fun setEnabled(context: Context, on: Boolean) = context.packageManager.setComponentEnabledSetting(
            ComponentName(context, TapActivity::class.java),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )

        /** What the buds' taps start. The first time, Android asks which app should answer. */
        fun request() = Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
