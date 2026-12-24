package com.mybuds

import com.mybuds.link.BudsLink
import com.mybuds.protocol.Battery
import com.mybuds.protocol.Command
import com.mybuds.protocol.Frame
import com.mybuds.protocol.FrameParser
import com.mybuds.protocol.Replies
import com.mybuds.protocol.RequestFactory
import com.mybuds.protocol.toHex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class Failure { REFUSED, SILENT, DROPPED }

sealed interface Connection {
    data object Idle : Connection
    data class Trying(val label: String) : Connection
    data class Ready(val label: String) : Connection
    data class Failed(val why: Failure) : Connection
}

data class BudsState(
    val connection: Connection = Connection.Idle,
    val battery: Battery? = null,
    /** The mode code the buds last reported. Never set from a write alone. */
    val reportedMode: Int? = null,
    val refusedMode: Int? = null,
)

/** Finds a link the buds answer on, then keeps their state up to date. Runs on one thread. */
class BudsSession(private val scope: CoroutineScope, private val log: (String) -> Unit) {
    private val _state = MutableStateFlow(BudsState())
    val state: StateFlow<BudsState> = _state

    private val replies = MutableSharedFlow<Frame>(extraBufferCapacity = 64)
    private var requests = RequestFactory()
    private var link: BudsLink? = null
    private var connecting: Job? = null
    private var reading: Job? = null
    private val modeChanges = Mutex()

    fun connect(links: List<() -> BudsLink>) {
        disconnect()
        connecting = scope.launch {
            var anyOpened = false
            for (create in links) {
                val candidate = try {
                    create()
                } catch (e: IOException) {
                    log("Could not prepare a connection: ${e.message}")
                    continue
                }
                link = candidate
                _state.update { it.copy(connection = Connection.Trying(candidate.label)) }
                log("Trying ${candidate.label}")
                try {
                    candidate.open()
                    anyOpened = true
                    log("${candidate.label}: connected")
                    startReading(candidate)
                    if (findsReply()) {
                        _state.update { it.copy(connection = Connection.Ready(candidate.label)) }
                        log("${candidate.label}: the buds are answering")
                        readEverything()
                        return@launch
                    }
                    log("${candidate.label}: connected, but no reply")
                } catch (e: IOException) {
                    log("${candidate.label}: ${e.message}")
                }
                coroutineContext.ensureActive()
                release()
            }
            _state.update { it.copy(connection = Connection.Failed(if (anyOpened) Failure.SILENT else Failure.REFUSED)) }
        }
    }

    fun disconnect() {
        connecting?.cancel()
        connecting = null
        release()
        _state.value = BudsState()
    }

    fun setMode(code: Int) = whenReady { modeChanges.withLock { changeMode(code) } }

    /** Asks the buds for their mode, after any change already under way. Null if they don't say. */
    suspend fun readMode(): Int? {
        if (_state.value.connection !is Connection.Ready) return null
        return try {
            modeChanges.withLock { ask(requests.readMode())?.let(Replies::mode) }
        } catch (e: IOException) {
            log("Send failed: ${e.message}")
            null
        }
    }

    /** Like [setMode], but waits for the answer. True if the buds accepted. */
    suspend fun setModeAndWait(code: Int): Boolean {
        if (_state.value.connection !is Connection.Ready) return false
        return try {
            modeChanges.withLock { changeMode(code) }
        } catch (e: IOException) {
            log("Send failed: ${e.message}")
            false
        }
    }

    private suspend fun changeMode(code: Int): Boolean {
        _state.update { it.copy(refusedMode = null) }
        val accepted = ask(requests.setMode(code))?.let(Replies::modeAccepted)
        if (accepted != true) {
            log(if (accepted == false) "Mode code refused" else "No reply to the mode change")
            _state.update { it.copy(refusedMode = code) }
        }
        delay(MODE_SETTLE_MS)
        ask(requests.readMode())
        return accepted == true
    }

    fun refreshBattery() = whenReady { ask(requests.battery()) }

    private fun whenReady(action: suspend () -> Unit) {
        if (_state.value.connection !is Connection.Ready) return
        scope.launch {
            try {
                action()
            } catch (e: IOException) {
                log("Send failed: ${e.message}")
            }
        }
    }

    /** Tries the harmless battery request alone first, then after each published greeting. */
    private suspend fun findsReply(): Boolean {
        if (ask(requests.battery()) != null) return true
        log("No reply yet, sending the greeting")
        send(requests.hello())
        delay(GREETING_GAP_MS)
        if (ask(requests.battery()) != null) return true
        log("No reply yet, sending the published token")
        send(requests.register())
        delay(GREETING_GAP_MS)
        return ask(requests.battery()) != null
    }

    private suspend fun readEverything() {
        ask(requests.firmware())
        ask(requests.wearStatus())
        ask(requests.readMode())
        ask(requests.subscribe())
    }

    private suspend fun ask(request: Frame): Frame? = withTimeoutOrNull(REPLY_TIMEOUT_MS) {
        replies.onSubscription { send(request) }
            .first { it.command == request.command or Command.REPLY }
    }

    private suspend fun send(frame: Frame) {
        val bytes = frame.encode()
        log("> ${bytes.toHex()}  ${Command.name(frame.command)}")
        (link ?: throw IOException("not connected")).write(bytes)
    }

    private fun startReading(source: BudsLink) {
        reading = scope.launch {
            val parser = FrameParser()
            for (bytes in source.incoming) {
                log("< ${bytes.toHex()}")
                parser.feed(bytes).forEach(::receive)
            }
            if (link === source && _state.value.connection is Connection.Ready) {
                log("${source.label}: connection dropped")
                release()
                _state.value = BudsState(connection = Connection.Failed(Failure.DROPPED))
            }
        }
    }

    private fun receive(frame: Frame) {
        log("  ${Command.name(frame.command)}: ${frame.payload.toHex()}")
        Replies.battery(frame)?.let { battery -> _state.update { it.copy(battery = battery) } }
        Replies.mode(frame)?.let { mode -> _state.update { it.copy(reportedMode = mode) } }
        replies.tryEmit(frame)
        // The buds announce a change, such as a long press, so ask what it is now.
        // The first byte says what changed: 1 is the battery.
        if (frame.command == Command.NOTIFICATION) {
            if (frame.payload.firstOrNull() == 1.toByte()) refreshBattery() else whenReady { send(requests.readMode()) }
        }
    }

    private fun release() {
        val closing = link
        link = null
        reading?.cancel()
        closing?.close()
    }

    private companion object {
        const val REPLY_TIMEOUT_MS = 2_500L
        const val GREETING_GAP_MS = 1_000L
        const val MODE_SETTLE_MS = 400L
    }
}
