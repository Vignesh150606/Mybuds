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
    /** Packages whose pauses are ignored. */
    val ignoredApps: Set<String> = emptySet(),
    val duringCalls: Boolean = false,
    /** Warn when a bud drops to this percentage. Zero is off. */
    val lowBatteryPercent: Int = 0,
    /** The noise mode to start in when the buds connect. Null leaves it as it is. */
    val modeOnConnect: Int? = null,
    /** Equaliser numbers by package, then the one for every other app. Null leaves it as it is. */
    val appSounds: Map<String, Int> = emptyMap(),
    val otherAppsSound: Int? = null,
    /** Turn media down to this percentage each time the buds connect. */
    val safeVolume: Boolean = false,
    val safeVolumePercent: Int = 40,
    /** Turn media on the phone's speaker to zero when the buds disconnect. */
    val speakerGuard: Boolean = false,
    /** Warn when the buds have about half an hour left. */
    val warnTimeLeft: Boolean = false,
) {
    /** Whether anything needs the background service. */
    val anyOn
        get() = switchOnPause || duringCalls || lowBatteryPercent > 0 || modeOnConnect != null ||
            appSounds.isNotEmpty() || otherAppsSound != null || safeVolume || speakerGuard || warnTimeLeft

    /** Whether anything needs notifications to be allowed. */
    val sendsWarnings get() = lowBatteryPercent > 0 || warnTimeLeft

    fun soundFor(app: String) = appSounds[app] ?: otherAppsSound
}

/**
 * Holds the buds in transparency while there is a reason to, such as paused media or a call,
 * and goes back once every reason has passed.
 *
 * It only undoes its own change: if the mode was changed by hand in between, it is left alone.
 */
class TransparencyRule(
    private val scope: CoroutineScope,
    private val transparency: Int,
    /** Asks the buds, because a remembered mode may be out of date. Null if they don't say. */
    private val readMode: suspend () -> Int?,
    /** Returns once the buds have answered, with whether they accepted. */
    private val setMode: suspend (Int) -> Boolean,
    /** Checked once the pause has lasted long enough to count. */
    private val ignorePause: () -> Boolean = { false },
    /** The mode still owed from an earlier session that ended in transparency. */
    savedMode: Int? = null,
    private val saveMode: (Int?) -> Unit = {},
    /** Runs work that must finish even if the phone goes to sleep. */
    private val awake: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    private enum class Reason { PAUSE, CALL }

    private var settings = RuleSettings()
    private val reasons = HashSet<Reason>()
    private var connected = false
    private var playing = false
    private var inCall = false
    private var pauseTimer: Job? = null
    private var action: Job? = null
    private var restoreTo: Int? = savedMode
        set(value) {
            if (value != field) saveMode(value)
            field = value
        }
    private var fromEarlierSession = savedMode != null
    private var mayRestore = true

    /** Whether the current reasons have been acted on, so a reconnect doesn't override a choice made since. */
    private var applied = false

    fun update(new: RuleSettings) {
        settings = new
        if (!new.switchOnPause) {
            pauseTimer?.cancel()
            remove(Reason.PAUSE)
        }
        onCallChanged(inCall)
    }

    fun onPlaybackChanged(nowPlaying: Boolean) {
        if (nowPlaying == playing) return
        playing = nowPlaying
        pauseTimer?.cancel()
        if (nowPlaying) {
            remove(Reason.PAUSE)
        } else if (settings.switchOnPause) {
            pauseTimer = scope.launch {
                awake {
                    delay(settings.pauseDelayMs)
                    if (!ignorePause()) add(Reason.PAUSE)
                    action?.join()
                }
            }
        }
    }

    fun onCallChanged(nowInCall: Boolean) {
        inCall = nowInCall
        if (nowInCall && settings.duringCalls) add(Reason.CALL) else remove(Reason.CALL)
    }

    /** Catches up with whatever changed while the buds were out of reach. */
    fun onConnected() {
        connected = true
        if (fromEarlierSession) mayRestore = settings.restoreOnResume
        if (reasons.isEmpty()) leave() else if (!applied) enter()
    }

    /** Waits for a switch that is under way. */
    suspend fun finish() {
        action?.join()
    }

    /** Drops the mode to go back to, so it can't come back much later. */
    fun forget() {
        restoreTo = null
    }

    fun onDisconnected() {
        connected = false
        action?.cancel()
    }

    private fun add(reason: Reason) {
        if (reasons.add(reason) && reasons.size == 1) enter()
    }

    private fun remove(reason: Reason) {
        if (!reasons.remove(reason) || reasons.isNotEmpty()) return
        applied = false
        mayRestore = reason == Reason.CALL || settings.restoreOnResume
        leave()
    }

    private fun enter() {
        action?.cancel()
        if (!connected) return
        fromEarlierSession = false
        action = scope.launch {
            awake {
                val mode = readMode()
                if (mode != transparency) {
                    // With the mode unknown, still switch, but there is nothing to go back to.
                    restoreTo = mode
                    setMode(transparency)
                }
                applied = true
            }
        }
    }

    private fun leave() {
        action?.cancel()
        if (!connected || restoreTo == null) return
        action = scope.launch {
            awake {
                val mode = readMode()
                val previous = restoreTo
                val owed = mayRestore && (mode == null || mode == transparency)
                // Kept if the switch fails, to try again on the next connection.
                if (previous == null || !owed || setMode(previous)) {
                    restoreTo = null
                    fromEarlierSession = false
                }
            }
        }
    }
}
