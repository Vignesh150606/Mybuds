package com.mybuds.quick

import android.content.Context
import com.mybuds.BudsHub
import com.mybuds.Connection
import com.mybuds.automation.AutomationService
import com.mybuds.protocol.ANC_MODE
import com.mybuds.protocol.OFF_MODE
import com.mybuds.protocol.TRANSPARENCY_MODE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The mode being changed to, or why the last change didn't happen. */
data class Switching(val to: Int? = null, val problem: String? = null)

/**
 * Changes the noise mode from outside the app, where nothing may be connected yet.
 * A newer tap replaces an older one.
 */
class ModeSwitch(private val app: Context, private val hub: BudsHub, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(Switching())
    val state: StateFlow<Switching> = _state
    private var job: Job? = null

    /** The returned job ends when the buds have answered or can't be reached. */
    fun to(code: Int): Job {
        job?.cancel()
        _state.value = Switching(to = code)
        return scope.launch {
            val problem = reach() ?: if (hub.setMode(code)) null else "The buds didn't change mode"
            _state.value = Switching(problem = problem)
            problem?.let {
                hub.log("Quick switch: $it")
                forget(_state.value)
            }
        }.also { job = it }
    }

    /** The mode after this one. Counts from the one still on its way, so quick taps don't repeat it. */
    fun next(): Int = when (_state.value.to ?: hub.buds.value.reportedMode) {
        ANC_MODE -> OFF_MODE
        OFF_MODE -> TRANSPARENCY_MODE
        else -> ANC_MODE
    }

    /** Null once the buds are answering, or what is in the way. */
    private suspend fun reach(): String? {
        if (hub.buds.value.connection is Connection.Ready) return null
        if (!AutomationService.hasPermission(app)) return "Open Mybuds to finish setting up"
        hub.refreshDevices()
        if (!hub.hasDevice) return "Open Mybuds to choose your buds"
        if (!hub.headphonesInUse) return "Connect your buds first"
        // Connecting again would break an attempt already under way.
        val kept = hub.buds.value.connection is Connection.Trying || startAutomation()
        if (!kept) hub.connect()
        val end = withTimeoutOrNull(REACH_MS) {
            // The automation tries again after a failure. Nothing else does.
            hub.buds.first { it.connection is Connection.Ready || (!kept && it.connection is Connection.Failed) }
        }
        return if (end?.connection is Connection.Ready) null else "Couldn't reach your buds"
    }

    /** The automation holds the connection, but only while something in it is on. */
    private fun startAutomation(): Boolean {
        if (!hub.rule.value.anyOn) return false
        return try {
            AutomationService.start(app)
            true
        } catch (e: IllegalStateException) {
            hub.log("Quick switch could not start the automation: ${e.message}")
            false
        }
    }

    private fun forget(shown: Switching) = scope.launch {
        delay(PROBLEM_MS)
        _state.compareAndSet(shown, Switching())
    }

    companion object {
        private const val REACH_MS = 20_000L
        private const val PROBLEM_MS = 8_000L
    }
}
