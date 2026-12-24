package com.mybuds.automation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class RuleSettings(
    val switchOnPause: Boolean = false,
    val restoreOnResume: Boolean = true,
    /** Long enough that skipping a track or buffering doesn't count as a pause. */
    val pauseDelayMs: Long = 2_000,
)

/**
 * Switches to transparency after media pauses, then back when it resumes.
 *
 * It only undoes its own change: if the mode was changed by hand in between, it is left alone.
 */
class PauseRule(
    private val scope: CoroutineScope,
    private val transparency: Int,
    /** Asks the buds, because a remembered mode may be out of date. Null if they don't say. */
    private val readMode: suspend () -> Int?,
    private val setMode: (Int) -> Unit,
) {
    var settings = RuleSettings()

    private var connected = false
    private var playing = false
    private var action: Job? = null
    private var restoreTo: Int? = null

    fun onPlaybackChanged(nowPlaying: Boolean) {
        if (nowPlaying == playing) return
        playing = nowPlaying
        if (nowPlaying) resumed() else paused()
    }

    /** Catches up if media resumed while the buds were out of reach. */
    fun onConnected() {
        connected = true
        if (playing) resumed()
    }

    fun onDisconnected() {
        connected = false
        action?.cancel()
    }

    private fun paused() {
        action?.cancel()
        if (!connected || !settings.switchOnPause) return
        action = scope.launch {
            delay(settings.pauseDelayMs)
            val mode = readMode()
            if (mode == transparency) return@launch
            // With the mode unknown, still switch, but there is nothing to go back to.
            restoreTo = mode
            setMode(transparency)
        }
    }

    private fun resumed() {
        action?.cancel()
        if (!connected || restoreTo == null) return
        action = scope.launch {
            val mode = readMode()
            val previous = restoreTo ?: return@launch
            restoreTo = null
            if (settings.restoreOnResume && (mode == null || mode == transparency)) setMode(previous)
        }
    }
}
