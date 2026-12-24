package com.mybuds

import com.mybuds.link.BudsLink
import com.mybuds.protocol.Battery
import com.mybuds.protocol.BassLevel
import com.mybuds.protocol.Command
import com.mybuds.protocol.CustomEq
import com.mybuds.protocol.Frame
import com.mybuds.protocol.FrameParser
import com.mybuds.protocol.LinkedDevice
import com.mybuds.protocol.PRESETS
import com.mybuds.protocol.Replies
import com.mybuds.protocol.RequestFactory
import com.mybuds.protocol.SettingsReplies
import com.mybuds.protocol.SwitchId
import com.mybuds.protocol.TouchControl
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

/** How the buds are set up. Null until the buds have said, so a guess is never shown. */
data class BudsSettings(
    val switches: Map<Int, Boolean> = emptyMap(),
    /** The equaliser in use: a preset, or the id of one of [customEqs]. */
    val preset: Int? = null,
    val customEqs: List<CustomEq>? = null,
    val bass: BassLevel? = null,
    val touch: List<TouchControl>? = null,
    val holdModes: Int? = null,
    val linkedDevices: List<LinkedDevice>? = null,
)

data class BudsState(
    val connection: Connection = Connection.Idle,
    val battery: Battery? = null,
    /** The mode code the buds last reported. Never set from a write alone. */
    val reportedMode: Int? = null,
    val refusedMode: Int? = null,
    val settings: BudsSettings = BudsSettings(),
    /** The last change to a setting was refused or not answered. */
    val changeFailed: Boolean = false,
    /** The buds have been told to play their find sound. */
    val finding: Boolean = false,
    /** Whether a bud says it is in an ear. */
    val inEar: Boolean? = null,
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
    private val asking = Mutex()
    private var findTimeout: Job? = null

    /** Kept when the connection drops, so the sound can be stopped once it is back. */
    private var mayBeSounding = false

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

    /** Logs what the buds support and how they are set up. Only reads, so it changes nothing. */
    fun checkFeatures() = whenReady {
        ask(requests.hello())
        ask(requests.events())
        ask(requests.switches(SWITCH_IDS))
        ask(requests.equaliser())
        ask(requests.customEqualiser())
        ask(requests.bass())
        ask(requests.buttons())
        ask(requests.holdModes())
        ask(requests.linkedDevices())
        ask(requests.wearStatus())
        log("Feature check finished")
    }

    /** For opening a page, so an old problem doesn't follow the user around. */
    fun forgetFailure() = _state.update { it.copy(changeFailed = false) }

    fun readSound() = whenReady {
        ask(requests.switches(SwitchId.USED))
        ask(requests.equaliser())
        ask(requests.customEqualiser())
        ask(requests.bass())
    }

    fun readTouch() = whenReady {
        ask(requests.switches(SwitchId.USED))
        ask(requests.buttons())
        ask(requests.holdModes())
    }

    fun readConnections() = whenReady {
        ask(requests.switches(SwitchId.USED))
        ask(requests.linkedDevices())
    }

    fun setSwitch(id: Int, on: Boolean) = change(requests.setSwitch(id, on)) { ask(requests.switches(SwitchId.USED)) }

    fun setPreset(id: Int) = change(requests.setPreset(id)) { readPreset() }

    /** Switches to an equaliser by number, unless it is already in use. Reads first, as another app may have changed it. */
    fun useSound(id: Int) = whenReady {
        readEqualisers()
        val settings = _state.value.settings
        if (settings.preset == id) return@whenReady
        val custom = settings.customEqs?.find { it.id == id }
        when {
            custom != null -> useCustomEq(custom)
            id in PRESETS -> setPreset(id)
            else -> log("Equaliser %02X is no longer on the buds".format(id))
        }
    }

    fun useCustomEq(eq: CustomEq) = change(requests.useCustomEq(eq)) { readEqualisers() }

    fun addCustomEq(eq: CustomEq) = change(requests.addCustomEq(eq)) { readEqualisers() }

    fun deleteCustomEq(eq: CustomEq) = change(requests.deleteCustomEq(eq)) { readEqualisers() }

    fun setBass(level: BassLevel) = change(requests.setBass(level)) { ask(requests.bass()) }

    fun setTouch(control: TouchControl) = change(requests.setTouch(control)) { ask(requests.buttons()) }

    fun setHoldModes(codes: Int) = change(requests.setHoldModes(codes)) { ask(requests.holdModes()) }

    /** Plays a loud sound from the buds until [stopFinding], or for [FIND_MS] at most. */
    fun startFinding() {
        findTimeout?.cancel()
        mayBeSounding = true
        _state.update { it.copy(finding = true) }
        change(requests.find(true)) { accepted ->
            when (accepted) {
                true -> {}
                false -> soundStopped()
                null -> stopFinding() // It may be playing all the same.
            }
        }
        findTimeout = scope.launch {
            delay(FIND_MS)
            stopFinding()
        }
    }

    fun stopFinding() {
        findTimeout?.cancel()
        if (!mayBeSounding) return
        // If it fails the sound may still be playing, so the app keeps offering to stop it.
        change(requests.find(false)) { accepted -> if (accepted == true) soundStopped() }
    }

    private fun soundStopped() {
        findTimeout?.cancel()
        mayBeSounding = false
        _state.update { it.copy(finding = false) }
    }

    private suspend fun readEqualisers() {
        ask(requests.customEqualiser())
        readPreset()
    }

    /** The buds keep a bass strength for each equaliser, so the two are always read together. */
    private suspend fun readPreset() {
        ask(requests.equaliser())
        ask(requests.bass())
    }

    /** Sends a change, then asks the buds again, so the state is always what they say and not what was asked for. */
    private fun change(request: Frame, then: suspend (accepted: Boolean?) -> Unit) = whenReady {
        _state.update { it.copy(changeFailed = false) }
        val accepted = ask(request)?.let { SettingsReplies.accepted(it, request.command) }
        if (accepted != true) {
            log(if (accepted == false) "Change refused" else "No reply to the change")
            _state.update { it.copy(changeFailed = true) }
        }
        then(accepted)
    }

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
        if (mayBeSounding && ask(requests.find(false)) != null) mayBeSounding = false
        ask(requests.firmware())
        ask(requests.wearStatus())
        ask(requests.readMode())
        ask(requests.subscribe())
    }

    /**
     * One request at a time, matched by number too, so a late reply can't pass for the answer to the next request.
     * Waiting for a turn doesn't count towards the timeout.
     */
    private suspend fun ask(request: Frame): Frame? = asking.withLock {
        withTimeoutOrNull(REPLY_TIMEOUT_MS) {
            replies.onSubscription { send(request) }
                .first { it.command == request.command or Command.REPLY && it.seq == request.seq }
        }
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
                val frames = parser.feed(bytes)
                // Raw bytes aren't logged until they are known not to be private.
                if (frames.isEmpty()) log("< ${bytes.size} bytes, no complete message yet")
                frames.forEach(::receive)
            }
            if (link === source && _state.value.connection is Connection.Ready) {
                log("${source.label}: connection dropped")
                release()
                _state.value = BudsState(connection = Connection.Failed(Failure.DROPPED))
            }
        }
    }

    private fun receive(frame: Frame) {
        val name = Command.name(frame.command)
        log(if (Replies.isPrivate(frame)) "< $name: paired devices, not logged" else "< ${frame.encode().toHex()}  $name")
        Replies.battery(frame)?.let { battery -> _state.update { it.copy(battery = battery) } }
        Replies.inEar(frame)?.let { inEar -> _state.update { it.copy(inEar = inEar) } }
        Replies.mode(frame)?.let { mode -> _state.update { it.copy(reportedMode = mode) } }
        _state.update { it.copy(settings = it.settings.with(frame)) }
        replies.tryEmit(frame)
        // Never answer an announcement with a question: the buds announce the mode whenever it
        // is asked for, so that loops forever.
    }

    private fun BudsSettings.with(frame: Frame): BudsSettings = with(SettingsReplies) {
        copy(
            switches = switches(frame)?.let { switches + it } ?: switches,
            preset = preset(frame) ?: preset,
            customEqs = customEqs(frame) ?: customEqs,
            bass = bass(frame) ?: bass,
            touch = touchControls(frame) ?: touch,
            holdModes = holdModes(frame) ?: holdModes,
            linkedDevices = linkedDevices(frame) ?: linkedDevices,
        )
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
        val SWITCH_IDS = listOf(4, 5, 6, 9, 11, 12, 13, 15, 17, 19, 20, 21, 22, 23, 24, 25, 27, 28, 29)
        const val MODE_SETTLE_MS = 400L
        const val FIND_MS = 30_000L
    }
}
