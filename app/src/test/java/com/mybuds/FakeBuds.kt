package com.mybuds

import com.mybuds.link.BudsLink
import com.mybuds.protocol.Command
import com.mybuds.protocol.Frame
import com.mybuds.protocol.FrameParser
import kotlinx.coroutines.channels.Channel
import java.io.IOException

/** Behaves like buds at the other end of the link. */
class FakeBuds(
    override val label: String,
    private val opens: Boolean = true,
    private val answers: Boolean = true,
    private val needsToken: Boolean = false,
    private val accepted: Set<Int> = setOf(1, 2, 4, 8),
    /** Commands turned down, and commands left without an answer. */
    private val refuses: Set<Int> = emptySet(),
    private val ignores: Set<Int> = emptySet(),
) : BudsLink {
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    val received = ArrayList<Int>()
    var closed = false
    var mode = 1
    var leftPercent = 100
    val switches = sortedMapOf(0x06 to 0, 0x09 to 0, 0x0D to 1, 0x11 to 1, 0x1D to 1)
    var preset = 5

    /** Each equaliser has its own strength. */
    private val strengths = mutableMapOf<Int, ByteArray>()
    var bass: ByteArray
        get() = strengths[preset] ?: byteArrayOf(0, 10, 4)
        set(value) { strengths[preset] = value }
    var holdModes = 7
    var finding = false

    /** Drops the connection instead of answering this command. */
    var dropsOn: Int? = null

    /** Sent just before the next reply, as when an earlier one arrives late. */
    var lateReply: Frame? = null

    /** Each as sent by real buds: lowest, highest, id, name, bands. */
    val customEqs = mutableListOf(CUSTOM_EQ.hexToBytes())
    val touch = TOUCH.hexToBytes().asIterable().chunked(4).toMutableList()
    private var unlocked = !needsToken

    override suspend fun open() {
        if (!opens) throw IOException("refused")
    }

    override suspend fun write(bytes: ByteArray) {
        val frame = FrameParser().feed(bytes).single()
        received += frame.command
        if (frame.command == Command.REGISTER) unlocked = true
        if (frame.command == dropsOn) return close()
        if (!answers || !unlocked || frame.command in ignores) return
        if (frame.command in refuses) return reply(frame, byteArrayOf(1))
        val payload = when (frame.command) {
            Command.BATTERY -> byteArrayOf(0, 3, 1, leftPercent.toByte(), 2, 100, 3, 70)
            Command.MODE_GET ->
                if (frame.payload[0].toInt() == 2) byteArrayOf(0, 2, 1, holdModes.toByte()) else byteArrayOf(0, 1, 1, mode.toByte())
            Command.SWITCHES -> {
                val known = frame.payload.drop(1).map { it.toInt() }.filter { it in switches }
                byteArrayOf(0, known.size.toByte()) + known.flatMap { listOf(it.toByte(), switches.getValue(it).toByte()) }
            }
            Command.EQ_GET -> byteArrayOf(0, preset.toByte())
            Command.CUSTOM_EQ -> customEqs.fold(byteArrayOf(0, customEqs.size.toByte())) { all, eq -> all + 0 + eq }
            Command.BASS_GET -> byteArrayOf(0) + bass
            Command.BUTTONS -> byteArrayOf(0, touch.size.toByte()) + touch.flatten()
            Command.LINKED_DEVICES -> LINKED.hexToBytes()
            Command.SWITCH_SET -> {
                switches[frame.payload[0].toInt()] = frame.payload[1].toInt()
                byteArrayOf(0)
            }
            Command.EQ_SET -> {
                preset = frame.payload[0].toInt()
                byteArrayOf(0)
            }
            Command.CUSTOM_EQ_SET -> {
                changeCustomEq(frame.payload)
                byteArrayOf(0)
            }
            Command.BASS_SET -> {
                bass = frame.payload
                byteArrayOf(0)
            }
            Command.BUTTONS_SET -> {
                val entry = frame.payload.drop(1)
                touch[touch.indexOfFirst { it.take(3) == entry.take(3) }] = entry
                byteArrayOf(0)
            }
            Command.FIND -> {
                finding = frame.payload[0].toInt() == 1
                byteArrayOf(0)
            }
            Command.MODE_SET if frame.payload[0].toInt() == 2 -> {
                holdModes = frame.payload[2].toInt()
                byteArrayOf(0)
            }
            Command.MODE_SET -> {
                val code = frame.payload[2].toInt()
                if (code in accepted) mode = code
                byteArrayOf(if (code in accepted) 0 else 1)
            }
            else -> byteArrayOf(0)
        }
        reply(frame, payload)
        // Real Nord Buds 3 announce the mode every time it is asked for.
        if (frame.command == Command.MODE_GET) announceMode()
    }

    private fun reply(request: Frame, payload: ByteArray) {
        lateReply?.let { incoming.trySend(it.encode()) }
        lateReply = null
        incoming.trySend(Frame(request.command or Command.REPLY, request.seq, payload).encode())
    }

    private fun changeCustomEq(payload: ByteArray) {
        val eq = payload.copyOfRange(1, payload.size)
        when (payload[0].toInt()) {
            1 -> {
                eq[2] = 8
                customEqs += eq
                preset = 8
            }
            2 -> {
                customEqs[customEqs.indexOfFirst { it[2] == eq[2] }] = eq
                preset = eq[2].toInt()
            }
            3 -> customEqs.removeAll { it[2] == eq[2] }
        }
    }

    fun announceMode() = announce(byteArrayOf(3, 1, 1, mode.toByte()))

    fun announce(payload: ByteArray) {
        incoming.trySend(Frame(Command.NOTIFICATION, 0, payload).encode())
    }

    override fun close() {
        closed = true
        incoming.close()
    }

    companion object {
        // Taken from real Nord Buds 3.
        const val CUSTOM_EQ = "FA 06 07 07 43 75 73 74 6F 6D 31 06 3E 00 03 FA 00 00 E8 03 FF A0 0F FF 40 1F FD 80 3E 03"
        const val TOUCH = "01 01 01 01 01 01 02 06 01 01 03 05 01 01 04 08 01 01 06 0B " +
            "02 01 01 01 02 01 02 06 02 01 03 05 02 01 04 08 02 01 06 0C"

        // Made up, as the real one names the user's own devices.
        const val LINKED = "00 02 01 02 03 04 05 06 08 02 01 05 50 68 6F 6E 65 0A 0B 0C 0D 0E 0F 09 00 00 06 4C 61 70 74 6F 70"
    }
}

fun String.hexToBytes() = split(" ").map { it.toInt(16).toByte() }.toByteArray()
